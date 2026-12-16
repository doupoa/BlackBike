package org.blackbike.lab
fun main(){
    val w=FixWatchdog()
    check(!w.retryDue(100000))
    w.received(0)
    check(!w.retryDue(14999) && w.retryDue(15000) && !w.retryDue(44999))
    check(w.retryDue(45000) && !w.retryDue(104999) && w.retryDue(105000))
    check(w.retryDue(225000) && w.retryDue(345000))
    w.received(350000);check(!w.retryDue(364999))
    w.stop();check(!w.retryDue(400000))
    val a=Sample("point",0,0,0.0,5.0,100.0,0.0,0.0,3.0)
    check(Sample.parse(a.csv().split(',').take(9).joinToString(","))==a)
    val beat=a.copy(event="heartbeat",beatMs=5100,silentMs=700,power="bucket=40",verticalAcc=4.0)
    check(Sample.parse(beat.csv())==beat)
    val b=a.copy(time=83000,sec=83)
    check(listOf(a,beat,b).gaps().single().ms==83000L)
    check(listOf(a,a.copy(event="pause"),b).gaps().isEmpty())
    val slope=List(90){a.copy(time=it*1000L,sec=it.toLong(),distance=it*5.0,altitude=100.0-0.6*it)}
    check(slope.filteredElevation()==slope)
    val drift=slope.mapIndexed{i,x->x.copy(distance=2.0*i,speed=2.0,altitude=if(i<25)125.0-i else 100.0)}
    val clean=drift.filteredElevation()
    check(clean.first().altitude==null && clean.last().altitude==100.0)
    check(clean.grades().all{it.second==0.0})
    val peak=slope.mapIndexed{i,x->if(i in 40..50)x.copy(altitude=160.0) else x}
    check(peak.filteredElevation()[45].altitude==null)
    val lock=HeightLock()
    repeat(15){check(!lock.accept(it*1000L,Elevation(90.0,true),0.0))}
    check(lock.accept(15000,Elevation(90.0,true),0.0))
    check(!lock.accept(16000,Elevation(55.0,true),0.0))
    check(!lock.accept(50000,Elevation(55.0,true),0.0))
    println("PASS watchdog, legacy journal, pause boundary, 12% descent, drift, spike and live height")
}
