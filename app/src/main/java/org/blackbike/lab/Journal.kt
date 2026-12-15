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
data class Sample(val event:String,val time:Long,val sec:Long,val distance:Double,val speed:Double,val altitude:Double?,val lat:Double?,val lon:Double?,val acc:Double?){
    fun csv()=listOf(event,time,sec,distance,speed,altitude,lat,lon,acc).joinToString(","){it?.toString()?:""}
    companion object{
        fun parse(line:String):Sample?=runCatching{
            val p=line.split(",")
            Sample(p[0],p[1].toLong(),p[2].toLong(),p[3].toDouble(),p[4].toDouble(),p[5].toDoubleOrNull(),p[6].toDoubleOrNull(),p[7].toDoubleOrNull(),p[8].toDoubleOrNull())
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
            }else write("session-${i+1}.csv","event,elapsed_s,distance_m,speed_m_s,accuracy_m\n"+data.joinToString("\n"){
                "${it.event},${it.sec},${it.distance},${it.speed},${it.acc?:""}"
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
        if(s.altitude==null)continue
        val a=anchor
        if(a==null)anchor=s
        else if(s.distance-a.distance>=100){
            result+=s.distance to (100*(s.altitude-a.altitude!!)/(s.distance-a.distance))
            anchor=s
        }
    }
    return result
}

// Only for display and grade calculations. Leave the raw log and GPX untouched.
fun List<Sample>.filteredElevation():List<Sample>{
    val out=toMutableList()
    val segment=mutableListOf<Int>()
    fun flush(){
        for((j,i) in segment.withIndex()){
            val heights=segment.subList(maxOf(j-4,0),minOf(j+5,segment.size)).map{this[it].altitude!!}.sorted()
            if(heights.size>=3){
                val median=heights[heights.size/2]
                if(kotlin.math.abs(this[i].altitude!!-median)>6)out[i]=this[i].copy(altitude=median)
            }
        }
        segment.clear()
    }
    forEachIndexed{i,s->if(s.event=="pause"||s.event=="lost")flush() else if(s.altitude?.isFinite()==true)segment+=i}
    flush()
    // GNSS can report a whole burst of unstable elevations before settling,
    // even across multiple short signal losses. Compare with the first stable window.
    val ids=out.indices.filter{out[it].altitude?.isFinite()==true}
    if(ids.size>=12){
        for(j in 0..minOf(24,ids.size-9)){
            val block=ids.subList(j,j+9).map{out[it].altitude!!}.sorted()
            if(block[7]-block[1]>4.0)continue
            val ref=out[ids[j]]
            for(k in 0 until j+3){
                val i=ids[k];val v=out[i]
                if(kotlin.math.abs(v.altitude!!-block[4])>4.0+0.20*kotlin.math.abs(v.distance-ref.distance))
                    out[i]=v.copy(altitude=block[4])
            }
            break
        }
    }
    return out
}
