package org.blackbike.lab
fun main(){
    val pts=listOf(Pt(116.0,39.0),Pt(116.0,39.003),Pt(116.003,39.003),Pt(116.003,39.0),Pt(116.0,39.0))
    val e=NavEngine(Track(pts))
    e.feed(pts.first(),5.0,0.0)
    check(!e.arrived && e.progress<1)
    var samples=0
    for(i in 1..pts.lastIndex){
        val a=pts[i-1];val b=pts[i]
        for(j in 1..60){
            val u=j/60.0
            val p=Pt(a.x+(b.x-a.x)*u,a.y+(b.y-a.y)*u)
            e.feed(p,6.0,a.heading(b))
            check(e.misses==0)
            check(e.arrived || kotlin.math.abs(e.progress-e.track.sum[i-1]-a.dist(p))<10)
            if(i<4)check(!e.arrived)
            samples++
        }
    }
    check(e.arrived)
    val f=NavEngine(Track(pts.take(3)))
    repeat(5){f.feed(pts.last(),90.0)}
    check(!f.matched && f.misses==0)
    f.feed(pts.first(),7.0)
    repeat(4){f.feed(Pt(116.001,39.001),7.0)}
    check(f.misses==4)
    f.feed(pts[1],7.0)
    check(f.misses==0)
    println("OK: $samples fixes in loop, start/end, weak fixes, deviation and recovery")
}
