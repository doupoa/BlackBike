package org.blackbike.lab

class RequestGate {
    private var busy=false
    private var until=0L
    @Synchronized fun enter(now:Long):Long{
        if(busy)return -1
        if(now<until)return until-now
        busy=true;until=now+2000
        return 0
    }
    @Synchronized fun limit(now:Long,seconds:Long?){
        until=maxOf(until,now+(seconds?:60L).coerceIn(60L,86400L)*1000L)
    }
    @Synchronized fun leave(){busy=false}
}
class PendingTarget<T>{
    var item:T?=null
        private set
    fun select(t:T){if(item==null)item=t}
    fun consume(valid:Boolean):T?{
        if(!valid)return null
        val t=item;item=null;return t
    }
    fun clear(){item=null}
}

fun loadingSeconds(start:Long,now:Long)=((5000L-(now-start)).coerceIn(0,5000)+999)/1000

fun usableApprox(ageMs:Long,accuracy:Float)=ageMs in 0..120000 && accuracy>0 && accuracy<=1500
fun canPlan(precise:Boolean,coarse:Boolean,remaining:Long)=precise || (remaining==0L && coarse)
