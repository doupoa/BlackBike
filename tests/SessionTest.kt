package org.blackbike.lab
import java.io.File
import java.nio.file.Files

fun main(){
    check(!qualifies(499.999,120))
    check(!qualifies(501.0,29))
    check(qualifies(500.0,30))
    check(!expired(5000,5000+5399999))
    check(expired(5000,5000+5400000))
    check(speedText(null)=="--" && speedText(0.0)=="0" && speedText(3.14)=="3.1")
    check(headingTicks(359.0).single{it.degree==0}.offset==1.0)
    check(headingTicks(1.0).single{it.degree==0}.offset== -1.0)
    for((i,label) in "N NE E SE S SW W NW".split(" ").withIndex()){
        val center=headingTicks(45.0*i).single{it.offset==0.0}
        check(center.degree==45*i && cardinals[center.degree/45]==label)
    }
    val dir=Files.createTempDirectory("bike-session").toFile()
    val p=Pt(116.0,39.0)
    val points=listOf(p,Pt(116.005,39.0),Pt(116.005,39.004))
    val track=Track(points,listOf(Cue(1,"左转","街道")),Place("目标",points.last()))
    val a=SessionStore(dir)
    a.log.writeText("header\n")
    val s=Checkpoint(880,90000,74000,520.0,70.5,true,105.0,true,p)
    a.save(s);a.saveRoute(track)
    val b=SessionStore(dir)
    check(b.read()==s)
    check(b.readRoute()!!.let{it.dest==track.dest && it.pts==points && it.cues==track.cues})
    a.saveRoute(Track(points,track.cues,track.dest,crossings=listOf(0..1)))
    check(b.readRoute()!!.crossings==listOf(0..1))
    check(b.close(s))
    val f=File(dir,"trip-880.csv")
    val end=f.lastSample()!!
    check(end.time==90000L && end.sec==74L && end.event=="end")
    check(b.read()==null)
    a.log.writeText("header\n")
    a.save(s.copy(id=890,distance=499.5))
    a.saveRoute(Track(points))
    check(b.readRoute()!!.dest==null)
    check(!b.close(b.read()!!))
    check(!a.log.exists() && !File(dir,"trip-890.csv").exists())
    f.delete();dir.delete()
    println("PASS recovery, GPX/AMap route, timeout boundary, exit timestamp, filters, speed text and compass wrap")
}
