package org.blackbike.lab
fun main(){
    check(!canPlan(false,true,loadingSeconds(0,4999)))
    check(canPlan(false,true,loadingSeconds(0,5000)))
    check(canPlan(true,false,5))
    check(!canPlan(false,false,0))
    check(!usableApprox(120001,100f) && !usableApprox(0,1501f))
    val s=Sample("point",0,0,0.0,0.0,76.0,0.0,0.0,1.0)
    val data=listOf(96,65,76,75,76,75,76,76).map{s.copy(altitude=it.toDouble())}
    check(data.filteredElevation().all{it.altitude!! in 75.0..76.0})
    check(data.first().altitude==96.0)
    val burst=List(5){s.copy(altitude=96.0)}+List(4){s.copy(altitude=65.0)}+List(24){s}
    check(burst.filteredElevation().all{it.altitude==76.0})
    println("PASS fallback boundary, stale/invalid location and elevation spikes")
}
