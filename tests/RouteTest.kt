package org.blackbike.lab
import java.nio.file.Files
import kotlin.math.*

fun main(){
    val start=Pt(114.0,22.5)
    val a=Place("A",Pt(114.01,22.50))
    val b=Place("B",Pt(114.01,22.51))
    val end=Place("C",Pt(114.0,22.51))
    fun leg(s:Pt,d:Place)=Track(listOf(s,Pt((s.x+d.p.x)/2,(s.y+d.p.y)/2),d.p),
        listOf(Cue(1,"左转",d.name)),d)
    val route=mergeLegs(listOf(leg(start,a),leg(a.p,b),leg(b.p,end)))
    check(route.pts.size==7 && route.vias.map{it.index}==listOf(2,4))
    check(route.cues.map{it.i}==(1..6).toList())
    val nav=NavEngine(route)
    nav.feed(start,4.0)
    repeat(4){nav.feed(end.p,5.0)}
    check(nav.misses==4 && !nav.arrived && nav.pendingVia?.place==a)
    val newStart=Pt(114.005,22.496)
    val requests=mutableListOf<Place>()
    fun request(from:Pt,to:Place):Track{requests.add(to);return leg(from,to)}
    val rejoined=route.reroute(newStart,nav.pendingVia,::request)
    check(requests==listOf(a))
    check(rejoined.pts.drop(2)==route.pts.drop(2))
    check(rejoined.vias.map{it.place}==listOf(a,b))
    check(rejoined.cues.map{it.i}==(1..6).toList())
    nav.feed(a.p,5.0)
    check(nav.pendingVia?.place==b)
    val second=route.reroute(newStart,nav.pendingVia,::request)
    check(requests==listOf(a,b))
    check(second.pts.drop(2)==route.pts.drop(4) && second.vias.single().place==b)
    nav.feed(b.p,5.0)
    check(nav.pendingVia==null)
    check(route.reroute(newStart,nav.pendingVia,::request).vias.isEmpty())
    check(requests==listOf(a,b,end))
    nav.feed(end.p,5.0)
    check(nav.arrived)
    val loop=NavEngine(mergeLegs(listOf(leg(start,a),leg(a.p,Place("起点",start)))))
    loop.feed(start,5.0)
    check(!loop.arrived)
    loop.feed(a.p,5.0);loop.feed(start,5.0);check(loop.arrived)
    val dir=Files.createTempDirectory("via").toFile()
    val store=SessionStore(dir)
    store.saveRoute(rejoined)
    val restored=store.readRoute()!!
    check(restored.pts==rejoined.pts && restored.vias==rejoined.vias && restored.cues==rejoined.cues)
    store.saveRoute(leg(start,end))
    java.io.RandomAccessFile(store.route,"rw").use{it.setLength(it.length()-4)}
    check(store.readRoute()!!.vias.isEmpty())
    store.route.delete();dir.delete()
    val viewport=route.mapLine().view
    val c=viewport.pixel(viewport.center)
    check(abs(c.x-MAP_W/2)<0.001 && abs(c.y-MAP_H/2)<0.001)
    check(route.pts.all{val p=viewport.pixel(it);p.x in 99.0..MAP_W-99.0 && p.y in 109.0..MAP_H-109.0})
    val s=Sample("point",0,0,0.0,0.0,null,start.y,start.x,5.0)
    val line=historyLine(listOf(s,s.copy(event="lost",lat=null,lon=null),s.copy(speed=9.0,lon=a.p.x)))
    check(line.breaks==setOf(1) && line.ratio(0)==0.0 && line.ratio(1)==1.0)
    check(line.points.first()==start.gcj() && route.mapLine().points.first()==start)
    println("PASS multi-leg, single-leg reroute, loop, restore/legacy, map projection, gaps and speed")
}
