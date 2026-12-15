package org.blackbike.lab

fun main(){
    val w=ElevationWindow()
    fun sample(t:Long,n:Double)=w.update(t,Elevation(n,true))!!.meters
    check(reliableHeight(-4.0,12f) && reliableHeight(0.0,null))
    check(!reliableHeight(0.0,25f) && !reliableHeight(Double.NaN,null))
    check(!reliableHeight(20.0,-1f) && !reliableHeight(12.0,Float.NaN))
    check(sample(1000,30.0)==30.0)
    check(sample(2000,32.0)==31.0)
    repeat(10){check(sample(3000,200.0)==32.0)}
    check(sample(12000,10.0)==10.0)
    check(w.update(13000,Elevation(47.0,false))?.meters==47.0)
    check(w.update(14000,null)==null)
    check(sample(15000,-5.0)==-5.0)
    check(Elevation(100.0,true).label(true,true)=="Alt 328 ft")
    check(Elevation(-4.0,true).label(false,false)=="海拔 -4 m")
    check(Elevation(0.0,false).label(false,false)=="GPS 高 0 m")
    println("PASS height quality, signed altitude, median, datum changes, stale fixes and units")
}
