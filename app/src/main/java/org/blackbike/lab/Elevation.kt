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
