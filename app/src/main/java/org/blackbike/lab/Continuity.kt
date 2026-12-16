package org.blackbike.lab

// Only missing callbacks trigger a re-registration. Poor fixes still prove delivery.
class FixWatchdog {
    private var last:Long?=null
    private var next=0L
    private var delay=30_000L
    fun stop(){ last=null }
    fun received(now:Long){
        last=now
        next=now+15_000
        delay=30_000
    }
    fun silentMs(now:Long)=last?.let{(now-it).coerceAtLeast(0)}
    fun retryDue(now:Long):Boolean{
        if(last==null || now<next)return false
        next=now+delay
        delay=minOf(delay*2,120_000L)
        return true
    }
}

data class Gap(val from:Sample,val to:Sample){
    val ms get()=to.time-from.time
}
fun List<Sample>.gaps():List<Gap> = buildList {
    var previous:Sample?=null
    for(s in this@gaps)when(s.event){
        "start","pause","resume","end" -> previous=null
        "point" -> {
            previous?.let{if(s.time-it.time>12000 && s.sec-it.sec>=12)add(Gap(it,s))}
            previous=s
        }
    }
}
