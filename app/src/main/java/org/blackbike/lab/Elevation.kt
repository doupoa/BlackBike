package org.blackbike.lab

import kotlin.math.roundToInt

data class Elevation(val meters:Double,val seaLevel:Boolean){
    fun label(imperial:Boolean,english:Boolean):String{
        val title=when{
            seaLevel && english->"Alt"
            seaLevel->"海拔"
            english->"GPS"
            else->"GPS 高"
        }
        val n=(meters*if(imperial)3.28084 else 1.0).roundToInt()
        return "$title $n "+if(imperial)"ft" else "m"
    }
}

fun reliableHeight(value:Double,uncertainty:Float?)=
    value.isFinite() && (uncertainty==null || uncertainty>=0 && uncertainty<25)

// Only comparable, recent samples may share the same smoothing window.
class ElevationWindow{
    private val readings=ArrayDeque<Pair<Long,Double>>()
    private var seaLevel=false
    fun update(ms:Long,reading:Elevation?):Elevation?{
        if(reading==null || !reading.meters.isFinite()){
            readings.clear()
            return null
        }
        if(reading.seaLevel!=seaLevel || (readings.lastOrNull()?.first?:ms)>ms)readings.clear()
        seaLevel=reading.seaLevel
        if(readings.lastOrNull()?.first==ms)readings.removeLast()
        readings.addLast(ms to reading.meters)
        while(readings.size>5 || ms-readings.first().first>8000)readings.removeFirst()
        val values=readings.map{it.second}.sorted()
        return Elevation((values[values.size/2]+values[(values.size-1)/2])/2,seaLevel)
    }
}

// Reject sustained start-up drift as well as individual jumps. The small grade
// allowance scales with travel, so a real ascent need not be level to settle.
class HeightLock {
    private data class Entry(val ms:Long,val height:Double,val distance:Double)
    private val recent=ArrayDeque<Entry>()
    private var locked=false
    private var datum=false
    private var traveled=0.0
    fun clear(){recent.clear();locked=false;traveled=0.0}
    fun accept(ms:Long,reading:Elevation?,speed:Double):Boolean{
        if(reading==null || !reading.meters.isFinite()){clear();return false}
        val dt=ms-(recent.lastOrNull()?.ms?:ms)
        if(dt !in 0..8000 || datum!=reading.seaLevel)clear()
        if(recent.lastOrNull()?.ms==ms)return locked
        datum=reading.seaLevel
        if(recent.isNotEmpty() && speed in 0.85..25.0)traveled+=speed*dt/1000
        recent.addLast(Entry(ms,reading.meters,traveled))
        while(recent.size>1 && ms-recent[1].ms>=15000)recent.removeFirst()
        val d=traveled-recent.first().distance
        val range=recent.maxOf{it.height}-recent.minOf{it.height}
        if(range>7+0.22*d)locked=false
        if(!locked && recent.size>=6 && ms-recent.first().ms>=15000 && range<=3.0+0.16*d)locked=true
        return locked
    }
}
