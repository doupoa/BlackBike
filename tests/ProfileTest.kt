package org.blackbike.lab

fun main(){
    val w=DistanceWindow(10344.0)
    check(w.start==0.0 && w.end==4000.0)
    w.pan(1.0)
    w.zoom(2.0,0.25)
    check(w.start==4500.0 && w.end==6500.0)
    w.pan(10.0)
    check(w.end==w.total)
    w.zoom(1000.0,1.0)
    check(w.span==250.0 && w.end==w.total)
    w.zoom(0.001,0.1)
    check(w.start==0.0 && w.end==w.total)
    check(DistanceWindow(650.0).span==650.0)
    fun pt(sec:Long,d:Double,event:String="point")=
        Sample(event,sec*1000,sec,d,1.0,null,if(event=="point")1.0 else null,1.0,4.0)
    val p=RideProfile(listOf(pt(1,0.0),pt(2,10.0),pt(3,10.0,"pause"),pt(6,10.0),
        pt(7,10.0,"lost"),pt(8,15.0),pt(32,15.0),pt(33,20.0)))
    check(p.breaks==setOf(2,3,4))
    check(p.visible()==0..5)
    val ride=RideProfile((0L..10344L).map{pt(it,it.toDouble())})
    check(ride.visible()==0..4001)
    ride.window.pan(1.0)
    check(ride.visible()==3999..8001)
    ride.window.pan(1.0)
    check(ride.visible()==6343..10344)
    check(RideProfile(emptyList()).visible().isEmpty())
    println("PASS chart pan, pinch focus, bounds, pauses, lost fixes, gaps and visible samples")
}
