package org.blackbike.lab
import java.io.*
import java.util.zip.*
import java.time.Instant
import java.util.Locale

class Timer(val start:Long){
    private var since:Long?=null
    private var excluded=0L
    val paused get()=since!=null
    fun elapsed(now:Long)=(since?:now)-start-excluded
    fun pause(now:Long){if(!paused)since=now}
    fun resume(now:Long){since?.let{excluded+=now-it};since=null}
}
data class Sample(val event:String,val time:Long,val sec:Long,val distance:Double,val speed:Double,val altitude:Double?,val lat:Double?,val lon:Double?,val acc:Double?,
    val beatMs:Long?=null,val silentMs:Long?=null,val power:String?=null,val verticalAcc:Double?=null){
    fun csv()=listOf(event,time,sec,distance,speed,altitude,lat,lon,acc,beatMs,silentMs,power,verticalAcc).joinToString(","){it?.toString()?:""}
    companion object{
        const val HEADER="event,unix_ms,elapsed_s,distance_m,speed_m_s,altitude_m,latitude,longitude,accuracy_m,beat_gap_ms,callback_silence_ms,power,vertical_accuracy_m"
        fun parse(line:String):Sample?=runCatching{
            val p=line.split(",")
            Sample(p[0],p[1].toLong(),p[2].toLong(),p[3].toDouble(),p[4].toDouble(),p[5].toDoubleOrNull(),p[6].toDoubleOrNull(),p[7].toDoubleOrNull(),p[8].toDoubleOrNull(),
                p.getOrNull(9)?.toLongOrNull(),p.getOrNull(10)?.toLongOrNull(),
                p.getOrNull(11)?.takeIf{it.isNotEmpty()},p.getOrNull(12)?.toDoubleOrNull())
        }.getOrNull()
    }
}
fun File.samples()=useLines{it.mapNotNull(Sample::parse).toList()}
fun List<Sample>.gpx():String=buildString{
    append("""<?xml version="1.0" encoding="UTF-8"?><gpx version="1.1" creator="BlackBike" xmlns="http://www.topografix.com/GPX/1/1"><trk>""")
    var open=false
    for(s in this@gpx){
        if(s.event=="pause" || s.event=="lost"){if(open)append("</trkseg>");open=false}
        if(s.lat==null||s.lon==null)continue
        if(!open){append("<trkseg>");open=true}
        append("<trkpt lat=\"${s.lat}\" lon=\"${s.lon}\">")
        s.altitude?.let{append("<ele>$it</ele>")}
        append("<time>${Instant.ofEpochMilli(s.time)}</time></trkpt>\n")
    }
    if(open)append("</trkseg>")
    append("</trk></gpx>")
}
fun exportZip(out:OutputStream,rides:List<File>,labs:List<File>,full:Boolean){
    ZipOutputStream(out).use{z->
        fun write(name:String,s:String){z.putNextEntry(ZipEntry(name));z.write(s.toByteArray());z.closeEntry()}
        rides.forEachIndexed{i,f->
            val data=f.samples()
            if(full){
                write("${f.nameWithoutExtension}.gpx",data.gpx())
                write(f.name,f.readText())
            }else write("session-${i+1}.csv","event,elapsed_s,distance_m,speed_m_s,accuracy_m,beat_gap_ms,callback_silence_ms,power,vertical_accuracy_m\n"+data.joinToString("\n"){
                "${it.event},${it.sec},${it.distance},${it.speed},${it.acc?:""},${it.beatMs?:""},${it.silentMs?:""},${it.power?:""},${it.verticalAcc?:""}"
            })
        }
        labs.forEachIndexed{i,f->write("power-${i+1}.csv",f.readText())}
    }
}
fun List<Sample>.grades():List<Pair<Double,Double>>{
    val result=mutableListOf<Pair<Double,Double>>()
    var anchor:Sample?=null
    for(s in this){
        if(s.event=="pause" || s.event=="lost")anchor=null
        if(s.altitude==null){if(s.event=="point")anchor=null;continue}
        val a=anchor
        if(a==null)anchor=s
        else if(s.distance-a.distance>=100){
            result+=s.distance to (100*(s.altitude-a.altitude!!)/(s.distance-a.distance))
            anchor=s
        }
    }
    return result
}

// Display only. Always retain the original CSV and GPX measurements.
fun List<Sample>.filteredElevation():List<Sample>{
    val out=toMutableList()
    val segment=mutableListOf<Int>()
    fun flush(){
        if(segment.isEmpty())return
        val raw=segment.map{this[it]}
        val heights=raw.indices.map{j->
            val window=raw.subList(maxOf(j-4,0),minOf(j+5,raw.size)).map{it.altitude!!}.sorted()
            val median=window[window.size/2]
            if(window.size>=3 && kotlin.math.abs(raw[j].altitude!!-median)>6)median else raw[j].altitude!!
        }.toMutableList()
        // A short burst of outliers in the first few fixes (including legacy logs).
        if(raw.size>=12 && raw[8].time-raw.first().time<4000)for(j in 0..minOf(24,raw.size-9)){
            val block=heights.subList(j,j+9).sorted()
            if(block[7]-block[1]>4)continue
            for(k in 0 until j+3){
                if(kotlin.math.abs(heights[k]-block[4])>4+0.20*kotlin.math.abs(raw[k].distance-raw[j].distance))
                    heights[k]=block[4]
            }
            break
        }
        // Test the raw start before spike repair. Only suppress an unstable prefix
        // when there is a sustained implausible change, not for a normal descent.
        val first=raw.first()
        val unstable=raw.last().time>first.time && raw.takeWhile{it.time-first.time<=45000}.count{
            kotlin.math.abs(it.altitude!!-first.altitude!!)>8+0.22*(it.distance-first.distance)
        }>=5
        val lock=HeightLock()
        var waiting=unstable
        var anchor=0
        for((j,i) in segment.withIndex()){
            val point=raw[j]
            while(anchor<j && (point.time-raw[anchor].time>25000 || j-anchor>50))anchor++
            if(point.time>first.time && !waiting){
                val drift=(anchor until j).firstOrNull{k->
                    kotlin.math.abs(heights[j]-heights[k])>10+0.25*(point.distance-raw[k].distance)
                }
                if(drift!=null){
                    waiting=true
                    lock.clear()
                    for(k in drift+1 until j){
                        val idx=segment[k]
                        out[idx]=out[idx].copy(altitude=null)
                    }
                }
            }
            if(waiting && lock.accept(point.time,Elevation(heights[j],false),point.speed)){
                waiting=false
                anchor=j
            }
            out[i]=point.copy(altitude=if(waiting)null else heights[j])
        }
        // A lone value between two rejected runs cannot establish a trend.
        var runStart=0
        for(j in 0..segment.size){
            if(j<segment.size && out[segment[j]].altitude!=null)continue
            if(j-runStart<3)for(k in runStart until j){
                val idx=segment[k]
                out[idx]=out[idx].copy(altitude=null)
            }
            runStart=j+1
        }
        segment.clear()
    }
    forEachIndexed{i,s->
        if(s.event=="pause" || s.event=="resume" || s.event=="lost")flush()
        if(s.event=="point" && s.altitude?.isFinite()==true){
            if(segment.isNotEmpty() && s.time-this[segment.last()].time>12000)flush()
            segment+=i
        }
    }
    flush()
    return out
}
