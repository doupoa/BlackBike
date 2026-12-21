package org.blackbike.lab
import kotlin.math.*
import java.util.Locale

data class Pt(val x:Double,val y:Double){
    init { require(x in -180.0..180.0 && y in -90.0..90.0) }
    fun str()=String.format(Locale.US,"%.6f,%.6f",x,y)
    fun east(b:Pt)=(b.x-x)*111320*cos(y*PI/180)
    fun north(b:Pt)=(b.y-y)*111320
    fun dist(b:Pt)=hypot(east(b),north(b))
    fun heading(b:Pt)=atan2(east(b),north(b))*180/PI
    // Mainland approximation, applied only to raw GNSS for AMap routes.
    fun gcj():Pt {
        if(x !in 72.004..137.8347 || y !in 0.8293..55.8271) return this
        val u=x-105; val v=y-35
        val h=2.0/3*(20*sin(6*u*PI)+20*sin(2*u*PI))
        val a=-100+2*u+3*v+0.2*v*v+0.1*u*v+0.2*sqrt(abs(u))+h+
            2.0/3*(20*sin(v*PI)+40*sin(v*PI/3)+160*sin(v*PI/12)+320*sin(v*PI/30))
        val b=300+u+2*v+0.1*u*u+0.1*u*v+0.1*sqrt(abs(u))+h+
            2.0/3*(20*sin(u*PI)+40*sin(u*PI/3)+150*sin(u*PI/12)+300*sin(u*PI/30))
        val r=y*PI/180; val e=0.006693421622965943
        val m=1-e*sin(r).pow(2)
        return Pt(x+b*180*sqrt(m)/(6378245*PI*cos(r)), y+a*180*m*sqrt(m)/(6378245*(1-e)*PI))
    }
}
data class Cue(val i:Int,val action:String,val road:String="")
data class Place(val name:String,val p:Pt)
class Track(val pts:List<Pt>, turns:List<Cue> = emptyList(),val dest:Place?=null,val vias:List<Via> = emptyList(),
            val crossings:List<IntRange> = emptyList()){
    val sum=DoubleArray(pts.size)
    val cues=mutableListOf<Cue>()
    init{
        require(pts.size>=2)
        for(i in 1..pts.lastIndex)sum[i]=sum[i-1]+pts[i-1].dist(pts[i])
        require(sum.last()>3)
        if(dest!=null)cues.addAll(turns.filter { it.i<pts.lastIndex })
        else {
            var a=0; var b=1
            for(i in 1 until pts.lastIndex){
                while(a<i-1 && sum[i]-sum[a+1]>=18)a++
                b=maxOf(b,i+1)
                while(b<pts.lastIndex && sum[b]-sum[i]<18)b++
                val d=(pts[i].heading(pts[b])-pts[a].heading(pts[i])+540)%360-180
                if(abs(d)>48 && sum[i]-(cues.lastOrNull()?.let{sum[it.i]}?:-100.0)>40)
                    cues.add(Cue(i,if(abs(d)>150)"折返" else if(d>0)"右弯" else "左弯"))
            }
        }
        cues.add(Cue(pts.lastIndex,"终点"))
    }
}
class NavEngine(val track:Track){
    var progress=0.0
    var error=Double.POSITIVE_INFINITY
    var misses=0
    var arrived=false
    var matched=false
    val pendingVia get()=track.vias.firstOrNull{track.sum[it.index]>progress+0.1}
    val next get()=track.cues.firstOrNull {track.sum[it.i]+4>progress}?:track.cues.last()
    val left get()=track.sum.last()-progress
    val gap get()=max(0.0,track.sum[next.i]-progress)
    fun feed(p:Pt,accuracy:Double,bearing:Double?=null){
        if(accuracy>35 || arrived)return
        var best=Double.MAX_VALUE; var at=0.0; var err=best
        val via=pendingVia
        val limit=via?.index?:track.pts.lastIndex
        val passed=track.vias.lastOrNull{it.index<limit}?.index?:0
        for(i in passed+1..limit){
            val a=track.pts[i-1]; val b=track.pts[i]
            val x=a.east(b); val y=a.north(b); val l=x*x+y*y
            if(l<0.01)continue
            val u=a.east(p); val v=a.north(p)
            val t=((x*u+y*v)/l).coerceIn(0.0,1.0)
            val d=hypot(x*t-u,y*t-v)
            val s=track.sum[i-1]+t*sqrt(l)
            val penalty=if(matched)min(50.0,abs(s-progress)*0.12) else min(8.0,s*0.001)
            val score=d+penalty+if(bearing!=null) 9*(1-cos((bearing-a.heading(b))*PI/180)) else 0.0
            if(score<best){best=score;at=s;err=d}
        }
        error=err
        if(err>max(32.0,accuracy*1.7)){misses++;return}
        misses=0
        if(!matched || at>progress-10 || progress-at>45) progress=at
        if(via!=null && track.sum[limit]-progress<20){
            // A projection clamped to the endpoint can still be outside the arrival radius.
            progress=if(p.dist(track.pts[limit])<25)track.sum[limit] else min(progress,track.sum[limit]-0.5)
        }
        matched=true
        arrived=pendingVia==null && left<22 && p.dist(track.pts.last())<24 && accuracy<=20
    }
}
fun meters(v:Double)=if(v>=1000) "%.2f km".format(Locale.US,v/1000) else "${v.roundToInt()} 米"

// Clockwise from true north. Positive delta means the target is to the right.
fun angleDelta(target:Double,heading:Double)=((target-heading)%360+540)%360-180
fun Track.pointAt(distance:Double):Pt{
    val d=distance.coerceIn(0.0,sum.last())
    val r=sum.binarySearch(d)
    if(r>=0)return pts[r]
    val i=(-r-1).coerceIn(1,pts.lastIndex)
    val a=pts[i-1];val b=pts[i]
    val t=(d-sum[i-1])/(sum[i]-sum[i-1]).coerceAtLeast(0.01)
    return Pt(a.x+(b.x-a.x)*t,a.y+(b.y-a.y)*t)
}
fun NavEngine.forwardBearing():Double?{
    if(!matched || arrived || misses>0 || left<15)return null
    // Do not steer across the corner before reaching the turn.
    val ahead=min(18.0,min(left,gap))
    if(ahead<6)return null
    val a=track.pointAt(progress);val b=track.pointAt(progress+ahead)
    return if(a.dist(b)<6)null else (a.heading(b)+360)%360
}
class DirectionCheck{
    private var count=0
    var warning=false
    fun update(delta:Double?,nearTurn:Boolean):Boolean{
        if(delta==null || (nearTurn && abs(delta)<145) || abs(delta)<40){
            count=0;warning=false
        }else if(abs(delta)>=65){
            count++
            warning=count>=3
        }else count=0
        return warning
    }
}
