package org.blackbike.lab

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path

// Coordinates are in the meter's 360 x 740 logical viewport.
class GuideView(private val colors:Palette){
    private val brush=Paint(Paint.ANTI_ALIAS_FLAG).apply{
        strokeJoin=Paint.Join.ROUND
        strokeCap=Paint.Cap.ROUND
    }
    private val path=Path()
    fun draw(c:Canvas,g:Guidance,sketch:RouteSketch?,miles:Boolean,
             line:(String,Int,Int,Int,Int,Int)->Unit){
        val bright=colors.accent
        c.save()
        c.translate(-98f,194f)
        if(sketch!=null)route(c,sketch,g.near)
        else glyph(c,if(g.near)g.symbol else Symbol.FORWARD)
        c.restore()
        val x=71
        val width=184
        if(g.immediate){
            line(g.title,167,20,colors.secondary,x,width)
            if(!g.marker)line(g.action,226,42,bright,x,width)
        }else{
            line(g.title,141,if(g.near)20 else 25,if(g.near)colors.secondary else bright,x,width)
            line(g.distance(miles),202,46,colors.main,x,width)
            line(g.action,252,if(g.near)37 else 23,if(g.near)bright else colors.main,x,width)
        }
        val road=g.subtitle(miles)
        if(road.isNotEmpty())line(road,307,19,colors.secondary,0,320)
    }
    private fun stroke(c:Canvas,color:Int,width:Float){
        brush.style=Paint.Style.STROKE;brush.strokeWidth=width;brush.color=color
        c.drawPath(path,brush)
    }
    private fun fill(c:Canvas,color:Int){
        brush.style=Paint.Style.FILL;brush.color=color
        c.drawPath(path,brush)
    }
    private fun route(c:Canvas,sketch:RouteSketch,near:Boolean){
        val p=sketch.points
        val k=sketch.corner
        fun trace(from:Int,to:Int,color:Int){
            path.rewind()
            path.moveTo(p[from].x.toFloat(),p[from].y.toFloat())
            for(i in from+1..to)path.lineTo(p[i].x.toFloat(),p[i].y.toFloat())
            stroke(c,color,8f)
        }
        val rider=sketch.rider
        trace(0,rider,colors.tick)
        trace(rider,p.lastIndex,colors.accent)
        if(!near && k>rider)trace(k,p.lastIndex,colors.secondary)
        for((a,b) in sketch.stripes){
            path.rewind();path.moveTo(a.x.toFloat(),a.y.toFloat())
            path.lineTo(b.x.toFloat(),b.y.toFloat())
            stroke(c,colors.main,2f)
        }
        brush.style=Paint.Style.FILL;brush.color=colors.main
        c.drawCircle(p[k].x.toFloat(),p[k].y.toFloat(),7f,brush)
        brush.color=Color.BLACK
        c.drawCircle(p[k].x.toFloat(),p[k].y.toFloat(),3f,brush)
        c.save();c.translate(p[rider].x.toFloat(),p[rider].y.toFloat())
        if(sketch.rotation==null){
            c.drawCircle(0f,0f,11f,brush)
            brush.color=colors.accent;c.drawCircle(0f,0f,7f,brush)
            c.restore();return
        }
        c.rotate(sketch.rotation)
        path.rewind();path.moveTo(0f,-16f);path.lineTo(12f,10f)
        path.lineTo(0f,5f);path.lineTo(-12f,10f);path.close()
        stroke(c,Color.BLACK,5f);fill(c,colors.accent)
        c.restore()
    }
    private fun glyph(c:Canvas,symbol:Symbol){
        val ink=colors.accent
        if(symbol==Symbol.STOP || symbol==Symbol.FINISH || symbol==Symbol.UNKNOWN){
            brush.style=Paint.Style.STROKE;brush.strokeWidth=9f;brush.color=ink
            c.drawCircle(0f,0f,32f,brush)
            brush.style=Paint.Style.FILL;c.drawCircle(0f,0f,10f,brush)
            return
        }
        if(symbol==Symbol.LEFT || symbol==Symbol.BEAR_LEFT)c.scale(-1f,1f)
        path.rewind()
        when(symbol){
            Symbol.LEFT,Symbol.RIGHT -> {
                path.moveTo(-28f,48f);path.lineTo(-28f,-10f)
                path.quadTo(-28f,-27f,-11f,-27f);path.lineTo(41f,-27f)
                path.moveTo(18f,-50f);path.lineTo(41f,-27f);path.lineTo(18f,-4f)
            }
            Symbol.BEAR_LEFT,Symbol.BEAR_RIGHT -> {
                path.moveTo(-28f,48f);path.lineTo(-28f,14f);path.lineTo(34f,-48f)
                path.lineTo(34f,-14f);path.moveTo(34f,-48f);path.lineTo(0f,-48f)
            }
            Symbol.RETURN -> {
                path.moveTo(32f,48f);path.lineTo(32f,-14f)
                path.cubicTo(32f,-60f,-32f,-60f,-32f,-14f)
                path.lineTo(-32f,20f);path.lineTo(-52f,0f)
                path.moveTo(-32f,20f);path.lineTo(-12f,0f)
            }
            else -> {
                path.moveTo(0f,48f);path.lineTo(0f,-48f)
                path.moveTo(-32f,-16f);path.lineTo(0f,-48f);path.lineTo(32f,-16f)
            }
        }
        stroke(c,ink,14f)
    }
}
