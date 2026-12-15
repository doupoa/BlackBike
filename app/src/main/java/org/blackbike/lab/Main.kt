package org.blackbike.lab

import android.app.*
import android.content.*
import android.graphics.*
import android.location.*
import android.os.*
import android.view.*
import android.widget.*
import android.speech.tts.TextToSpeech
import java.io.File
import java.util.Locale

private val modes = listOf("息屏定位","纯黑常亮","巡航码表","低帧率码表","低帧率＋语音")
private const val fine = "android.permission.ACCESS_FINE_LOCATION"
private fun now() = SystemClock.elapsedRealtime()
private fun Context.power(): String {
    val b = getSystemService(BatteryManager::class.java)!!
    val i = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    fun prop(id:Int) = b.getIntProperty(id).takeUnless { it == Int.MIN_VALUE }?.toString() ?: ""
    return listOf(i?.getIntExtra("plugged",-1),prop(4),prop(1),prop(2),
        i?.getIntExtra("voltage",-1),i?.getIntExtra("temperature",-1)).joinToString(",")
}
class Ride: Service(), LocationListener {
    companion object {
        var mode = -1
        var start = 0L
        var fixes = 0
        var draws = 0
        var last:Location? = null
        var hz = 0f
        var speech = "关闭"
    }
    private val handler = Handler(Looper.getMainLooper())
    private val gps by lazy { getSystemService(LocationManager::class.java)!! }
    private var tts:TextToSpeech? = null
    private lateinit var log:File
    private var ended = false
    private fun sample(event:String) {
        log.appendText("$event,$mode,${now()-start},${power()},$fixes,$draws,$hz,$speech\n")
    }
    private val tick = object: Runnable {
        override fun run() {
            sample("sample")
            if(speech=="离线就绪") tts?.speak("码表测试，已运行${(now()-start)/60000}分钟",0,null,"test")
            handler.postDelayed(this,60000)
        }
    }
    override fun onStartCommand(intent:Intent?, flags:Int, id:Int):Int {
        if(intent?.action=="stop"){ stopSelf(); return START_NOT_STICKY }
        if(mode>=0) return START_NOT_STICKY
        val m = intent?.getIntExtra("mode",-1) ?: -1
        if(m !in modes.indices || checkSelfPermission(fine)!=0){ stopSelf(); return START_NOT_STICKY }
        val nm = getSystemService(NotificationManager::class.java)!!
        nm.createNotificationChannel(NotificationChannel("lab","骑行测试",2))
        val stop = PendingIntent.getService(this,1,Intent(this,Ride::class.java).setAction("stop"),PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this,2,Intent(this,Main::class.java),PendingIntent.FLAG_IMMUTABLE)
        startForeground(1,Notification.Builder(this,"lab").setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("黑骑 · "+modes[m]).setContentText("正在测量 GPS 和电量").setOngoing(true)
            .setContentIntent(open).addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?,"停止",stop).build()).build())
        mode=m; start=now(); draws=0; fixes=0; last=null; hz=0f; speech="关闭"
        log=File(getExternalFilesDir(null) ?: filesDir,"ride-${System.currentTimeMillis()}.csv")
        log.writeText("event,mode,elapsed_ms,plugged,percent,charge_raw,current_raw,mV,temp_tenth_C,fixes,draws,reported_Hz,tts\n")
        sample("start")
        try { gps.requestLocationUpdates("gps",1000L,0f,this) }
        catch(e:RuntimeException){ Toast.makeText(this,"无法启动定位",1).show(); stopSelf(); return START_NOT_STICKY }
        if(m==4){
            speech="检测中"
            tts=TextToSpeech(this){ code ->
                if(!ended){
                    val v=if(code==0) tts?.voices?.firstOrNull { it.locale.language=="zh" && !it.isNetworkConnectionRequired } else null
                    speech=if(v!=null && tts?.setVoice(v)==0) "离线就绪" else "无离线中文"
                }
            }
        }
        handler.postDelayed(tick,60000)
        handler.postDelayed({stopSelf()},3600000)
        return START_NOT_STICKY
    }
    override fun onLocationChanged(l:Location){ fixes++; last=l }
    override fun onBind(i:Intent?) = null
    override fun onDestroy(){
        ended=true
        handler.removeCallbacksAndMessages(null)
        gps.removeUpdates(this)
        tts?.shutdown()
        if(::log.isInitialized) sample("end")
        mode=-1; last=null
        super.onDestroy()
    }
}
class Main:Activity(){
    private val green=Color.rgb(121,255,165)
    private var shown=-2
    private var pending=-1
    private var preview=false
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        preview=intent.getBooleanExtra("demo",false) && Ride.mode<0
    }
    private val handler=Handler(Looper.getMainLooper())
    private lateinit var panel:View
    private val loop=object:Runnable{
        override fun run(){
            if(shown!=Ride.mode) { preview=false; render() }
            if(shown>=0){
                Ride.hz=panel.display?.refreshRate ?: 0f
                if(shown>=2) panel.invalidate()
                handler.postDelayed(this,1000)
            }
        }
    }
    override fun onResume(){
        super.onResume()
        handler.removeCallbacksAndMessages(null)
        if(Ride.mode>=0) preview=false
        render()
        handler.postDelayed(loop,500)
    }
    override fun onPause(){ handler.removeCallbacksAndMessages(null); super.onPause() }
    private fun launch(m:Int){
        if(checkSelfPermission(fine)!=0){
            pending=m
            requestPermissions(arrayOf(fine,"android.permission.ACCESS_COARSE_LOCATION"),3)
            return
        }
        if(!getSystemService(LocationManager::class.java)!!.isProviderEnabled("gps")){
            Toast.makeText(this,"请先开启手机定位",1).show(); return
        }
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0 && pending!=-3){
            pending=m
            requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"),4)
            return
        }
        startForegroundService(Intent(this,Ride::class.java).putExtra("mode",m))
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed(loop,300)
    }
    override fun onRequestPermissionsResult(code:Int,p:Array<out String>,r:IntArray){
        super.onRequestPermissionsResult(code,p,r)
        val m=pending; pending=if(code==4) -3 else -1
        if(m in modes.indices && checkSelfPermission(fine)==0) launch(m)
        else Toast.makeText(this,"测试需要精确位置权限",1).show()
    }
    private fun leave(){
        preview=false
        if(Ride.mode>=0) stopService(Intent(this,Ride::class.java))
        render()
    }
    private fun render(){
        shown=Ride.mode
        val m=shown
        window.decorView.keepScreenOn=m>0
        if(preview || m>0){
            panel=object:View(this){
                val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply {textAlign=Paint.Align.CENTER}
                override fun onDraw(c:Canvas){
                    c.drawColor(Color.BLACK)
                    if(!preview) Ride.draws++
                    if(m==1)return
                    val s=minOf(width/360f,height/680f)
                    c.translate(width/2f,height/2f); c.scale(s,s)
                    fun label(t:String,y:Float,size:Float,col:Int=Color.WHITE){
                        pen.color=col; pen.textSize=size; pen.isFakeBoldText=size>25
                        c.drawText(t,0f,y,pen)
                    }
                    if(preview){
                        android.util.Log.i("BlackBike","demo drawn")
                        label("路口演示   /   模拟数据",-265f,15f,green)
                        label("120 米",-175f,54f)
                        pen.color=green
                        c.drawPath(Path().apply {
                            moveTo(-56f,42f); lineTo(-56f,-39f); quadTo(-56f,-77f,-18f,-77f)
                            lineTo(16f,-77f); lineTo(16f,-112f); lineTo(77f,-61f); lineTo(16f,-10f)
                            lineTo(16f,-45f); lineTo(-14f,-45f); quadTo(-24f,-45f,-24f,-35f)
                            lineTo(-24f,42f);close()
                        },pen)
                        label("右转进入滨河路",111f,27f)
                        label("23.6  km/h",213f,22f)
                        label("点击返回",282f,14f,Color.LTGRAY)
                    }else{
                        val l=Ride.last?.takeIf { now()-it.elapsedRealtimeNanos/1000000<5000 }
                        label(modes[m],-248f,17f,green)
                        label(if(l==null)"等待卫星定位" else "精度 ±${l.accuracy.toInt()} m",-167f,17f)
                        label(if(l?.hasSpeed()==true) String.format(Locale.US,"%.1f",l.speed*3.6) else "—",2f,92f)
                        label("km/h",48f,22f,green)
                        val t=(now()-Ride.start)/1000
                        label("%02d:%02d".format(t/60,t%60),158f,40f)
                        label("定位 ${Ride.fixes} 次   ·   系统报告 ${Ride.hz.toInt()} Hz",211f,15f,Color.LTGRAY)
                        if(m==4)label(Ride.speech,245f,14f)
                        label("长按结束测试",294f,14f,Color.GRAY)
                    }
                }
            }
            if(m>=3 && Build.VERSION.SDK_INT>=35) panel.requestedFrameRate=1f
            if(preview)panel.setOnClickListener{leave()}
            else panel.setOnLongClickListener {leave();true}
            setContentView(panel)
            window.insetsController?.hide(WindowInsets.Type.systemBars())
            return
        }
        window.insetsController?.show(WindowInsets.Type.systemBars())
        android.util.Log.i("BlackBike","menu power="+power())
        val box=LinearLayout(this).apply{orientation=1;setBackgroundColor(Color.BLACK)}
        val d=resources.displayMetrics.density
        box.setPadding((24*d).toInt(),(56*d).toInt(),(24*d).toInt(),(48*d).toInt())
        fun line(t:String,size:Float,col:Int=Color.WHITE){
            box.addView(TextView(this).apply{text=t;textSize=size;setTextColor(col);setPadding(0,14,0,18)})
        }
        fun button(t:String,action:()->Unit){
            box.addView(Button(this).apply{text=t;isAllCaps=false;setTextColor(green);setOnClickListener{action()}})
        }
        line("BLACKBIKE    /    01",14f,green)
        line(if(m==0)"息屏定位中" else "骑行功耗实验",30f)
        line(if(getSystemService(BatteryManager::class.java)!!.isCharging)"充电中 · 拔线后再测续航" else "电池供电",16f,green)
        if(m==0){
            line("请按电源键锁屏。解锁后回到这里结束。",16f)
            button("停止测试"){leave()}
        }else{
            line("只统计功耗与定位次数，不保存坐标。每组最长 60 分钟。常亮和纯黑模式长按屏幕结束。",15f,Color.LTGRAY)
            button("预览路口提示  ↱"){preview=true;render()}
            modes.forEachIndexed{i,t->button("0${i+1}     $t"){launch(i)}}
            line("低帧率组申请 1 fps，实际刷新率由系统决定。语音组每分钟尝试播报一次。",14f,Color.GRAY)
        }
        panel=ScrollView(this).apply{addView(box)}
        setContentView(panel)
    }
}
