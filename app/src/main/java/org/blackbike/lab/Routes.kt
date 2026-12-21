package org.blackbike.lab

import kotlin.math.*

data class Via(val index:Int,val place:Place)

fun mergeLegs(legs:List<Track>):Track{
    require(legs.isNotEmpty())
    if(legs.size==1)return legs.first()
    val pts=ArrayList<Pt>()
    val cues=ArrayList<Cue>()
    val vias=ArrayList<Via>()
    val crossings=mutableListOf<IntRange>()
    for((i,leg) in legs.withIndex()){
        val end=requireNotNull(leg.dest)
        val overlap=pts.isNotEmpty() && pts.last().dist(leg.pts.first())<1.0
        val offset=pts.size-if(overlap)1 else 0
        for(r in leg.crossings)crossings+=(r.first+offset)..(r.last+offset)
        pts.addAll(if(overlap)leg.pts.drop(1) else leg.pts)
        for(c in leg.cues.dropLast(1))if(c.i>0)cues.add(c.copy(i=c.i+offset))
        vias.addAll(leg.vias.map{it.copy(index=it.index+offset)})
        if(i<legs.lastIndex){
            vias.add(Via(pts.lastIndex,end))
            cues.add(Cue(pts.lastIndex,"途经点",end.name.substringBefore(" · ")))
        }
    }
    return Track(pts,cues,legs.last().dest,vias,crossings)
}

// Map requests contain only the centre and zoom. Draw full-resolution paths locally.
const val MAP_W=960
const val MAP_H=720
data class Pixel(val x:Double,val y:Double)
fun project(p:Pt)=Pixel((p.x+180)/360,(1-asinh(tan(Math.toRadians(p.y.coerceIn(-85.05,85.05))))/PI)/2)
class Viewport(points:List<Pt>){
    val center:Pt
    val zoom:Int
    private val scale:Double
    private val mid:Pixel
    init{
        val projected=points.map(::project)
        val left=projected.minOf{it.x};val right=projected.maxOf{it.x}
        val top=projected.minOf{it.y};val bottom=projected.maxOf{it.y}
        val k=min((MAP_W-200)/max(1e-10,right-left),(MAP_H-220)/max(1e-10,bottom-top))
        zoom=floor(log2(k/256)).toInt().coerceIn(1,17)
        scale=256.0*(1 shl zoom)
        mid=Pixel((left+right)/2,(top+bottom)/2)
        center=Pt(mid.x*360-180,Math.toDegrees(atan(sinh((1-2*mid.y)*PI))))
    }
    fun pixel(p:Pt):Pixel{
        val a=project(p)
        return Pixel(MAP_W/2+(a.x-mid.x)*scale,MAP_H/2+(a.y-mid.y)*scale)
    }
}

data class MapLine(val points:List<Pt>,val speeds:List<Double> = emptyList(),
                   val breaks:Set<Int> = emptySet(),val vias:List<Int> = emptyList(),val current:Pt?=null){
    val view=Viewport(points+listOfNotNull(current))
    // A fixed 0–30 km/h scale makes rides comparable.
    fun ratio(i:Int)=(speeds[i]*3.6/30).coerceIn(0.0,1.0)
}
fun historyLine(data:List<Sample>):MapLine{
    val points=mutableListOf<Pt>();val speeds=mutableListOf<Double>();val breaks=mutableSetOf<Int>()
    for(s in data){
        if(s.event=="pause" || s.event=="lost")breaks.add(points.size)
        if(s.lon==null || s.lat==null)continue
        points.add(Pt(s.lon,s.lat).gcj())
        speeds.add(s.speed.takeIf{it.isFinite()}?:0.0)
    }
    return MapLine(points,speeds,breaks)
}
fun Track.mapLine(position:Pt?=null)=MapLine(if(dest==null)pts.map{it.gcj()} else pts,
    vias=vias.map{it.index},current=position?.gcj())

// Reuse all legs beyond the next unvisited stop, including their original turns.
fun Track.reroute(start:Pt,next:Via?,plan:(Pt,Place)->Track):Track{
    val first=plan(start,next?.place?:requireNotNull(dest))
    if(next==null)return first
    require(first.dest==next.place && next in vias)
    val tail=Track(pts.subList(next.index,pts.size),
        cues.filter{it.i>next.index}.map{it.copy(i=it.i-next.index)},dest,
        vias.filter{it.index>next.index}.map{it.copy(index=it.index-next.index)},
        crossings.filter{it.first>=next.index}.map{(it.first-next.index)..(it.last-next.index)})
    return mergeLegs(listOf(first,tail))
}
