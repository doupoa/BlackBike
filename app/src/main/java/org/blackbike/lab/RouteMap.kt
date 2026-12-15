package org.blackbike.lab

import android.app.*
import android.content.*
import android.graphics.*
import android.provider.MediaStore
import android.view.*
import android.widget.*
import java.net.*
import kotlin.concurrent.thread
import kotlin.math.*

private fun baseMap(key:String,view:Viewport):Bitmap?{
    if(key.isBlank())return null
    val url=android.net.Uri.parse("https://restapi.amap.com/v3/staticmap").buildUpon()
        .appendQueryParameter("key",key).appendQueryParameter("size","${MAP_W}*${MAP_H}")
        .appendQueryParameter("location",view.center.str()).appendQueryParameter("zoom",view.zoom.toString()).build()
    val conn=URL(url.toString()).openConnection() as HttpURLConnection
    conn.instanceFollowRedirects=false;conn.connectTimeout=6500;conn.readTimeout=9000
    try{
        return conn.inputStream.use{BitmapFactory.decodeStream(it)}?.takeIf{it.width==MAP_W && it.height==MAP_H}
    }finally{conn.disconnect()}
}

private fun render(line:MapLine,base:Bitmap?,imperial:Boolean):Bitmap{
    val speed=line.speeds.isNotEmpty()
    val bitmap=Bitmap.createBitmap(MAP_W,MAP_H+if(speed)74 else 0,Bitmap.Config.ARGB_8888)
    val c=Canvas(bitmap)
    c.drawColor(Color.rgb(18,24,25))
    base?.let{c.drawBitmap(it,0f,0f,null)}
    val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply{
        strokeCap=Paint.Cap.ROUND;textAlign=Paint.Align.CENTER;typeface=Typeface.DEFAULT_BOLD
    }
    val pts=line.points.map(line.view::pixel)
    fun stroke(a:Pixel,b:Pixel,width:Float,color:Int){
        pen.color=color;pen.strokeWidth=width
        c.drawLine(a.x.toFloat(),a.y.toFloat(),b.x.toFloat(),b.y.toFloat(),pen)
    }
    val ramp=intArrayOf(0xff00a05a.toInt(),0xffa3c724.toInt(),0xffffb000.toInt(),0xfff02032.toInt())
    val evaluator=android.animation.ArgbEvaluator()
    fun color(f:Double):Int{
        val x=f*ramp.lastIndex;val i=x.toInt().coerceAtMost(ramp.lastIndex-1)
        return evaluator.evaluate((x-i).toFloat(),ramp[i],ramp[i+1]) as Int
    }
    for(i in 1..pts.lastIndex)if(i !in line.breaks)stroke(pts[i-1],pts[i],17f,Color.WHITE)
    for(i in 1..pts.lastIndex)if(i !in line.breaks)
        stroke(pts[i-1],pts[i],11f,if(speed)color(line.ratio(i)) else Color.rgb(0,146,210))
    fun disk(x:Float,y:Float,r:Float,col:Int){pen.color=col;c.drawCircle(x,y,r,pen)}
    fun badge(p:Pixel,text:String,col:Int,dx:Int=0){
        val x=p.x.toFloat()+dx;val y=p.y.toFloat()-43
        stroke(p,Pixel(x.toDouble(),y.toDouble()),8f,Color.WHITE)
        stroke(p,Pixel(x.toDouble(),y.toDouble()),4f,col)
        disk(p.x.toFloat(),p.y.toFloat(),10f,Color.WHITE);disk(p.x.toFloat(),p.y.toFloat(),6f,col)
        disk(x,y,31f,Color.WHITE);disk(x,y,27f,col)
        pen.textSize=32f;pen.color=Color.WHITE;c.drawText(text,x,y-(pen.ascent()+pen.descent())/2,pen)
    }
    line.vias.forEachIndexed{i,index->badge(pts[index],(i+1).toString(),Color.rgb(103,74,193))}
    val near=abs(pts.first().x-pts.last().x)<70 && abs(pts.first().y-pts.last().y)<70
    val shift=if(!near)0 else if(pts.first().x<=pts.last().x)38 else -38
    badge(pts.first(),"起",Color.rgb(0,136,81),-shift)
    badge(pts.last(),"终",Color.rgb(212,42,55),shift)
    line.current?.let{
        val p=line.view.pixel(it);val x=p.x.toFloat();val y=p.y.toFloat()
        disk(x,y,28f,0x44006aff);disk(x,y,18f,Color.WHITE);disk(x,y,13f,Color.rgb(0,94,247))
    }
    pen.color=Color.WHITE;pen.textSize=26f
    if(base==null)c.drawText("本地轨迹",90f,MAP_H-23f,pen)
    if(speed){
        val y=MAP_H+37f
        c.drawText("慢  0",85f,y+10,pen)
        c.drawText(if(imperial)"19+ mph  快" else "30+ km/h  快",835f,y+10,pen)
        pen.shader=LinearGradient(160f,y,700f,y,ramp,null,Shader.TileMode.CLAMP)
        c.drawRoundRect(160f,y-9,700f,y+9,9f,9f,pen)
    }
    return bitmap
}

