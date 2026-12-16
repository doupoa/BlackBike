package org.blackbike.lab
import android.app.*
import android.content.*
import android.location.*
import android.os.*
import android.speech.tts.TextToSpeech
import kotlin.concurrent.thread

fun clock()=SystemClock.elapsedRealtime()
fun Location.point()=Pt(longitude,latitude)
fun Location.fresh()=clock()-elapsedRealtimeNanos/1000000 in 0..8000 && hasAccuracy() && accuracy<=35
fun seconds(t:Long)="%02d:%02d:%02d".format(t/3600,t/60%60,t%60)
class Trip:Service(),LocationListener{
    companion object{
        var live:Trip?=null
        var closing=false
        var restoring=false
        private val io=java.util.concurrent.Executors.newSingleThreadExecutor()
        fun resumeSaved(context:Context){
            if(live!=null || closing || restoring)return
            val store=SessionStore(context.filesDir)
            if(!store.snapshot.exists() || !store.log.exists())return
            restoring=true
            runCatching{context.startForegroundService(Intent(context,Trip::class.java).setAction("recover"))}
                .onFailure{restoring=false}
        }
        var pending:Track?=null
        var origin:Place?=null
        var result=""
    }
    private val gps by lazy{getSystemService(LocationManager::class.java)!!}
    private val h=Handler(Looper.getMainLooper())
    private var tts:TextToSpeech?=null
    var sound="准备语音"
    var muted=false
    var engine:NavEngine?=null
    var started=0L
    var direction=DirectionCheck()
    var gpsBearing:Double?=null
    var declination:Double?=null
    private var warnedAt=-60000L
    var last:Location?=null
    var distance=0.0
    var moving=0.0
    var status=""
    private var retry=0L
    private var busy=false
    private var previous:Location?=null
    private var spoken=""
    private var off=false
    private lateinit var timer:Timer
    val elapsed get()=timer.elapsed(clock())/1000
    val paused get()=timer.paused
    private val store by lazy{SessionStore(filesDir)}
    private var pauseWall=0L
    private var idWall=0L
    var ending=false
    private var lastSave=0L
    private fun snapshot()=Checkpoint(idWall,if(paused)pauseWall else System.currentTimeMillis(),timer.elapsed(clock()),
        distance,moving,muted,engine?.progress?:0.0,engine?.matched?:false,origin?.p)
    private fun checkpoint(withRoute:Boolean=false){
        if(ending)return
        lastSave=clock()
        val state=snapshot()
        val path=engine?.track
        io.execute{runCatching{if(withRoute)store.saveRoute(path);store.save(state)}.onFailure{failed=true}}
    }
    fun toggleMute(){muted=!muted;checkpoint()}
    private val timeout=object:Runnable{
        override fun run(){
            if(ending || !paused)return
            val left=MAX_PAUSE-(System.currentTimeMillis()-pauseWall)
            if(left<=0)finishRide(true) else h.postDelayed(this,left.coerceAtMost(MAX_PAUSE))
        }
    }
    private val watchdog=FixWatchdog()
    private var lastBeat=0L
    private var reported=0L
    private val wake=object:BroadcastReceiver(){
        override fun onReceive(context:Context,intent:Intent){checkDelivery()}
    }
    private fun subscribe(){
        gps.requestLocationUpdates(LocationManager.GPS_PROVIDER,1000L,0f,this)
    }
    private fun startMonitoring(){
        val now=clock()
        lastBeat=now;reported=now
        watchdog.received(now)
        weak=false
        log("monitor",beat=0)
        h.removeCallbacks(heartbeat)
        h.postDelayed(heartbeat,5000)
    }
    fun checkDelivery(){
        if(paused || ending || live!==this)return
        val now=clock()
        if(!watchdog.retryDue(now))return
        val event=runCatching{
            if(!gps.isProviderEnabled(LocationManager.GPS_PROVIDER))"gps_disabled"
            else{
                gps.removeUpdates(this)
                subscribe()
                "gps_resubscribe"
            }
        }.getOrDefault("gps_request_failed")
        log(event,beat=now-lastBeat)
    }
    private val heartbeat=object:Runnable{
        override fun run(){
            if(ending || paused)return
            val now=clock()
            checkDelivery()
            if(now-lastBeat>12000 || now-reported>=30000){
                log(if(now-lastBeat>12000)"heartbeat_late" else "heartbeat",beat=now-lastBeat)
                reported=now
            }
            lastBeat=now
            if(now-lastSave>=10000)checkpoint()
            h.postDelayed(this,5000)
        }
    }
    fun checkTimeout(){if(paused && expired(pauseWall,System.currentTimeMillis()))finishRide(true)}
    fun finishRide(auto:Boolean=false){
        if(ending)return
        if(!paused)pause()
        val state=snapshot()
        ending=true;closing=true
        h.removeCallbacksAndMessages(null)
        val app=applicationContext
        io.execute{
            val closed=runCatching{store.close(state)}
            h.post{
                closing=false
                result=when{
                    closed.isFailure->"记录保存失败，请检查存储空间"
                    closed.getOrNull()!=true->"不足 500 米或 30 秒，未计入记录"
                    auto->"已暂停 90 分钟，骑行已按暂停时间结束"
                    else->"骑行已保存 · %.2f km · %s".format(distance/1000,seconds(state.elapsed/1000))
                }
                android.widget.Toast.makeText(app,result,android.widget.Toast.LENGTH_LONG).show()
                stopSelf()
            }
        }
    }
    override fun onTaskRemoved(rootIntent:Intent?){pause();super.onTaskRemoved(rootIntent)}
    lateinit var file:java.io.File
    @Volatile var failed=false
    private var weak=false
    private fun log(event:String,l:Location?=null,beat:Long?=null){
        val silence=beat?.let{watchdog.silentMs(clock())}
        val power=beat?.let{runCatching{backgroundState().diagnostic()}.getOrNull()}
        val row=Sample(event,System.currentTimeMillis(),elapsed,distance,l?.speed?.toDouble()?:0.0,
            l?.takeIf{it.hasAltitude() && (!it.hasVerticalAccuracy() || it.verticalAccuracyMeters<25)}?.altitude,
            l?.latitude,l?.longitude,l?.accuracy?.toDouble(),beat,silence,power,
            l?.takeIf{it.hasVerticalAccuracy()}?.verticalAccuracyMeters?.toDouble()).csv()
        io.execute{runCatching{file.appendText(row+"\n")}.onFailure{failed=true}}
    }
    fun pause(){
        if(paused || ending)return
        pauseWall=System.currentTimeMillis()
        timer.pause(clock());previous=null;tts?.stop();watchdog.stop();runCatching{gps.removeUpdates(this)};log("pause")
        h.removeCallbacks(heartbeat);checkpoint();updateNotice();timeout.run()
    }
    fun resumeRide(){
        if(!paused || ending)return
        checkTimeout();if(ending)return
        try{subscribe()}
        catch(e:Exception){status="请开启精确定位";return}
        h.removeCallbacks(timeout);timer.resume(clock());previous=null;last=null;log("resume")
        checkpoint();updateNotice();startMonitoring()
    }
    fun route(t:Track?){
        engine=t?.let{NavEngine(it)};spoken="";off=false;retry=0L;busy=false;direction=DirectionCheck();status=""
        log(if(t==null)"navigation_end" else "navigation_start");checkpoint(true)
    }
    fun voice(name:String){
        val voices=tts?.localChinese().orEmpty()
        (voices.firstOrNull{it.identity==name}?:voices.firstOrNull{it.name==name})?.let{tts?.setVoice(it)}
    }
    val avg get()=if(moving>0)distance*3.6/moving else 0.0
    fun say(msg:String){
        if(!paused && !muted && sound=="离线语音")tts?.speak(msg,TextToSpeech.QUEUE_FLUSH,null,"turn")
    }
    private val notices by lazy{getSystemService(NotificationManager::class.java)!!}
    private fun dashboardNotice():Notification{
        val open=PendingIntent.getActivity(this,5,Intent(this,Home::class.java)
            .setAction("org.blackbike.lab.SHOW_DASHBOARD")
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val imperial=getSharedPreferences("local",0).getBoolean("miles",false)
        val scale=if(imperial)1609.344 else 1000.0
        val unit=if(imperial)"mi" else "km"
        val dist="%.2f $unit".format(distance/scale)
        val now=last?.takeIf{it.fresh()}
        val speed=speedText(now?.let{if(it.hasSpeed())it.speed*3600/scale else 0.0})
        val e=engine
        val detail=when{
            paused->"已暂停  ·  ${seconds(elapsed)}"
            failed->"记录保存失败"
            now==null->"等待 GPS 定位"
            e==null->"移动均速 %.1f $unit/h".format(avg*1000/scale)
            e.arrived->"已到达终点附近"
            e.misses>=4->"偏离路线 · "+status.ifBlank{"请核对方向"}
            !e.matched || e.misses>0->"正在匹配路线"
            direction.warning->"请核对方向"
            else->(if(imperial)"%.2f mi".format(e.gap/scale) else meters(e.gap))+"  "+e.next.action+"  "+e.next.road.take(15)
        }
        val title=if(paused)"黑骑  ·  $dist" else "$speed $unit/h    ·    $dist"
        return Notification.Builder(this,"ride")
            .setSmallIcon(android.R.drawable.ic_menu_compass).setContentTitle(title)
            .setContentText(detail).setContentIntent(open).setOnlyAlertOnce(true)
            .setWhen(System.currentTimeMillis()-timer.elapsed(clock()))
            .setShowWhen(!paused).setUsesChronometer(!paused)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setCategory(Notification.CATEGORY_NAVIGATION).setOngoing(true).build()
    }
    private val noticeTick=object:Runnable{
        override fun run(){
            if(ending || live!==this@Trip)return
            runCatching{notices.notify(3,dashboardNotice())}
            if(!paused)h.postDelayed(this,3000)
        }
    }
    private fun updateNotice(){
        h.removeCallbacks(noticeTick)
        noticeTick.run()
    }
    override fun onStartCommand(i:Intent?,flags:Int,id:Int):Int{
        if(live!=null){restoring=false;return START_NOT_STICKY}
        val restore=i?.action=="recover"
        restoring=false
        val saved=if(restore)runCatching{store.read()}.getOrNull() else null
        if(restore && saved==null){
            android.widget.Toast.makeText(this,"未能恢复骑行，请检查存储空间",1).show()
            stopSelf();return START_NOT_STICKY
        }
        started=clock();timer=Timer(started-(saved?.elapsed?:0))
        idWall=saved?.id?:System.currentTimeMillis()
        file=store.log
        if(saved==null){
            io.execute{runCatching{file.writeText(Sample.HEADER+"\n")}.onFailure{failed=true}}
            engine=pending?.let{NavEngine(it)}
            log("start");checkpoint(true)
        }else{
            timer.pause(started);pauseWall=saved.time
            distance=saved.distance;moving=saved.moving;muted=saved.muted
            origin=saved.home?.let{Place("本次出发点",it)}
            engine=runCatching{store.readRoute()?.let{NavEngine(it)}}.getOrNull()
            engine?.apply{progress=saved.progress.coerceIn(0.0,track.sum.last());matched=saved.matched}
        }
        pending=null;live=this;result=""
        notices.createNotificationChannel(NotificationChannel("ride","骑行导航",NotificationManager.IMPORTANCE_LOW))
        startForeground(3,dashboardNotice())
        runCatching{registerReceiver(wake,IntentFilter(Intent.ACTION_SCREEN_ON))}
        if(!paused)h.postDelayed(noticeTick,3000)
        if(saved!=null){
            timeout.run()
            if(ending)return START_NOT_STICKY
        }else{
            try{subscribe();startMonitoring()}
            catch(e:Exception){status="定位启动失败";finishRide();return START_NOT_STICKY}
        }
        tts=TextToSpeech(this){code->
            if(live===this && !ending){
                sound=runCatching{
                    val v=if(code==0)tts?.localChinese()?.firstOrNull() else null
                    if(v!=null && tts?.setVoice(v)==0)"离线语音" else "无中文离线音色"
                }.getOrDefault("语音不可用")
                voice(getSharedPreferences("local",0).getString("voice","")!!);say("骑行开始")
            }
        }
        return START_NOT_STICKY
    }
    override fun onLocationChanged(l:Location){
        if(paused || ending || live!==this)return
        val now=clock()
        if((watchdog.silentMs(now)?:0)>12000)log("callback_return",beat=now-lastBeat)
        watchdog.received(now)
        last=l
        if(!l.fresh()){if(!weak)log("lost",beat=now-lastBeat);weak=true;previous=null;gpsBearing=null;direction.update(null,false);return}
        if(declination==null)declination=android.hardware.GeomagneticField(l.latitude.toFloat(),l.longitude.toFloat(),l.altitude.toFloat(),System.currentTimeMillis()).declination.toDouble()
        if(previous?.let{l.elapsedRealtimeNanos-it.elapsedRealtimeNanos>5000000000L}==true)direction.update(null,false)
        gpsBearing=if(l.hasBearing() && l.speed>=2.2f && (!l.hasBearingAccuracy() || l.bearingAccuracyDegrees<=30)) l.bearing.toDouble() else null
        if(origin==null)origin=Place("本次出发点",l.point().gcj())
        val prev=previous
        if(prev!=null){
            val dt=(l.elapsedRealtimeNanos-prev.elapsedRealtimeNanos)/1e9
            val d=l.distanceTo(prev).toDouble()
            val speed=if(l.hasSpeed())l.speed.toDouble() else d/dt
            if(dt in 0.3..12.0 && speed in 0.85..25.0 && d<dt*28+15){
                distance+=if(l.hasSpeed())speed*dt else d
                moving+=dt
            }
        }
        if(prev!=null && l.elapsedRealtimeNanos-prev.elapsedRealtimeNanos>12000000000L)log("lost")
        weak=false;previous=l;log("point",l)
        val e=engine?:return
        val dest=e.track.dest
        val p=if(dest==null)l.point() else l.point().gcj()
        e.feed(p,l.accuracy.toDouble(),gpsBearing)
        if(e.arrived){say("已到达终点附近");route(null);return}
        val target=e.forwardBearing()
        val bearing=gpsBearing
        val delta=if(target!=null && bearing!=null && l.accuracy<=22)angleDelta(target,bearing) else null
        if(direction.update(delta,e.gap<=32)){
            if(clock()-warnedAt>30000){
                say(if(kotlin.math.abs(delta!!)>145)"可能逆向，请停车核对方向" else "航向偏差较大，请核对路线")
                warnedAt=clock()
            }
            return
        }
        if(e.misses>=4){
            if(!off){log("off_route");off=true;say("已偏离路线，请核对方向")}
            if(dest!=null && !busy && clock()>retry)replan()
            return
        }
        if(e.misses>0)return
        off=false
        if(!busy)status=""
        val turn=e.next
        val stage=when{e.arrived->0;e.gap<=35->1;e.gap<=160->2;else->3}
        val token="${turn.i}-$stage"
        if(stage<3 && spoken!=token){
            log("cue");spoken=token
            say(if(e.arrived)"已到达终点附近" else "前方${meters(e.gap)}，${turn.action} ${turn.road.take(15)}")
        }
    }
    fun replan(){
        val e=engine?:return
        val next=e.pendingVia
        if(e.track.dest==null)return
        val start=last?.takeIf{it.fresh()}?.point()?.gcj()?:return
        if(busy)return
        busy=true;status="正在重新规划"
        thread{
            val plan=runCatching{e.track.reroute(start,next){p,goal->Amap.plan(Vault(this).key(),p,goal)}}
            h.post{
                if(live===this && engine===e && !ending){
                    busy=false;retry=clock()+45000
                    plan.onSuccess{
                        if(!paused && e.misses>0 && next==e.pendingVia){engine=NavEngine(it);direction=DirectionCheck();spoken="";checkpoint(true);say("路线已更新")}
                        status=""
                    }.onFailure{status=it.short()}
                }
            }
        }
    }
    override fun onDestroy(){
        if(live===this){
            if(!ending)pause()
            h.removeCallbacksAndMessages(null)
            runCatching{unregisterReceiver(wake)}
            runCatching{gps.removeUpdates(this)};tts?.stop();tts?.shutdown()
            live=null
        }
        restoring=false
        super.onDestroy()
    }
    override fun onBind(i:Intent?)=null
}
