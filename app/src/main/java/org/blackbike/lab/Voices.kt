package org.blackbike.lab

import android.speech.tts.*
import android.os.Bundle
import java.io.File
import java.util.Locale
import java.util.UUID
import java.security.MessageDigest

val Voice.identity:String get()=listOf(name,locale.toLanguageTag(),quality,latency,features.orEmpty().sorted()).joinToString("|")
fun TextToSpeech.localChinese()=voices.orEmpty().filter{
    it.locale.language in listOf("zh","cmn","yue") && !it.isNetworkConnectionRequired && "notInstalled" !in it.features.orEmpty()
}.distinctBy{it.identity}.sortedBy{it.identity}
fun Voice.description():String{
    val info=features.orEmpty().sorted()
    val speaker=info.firstOrNull{it.substringBefore('=').lowercase() in setOf("speaker","speakername","speaker_name","voice_name","voicename","persona") && '=' in it}?.substringAfter('=')
    val region=locale.getDisplayName(Locale.SIMPLIFIED_CHINESE)
    val title=if(name.equals("zh",true))region else "$region · $name"
    return if(speaker!=null)"$speaker · $title" else title
}
const val DEMO_LINE="前方一百米，右转进入绿道。"
class VoiceProbe(private val engine:TextToSpeech,private val list:List<Voice>,private val dir:File,
                 private val report:(Int,String)->Unit):UtteranceProgressListener(){
    private val h=android.os.Handler(android.os.Looper.getMainLooper())
    private val prefix="test-"+UUID.randomUUID().toString()
    private var index=0
    private val samples=mutableMapOf<String,Int>()
    private fun file(i:Int)=File(dir,"$prefix-$i.wav")
    private val timeout=Runnable{complete(index,null)}
    private var cancelled=false
    fun stop(){
        cancelled=true;h.removeCallbacks(timeout)
        engine.stop();file(index).delete()
    }
    fun start(){engine.setOnUtteranceProgressListener(this);next()}
    private fun next(){
        if(cancelled||index>=list.size)return
        val ok=runCatching{engine.setVoice(list[index])==0 &&
            engine.synthesizeToFile(DEMO_LINE,Bundle(),file(index),"$prefix-$index")==0}.getOrDefault(false)
        if(ok)h.postDelayed(timeout,6000) else complete(index,null)
    }
    private fun complete(i:Int,digest:String?){
        if(i!=index || cancelled)return
        h.removeCallbacks(timeout);file(i).delete()
        val same=digest?.let{samples[it]}
        if(digest!=null && same==null)samples[digest]=i
        report(i,when{
            digest==null->"未能合成样本"
            same!=null->"样本与 ${same+1} 号相同"
            else->"样本 ${i+1}"
        })
        index++;next()
    }
    override fun onStart(id:String?){}
    override fun onError(id:String?){if(id?.startsWith(prefix)==true)h.post{complete(id.substringAfterLast('-').toInt(),null)}}
    override fun onDone(id:String?){
        if(id==null || !id.startsWith(prefix))return
        val i=id.substringAfterLast('-').toInt()
        val digest=runCatching{
            val b=file(i).readBytes()
            require(b.size>1024)
            MessageDigest.getInstance("SHA-256").digest(b).contentToString()
        }.getOrNull()
        h.post{complete(i,digest)}
    }
}
