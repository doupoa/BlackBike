package org.blackbike.lab

import java.io.*
import java.util.Locale

const val MAX_PAUSE=90L*60*1000
fun qualifies(m:Double,seconds:Long)=m>=500 && seconds>=30
fun expired(since:Long,now:Long)=now-since>=MAX_PAUSE
fun speedText(value:Double?):String{
    if(value==null || !value.isFinite())return "--"
    return if(value<0.05)"0" else "%.1f".format(Locale.US,value)
}
fun File.lastSample():Sample?{
    if(!exists())return null
    return RandomAccessFile(this,"r").use{f->
        val b=ByteArray(minOf(4096L,f.length()).toInt())
        f.seek(f.length()-b.size);f.readFully(b)
        String(b).lines().asReversed().firstNotNullOfOrNull(Sample::parse)
    }
}

// All files below are private to the application. Only finished rides enter history.
class SessionStore(val dir:File){
    val log=File(dir,"active.csv")
    val snapshot=File(dir,"active.state")
    val route=File(dir,"active.route")
    private fun write(f:File,block:DataOutputStream.()->Unit){
        val tmp=File(dir,f.name+".tmp")
        DataOutputStream(tmp.outputStream().buffered()).use(block)
        check(tmp.renameTo(f))
    }
    fun saveRoute(track:Track?)=write(route){
        writeBoolean(track!=null)
        if(track!=null){
            writeInt(track.pts.size)
            for(p in track.pts){writeDouble(p.x);writeDouble(p.y)}
            writeBoolean(track.dest!=null)
            track.dest?.let{d->
                writeUTF(d.name.take(2048));writeDouble(d.p.x);writeDouble(d.p.y)
                writeInt(track.cues.size)
                for(c in track.cues){writeInt(c.i);writeUTF(c.action.take(300));writeUTF(c.road.take(500))}
                writeInt(track.vias.size)
                for(v in track.vias){writeInt(v.index);writeUTF(v.place.name.take(2048));writeDouble(v.place.p.x);writeDouble(v.place.p.y)}
                if(track.crossings.isNotEmpty()){
                    writeInt(track.crossings.size)
                    for(r in track.crossings){writeInt(r.first);writeInt(r.last)}
                }
            }
        }
    }
    fun readRoute():Track?=DataInputStream(route.inputStream().buffered()).use{
        if(!it.readBoolean())return null
        val points=List(it.readInt().also{n->require(n in 2..500000)}){_->Pt(it.readDouble(),it.readDouble())}
        if(!it.readBoolean())return Track(points)
        val d=Place(it.readUTF(),Pt(it.readDouble(),it.readDouble()))
        val cues=List(it.readInt().also{n->require(n in 0..100000)}){_->Cue(it.readInt(),it.readUTF(),it.readUTF())}
        val vias=if(it.available()==0)emptyList() else List(it.readInt().also{n->require(n in 0..points.size)}){_->
            Via(it.readInt().also{i->require(i in 1 until points.lastIndex)},Place(it.readUTF(),Pt(it.readDouble(),it.readDouble())))
        }
        val crossings=if(it.available()==0)emptyList() else List(it.readInt().also{n->require(n in 0..points.size)}){_->
            val a=it.readInt();val b=it.readInt()
            require(a in 0 until b && b<points.size)
            a..b
        }
        Track(points,cues,d,vias,crossings)
    }
    fun save(s:Checkpoint)=write(snapshot){
        writeLong(s.id);writeLong(s.time);writeLong(s.elapsed);writeDouble(s.distance);writeDouble(s.moving)
        writeBoolean(s.muted);writeDouble(s.progress);writeBoolean(s.matched)
        writeBoolean(s.home!=null)
        s.home?.let{writeDouble(it.x);writeDouble(it.y)}
    }
    fun read():Checkpoint?{
        if(!log.exists() || !snapshot.exists())return null
        val s=DataInputStream(snapshot.inputStream().buffered()).use{
            Checkpoint(it.readLong(),it.readLong(),it.readLong(),it.readDouble(),it.readDouble(),it.readBoolean(),
                it.readDouble(),it.readBoolean(),if(it.readBoolean())Pt(it.readDouble(),it.readDouble()) else null)
        }
        val last=log.lastSample()
        return if(last!=null && last.time>s.time)s.copy(time=last.time,distance=last.distance,elapsed=last.sec*1000) else s
    }
    fun close(s:Checkpoint):Boolean{
        val valid=qualifies(s.distance,s.elapsed/1000)
        if(valid){
            log.appendText(Sample("end",s.time,s.elapsed/1000,s.distance,0.0,null,null,null,null).csv()+"\n")
            check(log.renameTo(File(dir,"trip-${s.id}.csv")))
        }else if(log.exists())check(log.delete())
        snapshot.delete();route.delete()
        return valid
    }
}
data class Checkpoint(val id:Long,val time:Long,val elapsed:Long,val distance:Double,val moving:Double,
    val muted:Boolean,val progress:Double,val matched:Boolean,val home:Pt?)

val cardinals=listOf("N","NE","E","SE","S","SW","W","NW")
data class DegreeTick(val degree:Int,val offset:Double)
fun headingTicks(heading:Double):List<DegreeTick>{
    val base=kotlin.math.floor(heading/5).toInt()*5
    return (-13..13).mapNotNull{
        val value=base+it*5
        val offset=value-heading
        if(kotlin.math.abs(offset)>61)null else DegreeTick((value%360+360)%360,offset)
    }
}
