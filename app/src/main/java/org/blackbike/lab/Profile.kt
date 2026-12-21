package org.blackbike.lab

// Keep the X axis in metres, even when displaying miles.
class DistanceWindow(distance:Double){
    val total=distance.coerceAtLeast(1.0)
    var span=minOf(total,4000.0)
        private set
    var start=0.0
        private set
    val end get()=start+span
    fun pan(fraction:Double){
        start=(start+fraction*span).coerceIn(0.0,total-span)
    }
    fun zoom(factor:Double,focus:Double){
        if(!factor.isFinite() || factor<=0)return
        val old=span
        span=(span/factor).coerceIn(minOf(total,250.0),total)
        start=(start+(old-span)*focus.coerceIn(0.0,1.0)).coerceIn(0.0,total-span)
    }
}

class RideProfile(data:List<Sample>){
    val breaks=mutableSetOf<Int>()
    val points=buildList<Sample>{
        var split=false
        for(s in data){
            if(s.event=="pause" || s.event=="lost")split=true
            if(s.lat==null || s.lon==null || !s.distance.isFinite())continue
            val last=lastOrNull()
            if(last!=null && s.distance<last.distance)continue
            if(last!=null && (split || s.time-last.time>12000))breaks+=size
            add(s)
            split=false
        }
    }
    val window=DistanceWindow(points.lastOrNull()?.distance?:0.0)
    // Include a neighbour at each end for lines that pass through a clip edge.
    fun visible():IntRange{
        fun bound(d:Double,inclusive:Boolean):Int{
            var lo=0;var hi=points.size
            while(lo<hi){
                val mid=(lo+hi)/2
                val m=points[mid].distance
                if(m<d || inclusive && m==d)lo=mid+1 else hi=mid
            }
            return lo
        }
        return maxOf(0,bound(window.start,false)-1)..minOf(points.lastIndex,bound(window.end,true))
    }
}
