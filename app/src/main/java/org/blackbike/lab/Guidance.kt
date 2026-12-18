package org.blackbike.lab

import java.util.Locale
import kotlin.math.*

const val TURN_NEAR=35.0
const val TURN_PREVIEW=120.0

enum class Symbol { FORWARD, RIGHT, LEFT, BEAR_RIGHT, BEAR_LEFT, RETURN, STOP, FINISH, UNKNOWN }

fun Cue.symbol():Symbol{
    val slight=action.contains("靠") || action.contains("前") || action.contains("微")
    return when{
        action=="终点" -> Symbol.FINISH
        action=="途经点" -> Symbol.STOP
        action.contains("掉头") || action.contains("调头") || action.contains("折返") -> Symbol.RETURN
        action.contains("左") -> if(slight)Symbol.BEAR_LEFT else Symbol.LEFT
        action.contains("右") -> if(slight)Symbol.BEAR_RIGHT else Symbol.RIGHT
        action.contains("直行") -> Symbol.FORWARD
        else -> Symbol.UNKNOWN
    }
}

data class Guidance(val cue:Cue,val gap:Double,val following:Cue?=null,val interval:Double=0.0){
    val near=gap<=TURN_NEAR
    val symbol=cue.symbol()
    val marker=symbol==Symbol.FINISH || symbol==Symbol.STOP
    val action=if(marker)"到达"+cue.action else cue.action
    val immediate=gap<5
    val title=when{
        immediate -> if(marker)cue.action+"附近" else "转向点附近"
        near -> "前方"
        else -> "继续前行"
    }
    fun distance(miles:Boolean):String{
        if(immediate)return ""
        return shortDistance(gap,miles)+if(near)"" else "后"
    }
    fun subtitle(miles:Boolean):String{
        if(following!=null)return "再行 "+shortDistance(interval,miles)+"后"+following.action
        val road=cue.road.take(16)
        return if(road.isBlank() || marker)road else "转后道路  ·  $road"
    }
    fun prompt(miles:Boolean):String{
        val lead=when{
            immediate -> "$title，"
            near -> "前方"+distance(miles)+"，"
            else -> "继续前行，"+distance(miles)
        }
        val road=cue.road.take(15)
        if(immediate && marker)return title+if(road.isBlank())"" else " "+road
        return lead+action+if(road.isBlank())"" else " "+road
    }
}
fun shortDistance(m:Double,miles:Boolean):String=when{
    !miles -> meters(m)
    m<161 -> "${(m/0.3048).roundToInt()} ft"
    else -> "%.2f mi".format(Locale.US,m/1609.344)
}
fun NavEngine.guidance():Guidance{
    val cue=next
    val at=track.sum[cue.i]
    val after=track.cues.firstOrNull{it.i>cue.i}
    val interval=if(after==null)0.0 else track.sum[after.i]-at
    val pair=after?.takeIf{at-progress<=TURN_PREVIEW && interval in 5.0..40.0 &&
        cue.action!="途经点" && it.action!="终点" && it.action!="途经点"}
    return Guidance(cue,max(0.0,at-progress),pair,interval)
}

// Only the planned line is available. Local axes follow the approach, never
// the phone compass. Keep the actual vertices even on short offset crossings.
data class RouteSketch(val points:List<Pixel>,val corner:Int)
fun Track.sketch(progress:Double,g:Guidance):RouteSketch?{
    if(g.gap !in 12.0..TURN_PREVIEW || g.marker || g.symbol==Symbol.RETURN)return null
    val at=sum[g.cue.i]
    val end=min(sum.last(),at+36.0+if(g.following!=null)g.interval else 0.0)
    if(end-at<4)return null
    val origin=pointAt(progress)
    val ahead=pointAt(min(progress+16,at))
    if(origin.dist(ahead)<3)return null
    val radians=Math.toRadians(origin.heading(ahead))
    val s=sin(radians);val c=cos(radians)
    fun project(p:Pt):Pixel{
        val x=origin.east(p);val y=origin.north(p)
        return Pixel(x*c-y*s,-x*s-y*c)
    }
    val line=mutableListOf(Pixel(0.0,0.0))
    var i=sum.binarySearch(progress).let{if(it<0)-it-1 else it+1}
    var corner=-1
    while(i<sum.size && sum[i]<end){
        if(i==g.cue.i)corner=line.size
        line+=project(pts[i++])
    }
    if(corner<1)return null
    line+=project(pointAt(end))
    val x0=line.minOf{it.x};val x1=line.maxOf{it.x}
    val y0=line.minOf{it.y};val y1=line.maxOf{it.y}
    val scale=min(104.0/max(1.0,x1-x0),128.0/max(1.0,y1-y0))
    val path=line.map{Pixel((it.x-(x0+x1)/2)*scale,(it.y-(y0+y1)/2)*scale)}
    val a=path.first();val b=path[corner]
    if(hypot(b.x-a.x,b.y-a.y)<24)return null
    return RouteSketch(path,corner)
}
