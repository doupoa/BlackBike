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

data class Guidance(val cue:Cue,val gap:Double,val following:Cue?=null,val interval:Double=0.0,
                    val jog:Boolean=false,val crossing:Boolean=false,val afterCross:Boolean=false,val realign:Boolean=false,
                    val onCrossing:Boolean=false){
    val near=gap<=TURN_NEAR
    val symbol=cue.symbol()
    val marker=symbol==Symbol.FINISH || symbol==Symbol.STOP
    val action=when{
        marker -> "到达"+cue.action
        jog -> if(symbol==Symbol.RIGHT || symbol==Symbol.BEAR_RIGHT)"向右绕行" else "向左绕行"
        realign -> if(symbol==Symbol.RIGHT || symbol==Symbol.BEAR_RIGHT)"向右回正" else "向左回正"
        afterCross -> "过街后"+cue.action
        crossing && cue.side()!=0 -> cue.action+"进入横道"
        else -> cue.action
    }
    val immediate=gap<5
    val title=when{
        onCrossing -> if(immediate)"出口附近" else "距出口"
        cue.action=="人行横道" -> if(immediate)"即将进入" else "前方"
        crossing && near && !afterCross && !marker -> if(immediate)"横道入口附近" else "前方"
        crossing && near && !marker -> "人行横道"
        immediate -> if(marker)cue.action+"附近" else "转向点附近"
        near -> "前方"
        else -> "继续前行"
    }
    fun distance(miles:Boolean):String{
        if(immediate)return ""
        return shortDistance(gap,miles)+if(near || cue.action.contains("人行横道"))"" else "后"
    }
    fun subtitle(miles:Boolean):String{
        if(realign)return "沿原方向前行"
        if(jog)return "随后回正 · 沿原方向前行"
        if(crossing || cue.action=="人行横道")return "按现场信号通行"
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
        if(jog)return lead+action+"，随后回正"
        if(cue.action=="人行横道")return (if(immediate)"附近有" else "前方"+distance(miles)+"有")+"人行横道，注意信号灯"
        if(onCrossing)return "沿人行横道，按现场信号通行"
        if(crossing && !afterCross && !marker)return lead+action+"，按现场信号通行"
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
    val active=track.crossings.firstOrNull{progress>=track.sum[it.first] && progress<track.sum[it.last] && cue.i>it.last}
    if(active!=null)return Guidance(Cue(active.last,"沿人行横道"),track.sum[active.last]-progress,crossing=true,onCrossing=true)
    val at=track.sum[cue.i]
    val after=track.cues.firstOrNull{it.i>cue.i}
    val interval=if(after==null)0.0 else track.sum[after.i]-at
    val pair=after?.takeIf{at-progress<=TURN_PREVIEW && interval in 5.0..40.0 &&
        cue.action!="途经点" && it.action!="终点" && it.action!="途经点"}
    val cross=track.crossings.firstOrNull{cue.i in it && track.sum[it.last]>=progress-4 && cue.action!="终点" && cue.action!="途经点"}
    val afterCross=cross!=null && cue.i==cross.last && cue.action!="人行横道"
    val previous=track.cues.lastOrNull{it.i<cue.i}
    val realign=previous!=null && at-track.sum[previous.i] in 4.0..24.0 &&
        cue.side()!=0 && cue.side()==-previous.side() && track.isOffset(previous)
    return Guidance(cue,max(0.0,at-progress),pair,interval,
        track.isOffset(cue),cross!=null,afterCross,realign)
}

// Only describe an offset when the line moves to the indicated side, comes
// back and carries on along the original axis. Never infer a physical island.
private fun Cue.side()=when(symbol()){
    Symbol.RIGHT,Symbol.BEAR_RIGHT -> 1
    Symbol.LEFT,Symbol.BEAR_LEFT -> -1
    else -> 0
}

private fun Track.isOffset(cue:Cue):Boolean{
    val sign=cue.side()
    if(sign==0)return false
    val at=sum[cue.i]
    if(at<18 || sum.last()-at<42 || vias.any{sum[it.index] in at-18..at+42})return false
    val a=pointAt(at-18)
    val pivot=pts[cue.i]
    if(a.dist(pivot)<14)return false
    val heading=a.heading(pivot)
    val r=Math.toRadians(heading)
    val c=cos(r);val s=sin(r)
    fun side(p:Pt)=sign*(pivot.east(p)*c-pivot.north(p)*s)
    val peak=(3..24 step 3).maxOf{side(pointAt(at+it))}
    val out=pointAt(at+42)
    val tail=pointAt(at+30)
    return peak in 4.0..19.0 && side(pointAt(at+9))>2.5 &&
        abs(side(out))<min(peak*0.55,6.0) && tail.dist(out)>8 &&
        abs(angleDelta(tail.heading(out),heading))<22 &&
        pivot.east(out)*s+pivot.north(out)*c>18
}

fun directionText(delta:Double,moving:Boolean):String{
    if(abs(delta)>=145)return if(moving)"可能逆向" else "手机朝向相反"
    if(abs(delta)<15)return if(moving)"方向一致" else "手机朝向一致"
    val side=if(delta>0)"右" else "左"
    return (if(moving)"车头应偏$side" else "路线在手机${side}侧")+abs(delta).roundToInt()+"°"
}

data class RouteSketch(val points:List<Pixel>,val corner:Int,val rider:Int,
                       val rotation:Float?,val stripes:List<Pair<Pixel,Pixel>>)

// Fit the same window around a turn while approaching it. The rider moves
// through the line instead of remaining at its first vertex.
fun Track.sketch(progress:Double,g:Guidance,heading:Double?=null):RouteSketch?{
    if(g.gap>TURN_PREVIEW || g.marker || g.symbol==Symbol.RETURN)return null
    val at=sum[g.cue.i]
    val start=max(0.0,at-max(52.0,g.gap+8))
    val exit=crossings.firstOrNull{g.cue.i in it}?.let{sum[it.last]-at+18}?:0.0
    val end=min(sum.last(),at+maxOf(52.0,exit.coerceAtMost(120.0),36.0+if(g.following!=null)g.interval else 0.0))
    if(end-at<4 || progress !in start..end)return null
    val origin=pts[g.cue.i]
    val before=pointAt(at-28)
    val axis=if(before.dist(origin)>4)before.heading(origin) else origin.heading(pointAt(at+12))
    val radians=Math.toRadians(axis)
    val s=sin(radians);val c=cos(radians)
    fun project(p:Pt):Pixel{
        val x=origin.east(p);val y=origin.north(p)
        return Pixel(x*c-y*s,-x*s-y*c)
    }
    val marks=sortedSetOf(start,end,progress,at)
    var i=sum.binarySearch(start).let{if(it<0)-it-1 else it+1}
    while(i<sum.size && sum[i]<end)marks+=sum[i++]
    val line=marks.map{project(pointAt(it))}
    val x0=line.minOf{it.x};val x1=line.maxOf{it.x}
    val y0=line.minOf{it.y};val y1=line.maxOf{it.y}
    val scale=min(104.0/max(1.0,x1-x0),128.0/max(1.0,y1-y0))
    fun fit(p:Pixel)=Pixel((p.x-(x0+x1)/2)*scale,(p.y-(y0+y1)/2)*scale)
    val stripes=mutableListOf<Pair<Pixel,Pixel>>()
    for(range in crossings){
        val from=max(start,sum[range.first]);val to=min(end,sum[range.last])
        if(to-from<3)continue
        val n=((to-from)*scale/6).roundToInt().coerceIn(1,24)
        for(j in 0 until n){
            val d=from+(j+0.5)*(to-from)/n
            val v=fit(project(pointAt(d)))
            val dir=Math.toRadians(pointAt(d-1).heading(pointAt(d+1))-axis)
            val dx=10*cos(dir);val dy=10*sin(dir)
            stripes+=Pixel(v.x-dx,v.y-dy) to Pixel(v.x+dx,v.y+dy)
        }
    }
    return RouteSketch(line.map(::fit),marks.indexOf(at),marks.indexOf(progress),
        heading?.let{angleDelta(it,axis).toFloat()},stripes)
}
