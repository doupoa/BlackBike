package org.blackbike.lab

import org.json.JSONObject

// Deterministic fixtures only. No network, real location or credentials.
fun checkNavigation(){
    val mock=JSONObject("""{"route":{"paths":[{"steps":[
    {"instruction":"骑行后右转","navi":{"action":"右转"},"polyline":"116,39;116,39.002"},
    {"road_name":"测试路","polyline":"116,39.002;116.002,39.002"}]}]}}""")
    check(angleDelta(5.0,355.0)==10.0 && angleDelta(355.0,5.0)==-10.0)
    val direction=DirectionCheck()
    check(!direction.update(90.0,false) && !direction.update(90.0,false) && direction.update(90.0,false))
    check(!direction.update(30.0,false))
    repeat(4){check(!direction.update(90.0,true))}
    repeat(3){direction.update(170.0,true)}
    check(direction.warning)
    val end=Place("测试",Pt(116.002,39.002))
    val track=Amap.decode(mock,end)
    val marked=Amap.decode(JSONObject(mock.toString()).apply{
        getJSONObject("route").getJSONArray("paths").getJSONObject(0).getJSONArray("steps")
            .getJSONObject(0).getJSONObject("navi").put("walk_type","1")
    },end)
    check(marked.crossings==listOf(0..1) && marked.cues.first().action=="人行横道")
    val e=NavEngine(track)
    e.feed(Pt(116.0,39.001),6.0)
    check(e.next.action=="右转" && e.gap in 108.0..114.0)
    e.feed(Pt(116.0004,39.002),6.0,90.0)
    check(e.next.action=="终点")
    repeat(4){e.feed(Pt(116.001,39.003),5.0)}
    check(e.misses==4)
    e.feed(end.p,4.0)
    check(e.arrived)
    val g=parseGpx("""<gpx xmlns="http://www.topografix.com/GPX/1/1"><trk><trkseg>
    <trkpt lat="39" lon="116"/><trkpt lat="39.002" lon="116"/><trkpt lat="39.002" lon="116.002"/>
    </trkseg></trk></gpx>""".toByteArray())
    check(g.cues.first().action=="右弯")
    check(Track(g.pts.reversed()).cues.first().action=="左弯")
    check(Pt(116.397,39.908).gcj().dist(Pt(116.40324,39.9094))<5)
}
