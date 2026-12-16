package org.blackbike.lab
import java.io.*
import java.util.zip.ZipInputStream
fun main(){
    val t=Timer(100)
    t.pause(1100);t.pause(2500);check(t.elapsed(4000)==1000L)
    t.resume(5100);t.resume(5900);check(t.elapsed(6100)==2000L)
    val s=Sample("point",1234567890123,12,10.0,3.0,20.0,39.456,116.456,5.0)
    val f=File.createTempFile("trip-", ".csv")
    f.writeText(listOf(s,s.copy(event="pause",lat=null,lon=null,beatMs=5312,silentMs=14129,power="bucket=40",verticalAcc=4.1),s.copy(distance=150.0)).joinToString("\n"){it.csv()})
    check(f.samples().size==3)
    check(f.samples().gpx().split("<trkseg>").size==3)
    check(listOf(s,s.copy(distance=110.0,altitude=25.0)).grades().single().second==5.0)
    for(full in listOf(true,false)){
        val b=ByteArrayOutputStream()
        exportZip(b,listOf(f),emptyList(),full)
        val z=ZipInputStream(b.toByteArray().inputStream())
        var n=0
        while(z.nextEntry!=null){
            val text=String(z.readBytes())
            check(text.contains("39.456")==full)
            if(!full){
                check(!text.contains("1234567890123")&&!text.contains("116.456"))
                check(text.contains("5312,14129,bucket=40,4.1"))
                check(text.lines().all{it.split(',').size==9})
            }
            n++
        }
        check(n==if(full)2 else 1)
    }
    f.delete()
    println("PASS timer, CSV, GPX, grade, ZIP redaction")
}
