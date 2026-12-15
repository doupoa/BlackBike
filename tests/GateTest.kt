package org.blackbike.lab
fun main(){
    check(listOf(0L,999,1000,4999,5000,7000).map{loadingSeconds(0,it)}==listOf(5L,5,4,1,0,0))
    val t=PendingTarget<String>()
    t.select("A")
    repeat(100){t.select("B");check(t.consume(false)==null)}
    check(t.consume(true)=="A")
    repeat(100){check(t.consume(true)==null)}
    t.select("A");t.clear();check(t.consume(true)==null)
    val g=RequestGate()
    check(g.enter(0)==0L)
    repeat(100){check(g.enter(6000)==-1L)}
    g.limit(7000,null);g.leave()
    check(g.enter(66999)==1L)
    check(g.enter(67000)==0L)
    g.limit(68000,120);g.leave()
    check(g.enter(187999)==1L)
    check(g.enter(188000)==0L);g.leave()
    check(g.enter(188010)==1990L)
    println("PASS weak fixes, repeated taps, one plan, cancel, 429 cooldown, Retry-After")
}
