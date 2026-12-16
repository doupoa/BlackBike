package org.blackbike.lab

import android.content.Context
import android.location.Location
import android.location.altitude.AltitudeConverter
import android.os.Build

// Invoked only by the visible meter. No second location subscription.
class MeterHeight(private val app:Context){
    private val window=ElevationWindow()
    private val lock=HeightLock()
    private var lastSpeed=0.0
    private var requested:Long?=null
    @Volatile private var busy=false
    @Volatile private var result:Pair<Long,Elevation?>?=null

    fun read(fix:Location?):Elevation?{
        val stamp=fix?.elapsedRealtimeNanos
        if(stamp==null){
            if(requested!=null){window.update(0,null);lock.clear();requested=null;result=null}
            return null
        }
        val ms=stamp/1000000
        if(requested!=stamp){
            if(busy)return null
            requested=stamp
            lastSpeed=if(fix.hasSpeed())fix.speed.toDouble() else 0.0
            val gps=fix.altitude.takeIf{fix.hasAltitude() && reliableHeight(it,if(fix.hasVerticalAccuracy())fix.verticalAccuracyMeters else null)}
            if(Build.VERSION.SDK_INT>=34 && (fix.hasMslAltitude() || gps!=null)){
                val reading=Location(fix)
                if(reading.hasMslAltitude())return publish(ms,seaHeight(reading))
                busy=true
                converterExecutor.execute{
                    try{
                        val converted=runCatching{
                            converter.addMslAltitudeToLocation(app,reading)
                            true
                        }.getOrDefault(false)
                        val sample=if(converted && reading.hasMslAltitude())seaHeight(reading) else gps?.let{Elevation(it,false)}
                        result=ms to sample
                    }finally{busy=false}
                }
            }else return publish(ms,gps?.let{Elevation(it,false)})
        }
        val cached=result?:return null
        if(ms-cached.first !in 0..2200)return null
        if(!lock.accept(cached.first,cached.second,lastSpeed))return window.update(0,null)
        return window.update(cached.first,cached.second)
    }
    private fun publish(ms:Long,sample:Elevation?):Elevation?{
        result=ms to sample
        if(!lock.accept(ms,sample,lastSpeed))return window.update(0,null)
        return window.update(ms,sample)
    }
    @android.annotation.TargetApi(34)
    private fun seaHeight(loc:Location):Elevation?{
        val accuracy=when{
            loc.hasMslAltitudeAccuracy()->loc.mslAltitudeAccuracyMeters
            loc.hasVerticalAccuracy()->loc.verticalAccuracyMeters
            else->null
        }
        return if(reliableHeight(loc.mslAltitudeMeters,accuracy))Elevation(loc.mslAltitudeMeters,true) else null
    }
    companion object{
        private val converterExecutor=java.util.concurrent.Executors.newSingleThreadExecutor()
        private val converter by lazy{AltitudeConverter()}
    }
}
