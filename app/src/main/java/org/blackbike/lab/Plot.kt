package org.blackbike.lab
import android.graphics.*
import android.view.View
import android.content.Context
import kotlin.math.*

class Plot(ctx:Context,points:List<Pair<Double,Double>>,private val palette:Palette,timed:Boolean):View(ctx){
    private val breaks=points.indices.filterTo(hashSetOf()){i->
        timed && i>0 && points[i].first-points[i-1].first>2.0
    }
    private val indices=points.indices.filter{it%max(1,points.size/2000)==0 || it==points.lastIndex || it in breaks || it+1 in breaks}
    val data=indices.map{points[it]}
    val pen=Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c:Canvas){
        val x=data.minOf{it.first};val y=data.minOf{it.second}
        val dx=max(0.01,data.maxOf{it.first}-x);val dy=max(0.01,data.maxOf{it.second}-y)
        val k=resources.displayMetrics.density
        val sx=(width-32*k)/dx;val sy=(height-48*k)/dy
        val path=Path()
        data.forEachIndexed{i,p->
            val a=(width/2+(p.first-x-dx/2)*sx).toFloat()
            val b=(height/2-(p.second-y-dy/2)*sy).toFloat()
            if(i==0 || indices[i] in breaks)path.moveTo(a,b) else path.lineTo(a,b)
        }
        pen.style=Paint.Style.STROKE;pen.strokeWidth=k*2;pen.color=palette.accent;c.drawPath(path,pen)
        pen.style=Paint.Style.FILL;pen.textSize=13*k;pen.color=palette.secondary
        c.drawText("%.1f".format(y+dy),0f,k*15,pen);c.drawText("%.1f".format(y),0f,height-k*4,pen)
    }
}
