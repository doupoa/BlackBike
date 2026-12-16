package org.blackbike.lab
import android.app.*
import android.content.*
import android.os.*
import android.location.*
import android.view.*
import android.graphics.*
import android.widget.*
import kotlin.concurrent.thread
import java.util.Locale

open class Home:Activity(){
    private lateinit var palette:Palette
    private val mint get()=palette.accent
    private val gray get()=palette.secondary
    private fun setNight(checked:Boolean){
        pref.edit().putBoolean("night",checked).apply()
        palette=Palette(checked)
    }
    private val vault by lazy{Vault(this)}
    private val gps by lazy{getSystemService(LocationManager::class.java)!!}
    private val h=Handler(Looper.getMainLooper())
    private lateinit var box:LinearLayout
    private lateinit var note:TextView
    private var pending:(()->Unit)?=null
    @Volatile private var gen=0

    private var active=false
    private var fromLab=false

    private var start:Place?=null
    private var demo=false
    private var screen:View?=null
    private var destinationControl:View?=null
    private val fine="android.permission.ACCESS_FINE_LOCATION"
    private val pref by lazy{getSharedPreferences("local",0)}
    private val en get()=pref.getBoolean("english",false)
    private fun tr(c:String,e:String)=if(en)e else c
    private var mode="dash"
    private var finishPending=false
    private val tick=object:Runnable{
        override fun run(){
            if(!active || screen==null)return
            val live=Trip.live
            live?.checkTimeout()
            if(currentRide!==live || (finishPending && live==null)){
                pauseDialog?.dismiss();finishPending=false;dash(false);return
            }
            if(live?.paused==true && !live.ending && pauseDialog?.isShowing!=true)manage()
            destinationControl?.visibility=if(live?.engine==null)View.VISIBLE else View.GONE
            if(listening)updateGps()
            screen?.invalidate()
            h.postDelayed(this,1000)
        }
    }
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        palette=Palette(pref.getBoolean("night",false))

        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        if(this is Records){showHistory();return}
        if(this is Details){detail(java.io.File(filesDir,intent.getStringExtra("file")!!));return}
        dash(false)
        if(intent.getBooleanExtra("selfcheck",false)){
            val pass=runCatching{checkNavigation()}.isSuccess
            if(pass){demo=true;dash()}else message("本地路线自检失败")
        }
    }
    override fun onNewIntent(i:Intent){
        super.onNewIntent(i)
        if(i.action=="org.blackbike.lab.SHOW_DASHBOARD" && mode!="dash")dash(false)
    }
    override fun onResume(){
        super.onResume();active=true
        if(this !is Records && this !is Details && checkSelfPermission(fine)==0)Trip.resumeSaved(this)
        Trip.live?.checkTimeout()
        Trip.live?.checkDelivery()
        if(mode=="protection")protection()
        if(fromLab || mode=="recordsAway"){fromLab=false;dash()}
        (screen as? Meter)?.compass?.start()
        warm()
        h.removeCallbacks(tick);tick.run()
    }
    override fun onPause(){active=false;stopGps();(screen as? Meter)?.compass?.stop();h.removeCallbacks(tick);super.onPause()}
    override fun onDestroy(){pauseDialog?.dismiss();probe?.stop();voiceEngine?.shutdown();gen++;target.clear();super.onDestroy()}
    private fun dp(i:Int)=(resources.displayMetrics.density*i).toInt()
    private fun label(t:String,size:Int=15,color:Int=gray):TextView{
        return TextView(this).apply{
            text=t;textSize=size.toFloat();setTextColor(color);setPadding(0,dp(6),0,dp(6))
            if(size>=24)typeface=Typeface.DEFAULT_BOLD
            box.addView(this)
        }
    }
    private fun button(t:String,bright:Boolean=false,action:()->Unit){
        val b=Button(this).apply{
            text=t;isAllCaps=false;textSize=16f;minHeight=dp(50)
            setTextColor(if(bright)Color.BLACK else palette.main)
            background=android.graphics.drawable.GradientDrawable().apply{
                setColor(if(bright)mint else palette.button);cornerRadius=dp(14).toFloat()
            }
            setOnClickListener{action()}
        }
        box.addView(b,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(9)})
    }
    private fun page(title:String){
        signal=null;bar=null;h.removeCallbacks(countdown)
        gen++;target.clear();(screen as? Meter)?.compass?.stop();screen=null;destinationControl=null;demo=false
        window.decorView.keepScreenOn=false
        window.insetsController?.show(WindowInsets.Type.systemBars())
        box=LinearLayout(this).apply{
            orientation=1;setBackgroundColor(Color.BLACK)
            setPadding(dp(16),dp(8),dp(16),dp(24))
        }
        setContentView(ScrollView(this).apply{setBackgroundColor(Color.BLACK);setPadding(0,dp(37),0,dp(20));isFillViewport=true;addView(box)})

        if(title.isNotEmpty())label(title,27,palette.main)
        note=label("",14)
    }
    private fun message(s:String){if(screen==null && ::note.isInitialized){note.visibility=if(s.isEmpty())View.GONE else View.VISIBLE;note.text=s} else Toast.makeText(this,s,0).show()}
    private class RouteField(var text:String="",var place:Place?=null,var gps:Boolean=false){
        fun use(p:Place){place=p;text=p.name.substringBefore(" · ");gps=false}
    }
    private val fields=mutableListOf<RouteField>()
    private fun menu(){
        Trip.live?.pause()
        fields.clear();fields.add(RouteField(gps=true));fields.add(RouteField())
        editor()
    }
    private fun editor(){
        mode="plan";page(tr("添加目的地","Destination"))
        message("")
        if(Ride.mode>=0){button("返回正在运行的功耗测试"){lab()};return}
        itineraryFields(false)
        if(fields.any{it.gps})signal=label("正在定位",14,mint)
        bar=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply{
            visibility=View.GONE;max=5000;box.addView(this,LinearLayout.LayoutParams(-1,dp(10)))
        }
        button("规划骑行路线",true){resolveFields()}
        if(Trip.origin!=null)button("返回本次出发点"){Trip.origin?.let{fields.last().use(it);editor();resolveFields()}}
        button("导入 GPX 路线"){
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),7)
        }
        if(vault.key().isBlank())button("填写高德 Web 服务 Key"){settings()}
        if(fields.any{it.gps})permit{warm()} else stopGps()
    }
    private fun itineraryFields(summary:Boolean){
        val group=stack()
        val inputs=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL}
        val column=stack()
        inputs.addView(column,LinearLayout.LayoutParams(0,-2,1f))
        fun key(title:String,width:Int,fn:()->Unit)=txt(title,15,mint).apply{
            gravity=Gravity.CENTER
            layoutParams=LinearLayout.LayoutParams(dp(width),dp(48))
            setOnClickListener{fn()}
        }
        for((i,f) in fields.withIndex()){
            val top=i==0;val bottom=i==fields.lastIndex
            val name=when{top->"起";bottom->"终";else->i.toString()}
            val tint=when{palette.night->mint;top->mint;bottom->Color.rgb(255,115,109);else->Color.rgb(192,166,255)}
            val row=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL}
            row.addView(txt(name,15,tint).apply{gravity=Gravity.CENTER},dp(29),dp(48))
            val caption=if(f.gps)"我的位置" else f.text
            val input=if(summary)txt(caption,16).apply{
                setSingleLine();ellipsize=android.text.TextUtils.TruncateAt.END
                gravity=Gravity.CENTER_VERTICAL;setOnClickListener{editor()}
            }else EditText(this).apply{
                textSize=16f;setSingleLine();setTextColor(palette.main);setHintTextColor(gray)
                setBackgroundColor(Color.TRANSPARENT)
                setPadding(dp(4),0,dp(4),0)
                hint=when{top->"输入起点";bottom->"输入终点";else->"输入途经点"}
                setText(caption);setSelectAllOnFocus(true)
                imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
                setOnEditorActionListener{_,_,_->resolveFields(i);true}
                addTextChangedListener(object:android.text.TextWatcher{
                    override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
                    override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){}
                    override fun afterTextChanged(s:android.text.Editable?){
                        gen++;target.clear();h.removeCallbacks(countdown);bar?.visibility=View.GONE
                        f.text=s.toString().trim();f.gps=f.text=="我的位置";f.place=null
                        message("")
                    }
                })
            }
            row.addView(input,LinearLayout.LayoutParams(0,dp(48),1f))
            if(!summary){
                if(!top && !bottom)row.addView(key("移除",46){fields.removeAt(i);editor()})
                else if(!f.gps)row.addView(key("定位",46){f.gps=true;f.text="";f.place=null;editor()})
            }
            if(i>0)column.addView(View(this).apply{setBackgroundColor(palette.divider)},-1,dp(1))
            column.addView(row)
        }
        inputs.addView(key("互换",52){
            fields.reverse();editor()
            if(fields.all{it.place!=null || it.gps})resolveFields()
        })
        group.addView(inputs)
        val add=txt("＋ 添加途经点",15,mint).apply{
            gravity=Gravity.CENTER
            setOnClickListener{fields.add(fields.lastIndex,RouteField());editor()}
        }
        group.addView(add,-1,dp(44))
        block(group)
    }
    private fun resolveFields(prefer:Int=-1){
        if(mode!="plan" || target.item!=null)return
        if(searchBusy || planBusy){message("请求处理中，请稍候");return}
        if(vault.key().isBlank()){settings();return}
        currentFocus?.let{getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(it.windowToken,0)}
        for(f in fields)if(!f.gps && f.place==null && f.text.isNotBlank()){
            runCatching{parsePoint(f.text.replace('，',','))}.getOrNull()?.let{f.use(Place(f.text,it))}
        }
        val i=prefer.takeIf{it in fields.indices && fields[it].let{p->!p.gps && p.place==null}}
            ?:fields.indexOfFirst{!it.gps && it.place==null}
        if(i>=0){
            val f=fields[i]
            val label=when(i){0->"起点";fields.lastIndex->"终点";else->"途经点 $i"}
            if(f.text.isBlank()){message("请填写$label");return}
            val q=f.text
            async("搜索$label…",{Amap.search(vault.key(),q)},search=true){list->
                if(list.isEmpty()){message("未找到$label，请补充城市或地址");return@async}
                message("")
                AlertDialog.Builder(this).setTitle("选择$label").setItems(list.map{it.name}.toTypedArray()){_,which->
                    f.use(list[which]);editor()
                    if(fields.all{it.gps || it.place!=null})resolveFields()
                    else if(fields.any{it.place==null && !it.gps && it.text.isNotBlank()}){
                        val ticket=gen
                        message("正在准备搜索下一地点…")
                        h.postDelayed({if(active && gen==ticket && mode=="plan")resolveFields()},2050)
                    }
                }.setNegativeButton("取消",null).show()
            }
            return
        }
        val places=fields.map{it.place}
        if(places.none{it==null})requestPlan(places.filterNotNull(),null)
        else permit{
            if(mode!="plan" || planBusy || target.item!=null)return@permit
            waitStart=clock();target.select(places)
            Trip.live?.last?.takeIf{it.fresh()}?.let{recent=it}
            warm()
        }
    }
    private fun lab(){fromLab=true;gen++;target.clear();startActivity(Intent(this,Main::class.java))}
    private fun settings(){
        val field=EditText(this).apply{
            hint="Web 服务 Key";inputType=129;setSingleLine();importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
        }
        val dialog=AlertDialog.Builder(this).setTitle("高德 Web 服务").setMessage("填写 Web 服务 Key，不使用 JS Key。仅在此设备加密保存。")
            .setView(field).setPositiveButton("保存",null).setNegativeButton("取消",null)
            .setNeutralButton("清除"){_,_->vault.save("");if(mode=="more")more() else editor()}.create()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
        dialog.getButton(-1).setOnClickListener{
            val k=field.text.toString().trim()
            if(!Regex("[a-zA-Z0-9]{32}").matches(k))field.error="请检查 32 位 Web 服务 Key"
            else runCatching{vault.save(k)}.onSuccess{dialog.dismiss();if(mode=="more")more() else editor()}.onFailure{field.error="系统密钥库不可用"}
        }
    }
    private fun <T> async(text:String,job:()->T,search:Boolean=false,ok:(T)->Unit){

        if(search)searchBusy=true
        val g=++gen;message(text)
        thread{
            val r=runCatching(job)
            runOnUiThread{if(search)searchBusy=false;if(g==gen && !isDestroyed)r.onSuccess(ok).onFailure{message(it.short())}}
        }
    }
    private fun permit(action:()->Unit){
        if(checkSelfPermission(fine)==0){
            if(!gps.isProviderEnabled("gps"))message("请先开启手机定位") else action()
        }else{
            pending=action
            requestPermissions(arrayOf(fine,"android.permission.ACCESS_COARSE_LOCATION"),9)
        }
    }
    override fun onRequestPermissionsResult(c:Int,p:Array<out String>,r:IntArray){
        super.onRequestPermissionsResult(c,p,r)
        if(c==10){
            val run=afterNotice;afterNotice=null
            if(r.firstOrNull()!=0)message("通知未开启，后台码表不可见")
            run?.invoke();return
        }
        val f=pending;pending=null
        if(checkSelfPermission(fine)==0 && f!=null)permit(f) else message("请允许使用期间的精确位置")
    }
    private val target=PendingTarget<List<Place?>>()
    private var listening=false
    private var recent:Location?=null
    private var lastReading:Location?=null
    private var planBusy=false
    private var searchBusy=false
    private val listener=LocationListener{l->
        if(listening){
            lastReading=l;remember(l)
            if(l.fresh())recent=l
            updateGps()
        }
    }
    private fun stopGps(){
        endCoarse()
        h.removeCallbacks(countdown)
        h.removeCallbacks(idleStop)
        if(listening)gps.removeUpdates(listener)
        listening=false
    }
    private val idleStop=Runnable{
        if(mode=="dash" && Trip.live==null){
            stopGps()
            (screen as? Meter)?.gpsText="GPS 待机"
        }
    }
    private var rough:Location?=null
    private fun acceptRough(l:Location)=l.hasAccuracy() && usableApprox(clock()-l.elapsedRealtimeNanos/1000000,l.accuracy)
    private fun remember(l:Location){
        if(acceptRough(l) && (rough?.let{!acceptRough(it) || l.elapsedRealtimeNanos>=it.elapsedRealtimeNanos}!=false))rough=l
    }
    private var coarsePending=false
    private var waitStart=0L
    private var bar:ProgressBar?=null
    private var signal:TextView?=null
    private val countdown=object:Runnable{
        override fun run(){
            if(!active || target.item==null)return
            updateGps()
            if(target.item!=null && loadingSeconds(waitStart,clock())>0)h.postDelayed(this,200)
        }
    }
    private val fallback=Runnable{if(coarsePending)warm(true)}
    private val coarse=LocationListener{l->
        if(coarsePending && acceptRough(l)){
            remember(l)
            if(!listening)warm(true) else updateGps()
        }
    }
    private fun endCoarse(){
        h.removeCallbacks(fallback)
        if(coarsePending)gps.removeUpdates(coarse)
        coarsePending=false
    }
    private fun warm(force:Boolean=false){
        if(mode=="plan" && fields.none{it.gps} && target.item==null)return
        if(!active || mode !in listOf("dash","plan") || Ride.mode>=0 || (Trip.live!=null && mode=="dash"))return
        val panel=screen as? Meter
        if(checkSelfPermission(fine)!=0){panel?.gpsText="未授权精确定位";return}
        if(!gps.isProviderEnabled("gps")){panel?.gpsText="手机定位已关闭";return}
        h.removeCallbacks(idleStop)
        if(!listening || mode=="plan"){
            for(provider in listOf("network","gps"))runCatching{gps.getLastKnownLocation(provider)?.let{remember(it)}}
        }
        if(!coarsePending && gps.isProviderEnabled("network")){
            coarsePending=runCatching{gps.requestLocationUpdates("network",5000L,0f,coarse,Looper.getMainLooper())}.isSuccess
        }
        if(mode=="dash" && !force && !listening && coarsePending && rough?.let{acceptRough(it)}!=true){
            panel?.gpsText="正在获取大致位置"
            h.removeCallbacks(fallback);h.postDelayed(fallback,1500);return
        }
        h.removeCallbacks(fallback)
        if(!listening){
            listening=true
            try{
                gps.requestLocationUpdates("gps",1000L,0f,listener,Looper.getMainLooper())
                gps.getLastKnownLocation("gps")?.takeIf{it.fresh()}?.let{recent=it}
            }catch(e:SecurityException){stopGps();message("请允许精确定位");return}
        }
        if(mode=="dash")h.postDelayed(idleStop,90000)
        h.removeCallbacks(countdown)
        if(target.item!=null)countdown.run() else updateGps()
    }
    private fun updateGps(){
        val fix=recent?.takeIf{it.fresh()}
        val approx=rough?.takeIf{acceptRough(it)}
        val text=when{
            fix!=null->"GPS 已就绪 · ±${fix.accuracy.toInt()} 米"
            lastReading?.let{clock()-it.elapsedRealtimeNanos/1000000<8000 && it.hasAccuracy()}==true->"精度 ±${lastReading!!.accuracy.toInt()} 米 · 等待 35 米以内"
            approx!=null->"粗定位 · GPS 搜索中"
            else->"正在接收 GPS 信号"
        }
        (screen as? Meter)?.apply{gpsText=text;standby=fix}
        signal?.text=text
        if(target.item==null || !active)return
        val remaining=loadingSeconds(waitStart,clock())
        bar?.visibility=if(remaining>0 && fix==null)View.VISIBLE else View.GONE
        bar?.progress=(clock()-waitStart).toInt().coerceIn(0,5000)
        message(if(remaining>0)"精确定位中 · ${remaining} 秒\n$text" else "$text\n目的地已保留，定位成功后自动算路。")
        val stops=target.consume(canPlan(fix!=null,approx!=null,remaining))?:return
        val here=Place(if(fix==null)"大致起点" else "出发点",(fix?:approx!!).point().gcj())
        requestPlan(stops.map{it?:here},if(stops.first()==null)here else null)
    }
    private fun requestPlan(places:List<Place>,from:Place?){
        if(planBusy)return
        planBusy=true
        val g=gen
        bar?.visibility=View.GONE
        message(if(places.size==2)"正在规划骑行路线…" else "正在规划 ${places.size-1} 段骑行路线…")
        thread{
            val r=runCatching{Amap.itinerary(vault.key(),places.first().p,places.drop(1)){g!=gen}}
            runOnUiThread{
                planBusy=false
                if(g==gen && !isDestroyed)r.onSuccess{preview(it,from)}.onFailure{message(it.short())}
                else if(mode=="plan" && gen!=g && !isDestroyed && note.text=="请求处理中，请稍候")message("请重新规划路线")
            }
        }
    }
    private fun preview(t:Track,from:Place?){
        mode="preview";stopGps()
        page(if(t.dest==null)"GPX 路线" else "骑行方案")
        message("")
        if(t.dest!=null)itineraryFields(true)
        block(routeImage(if(t.dest==null)"" else vault.key(),unit!=1000.0){t.mapLine()},dp(245))
        label(km(t.sum.last()),29,mint)
        if(t.dest==null){
            label("本地 GPX  ·  ${t.pts.size} 个轨迹点")
            button("反向骑行"){preview(Track(t.pts.reversed()),null)}
        }else{
            val origin=when(from?.name){null->"手动起点  ·  ";"大致起点"->"大致起点  ·  ";else->""}
            label(origin+"高德地图  ·  ${t.cues.size-1} 条提示")
        }
        val hints=stack()
        box.addView(hints)
        var shown=0
        fun addHints(){
            val next=minOf(shown+40,t.cues.size)
            for(i in shown until next){
                val cue=t.cues[i]
                hints.addView(txt("${meters(t.sum[cue.i])}    ${cue.action}  ${cue.road}").apply{setPadding(0,dp(8),0,dp(8))})
            }
            shown=next
        }
        addHints()
        if(shown<t.cues.size)hints.addView(txt("展开更多提示",16,mint).apply{
            gravity=Gravity.CENTER
            setOnClickListener{
                hints.removeView(this);addHints()
                if(shown<t.cues.size)hints.addView(this,-1,dp(48))
            }
        },-1,dp(48))
        val scroll=box.parent as ScrollView
        (scroll.parent as ViewGroup).removeView(scroll)
        val column=stack().apply{setBackgroundColor(Color.BLACK)}
        column.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        val footer=stack().apply{setPadding(dp(16),0,dp(16),dp(30))}
        column.addView(footer,-1,-2)
        setContentView(column)
        val previous=box;box=footer
        button(if(Trip.live==null)"开始骑行" else "应用路线，继续骑行",true){start=from;begin(t)}
        box=previous
    }
    override fun onActivityResult(c:Int,r:Int,i:Intent?){
        super.onActivityResult(c,r,i)
        if(c==12 && r==RESULT_OK)i?.data?.let{uri->
            val files=selection;val full=includeTrack;val logs=labs
            async("正在写入…",{
                val out=contentResolver.openOutputStream(uri,"wt")?:throw Problem("无法写入")
                exportZip(out,files,logs,full)
            }){message("ZIP 已保存，可作为聊天附件发送")}
        }
        if(c==7 && r==RESULT_OK)i?.data?.let{u->async("导入中…",{readGpx(this,u)}){preview(it,null)}}
    }
    private var askedNotice=false
    private var afterNotice:(()->Unit)?=null
    private fun begin(t:Track?):Unit=permit{
        if(Build.VERSION.SDK_INT>=33 && !askedNotice && checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0){
            askedNotice=true
            afterNotice={begin(t)}
            requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"),10)
            return@permit
        }
        if(Trip.restoring || Trip.closing || Trip.live?.ending==true)return@permit
        if(Trip.live==null && java.io.File(filesDir,"active.state").exists()){
            Trip.resumeSaved(this);return@permit
        }
        val running=Trip.live
        if(running!=null){running.route(t);dash()}
        else if(Ride.mode<0){
            gen++;target.clear();Trip.pending=t
            Trip.origin=if(t?.dest!=null && start?.name!="大致起点")start else null
            startForegroundService(Intent(this,Trip::class.java))
            message("启动定位中…")
            h.postDelayed({if(active && Trip.live!=null)dash()},400)
        }
    }
    override fun onBackPressed(){
        when(mode){
            "dash"->moveTaskToBack(true)
            "about","protection"->more()
            "preview"->editor()
            "detail","history"->super.onBackPressed()
            else->dash()
        }
    }
    private fun dash(resume:Boolean=true){
        mode="dash";demo=false
        gen++;target.clear();(screen as? Meter)?.compass?.stop()
        val ride=Trip.live
        currentRide=ride
        if(resume && !finishPending)ride?.resumeRide()
        val v=Meter(this,false,palette)
        if(Build.VERSION.SDK_INT>=35)v.requestedFrameRate=1f
        val root=LinearLayout(this).apply{orientation=1;setBackgroundColor(Color.BLACK);setPadding(dp(16),dp(36),dp(16),dp(26))}
        fun control(t:String,icon:String,bright:Boolean=false,action:()->Unit)=LinearLayout(this).apply{
            gravity=Gravity.CENTER
            val ink=if(bright && !palette.night)Color.BLACK else mint
            if(bright)background=android.graphics.drawable.GradientDrawable().apply{
                if(palette.night){setColor(Color.BLACK);setStroke(dp(1),palette.secondary)}else setColor(mint)
                cornerRadius=dp(30).toFloat()
            }
            addView(hero(icon,ink,if(bright)23 else 20))
            addView(txt(t,18,ink).apply{setPadding(dp(7),0,0,0);if(bright)typeface=Typeface.DEFAULT_BOLD})
            setOnClickListener{if(!Trip.restoring && !Trip.closing)action()}
        }
        val addDestination=control(tr("添加目的地","Destination"),"plus"){menu()}
        addDestination.visibility=if(ride?.engine==null)View.VISIBLE else View.GONE
        destinationControl=addDestination
        root.addView(addDestination,LinearLayout.LayoutParams(-1,dp(49)))
        root.addView(v,LinearLayout.LayoutParams(-1,0,1f))
        if(ride==null)root.addView(control(tr("开始骑行","Start ride"),"play",true){
            if(Ride.mode>=0)lab() else begin(null)
        },LinearLayout.LayoutParams(-1,dp(58)))
        v.setOnLongClickListener{manage();true}
        screen=v;setContentView(root)
        if(active)v.compass.start()
        window.decorView.keepScreenOn=ride!=null
        window.insetsController?.hide(WindowInsets.Type.systemBars())
        if(ride!=null)stopGps() else warm()
        h.removeCallbacks(tick);if(active)h.post(tick)
    }
    private var pauseDialog:Dialog?=null
    private var currentRide:Trip?=null
    private fun hero(name:String,color:Int,size:Int):ImageView{
        val id=resources.getIdentifier("hero_"+name,"drawable",packageName)
        return ImageView(this).apply{
            setImageResource(id);setColorFilter(color)
            layoutParams=LinearLayout.LayoutParams(dp(size),dp(size))
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    }
    private fun manage(){
        stopGps()
        val t=Trip.live
        if(t==null){more();return}
        if(t.ending || pauseDialog?.isShowing==true)return
        t.pause()
        if(t.ending)return
        val d=Dialog(this)
        pauseDialog=d
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val content=stack().apply{
            setPadding(dp(22),dp(23),dp(22),dp(17))
            background=android.graphics.drawable.GradientDrawable().apply{
                setColor(palette.surface);cornerRadius=dp(25).toFloat()
            }
        }
        content.addView(txt(tr("骑行已暂停","Ride paused"),23))
        content.addView(txt(seconds(t.elapsed)+"    ·    "+km(t.distance),15,gray))
        val actions=LinearLayout(this)
        fun circle(icon:String,title:String,color:Int,hold:Boolean,run:()->Unit){
            val column=stack().apply{gravity=Gravity.CENTER_HORIZONTAL}
            val key=hero(icon,palette.main,78).apply{
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_YES
                contentDescription=title
                setPadding(dp(17),dp(17),dp(17),dp(17))
                background=android.graphics.drawable.GradientDrawable().apply{
                    shape=android.graphics.drawable.GradientDrawable.OVAL
                    if(palette.night){setColor(palette.button);setStroke(dp(1),palette.main)}else setColor(color)
                }
                if(hold){
                    setOnLongClickListener{run();true}
                    setOnClickListener{Toast.makeText(this@Home,title,Toast.LENGTH_SHORT).show()}
                }else setOnClickListener{run()}
            }
            column.addView(key)
            column.addView(txt(title,15).apply{gravity=Gravity.CENTER_HORIZONTAL;setPadding(0,dp(9),0,0)})
            actions.addView(column,LinearLayout.LayoutParams(0,-2,1f))
        }
        circle("play",tr("继续","Resume"),Color.rgb(40,178,74),false){d.dismiss();dash()}
        circle("stop",tr("长按结束","Hold to finish"),Color.rgb(247,98,29),true){
            finishPending=true;d.dismiss();t.finishRide()
        }
        content.addView(actions,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(26);bottomMargin=dp(23)})
        fun row(name:String,text:String,click:()->Unit){
            content.addView(View(this).apply{setBackgroundColor(palette.divider)},-1,dp(1))
            val r=LinearLayout(this).apply{
                gravity=Gravity.CENTER_VERTICAL;addView(hero(name,mint,22))
                addView(txt(text,16).apply{setPadding(dp(13),0,0,0)},LinearLayout.LayoutParams(0,-2,1f))
                addView(hero("chevron_right",gray,17))
                setOnClickListener{click()}
            }
            content.addView(r,-1,dp(50))
        }
        content.addView(View(this).apply{setBackgroundColor(palette.divider)},-1,dp(1))
        content.addView(toggle(tr("静音","Mute"),"speaker_x_mark",t.muted){checked->
            if(checked!=t.muted)t.toggleMute()
        },-1,dp(50))
        content.addView(View(this).apply{setBackgroundColor(palette.divider)},-1,dp(1))
        content.addView(nightSwitch{
            // Redraw with the new colors without resuming the timer or GPS.
            d.dismiss()
            dash(false)
        },-1,dp(50))
        t.engine?.let{e->
            row("map",tr("查看路线","View route")){
                val pos=t.last?.takeIf{it.hasAccuracy() && it.accuracy<=35}?.point()
                val panel=stack().apply{
                    setPadding(dp(12),dp(14),dp(12),dp(12))
                    addView(txt(if(pos==null)"暂无可靠定位" else "蓝点 · 暂停前的位置",14,gray))
                    addView(routeImage(if(e.track.dest==null)"" else vault.key(),unit!=1000.0){e.track.mapLine(pos)},-1,dp(255))
                }
                AlertDialog.Builder(this).setTitle(tr("当前路线","Route")).setView(panel)
                    .setPositiveButton(tr("关闭","Close"),null).show()
            }
        }
        if(t.engine!=null)row("x_mark",tr("结束导航","End navigation")){t.route(null);d.dismiss();manage()}
        row("cog_6_tooth",tr("软件设置","Settings")){d.dismiss();more()}
        d.setContentView(ScrollView(this).apply{addView(content)})
        d.setOnCancelListener{if(active && !t.ending)dash()}
        d.setCanceledOnTouchOutside(true)
        d.window?.apply{
            setBackgroundDrawableResource(android.R.color.transparent)
            setDimAmount(0.78f)
            setLayout(minOf(resources.displayMetrics.widthPixels-dp(38),dp(375)),-2)
        }
        d.show()
    }
    private var voiceEngine:android.speech.tts.TextToSpeech?=null
    private var probe:VoiceProbe?=null
    private fun voices(){
        probe?.stop();probe=null;voiceEngine?.shutdown()
        message("读取离线音色…")
        voiceEngine=android.speech.tts.TextToSpeech(this){code->
            if(mode!="more" || isDestroyed || !active)return@TextToSpeech
            val engine=voiceEngine?:return@TextToSpeech
            val list=if(code==0)engine.localChinese() else emptyList()
            if(list.isEmpty()){message("未发现已安装的离线中文音色");return@TextToSpeech}
            message("")
            val d=Dialog(this)
            d.requestWindowFeature(Window.FEATURE_NO_TITLE)
            val content=stack().apply{
                setPadding(dp(19),dp(18),dp(19),dp(16))
                background=android.graphics.drawable.GradientDrawable().apply{
                    setColor(palette.surface);cornerRadius=dp(23).toFloat()
                }
            }
            content.addView(txt("离线中文音色",22))
            val provider=engine.engines.firstOrNull{it.name==engine.defaultEngine}?.label?:engine.defaultEngine
            content.addView(txt(provider,13,gray))
            val duplicates=list.size in 2..6 && list.map{it.name}.distinct().size<list.size
            val captions=mutableListOf<TextView>()
            val selected=pref.getString("voice","")
            for((i,v) in list.withIndex()){
                content.addView(View(this).apply{setBackgroundColor(palette.divider)},-1,dp(1))
                val opt=stack()
                opt.setPadding(0,dp(7),0,dp(8))
                opt.addView(txt("${i+1}   ${v.description()}",16,palette.main))
                val summary="${v.locale.toLanguageTag()} · ${v.name} · 品质 ${v.quality} · 延时等级 ${v.latency}"
                val meta=txt(summary,12,gray)
                opt.addView(meta)
                val cap=txt(if(duplicates)"对比中…" else "",13,mint)
                captions.add(cap)
                val row=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL}
                row.addView(cap,LinearLayout.LayoutParams(0,-2,1f))
                fun option(s:String,action:()->Unit){
                    val b=txt(s,15,mint).apply{gravity=Gravity.CENTER;setOnClickListener{action()}}
                    row.addView(b,dp(61),dp(42))
                }
                option("试听"){
                    probe?.stop();probe=null
                    if(engine.setVoice(v)==0)engine.speak(DEMO_LINE,0,null,"preview") else cap.text="不可用"
                }
                option(if(v.identity==selected)"已选" else "使用"){
                    probe?.stop();probe=null
                    if(engine.setVoice(v)==0){
                        pref.edit().putString("voice",v.identity).apply()
                        Trip.live?.voice(v.identity);d.dismiss();message("已选择 ${i+1} 号 · ${v.description()}")
                    }else cap.text="不可用"
                }
                opt.addView(row);content.addView(opt)
                if(v.features.orEmpty().isNotEmpty())opt.addView(txt(v.features.orEmpty().sorted().joinToString(" · ").take(120),12,gray))
            }
            if(duplicates)content.addView(txt("引擎返回同名条目，按同一句话比对合成结果。",13,gray))
            d.setContentView(ScrollView(this).apply{addView(content)})
            d.window?.apply{setBackgroundDrawableResource(android.R.color.transparent);setLayout(minOf(resources.displayMetrics.widthPixels-dp(26),dp(400)),-2)}
            d.setOnDismissListener{probe?.stop();probe=null;engine.stop()}
            d.show()
            if(duplicates){
                probe=VoiceProbe(engine,list,cacheDir){i,text->captions[i].text=text}
                probe?.start()
            }
        }
    }
    private fun toggle(title:String,iconName:String,on:Boolean,change:(Boolean)->Unit)=Switch(this).apply{
        text=title;textSize=16f;setTextColor(palette.main)
        gravity=Gravity.CENTER_VERTICAL
        val icon=getDrawable(resources.getIdentifier("hero_"+iconName,"drawable",packageName))!!.mutate()
        icon.setTint(mint);icon.setBounds(0,0,dp(22),dp(22))
        setCompoundDrawablesRelative(icon,null,null,null)
        compoundDrawablePadding=dp(13)
        val states=arrayOf(intArrayOf(android.R.attr.state_checked),intArrayOf())
        thumbTintList=android.content.res.ColorStateList(states,intArrayOf(mint,if(palette.night)palette.tick else Color.LTGRAY))
        val track=if(palette.night)intArrayOf(palette.divider,palette.arc) else intArrayOf(Color.rgb(73,126,57),Color.rgb(72,80,81))
        trackTintList=android.content.res.ColorStateList(states,track)
        isChecked=on
        setOnCheckedChangeListener{_,checked->change(checked)}
    }
    private fun nightSwitch(redraw:()->Unit)=toggle(tr("暗光模式","Night mode"),"moon",palette.night){
        setNight(it);redraw()
    }
    private fun more(){
        mode="more";page(tr("软件设置","Settings"))
        message("")
        button(if(pref.getBoolean("miles",false))tr("单位 · mi或mph","Units · mi or mph") else tr("单位 · km或km/h","Units · km or km/h")){
            pref.edit().putBoolean("miles",!pref.getBoolean("miles",false)).apply();more()
        }
        button("语言 / Language · "+tr("中文","English")){pref.edit().putBoolean("english",!en).apply();more()}
        val night=nightSwitch{more()}.apply{
            setPadding(dp(18),0,dp(18),0)
            background=android.graphics.drawable.GradientDrawable().apply{
                setColor(palette.button);cornerRadius=dp(14).toFloat()
            }
        }
        box.addView(night,LinearLayout.LayoutParams(-1,dp(52)).apply{topMargin=dp(9)})
        button(tr("选择播报音色","Chinese offline voice")){voices()}
        button(tr("高德 Web 服务 Key","AMap Web Key")){settings()}
        button(tr("骑行记录与导出","History & export")){history()}
        button(tr("后台定位与传感器","Background & sensors")){protection()}
        button(tr("关于黑骑","About BlackBike")){about()}
    }
    private fun protection(){
        mode="protection";page(tr("后台定位与传感器","Background & sensors"));message("")
        val state=runCatching{backgroundState()}.getOrNull()
        val pressure=getSystemService(android.hardware.SensorManager::class.java)
            ?.getDefaultSensor(android.hardware.Sensor.TYPE_PRESSURE)
        label(tr("气压计","Barometer")+"  ·  "+(pressure?.name ?: tr("系统未提供","Unavailable")),17,palette.main)
        if(state!=null){
            label(tr("后台活动限制","Background restriction")+"  ·  "+
                if(state.restricted)tr("受限","Restricted") else tr("系统未报告限制","None reported"))
            label(tr("电池优化","Battery optimization")+"  ·  "+
                if(state.exempt)tr("已豁免","Exempt") else tr("未豁免","Not exempt"))
            label(tr("省电模式","Power saver")+"  ·  "+if(state.saver)tr("已开启","On") else tr("已关闭","Off"))
        }
        label(tr("荣耀手机可在「应用启动管理」中为黑骑允许后台活动。如熄屏后仍断轨，可再检查电池优化。","On HONOR, allow background activity under App launch. If gaps persist, check battery optimization."))
        fun open(i:Intent){runCatching{startActivity(i)}.onFailure{message(tr("请从系统设置打开","Open from system settings"))}}
        button(tr("应用信息","App info")){open(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:$packageName")))}
        button(tr("电池优化设置","Battery optimization settings")){open(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))}
    }
    private fun about(){
        mode="about";page(tr("关于黑骑","About BlackBike"));message("")
        val info=packageManager.getPackageInfo(packageName,0)
        val header=LinearLayout(this).apply{
            gravity=Gravity.CENTER_VERTICAL
            addView(ImageView(this@Home).apply{setImageDrawable(applicationInfo.loadIcon(packageManager))},dp(64),dp(64))
            addView(stack().apply{
                setPadding(dp(16),0,0,0)
                addView(txt("BlackBike",22))
                addView(txt("v${info.versionName}  ·  doupoa",15,gray))
            })
        }
        header.setOnLongClickListener{
            if(Trip.live==null)lab() else message("请先结束骑行，避免同时开启两个定位服务")
            true
        }
        block(header)
        label(tr("骑行码表、GPX 跟骑与语音导航","Cycling computer, GPX routes and voice navigation"))
        fun section(title:String,body:String){
            block(stack().apply{
                addView(txt(title,17,mint))
                addView(txt(body,14,gray).apply{setLineSpacing(dp(3).toFloat(),1f)})
            })
        }
        section(tr("数据与隐私","Data and privacy"),tr(
            "骑行记录保存在本机，高德 Key 在本机加密保存。导出的完整轨迹包含位置和时间，请谨慎分享。",
            "Rides stay on this device. The AMap key is encrypted locally. Full track exports include locations and timestamps."
        ))
        section(tr("地图与语音","Maps and speech"),tr(
            "使用高德 Web 服务时，搜索会发送关键词，分段规划会发送每段起终点，加载底图会发送地图中心与缩放级别。导航播报使用系统离线中文音色。",
            "AMap receives search terms, leg endpoints, or a map center and zoom level. Voice guidance uses offline Chinese speech from Android."
        ))
        label(tr("开源组件与许可","Open source licenses"),18,palette.main)
        fun license(name:String,file:String){
            button(name){
                val terms=assets.open(file).bufferedReader().use{it.readText()}
                val body=txt(terms,13,palette.main).apply{setPadding(dp(20),dp(12),dp(20),dp(12));setTextIsSelectable(true)}
                AlertDialog.Builder(this).setTitle(name).setView(ScrollView(this).apply{addView(body)})
                    .setPositiveButton(tr("关闭","Close"),null).show()
            }
        }
        license("Kotlin stdlib ${KotlinVersion.CURRENT} · Apache 2.0","Apache-2.0.txt")
        license("Heroicons 2.2.0 · MIT","Heroicons-LICENSE.txt")
    }
    private var selection=listOf<java.io.File>()
    private var labs=listOf<java.io.File>()
    private var includeTrack=false
    private fun export(files:List<java.io.File>,full:Boolean,all:Boolean=false){
        selection=files;includeTrack=full
        labs=if(all)(getExternalFilesDir(null)?:filesDir).listFiles().orEmpty().filter{it.name.startsWith("ride-") && it.extension=="csv"} else emptyList()
        if(files.isEmpty() && labs.isEmpty()){message("还没有可导出的记录");return}
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/zip").putExtra(Intent.EXTRA_TITLE,if(full)"BlackBike-tracks.zip" else "BlackBike-diagnostic.zip"),12)
    }
    private fun history(){
        if(mode=="dash")mode="recordsAway"
        startActivity(Intent(this,Records::class.java))
    }
    private fun block(child:View,height:Int=-2){
        val frame=LinearLayout(this).apply{
            orientation=1;setPadding(dp(14),dp(13),dp(14),dp(13))
            background=android.graphics.drawable.GradientDrawable().apply{
                cornerRadius=dp(16).toFloat();setColor(if(palette.night)palette.surface else Color.rgb(12,16,16));setStroke(dp(1),palette.divider)
            }
            addView(child,LinearLayout.LayoutParams(-1,height))
        }
        box.addView(frame,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(12)})
    }
    private fun txt(t:String,size:Int=15,col:Int=palette.main)=TextView(this).apply{
        text=t;textSize=size.toFloat();setTextColor(col);setPadding(0,dp(3),0,dp(3))
        if(size>=19)typeface=Typeface.DEFAULT_BOLD
    }
    private fun stack()=LinearLayout(this).apply{orientation=1}
    private val unit get()=if(pref.getBoolean("miles",false))1609.344 else 1000.0
    private val u get()=if(unit==1000.0)"km" else "mi"
    private fun km(d:Double)="%.2f $u".format(d/unit)
    private fun speed(d:Double,t:Long)="%.1f $u/h".format(d*3600/unit/maxOf(1L,t))
    private data class Entry(val file:java.io.File,val date:java.time.LocalDateTime,val end:Sample)
    private fun showHistory(){
        mode="history";page("")
        var files=filesDir.listFiles().orEmpty().filter{it.name.startsWith("trip-") && it.extension=="csv" && it!=Trip.live?.file}.sortedByDescending{it.name}
        val header=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL}
        header.addView(txt("骑行记录",26),LinearLayout.LayoutParams(0,-2,1f))
        header.addView(txt("导出",16,mint).apply{
            gravity=Gravity.CENTER;setOnClickListener{
                if(note.visibility!=View.GONE && note.text=="读取中…")return@setOnClickListener
                AlertDialog.Builder(this@Home).setTitle("导出全部记录")
                    .setItems(arrayOf("诊断与功耗 CSV · 不含坐标","GPX + CSV · 含位置与时间")){_,i->export(files,i==1,true)}.show()
            }
        },dp(58),dp(48))
        box.addView(header,0)
        val tabs=LinearLayout(this);box.addView(tabs)
        val results=stack();box.addView(results)
        async("读取中…",{
            files.mapNotNull{file->
                val stamp=file.nameWithoutExtension.removePrefix("trip-").toLongOrNull()?:return@mapNotNull null
                val last=file.lastSample()?:return@mapNotNull null
                if(!qualifies(last.distance,last.sec))return@mapNotNull null
                Entry(file,java.time.Instant.ofEpochMilli(stamp).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime(),last)
            }
        }){all->
            files=all.map{it.file}
            note.visibility=View.GONE
            fun display(period:Int){
                results.removeAllViews()
                val now=java.time.LocalDate.now()
                val list=all.filter{r->when(period){
                    1->r.date.toLocalDate()>=now.minusDays(now.dayOfWeek.value-1L)
                    2->r.date.month==now.month && r.date.year==now.year
                    3->r.date.year==now.year
                    else->true
                }}
                for(i in 0 until tabs.childCount){
                    val v=tabs.getChildAt(i) as TextView
                    v.setTextColor(if(i==period)Color.BLACK else gray)
                    v.background=android.graphics.drawable.GradientDrawable().apply{cornerRadius=dp(18).toFloat();setColor(if(i==period)mint else Color.TRANSPARENT)}
                }
                val total=list.sumOf{it.end.distance};val time=list.sumOf{it.end.sec}
                val stats=LinearLayout(this)
                listOf("%.2f".format(total/unit) to u,"%.2f".format(time/3600.0) to "小时","%.1f".format(total*3600/unit/maxOf(1L,time)) to "均速 $u/h",list.size.toString() to "次数").forEach{(n,k)->
                    val col=stack();col.gravity=Gravity.CENTER_HORIZONTAL
                    col.addView(txt(n,21));col.addView(txt(k,12,gray))
                    stats.addView(col,LinearLayout.LayoutParams(0,-2,1f))
                }
                results.addView(stats,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(20);bottomMargin=dp(12)})
                if(list.isEmpty())results.addView(txt("暂无骑行记录",16,gray))
                val parent=box;box=results
                list.groupBy{"${it.date.year} 年 ${it.date.monthValue} 月"}.entries.forEachIndexed{index,(month,rides)->
                    val card=stack();val rows=stack()
                    val title=txt(month,19)
                    val summary=txt("${km(rides.sumOf{it.end.distance})}    ${seconds(rides.sumOf{it.end.sec})}    ${rides.size} 次",14,gray)
                    fun show(open:Boolean){
                        title.text=month+if(open)"    −" else "    ＋"
                        rows.visibility=if(open)View.VISIBLE else View.GONE
                    }
                    show(index==0)
                    for(view in listOf(title,summary)){card.addView(view);view.setOnClickListener{show(rows.visibility!=View.VISIBLE)}}
                    rides.forEach{r->
                        val date=r.date.format(java.time.format.DateTimeFormatter.ofPattern("MM/dd   HH:mm"))
                        val item=stack();item.setPadding(0,dp(11),0,dp(8))
                        rows.addView(View(this).apply{setBackgroundColor(palette.divider)},-1,dp(1))
                        item.addView(txt("${km(r.end.distance)}     $date    ›",18,mint))
                        item.addView(txt(seconds(r.end.sec)+"     "+speed(r.end.distance,r.end.sec)+if(r.end.event=="end")"" else "  未完成",14,gray))
                        item.setOnClickListener{startActivity(Intent(this,Details::class.java).putExtra("file",r.file.name))}
                        rows.addView(item)
                    }
                    card.addView(rows);block(card)
                }
                box=parent
            }
            listOf("全部","本周","本月","今年").forEachIndexed{i,t->
                tabs.addView(txt(t,15).apply{gravity=Gravity.CENTER;setOnClickListener{display(i)}},LinearLayout.LayoutParams(0,dp(38),1f))
            }
            display(0)
        }
    }
    private fun detail(f:java.io.File){
        mode="detail";page("骑行详情")
        async("读取轨迹…",{f.samples().filteredElevation()}){data->
            val last=data.lastOrNull()
            if(last==null){message("记录为空");return@async}
            message(java.text.SimpleDateFormat("yyyy/MM/dd   HH:mm").format(java.util.Date(data.first().time))+"     "+km(last.distance)+"     "+seconds(last.sec))
            val gaps=data.gaps()
            if(gaps.isNotEmpty())label("定位间断 ${gaps.size} 次  ·  约 ${(gaps.sumOf{it.ms}+500)/1000} 秒",14,mint)
            val pts=data.filter{it.lat!=null && it.lon!=null}
            fun chart(title:String,points:List<Pair<Double,Double>>,timed:Boolean=true){
                val card=stack();card.addView(txt(title,16,mint))
                if(points.size>=2)card.addView(Plot(this,points,palette,timed),-1,dp(144)) else card.addView(txt("数据不足",14,gray))
                block(card)
            }
            if(pts.size>=2){
                block(routeImage(vault.key(),unit!=1000.0){historyLine(data)},dp(255))
                chart("速度  ·  $u/h",pts.map{it.sec.toDouble() to it.speed*3600/unit})
                chart("GPS 高度  ·  "+if(unit==1000.0)"m" else "ft",pts.mapNotNull{s->s.altitude?.let{s.sec.toDouble() to it*(if(unit==1000.0)1.0 else 3.28084)}})
                chart("坡度  ·  %",data.grades(),false)
            }else label("有效定位点不足")
            val split=stack()
            fun row(a:String,b:String,c:String,color:Int){
                val r=LinearLayout(this)
                listOf(a,b,c).forEachIndexed{i,v->r.addView(txt(v,14,color).apply{if(i>0)gravity=Gravity.END},LinearLayout.LayoutParams(0,-2,1f))}
                split.addView(r)
            }
            row("分段","用时","累计",mint)
            var boundary=unit;var previous=0L
            for(s in pts)while(s.distance>=boundary){
                row("%.0f $u".format(boundary/unit),seconds(s.sec-previous),seconds(s.sec),palette.main)
                previous=s.sec;boundary+=unit
            }
            if(last.distance>boundary-unit)row(km(last.distance+unit-boundary),seconds(last.sec-previous),seconds(last.sec),palette.main)
            row("总耗时","",seconds(last.sec),mint)
            block(split)
            button("导出本次 GPX + CSV"){export(listOf(f),true)}
        }
    }

}
class Records:Home()
class Details:Home()
class Meter(ctx:Context,val demo:Boolean,private val palette:Palette):View(ctx){
    private val heightReader=MeterHeight(ctx.applicationContext)
    var standby:Location?=null
    var gpsText="正在准备定位"
    val compass=Compass(ctx)
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply{textAlign=Paint.Align.CENTER}
    private val green=palette.accent
    private val gray=palette.secondary
    override fun onDraw(c:Canvas){
        c.drawColor(Color.BLACK)
        val scale=minOf(width/360f,height/740f)
        c.translate(width/2f,(height-740*scale)/2);c.scale(scale,scale)
        fun line(text:String,y:Int,size:Int,col:Int=palette.main,x:Int=0,max:Int=328){
            pen.color=col;pen.textSize=size.toFloat();pen.isFakeBoldText=size>=26
            val w=pen.measureText(text)
            if(w>max)pen.textSize*=max/w
            c.drawText(text,x.toFloat(),y.toFloat(),pen)
        }
        val trip=Trip.live
        val prefs=context.getSharedPreferences("local",0)
        val eng=prefs.getBoolean("english",false)
        val miles=prefs.getBoolean("miles",false)
        val factor=if(miles)0.621371 else 1.0
        val speedUnit=if(miles)"mph" else "km/h"
        fun dist(m:Double)=if(miles)"%.2f mi".format(m/1609.344) else meters(m)
        val fix=(if(trip==null)standby else trip.last)?.takeIf{it.fresh()}
        val e=trip?.engine
        val ok=demo || fix!=null && e!=null && e.matched && e.misses==0
        val turn=if(demo)"右转" else e?.next?.action.orEmpty()
        val bearing=if(demo)25.0 else if(fix!=null)trip?.gpsBearing else null
        val heading=bearing ?: compass.magnetic?.let{(it+(trip?.declination?:0.0)+360)%360}
        val target=if(demo)35.0 else if(ok)e?.forwardBearing() else null
        val delta=if(heading!=null && target!=null)angleDelta(target,heading) else null
        val warn=delta!=null && (trip?.direction?.warning==true && bearing!=null || bearing==null && kotlin.math.abs(delta)>=65 && (e?.gap?:0.0)>32)
        val amber=palette.warning
        val direction=when{heading==null->"罗盘待校准";else->(if(bearing!=null)"航向 " else if(trip?.declination==null)"磁北 " else "朝向 ")+compassName(heading)}

        val info=when{
            delta==null->if(compass.low && heading==null)"远离磁吸支架" else "手机顶部朝前"
            kotlin.math.abs(delta)>=145->if(bearing==null)"朝向相反" else "可能逆向"
            kotlin.math.abs(delta)<15->"方向一致"
            else->"路线偏"+(if(delta>0)"右" else "左")+kotlin.math.abs(delta).toInt()+"°"
        }

        val close=demo || ok && e!=null && e.gap<200
        val sp=if(demo)"23.6" else speedText(fix?.let{if(it.hasSpeed())it.speed*3.6*factor else 0.0})
        val nav=demo || e!=null
        fun rule(x:Float,y:Float,x2:Float,y2:Float){
            pen.color=palette.divider;pen.strokeWidth=1f;c.drawLine(x,y,x2,y2,pen)
        }
        val gps=when{demo->"模拟";trip==null->gpsText;trip.failed->"存储失败";fix==null->"GPS 搜索中";else->"GPS ±${fix.accuracy.toInt()} m"}
        line(gps,27,15,green,-85,158)
        val header=if(nav)info else java.text.SimpleDateFormat("HH:mm",Locale.US).format(java.util.Date())
        line(header,27,16,if(warn)amber else palette.main,86,164)
        rule(-171f,48f,171f,48f)
        val elevation=heightReader.read(fix)?.label(miles,eng)?:((if(eng)"Alt" else "海拔")+" -- "+if(miles)"ft" else "m")
        val baseline=if(nav)82 else 98
        line(direction,baseline,if(heading==null)18 else 22,palette.main,-86,155)
        rule(0f,baseline-21f,0f,baseline+4f)
        line(elevation,baseline,22,palette.main,86,155)
        if(!nav){
            if(heading!=null){
                for(tick in headingTicks(heading)){
                    val theta=Math.toRadians(tick.offset)
                    val r=if(tick.degree%15==0)181 else 173
                    val x=kotlin.math.sin(theta);val y=kotlin.math.cos(theta)
                    pen.color=if(tick.degree%45==0)green else if(tick.degree%15==0)palette.main else palette.tick
                    pen.strokeWidth=if(tick.degree%15==0)2f else 1f
                    c.drawLine((164*x).toFloat(),(354-164*y).toFloat(),(r*x).toFloat(),(354-r*y).toFloat(),pen)
                    if(tick.degree%15==0 && kotlin.math.abs(tick.offset)<=54){
                        val cardinal=tick.degree%45==0
                        val label=if(cardinal)cardinals[tick.degree/45] else tick.degree.toString()
                        line(label,(359-204*y).toInt(),if(cardinal)17 else 13,if(cardinal)green else gray,(204*x).toInt(),31)
                    }
                }
            }
            pen.color=green
            c.drawPath(Path().apply{moveTo(0f,179f);lineTo(-6f,165f);lineTo(6f,165f);close()},pen)
            val arc=RectF(-158f,196f,158f,512f)
            pen.style=Paint.Style.STROKE;pen.strokeWidth=5f;pen.color=palette.arc
            c.drawArc(arc,196f,148f,false,pen)
            pen.color=green
            c.drawArc(arc,196f,148f*((fix?.speed?:0f)*3.6f/45f).coerceIn(0f,1f),false,pen)
            pen.style=Paint.Style.FILL
        }
        when{
            !nav->Unit
            !demo && fix==null->line("等待 GPS 校正路线",205,24)
            !ok->{
                line(if(e!!.misses>=4)"偏离路线" else "正在匹配路线",175,32,if(palette.night)amber else Color.YELLOW)
                if(e.error.isFinite())line("距路线 "+dist(e.error),220,19)
            }
            !demo && e?.arrived==true->line("已到达终点附近",190,32,green)
            warn && bearing!=null->{
                line("核对方向",169,36,amber)
                line(info,228,28,palette.main)
                line("请停车后查看路线",270,16,gray)
            }
            else->{
                val arrow=when{
                    turn.contains("头") || turn.contains("折返")->"↶"
                    turn.contains("左")->if(turn.contains("靠") || turn.contains("前"))"↖" else "↰"
                    turn.contains("右")->if(turn.contains("靠") || turn.contains("前"))"↗" else "↱"
                    turn=="终点"->"◎"
                    else->"↑"
                }
                line(if(close)arrow else "↑",if(close)198 else 171,if(close)108 else 80,green)
                line(if(demo)"120 米" else dist(e!!.gap),if(close)263 else 215,if(close)54 else 40)
                line((if(close)"" else "之后  ")+turn+"  "+(if(demo)"滨河路" else e!!.next.road.take(13)),if(close)306 else 260,21)
            }
        }
        line(sp,if(nav)416 else 373,if(nav)94 else 125)
        line(speedUnit,if(nav)448 else 420,20,green)
        for(y in listOf(470f,568f,666f))rule(-171f,y,171f,y)
        rule(0f,470f,0f,666f)
        fun pair(x:Int,v:String,k:String,y:Int){
            line(v,y,31,palette.main,x,155);line(k,y+29,15,gray,x)
        }
        pair(-84,if(demo)"16.82" else "%.2f".format((trip?.distance?:0.0)*factor/1000),(if(eng)"Distance " else "里程 ")+(if(miles)"mi" else "km"),523)
        pair(84,if(demo)"00:48:16" else seconds(trip?.elapsed?:0),if(eng)"Time" else "骑行时长",523)
        pair(-84,if(demo)"20.9" else "%.1f".format((trip?.avg?:0.0)*factor),if(eng)"Avg $speedUnit" else "移动均速 $speedUnit",615)
        if(e!=null || demo)pair(84,if(demo)"6.28 km" else if(ok && e!=null)dist(e.left) else "—",if(eng)"Remaining" else "路线剩余",615)
        else pair(84,seconds(trip?.moving?.toLong()?:0),if(eng)"Moving" else "移动时长",615)
        line(if(demo)"轻触返回" else trip?.status.orEmpty().ifEmpty{if(e?.track?.dest!=null)"高德地图  ·  长按管理骑行" else if(e!=null)"GPX 估算  ·  长按管理骑行" else if(trip==null){if(eng)"Hold for settings" else "长按进入软件设置"}else if(eng)"Hold for controls" else "长按管理骑行"},703,14,gray)
    }
}
