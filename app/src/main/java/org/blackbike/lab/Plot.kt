package org.blackbike.lab
import android.graphics.*
import android.view.View
import android.content.Context
import kotlin.math.*
import java.net.*

class Plot(ctx:Context,points:List<Pair<Double,Double>>,val map:Boolean):View(ctx){
    val data=points.filterIndexed{i,_->i%max(1,points.size/2000)==0 || i==points.lastIndex}
    val pen=Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c:Canvas){
        val x=data.minOf{it.first};val y=data.minOf{it.second}
        val dx=max(0.01,data.maxOf{it.first}-x);val dy=max(0.01,data.maxOf{it.second}-y)
        val k=resources.displayMetrics.density
        val sx=(width-32*k)/dx;val sy=(height-48*k)/dy
        val path=Path()
        data.forEachIndexed{i,p->
            val a=(width/2+(p.first-x-dx/2)*(if(map)min(sx,sy) else sx)).toFloat()
            val b=(height/2-(p.second-y-dy/2)*(if(map)min(sx,sy) else sy)).toFloat()
            if(i==0)path.moveTo(a,b) else path.lineTo(a,b)
        }
        pen.style=Paint.Style.STROKE;pen.strokeWidth=k*2;pen.color=Color.rgb(156,255,120);c.drawPath(path,pen)
        if(!map){
            pen.style=Paint.Style.FILL;pen.textSize=13*k;pen.color=Color.LTGRAY
            c.drawText("%.1f".format(y+dy),0f,k*15,pen);c.drawText("%.1f".format(y),0f,height-k*4,pen)
        }
    }
}
fun staticMap(key:String,points:List<Sample>):Bitmap{
    if(key.isEmpty())throw Problem("请先填写高德 Web 服务 Key")
    val n=min(points.size,70)
    val path=(0 until n).joinToString(";"){i->
        val s=points[i*(points.size-1)/(n-1)]
        Pt(s.lon!!,s.lat!!).gcj().str()
    }
    val url=android.net.Uri.parse("https://restapi.amap.com/v3/staticmap").buildUpon()
        .appendQueryParameter("key",key).appendQueryParameter("size","750*550")
        .appendQueryParameter("paths","5,0x008866,1,,:$path").build()
    val conn=URL(url.toString()).openConnection() as HttpURLConnection
    conn.instanceFollowRedirects=false;conn.connectTimeout=8000;conn.readTimeout=12000
    try{return conn.inputStream.use{BitmapFactory.decodeStream(it)}?:throw Problem("底图不可用，请检查静态地图权限")}
    finally{conn.disconnect()}
}
