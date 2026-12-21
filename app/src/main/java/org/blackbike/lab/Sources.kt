package org.blackbike.lab
import android.content.Context
import android.net.Uri
import android.util.Base64
import android.util.Xml
import android.security.keystore.*
import java.security.KeyStore
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec
import java.net.*
import org.json.*
import org.xmlpull.v1.XmlPullParser

class Problem(val detail:String):Exception(detail)
fun Throwable.short()=when(this){
    is Problem->detail
    is java.io.IOException->"连接或文件读取失败，请检查网络与文件"
    else->"无法解析数据，请检查坐标或文件格式"
}
class Vault(ctx:Context){
    private val pref=ctx.getSharedPreferences("local",0)
    private fun cipher():SecretKey{
        val store=KeyStore.getInstance("AndroidKeyStore").apply {load(null)}
        return store.getKey("amap",null) as? SecretKey ?: KeyGenerator.getInstance("AES","AndroidKeyStore").apply{
            init(KeyGenParameterSpec.Builder("amap",3).setBlockModes("GCM").setEncryptionPaddings("NoPadding").build())
        }.generateKey()
    }
    fun save(s:String){
        if(s.isBlank()){pref.edit().remove("token").apply();return}
        val c=Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE,cipher())
        pref.edit().putString("token",Base64.encodeToString(c.iv+c.doFinal(s.toByteArray()),2)).apply()
    }
    fun key():String=runCatching {
        val b=Base64.decode(pref.getString("token",""),2)
        if(b.size<13)"" else Cipher.getInstance("AES/GCM/NoPadding").run{
            init(Cipher.DECRYPT_MODE,cipher(),GCMParameterSpec(128,b,0,12))
            String(doFinal(b,12,b.size-12))
        }
    }.getOrDefault("")
}
fun parsePoint(s:String):Pt{
    val a=s.trim().split(",")
    require(a.size==2)
    return Pt(a[0].trim().toDouble(),a[1].trim().toDouble())
}
object Amap{
    private val planGate=RequestGate()
    private val searchGate=RequestGate()
    private fun gate(path:String)=if(path=="place/text")searchGate else planGate
    private fun get(key:String,path:String,vararg params:Pair<String,String>):JSONObject{
        val g=gate(path)
        val wait=g.enter(clock())
        if(wait<0)throw Problem("请求正在处理中，请稍候")
        if(wait>0)throw Problem("请求过快，请等 ${(wait+999)/1000} 秒再试")
        try{return fetch(key,path,*params)}finally{g.leave()}
    }
    private fun fetch(key:String,path:String,vararg params:Pair<String,String>):JSONObject {
        if(key.isBlank())throw Problem("请先配置高德 Web 服务 Key")
        val url=Uri.parse("https://restapi.amap.com/v5/$path").buildUpon().appendQueryParameter("key",key)
        params.forEach{url.appendQueryParameter(it.first,it.second)}
        val c=URL(url.build().toString()).openConnection() as HttpURLConnection
        c.connectTimeout=7000;c.readTimeout=10000;c.instanceFollowRedirects=false
        try{
            if(c.responseCode==429){
                val delay=c.getHeaderField("Retry-After")?.toLongOrNull()?.coerceIn(60,86400)?:60L
                gate(path).limit(clock(),delay)
                throw Problem("高德限流 429，请等 $delay 秒后重试")
            }
            if(c.responseCode!=200)throw Problem("高德 HTTP ${c.responseCode}")
            val data=JSONObject(c.inputStream.bufferedReader().use{it.readText()})
            if(data.optString("infocode") in setOf("10004","10014","10019","10020","10021")){
                gate(path).limit(clock(),60)
                throw Problem("高德限流 ${data.optString("infocode")}，请等 60 秒后重试")
            }
            if(data.optString("status")!="1")throw Problem("高德 ${data.optString("infocode")} · ${data.optString("info").take(60)}")
            return data
        }finally{c.disconnect()}
    }
    fun search(key:String,q:String):List<Place>{
        val a=get(key,"place/text","keywords" to q,"page_size" to "10").optJSONArray("pois")?:return emptyList()
        return (0 until a.length()).mapNotNull { i->runCatching{
            val o=a.getJSONObject(i)
            Place(o.getString("name")+" · "+o.optString("cityname")+o.optString("adname")+o.optString("address").replace("[]",""),parsePoint(o.getString("location")))
        }.getOrNull() }
    }
    fun plan(key:String,start:Pt,end:Place)=decode(get(key,"direction/bicycling","origin" to start.str(),
        "destination" to end.p.str(),"show_fields" to "navi,polyline,cost"),end)
    fun itinerary(key:String,start:Pt,stops:List<Place>,cancelled:()->Boolean={false}):Track{
        val legs=mutableListOf<Track>()
        var origin=start
        var nextAt=0L
        for((i,end) in stops.withIndex()){
            if(origin.dist(end.p)<4)throw Problem("第 ${i+1} 段起终点太近，请调整地点")
            while(true){
                if(cancelled())throw InterruptedException()
                val wait=nextAt-clock()
                if(wait<=0)break
                Thread.sleep(minOf(200L,wait))
            }
            legs.add(plan(key,origin,end))
            nextAt=clock()+2000L
            origin=end.p
        }
        return mergeLegs(legs)
    }
    fun decode(data:JSONObject,end:Place):Track{
        val paths=data.optJSONObject("route")?.optJSONArray("paths")
        val steps=paths?.optJSONObject(0)?.optJSONArray("steps")?:throw Problem("未找到骑行路线，请换个起终点")
        val pts=ArrayList<Pt>();val cues=ArrayList<Cue>()
        val crossings=mutableListOf<IntRange>()
        for(i in 0 until steps.length()){
            val s=steps.getJSONObject(i)
            val poly=s.optString("polyline").trim(';',' ')
            if(poly.isBlank())throw Problem("高德未返回完整路线坐标")
            var start=-1
            for(v in poly.split(";")){
                val p=parsePoint(v)
                if(pts.isEmpty() || pts.last().dist(p)>0.2)pts.add(p)
                if(start<0)start=pts.lastIndex
            }
            val nav=s.optJSONObject("navi")
            if(nav?.optInt("walk_type")==1 && start>=0 && start<pts.lastIndex){
                crossings+=start..pts.lastIndex
                if(cues.lastOrNull()?.i!=start)cues.add(Cue(start,"人行横道"))
            }
            val hint=s.optString("instruction")
            val action=nav?.optString("action").orEmpty().takeUnless{it in listOf("","[]","null","无基本导航动作")}
                ?:Regex("向左前方行驶|向右前方行驶|右转|左转|靠右|靠左|掉头|调头|直行").find(hint)?.value.orEmpty()
            val road=steps.optJSONObject(i+1)?.optString("road_name").orEmpty().replace("[]","")
            if(action.isNotBlank() && action!="直行" && !action.contains("到达"))cues.add(Cue(pts.lastIndex,action,road))
        }
        return Track(pts,cues,end,crossings=crossings)
    }
}
fun readGpx(ctx:Context,uri:Uri):Track{
    val bytes=ctx.contentResolver.openInputStream(uri)?.use{stream->
        val out=java.io.ByteArrayOutputStream()
        val buf=ByteArray(8192)
        while(true){
            val n=stream.read(buf); if(n<0)break
            if(out.size()+n>12000000)throw Problem("文件超过 12 MB，请先精简轨迹")
            out.write(buf,0,n)
        }
        out.toByteArray()
    }?:throw Problem("无法打开文件")
    return parseGpx(bytes)
}
fun parseGpx(bytes:ByteArray):Track{
    val tr=ArrayList<Pt>();val rt=ArrayList<Pt>()
    val xml=Xml.newPullParser()
    xml.setInput(bytes.inputStream(),null)
    while(xml.nextToken()!=XmlPullParser.END_DOCUMENT){
        if(xml.eventType==XmlPullParser.DOCDECL)throw Problem("不支持含 DTD 的文件")
        if(xml.eventType!=XmlPullParser.START_TAG)continue
        val list=when(xml.name){"trkpt"->tr;"rtept"->rt;else->continue}
        if(list.size>=50000)throw Problem("超过 5 万点，请精简后导入")
        val p=Pt(xml.getAttributeValue(null,"lon").toDouble(),xml.getAttributeValue(null,"lat").toDouble())
        if(list.isEmpty() || list.last().dist(p)>1)list.add(p)
    }
    val pts=if(tr.size>=2)tr else rt
    if(pts.size<2)throw Problem("GPX 需要至少两个轨迹点或路线点")
    return Track(pts)
}
