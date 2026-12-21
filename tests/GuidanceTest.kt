package org.blackbike.lab

import kotlin.math.abs

fun main(){
    fun point(e:Int,n:Int)=Pt(e/111320.0,n/111320.0)
    fun route(points:List<Pt>,vararg cue:Cue)=Track(points,cue.toList(),Place("终点",points.last()))
    val right=route(listOf(point(0,0),point(0,300),point(120,300)),Cue(1,"右转","滨河路"))
    val nav=NavEngine(right)
    fun advance(n:Int):Guidance{
        nav.feed(point(0,n),4.0,0.0)
        check(nav.matched && nav.misses==0)
        return nav.guidance()
    }
    for(n in 0..300){
        val g=advance(n)
        check(g.cue.i==1 && abs(g.gap-(300-n))<0.001)
        check(g.near==(n>=265))
        val path=right.sketch(nav.progress,g)
        check((path!=null)==(n in 180..300))
        if(path!=null){
            check(path.points.last().x>path.points[path.corner].x)
            check(path.points.first().y>path.points[path.corner].y)
            check(path.points.all{abs(it.x)<=52.01 && abs(it.y)<=64.01})
        }
        if(n==200){
            check(g.distance(false)=="100 米后" && g.title=="继续前行")
            check(g.prompt(false)=="继续前行，100 米后右转 滨河路")
            check(g.distance(true)=="328 ft后")
        }
        if(n==300)check(!g.prompt(false).contains("0 米"))
    }
    nav.feed(point(12,300),5.0,90.0)
    check(nav.guidance().symbol==Symbol.FINISH)
    check(right.sketch(nav.progress,nav.guidance())==null)
    val offset=route(listOf(point(0,0),point(0,100),point(12,109),point(0,118),point(0,260)),
        Cue(1,"向右前方行驶"),Cue(2,"向左前方行驶"))
    val e=NavEngine(offset)
    e.feed(point(0,0),4.0,0.0)
    val g=e.guidance()
    check(g.symbol==Symbol.BEAR_RIGHT && g.following?.symbol()==Symbol.BEAR_LEFT)
    check(g.jog && g.action=="向右绕行" && g.subtitle(false).contains("回正"))
    val jog=offset.sketch(e.progress,g)!!
    val k=jog.corner
    check(jog.points.last().y<jog.points[k+2].y-10)
    check(jog.points[k+1].x>jog.points[k].x && jog.points[k+2].x<jog.points[k+1].x)
    e.feed(point(8,106),4.0,53.0)
    check(e.guidance().cue.i==2 && e.guidance().action=="向左回正")
    val crossPoints=listOf(point(0,0),point(0,100),point(0,152),point(120,152))
    fun crossed(turn:Boolean)=Track(crossPoints,buildList{
        add(Cue(1,"人行横道"))
        if(turn)add(Cue(2,"右转"))
    },Place("终点",crossPoints.last()),crossings=listOf(1..2))
    val crossing=crossed(true)
    val engine=NavEngine(crossing)
    fun sketch(at:Double,h:Double):RouteSketch{
        engine.progress=at
        return crossing.sketch(at,engine.guidance(),h)!!
    }
    val far=sketch(70.0,350.0)
    val near=sketch(90.0,15.0)
    check(far.rotation== -10f && near.rotation==15f && near.stripes.isNotEmpty())
    check(far.points[far.rider].y>near.points[near.rider].y)
    check(far.points[far.corner]==near.points[near.corner])
    engine.progress=131.0
    check(engine.guidance().action=="过街后右转" && !engine.guidance().jog)
    engine.progress=143.0;engine.matched=true
    check(engine.forwardBearing()==0.0)
    val entry=Track(right.pts,right.cues,right.dest,crossings=listOf(1..2))
    check(NavEngine(entry).guidance().action=="右转进入横道")
    val island=Track(listOf(point(0,0),point(0,100),point(0,120),point(0,128),point(0,154),point(80,154)),
        listOf(Cue(1,"人行横道"),Cue(3,"人行横道"),Cue(4,"右转")),Place("终点",point(80,154)),crossings=listOf(1..2,3..4))
    val stages=NavEngine(island)
    stages.progress=112.0
    check(stages.guidance().onCrossing && stages.guidance().gap in 7.9..8.1)
    stages.progress=123.0
    check(stages.guidance().action=="人行横道")
    stages.progress=140.0
    check(stages.guidance().action=="过街后右转")
    val straight=NavEngine(crossed(false))
    straight.progress=131.0
    check(straight.guidance().action=="沿人行横道")
    straight.progress=156.0
    check(straight.guidance().marker)
    check(directionText(61.0,true)=="车头应偏右61°")
    check(directionText(-61.0,false)=="路线在手机左侧61°")
    check(!NavEngine(right).guidance().jog)
    val first=route(listOf(point(0,-100),crossPoints.first()))
    val combined=mergeLegs(listOf(first,crossing))
    check(combined.crossings==listOf(2..3))
    check(combined.reroute(first.pts.first(),combined.vias.first()){_,_->first}.crossings==combined.crossings)
    val left=route(listOf(point(0,0),point(100,0),point(100,150)),Cue(1,"左转"))
    val lt=NavEngine(left)
    val shape=left.sketch(0.0,lt.guidance())!!
    check(shape.points.last().x<shape.points.first().x)
    val uturn=route(listOf(point(0,0),point(0,100),point(0,0)),Cue(1,"掉头"))
    check(uturn.sketch(0.0,NavEngine(uturn).guidance())==null)
    check(Guidance(Cue(1,"折返"),12.0).symbol==Symbol.RETURN)
    check(Guidance(Cue(1,"途经点","公园"),29.0).marker)
    check(Guidance(Cue(1,"终点"),1.0).distance(false).isEmpty())
    check(Guidance(Cue(1,"靠右"),30.0).symbol==Symbol.BEAR_RIGHT)
    val gpx=Track(left.pts)
    check(NavEngine(gpx).guidance().symbol==Symbol.LEFT)
    check(gpx.sketch(0.0,NavEngine(gpx).guidance())!=null)
    println("PASS staged guidance, 301 positions, heading-up geometry, offset crossing, GPX, U-turn, stops and units")
}
