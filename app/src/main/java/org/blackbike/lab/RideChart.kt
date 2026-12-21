package org.blackbike.lab

import android.content.Context
import android.graphics.*
import android.view.*
import java.util.Locale
import kotlin.math.*

class RideChart(ctx:Context,data:List<Sample>,private val palette:Palette,miles:Boolean):View(ctx){
    private val profile=RideProfile(data)
    private val window=profile.window
    private val unit=if(miles)1609.344 else 1000.0
    private val heightFactor=if(miles)3.28084 else 1.0
    private val speedLabel=if(miles)"速度  mph" else "速度  km/h"
    private val altitudeLabel=if(miles)"GPS 高度  ft" else "GPS 高度  m"
    private val distanceLabel=if(miles)"mi" else "km"
    private val blue=if(palette.night)Color.rgb(237,123,54) else Color.rgb(104,195,255)
    private val density=resources.displayMetrics.density
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply{strokeJoin=Paint.Join.ROUND}
    private val line=Path()
    private val margin=32*density
    private val plotWidth get()=max(1f,width-2*margin)
    private val speeds=profile.points.map{it.speed*3600/unit}
    private val heights=profile.points.map{it.altitude?.times(heightFactor)}
    private val speedTop=max(5.0,ceil((speeds.filter{it.isFinite()}.maxOrNull()?:0.0)/5)*5)
    private val valid=heights.filterNotNull().filter{it.isFinite()}
    private val low=floor((valid.minOrNull()?:0.0)/5)*5
    private val high=max(low+5,ceil((valid.maxOrNull()?:0.0)/5)*5)
    private val dashed=DashPathEffect(floatArrayOf(5*density,2*density),0f)

    override fun onDraw(c:Canvas){
        val top=42*density;val bottom=height-48*density
        val w=plotWidth
        fun label(text:String,x:Float,y:Float,color:Int,size:Int,align:Paint.Align){
            pen.style=Paint.Style.FILL;pen.textSize=size*density;pen.textAlign=align;pen.color=color
            c.drawText(text,x,y,pen)
        }
        label(speedLabel,0f,19*density,palette.accent,15,Paint.Align.LEFT)
        label(if(valid.isEmpty())"GPS 高度  --" else altitudeLabel,width.toFloat(),19*density,blue,15,Paint.Align.RIGHT)
        fun tick(v:Double)=if(v==floor(v))v.toInt().toString() else "%.1f".format(Locale.US,v)
        for(i in 0..4){
            val f=i/4f
            val y=bottom-(bottom-top)*f
            pen.color=palette.divider;pen.strokeWidth=density*0.6f
            c.drawLine(margin,y,margin+w,y,pen)
            if(i%2==0){
                label(tick(speedTop*f),margin-4*density,y+4*density,palette.accent,11,Paint.Align.RIGHT)
                if(valid.isNotEmpty())label(tick(low+(high-low)*f),margin+w+4*density,y+4*density,blue,11,Paint.Align.LEFT)
            }
            if(w>250*density || i%2==0){
                val distance=(window.start+window.span*f)/unit
                label("%.2f".format(Locale.US,distance),margin+w*f,bottom+19*density,palette.secondary,11,Paint.Align.CENTER)
            }
        }
        val visible=profile.visible()
        fun series(values:List<Double?>,min:Double,max:Double,color:Int,dash:Boolean){
            line.rewind()
            var connected=false
            for(i in visible){
                val value=values[i]
                if(value==null || !value.isFinite()){connected=false;continue}
                val x=margin+w*((profile.points[i].distance-window.start)/window.span).toFloat()
                val y=bottom-(bottom-top)*((value-min)/(max-min)).toFloat()
                if(!connected || i in profile.breaks)line.moveTo(x,y) else line.lineTo(x,y)
                connected=true
            }
            pen.color=color;pen.style=Paint.Style.STROKE;pen.strokeWidth=density*1.65f
            pen.pathEffect=if(dash)dashed else null
            c.drawPath(line,pen)
            pen.pathEffect=null
        }
        c.save();c.clipRect(margin,top-2*density,margin+w,bottom+2*density)
        series(speeds,0.0,speedTop,palette.accent,false)
        series(heights,low,high,blue,true)
        c.restore()
        label("里程 $distanceLabel",0f,height-3*density,palette.secondary,11,Paint.Align.LEFT)
        val y=height-7*density
        pen.strokeWidth=3*density;pen.strokeCap=Paint.Cap.ROUND;pen.color=palette.divider
        val x=76*density
        c.drawLine(x,y,width-3*density,y,pen)
        val scale=(width-3*density-x)/window.total
        pen.color=palette.secondary
        c.drawLine(x+(window.start*scale).toFloat(),y,x+(window.end*scale).toFloat(),y,pen)
        pen.strokeCap=Paint.Cap.BUTT
    }

    private val pinch=ScaleGestureDetector(ctx,object:ScaleGestureDetector.SimpleOnScaleGestureListener(){
        override fun onScale(detector:ScaleGestureDetector):Boolean{
            window.zoom(detector.scaleFactor.toDouble(),((detector.focusX-margin)/plotWidth).toDouble())
            invalidate()
            return true
        }
    }).apply{isQuickScaleEnabled=false}
    private val slop=ViewConfiguration.get(ctx).scaledTouchSlop
    private var lastX=0f
    private var downY=0f
    private var dragging=false
    override fun onTouchEvent(e:MotionEvent):Boolean{
        pinch.onTouchEvent(e)
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{
                lastX=e.x;downY=e.y;dragging=false
                parent.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_POINTER_DOWN->dragging=true
            MotionEvent.ACTION_POINTER_UP->lastX=e.getX(if(e.actionIndex==0)1 else 0)
            MotionEvent.ACTION_MOVE->if(e.pointerCount==1){
                val dx=lastX-e.x
                val dy=abs(e.y-downY)
                if(!dragging && dy>slop && dy>abs(dx)){
                    parent.requestDisallowInterceptTouchEvent(false)
                    return true
                }
                if(dragging || abs(dx)>slop){
                    dragging=true
                    window.pan((dx/plotWidth).toDouble())
                    lastX=e.x
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->parent.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }
}