private fun Activity.saveMap(image:Bitmap){
    val ctx=applicationContext
    thread{
        val ok=runCatching{
            val media=ctx.contentResolver
            val values=ContentValues().apply{
                put(MediaStore.Images.Media.DISPLAY_NAME,"BlackBike-${System.currentTimeMillis()}.png")
                put(MediaStore.Images.Media.MIME_TYPE,"image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/BlackBike")
                put(MediaStore.Images.Media.IS_PENDING,1)
            }
            val uri=checkNotNull(media.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values))
            try{
                check(media.openOutputStream(uri)?.use{image.compress(Bitmap.CompressFormat.PNG,100,it)}==true)
                values.clear();values.put(MediaStore.Images.Media.IS_PENDING,0)
                check(media.update(uri,values,null,null)==1)
            }catch(e:Exception){media.delete(uri,null,null);throw e}
        }.isSuccess
        runOnUiThread{Toast.makeText(ctx,if(ok)"已保存至相册 · BlackBike" else "保存失败，请检查存储空间",Toast.LENGTH_SHORT).show()}
    }
}

// One bitmap for overview, pinch zoom and saving. Zooming never requests map tiles.
private class ZoomMap(val owner:Activity,val bitmap:Bitmap,night:Boolean):View(owner){
    private var zoom=1f
    private var x=0f
    private var y=0f
    private val brush=Paint(Paint.FILTER_BITMAP_FLAG).apply{if(night)alpha=115}
    private val scale get()=min(width.toFloat()/bitmap.width,height.toFloat()/bitmap.height)*zoom
    private fun move(dx:Float,dy:Float){
        val w=max(0f,(bitmap.width*scale-width)/2)
        val h=max(0f,(bitmap.height*scale-height)/2)
        x=(x+dx).coerceIn(-w,w);y=(y+dy).coerceIn(-h,h);invalidate()
    }
    private fun resize(factor:Float,fx:Float,fy:Float){
        val prev=zoom;zoom=(zoom*factor).coerceIn(1f,6f)
        val change=1-zoom/prev
        move((fx-width/2-x)*change,(fy-height/2-y)*change)
    }
    private val pinch=ScaleGestureDetector(owner,object:ScaleGestureDetector.SimpleOnScaleGestureListener(){
        override fun onScale(d:ScaleGestureDetector):Boolean{resize(d.scaleFactor,d.focusX,d.focusY);return true}
    })
    private val gestures=GestureDetector(owner,object:GestureDetector.SimpleOnGestureListener(){
        override fun onDown(e:MotionEvent)=true
        override fun onDoubleTap(e:MotionEvent):Boolean{resize(if(zoom>1)1/zoom else 2.5f,e.x,e.y);return true}
        override fun onScroll(e:MotionEvent?,e2:MotionEvent,dx:Float,dy:Float):Boolean{
            if(!pinch.isInProgress)move(-dx,-dy)
            return true
        }
        override fun onLongPress(e:MotionEvent){if(!pinch.isInProgress)owner.saveMap(bitmap)}
    })
    override fun onTouchEvent(e:MotionEvent):Boolean{pinch.onTouchEvent(e);gestures.onTouchEvent(e);return true}
    override fun onDraw(c:Canvas){
        c.translate(width/2f+x,height/2f+y);c.scale(scale,scale)
        c.drawBitmap(bitmap,-bitmap.width/2f,-bitmap.height/2f,brush)
    }
}

private fun Activity.openMap(bmp:Bitmap,palette:Palette){
    val d=Dialog(this,android.R.style.Theme_Material_NoActionBar)
    val panel=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setBackgroundColor(Color.BLACK)}
    val bar=LinearLayout(this)
    fun action(label:String,fn:()->Unit){
        bar.addView(TextView(this).apply{
            text=label;textSize=16f;gravity=Gravity.CENTER;setTextColor(palette.main)
            setOnClickListener{fn()}
        },LinearLayout.LayoutParams(0,-1,1f))
    }
    action("关闭"){d.dismiss()};action("保存到相册"){saveMap(bmp)}
    panel.addView(ZoomMap(this,bmp,palette.night),LinearLayout.LayoutParams(-1,0,1f))
    panel.addView(bar,-1,(60*resources.displayMetrics.density).toInt())
    panel.setOnApplyWindowInsetsListener{v,insets->
        val b=insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        v.setPadding(b.left,b.top,b.right,b.bottom);insets
    }
    d.setContentView(panel);d.show()
}

fun Activity.routeImage(key:String,imperial:Boolean,make:()->MapLine):FrameLayout{
    val palette=Palette(getSharedPreferences("local",0).getBoolean("night",false))
    val panel=FrameLayout(this).apply{setBackgroundColor(Color.BLACK)}
    val hint=TextView(this).apply{gravity=Gravity.CENTER;text="正在绘制路线…";setTextColor(palette.secondary)}
    panel.addView(hint,-1,-1)
    thread{
        val result=runCatching{
            val line=make()
            val base=runCatching{baseMap(key,line.view)}.getOrNull()
            render(line,base,imperial)
        }
        runOnUiThread{
            if(isDestroyed || isFinishing)return@runOnUiThread
            val bmp=result.getOrNull()
            if(bmp==null){hint.text="路线图加载失败";return@runOnUiThread}
            panel.removeAllViews()
            panel.addView(ImageView(this).apply{
                scaleType=ImageView.ScaleType.FIT_CENTER;setImageBitmap(bmp)
                contentDescription="路线图，点按放大，长按保存到相册"
                if(palette.night)imageAlpha=115
                setOnClickListener{openMap(bmp,palette)}
                setOnLongClickListener{saveMap(bmp);true}
            },-1,-1)
        }
    }
    return panel
}
