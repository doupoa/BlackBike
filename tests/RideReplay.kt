package org.blackbike.lab
import java.util.zip.ZipFile

// Local verification only. Never print coordinates or copy a ride into the project.
fun main(args:Array<String>){
    ZipFile(args.first()).use{zip->
        val trips=zip.entries().asSequence().filter{it.name.startsWith("trip-") && it.name.endsWith(".csv")}.sortedBy{it.name}.toList()
        check(trips.isNotEmpty())
        for((i,entry) in trips.withIndex()){
            val raw=zip.getInputStream(entry).bufferedReader().useLines{it.mapNotNull(Sample::parse).toList()}
            val originalGpx=raw.gpx()
            val filtered=raw.filteredElevation()
            check(originalGpx==raw.gpx())
            check(raw.size==filtered.size && raw.indices.all{filtered[it].copy(altitude=raw[it].altitude)==raw[it]})
            val watchdog=FixWatchdog()
            val live=HeightLock()
            var firstLock:Long?=null
            var tick=0L
            val attempts=mutableListOf<Long>()
            for(s in raw){
                if(tick!=0L)while(tick<s.time){
                    if(watchdog.retryDue(tick))attempts+=tick
                    tick+=5000
                }
                when(s.event){
                    "start","resume"->{watchdog.received(s.time);tick=s.time+5000}
                    "pause","end"->{watchdog.stop();tick=0L;live.clear()}
                    "point"->{
                        watchdog.received(s.time)
                        if(live.accept(s.time,s.altitude?.let{Elevation(it,false)},s.speed) && firstLock==null)firstLock=s.sec
                    }
                }
            }
            val gaps=raw.gaps()
            // Repeat with the scheduler suspended for a whole gap: no retries
            // are possible until execution resumes, regardless of retry policy.
            for(g in gaps){
                val stalled=FixWatchdog()
                stalled.received(g.from.time)
                if(g.ms>=15000)check(stalled.retryDue(g.to.time))
                stalled.received(g.to.time)
                check(!stalled.retryDue(g.to.time))
            }
            val usable=filtered.filter{it.altitude!=null}
            val missing=raw.indices.count{raw[it].altitude!=null && filtered[it].altitude==null}
            println("ride ${i+1} points=${raw.count{it.event=="point"}} time=${raw.last().sec} d=${raw.last().distance} firstLive=$firstLock omitted=$missing first=${usable.firstOrNull()?.let{it.sec to it.altitude}} range=${usable.minOfOrNull{it.altitude!!}}..${usable.maxOfOrNull{it.altitude!!}}")
            for(g in gaps)println("gap=${g.ms}ms simulated requests (ms)=${attempts.filter{it in g.from.time..g.to.time}.map{it-g.from.time}}")
            println("Other simulated requests: ${attempts.count{t->gaps.none{t in it.from.time..it.to.time}}}")
            if("--plot" in args)for((j,p) in raw.withIndex())if(p.event=="point")println("plot,$i,${p.sec},${filtered[j].altitude}")
        }
    }
}
