package com.totomaro.editor

import android.app.*
import android.Manifest
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.provider.MediaStore
import android.os.*
import android.content.*
import android.graphics.*
import android.media.*
import android.net.Uri
import android.provider.DocumentsContract as D
import android.view.*
import android.widget.*
import android.text.*
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.*

class MainActivity : Activity() {
 data class Rec(val uri:Uri,val name:String,val date:Long,val size:Long)
 data class Cut(val a:Long,val b:Long)
 val teal=Color.rgb(188,112,148); val blush=0xfffbe3ee.toInt(); val ink=0xff755468.toInt(); var mark:Long?=null; val peach=Color.rgb(239,173,101)
 val handler=Handler(Looper.getMainLooper()); val worker=java.util.concurrent.Executors.newSingleThreadExecutor()
 lateinit var root:LinearLayout; var folder:Uri?=null; var records=listOf<Rec>(); var selected:Rec?=null
 var pendingSeek:Long?=null; var queuedSeek:Long?=null; var startAfterSeek=false; var player:MediaPlayer?=null; var duration=0L; var speed=1f; var cuts=listOf<Cut>(); val undo=mutableListOf<List<Cut>>(); val redo=mutableListOf<List<Cut>>()
 var wave:Wave?=null; var peaks=FloatArray(0); var time:TextView?=null; var play:Button?=null; var cutList:TextView?=null; var preview:Rec?=null; var seek:SeekBar?=null; var search=""; var listPosition=0; var list:ListView?=null; var generation=0; var saving=false
 var active=false; var adapterRef:BaseAdapter?=null; var cutRows:LinearLayout?=null; var summary:TextView?=null; var filtered=listOf<Rec>(); var forceSaf=false
 data class Session(val cuts:List<Cut>,val undo:List<List<Cut>>,val redo:List<List<Cut>>,val pos:Long)
 val sessions=mutableMapOf<String,Session>(); val pending=mutableMapOf<String,Rec>()
 fun key(r:Rec)="${folder}|${r.name}|${r.size}|${r.date/1000}"
 fun remember(){selected?.let{sessions[key(it)]=Session(cuts.toList(),undo.toList(),redo.toList(),pos())}}
 val refreshTask=Runnable{if(active&&!saving&&!forceSaf)refresh(false,false)}
 val observer=object:ContentObserver(handler){override fun onChange(selfChange:Boolean){handler.removeCallbacks(refreshTask);handler.postDelayed(refreshTask,350)}}
 fun permission()=if(Build.VERSION.SDK_INT>=33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
 fun allowed()=checkSelfPermission(permission())==PackageManager.PERMISSION_GRANTED
 fun mediaUri(u:Uri):Uri?{if(Build.VERSION.SDK_INT<29||u.authority!="com.android.externalstorage.documents")return null;val id=D.getTreeDocumentId(u);if(!id.contains(':')||id.substringAfter(':').trim('/').isEmpty())return null;val vol=id.substringBefore(':');return MediaStore.Audio.Media.getContentUri(if(vol.equals("primary",true))"external_primary" else vol.lowercase(Locale.ROOT))}
 fun watch(){try{contentResolver.unregisterContentObserver(observer);if(active&&allowed())folder?.let{mediaUri(it)}?.let{contentResolver.registerContentObserver(it,true,observer)}}catch(_:Exception){}}
 override fun onStart(){super.onStart();active=true;watch();if(folder!=null){if(!allowed()&&folder?.let{mediaUri(it)}!=null)requestPermissions(arrayOf(permission()),2) else refresh(false,false);handler.postDelayed(refreshTask,1000)}}
 override fun onRequestPermissionsResult(r:Int,p:Array<String>,g:IntArray){super.onRequestPermissionsResult(r,p,g);if(r==2){watch();refresh(false,true)}}
 fun updateList(){filtered=records.filter{it.name.contains(search,true)};adapterRef?.notifyDataSetChanged()}
 override fun onCreate(b:Bundle?){super.onCreate(b); folder=getPreferences(0).getString("folder",null)?.let{Uri.parse(it)}; showList(); handler.post(ticker)}
 fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
 fun base(){root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setBackgroundColor(0xfffff5f9.toInt());setPadding(dp(12),dp(8),dp(12),dp(8))};setContentView(root)}
 fun text(s:String,size:Float=16f)=TextView(this).apply{text=s;textSize=size;setTextColor(ink);setPadding(dp(4),dp(5),dp(4),dp(5))}
 fun button(s:String, f:()->Unit)=Button(this).apply{text=s;isAllCaps=false;setTextColor(ink);background=rounded(blush,12);minWidth=0;minimumWidth=0;setOnClickListener{f()}}
 fun rounded(color:Int,r:Int)=android.graphics.drawable.GradientDrawable().apply{setColor(color);cornerRadius=dp(r).toFloat()}
 fun row()=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
 fun add(r:LinearLayout,b:View){r.addView(b,LinearLayout.LayoutParams(0,dp(44),1f).apply{if(r.childCount>0)leftMargin=dp(8)})}
 fun toast(s:String)=Toast.makeText(this,s,Toast.LENGTH_LONG).show()
 var pcm:Pcm?=null; var engine:EditorPlayback?=null; var editorPos=0L; @Volatile var loadId=0; var loading=false; var engineCuts=listOf<Cut>()
 var streaming=true; val analysisWorker=java.util.concurrent.Executors.newSingleThreadExecutor(); val peakCache=object:LinkedHashMap<String,FloatArray>(16,.75f,true){override fun removeEldestEntry(e:MutableMap.MutableEntry<String,FloatArray>?)=size>24}
 fun pauseEditor(){editorPos=pos();engine?.cancel();engine=null}
 fun startEditor(){engine?.cancel();engine=null;if(streaming){val r=selected?:return;val at=playable(if(editorPos>=duration)0 else editorPos);editorPos=at;if(at>=duration)return;val spans=retained(at,duration,cuts.map{Span(it.a,it.b)});if(spans.isEmpty())return;engineCuts=cuts.toList();lateinit var next:EditorPlayback;next=PartialAudio(spans,speed,{a,b,stop->decodePcm(r,fromUs=a*1000,untilUs=b*1000,cancel=stop,exact=true)}){err->handler.post{if(engine===next){editorPos=if(err==null)duration else next.position;engine=null;if(err!=null)toast("재생 실패: $err")}}};engine=next;next.start();return};val data=pcm?:return;val at=playable(if(editorPos>=duration)0 else editorPos);editorPos=at;if(at>=duration)return;val spans=retained(at*data.rate/1000,data.frames,cuts.map{Span(it.a*data.rate/1000,it.b*data.rate/1000)});if(spans.isEmpty()){editorPos=duration;return};engineCuts=cuts.toList();lateinit var next:ContinuousAudio;next=ContinuousAudio(data,spans,speed){err->handler.post{if(engine===next){editorPos=if(err==null)duration else next.position;engine=null;if(err!=null)toast("재생 실패: $err")}}};engine=next;next.start()}
 fun stop(){pauseEditor();loadId++;loading=false;pcm?.file?.delete();pcm=null;pendingSeek=null;queuedSeek=null;startAfterSeek=false;player?.release();player=null;preview=null;seek=null;play=null}
 fun choose(){startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION),1)}
 override fun onActivityResult(r:Int,c:Int,d:Intent?){super.onActivityResult(r,c,d);if(r==1&&c==RESULT_OK){val u=d?.data?:return;try{contentResolver.takePersistableUriPermission(u,d.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION));folder=u;forceSaf=false;pending.clear();records=emptyList();updateList();getPreferences(0).edit().putString("folder",u.toString()).apply();watch();if(!allowed()&&mediaUri(u)!=null)requestPermissions(arrayOf(permission()),2) else refresh(false,true)}catch(e:Exception){toast(e.toString())}}}
 fun children(u:Uri)=D.buildChildDocumentsUriUsingTree(u,D.getTreeDocumentId(u))
 fun refresh(saf:Boolean=forceSaf,announce:Boolean=true){val u=folder?:return;val g=++generation;val useMedia=!saf&&allowed()&&mediaUri(u)!=null;if(announce)toast("파일 조회 중");worker.execute{try{val out=mutableListOf<Rec>();if(useMedia){val uri=mediaUri(u)!!;val path=D.getTreeDocumentId(u).substringAfter(':').trim('/')+"/";contentResolver.query(uri,arrayOf("_id","_display_name","date_modified","_size"),"relative_path = ? AND _display_name LIKE ?",arrayOf(path,"%.m4a"),"date_modified DESC")?.use{c->while(c.moveToNext()){val name=c.getString(1)?:continue;out.add(Rec(ContentUris.withAppendedId(uri,c.getLong(0)),name,c.getLong(2)*1000,c.getLong(3)))}}?:error("MediaStore 조회 실패")}else{contentResolver.query(children(u),arrayOf(D.Document.COLUMN_DOCUMENT_ID,D.Document.COLUMN_DISPLAY_NAME,D.Document.COLUMN_LAST_MODIFIED,D.Document.COLUMN_SIZE),null,null,null)?.use{c->while(c.moveToNext()){val name=c.getString(1)?:continue;if(name.endsWith(".m4a",true))out.add(Rec(D.buildDocumentUriUsingTree(u,c.getString(0)),name,c.getLong(2),c.getLong(3)))}}?:error("SAF 조회 실패")};runOnUiThread{if(g==generation&&folder==u){val names=out.map{it.name}.toSet();pending.keys.removeAll(names);records=(out+pending.values).sortedByDescending{it.date};if(selected==null)updateList();if(announce)toast("${if(useMedia) "MediaStore" else "SAF"} · ${records.size}개")}}}catch(e:Exception){runOnUiThread{if(g==generation)toast("조회 실패: ${e.message}")}}}}
 fun showList(){remember();stop();speed=1f;selected=null;wave=null;time=null;base();root.addView(text("음성편집기",24f).apply{background=rounded(0xfff4c6d9.toInt(),12);gravity=Gravity.CENTER});val bar=row();add(bar,button("녹음 폴더 선택"){choose()});add(bar,button("새로고침"){refresh()});add(bar,button("설정"){AlertDialog.Builder(this).setItems(arrayOf("MediaStore 자동 조회","SAF 전체 조회")){_,i->forceSaf=i==1;refresh(forceSaf,true)}.show()});root.addView(bar,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(12);bottomMargin=dp(8)});val q=EditText(this).apply{hint="파일 이름 검색";setSingleLine();setText(search);setTextColor(ink);setHintTextColor(0xff98798a.toInt());background=rounded(Color.WHITE,12);setPadding(dp(12),0,dp(12),0)};root.addView(q,LinearLayout.LayoutParams(-1,dp(44)).apply{bottomMargin=dp(8)});val lv=ListView(this).apply{divider=android.graphics.drawable.ColorDrawable(0xfffff5f9.toInt());dividerHeight=dp(8);setPadding(0,dp(4),0,0)};list=lv;root.addView(lv,LinearLayout.LayoutParams(-1,0,1f));val adapter=object:BaseAdapter(){fun items()=filtered;override fun getCount()=items().size;override fun getItem(p:Int)=items()[p];override fun getItemId(p:Int)=p.toLong();override fun getView(p:Int,v:View?,parent:android.view.ViewGroup?):View{val rec=getItem(p);val col=LinearLayout(this@MainActivity).apply{orientation=LinearLayout.VERTICAL;background=rounded(Color.WHITE,12);setPadding(dp(8),dp(6),dp(8),dp(6))};val r=row();val label=text(rec.name+"\n"+SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.KOREA).format(Date(rec.date))+" · %.2f MB".format(rec.size/1000000.0),14f);r.addView(label,LinearLayout.LayoutParams(0,-2,1f));label.setOnClickListener{open(rec)};r.addView(button(if(preview==rec&&player?.isPlaying==true)"Ⅱ" else "▶"){if(preview==rec){toggle()}else{stop();try{prepare(rec);preview=rec;player?.start()}catch(e:Exception){toast(e.toString())}};notifyDataSetChanged()},LinearLayout.LayoutParams(dp(44),dp(44)).apply{leftMargin=dp(6)});r.addView(button("✂"){open(rec)},LinearLayout.LayoutParams(dp(44),dp(44)).apply{leftMargin=dp(8)});col.addView(r);if(preview==rec){val s=SeekBar(this@MainActivity).apply{max=player?.duration?:1;progress=player?.currentPosition?:0;setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{override fun onProgressChanged(b:SeekBar?,p:Int,user:Boolean){if(user)player?.seekTo(p)};override fun onStartTrackingTouch(b:SeekBar?){};override fun onStopTrackingTouch(b:SeekBar?){}})};seek=s;col.addView(s)};return col}};adapterRef=adapter;filtered=records.filter{it.name.contains(search,true)};lv.adapter=adapter;lv.setSelection(listPosition);q.addTextChangedListener(object:TextWatcher{override fun beforeTextChanged(s:CharSequence?,a:Int,c:Int,f:Int){};override fun onTextChanged(s:CharSequence?,a:Int,b:Int,c:Int){search=s.toString();updateList()};override fun afterTextChanged(s:Editable?){}})}
 fun prepare(r:Rec){val p=MediaPlayer();try{p.setDataSource(this,r.uri);p.prepare();player=p;p.setOnSeekCompleteListener{mp->if(player===mp){pendingSeek=null;val next=queuedSeek;queuedSeek=null;if(next!=null){jump(next)}else if(startAfterSeek){startAfterSeek=false;startPlayback(mp)}}}}catch(e:Exception){p.release();throw e}}
 fun open(r:Rec){listPosition=list?.firstVisiblePosition?:0;stop();try{prepare(r);duration=player!!.duration.toLong();player!!.release();player=null}catch(e:Exception){toast(e.toString());return};selected=r;mark=null;val old=sessions[key(r)];cuts=old?.cuts?:emptyList();undo.clear();undo.addAll(old?.undo?:emptyList());redo.clear();redo.addAll(old?.redo?:emptyList());editorPos=(old?.pos?:0L).coerceIn(0,duration);peaks=peakCache[key(r)]?:FloatArray(0);speed=1f;loading=!streaming;showEditor();prepareEditor(r)}
 fun prepareEditor(r:Rec){val id=++loadId;val partial=streaming;val k=key(r);loading=!partial;play?.isEnabled=partial; if(partial&&peakCache.containsKey(k)){peaks=peakCache[k]!!;return};analysisWorker.execute{try{val result=decodePcm(r,waveOnly=partial,cancel={id!=loadId},peakUpdate=if(partial){{v:FloatArray->handler.post{if(id==loadId){peaks=v;wave?.invalidate()}}}}else null);handler.post{if(id==loadId&&selected==r){if(partial)result.file.delete() else pcm=result;peaks=result.peaks;peakCache[k]=peaks;loading=false;play?.isEnabled=true;wave?.invalidate()}else result.file.delete()}}catch(e:Exception){handler.post{if(id==loadId){loading=false;toast("음성 준비 실패: ${e.message}")}}}}}
 fun switchEngine(){val r=selected?:return;pauseEditor();pcm?.file?.delete();pcm=null;streaming=!streaming;prepareEditor(r);toast(if(streaming)"신규 부분 디코딩" else "기존 전체 디코딩")}

 fun startPlayback(p:MediaPlayer){if(player!==p)return;p.start();if(p.playbackParams.speed!=speed)p.playbackParams=p.playbackParams.setSpeed(speed)}
 fun playable(t:Long):Long{var v=t;for(c in cuts)if(v>=c.a&&v<c.b)v=c.b;return v}
 fun toggle(){if(selected!=null){if(!streaming&&(loading||pcm==null))return;if(engine!=null)pauseEditor() else startEditor();return};val p=player?:return;if(p.isPlaying)p.pause() else {if(p.currentPosition>=p.duration)p.seekTo(0);p.start()}}
 fun pos():Long=if(selected!=null)(engine?.position?:editorPos).coerceIn(0,duration) else player?.currentPosition?.toLong()?:0L
 fun jump(t:Long){val was=engine!=null;pauseEditor();editorPos=t.coerceIn(0,duration);if(was&&editorPos<duration)startEditor();wave?.invalidate()}
 fun fmt(t:Long)="%02d:%02d.%02d".format(t/60000,t/1000%60,t/10%100)
 fun showEditor(){base();val top=row();top.background=rounded(0xfff4c6d9.toInt(),12);top.addView(button("‹"){if(!saving)showList()});top.addView(text(selected!!.name),LinearLayout.LayoutParams(0,-2,1f));top.addView(button("⚙"){AlertDialog.Builder(this).setItems(arrayOf("실행 취소","다시 실행","시작 지정","종료 지정","지정 취소","전체 구간 취소","속도 테스트 (BETA)",if(streaming)"기존 재생 엔진으로 전환" else "신규 재생 엔진으로 전환")){_,i->when(i){0->if(undo.isNotEmpty()){redo.add(cuts);cuts=undo.removeAt(undo.lastIndex)};1->if(redo.isNotEmpty()){undo.add(cuts);cuts=redo.removeAt(redo.lastIndex)};2->{mark=pos();toast("시작 지정: ${fmt(pos())}")};3->{val a=mark;if(a!=null){change(cuts+Cut(min(a,pos()),max(a,pos())));mark=null}else toast("시작을 먼저 지정하세요")};4->{mark=null};5->change(emptyList());6->benchmarkDialog();7->switchEngine()};updateCuts()}.show()});root.addView(top);val card=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;background=rounded(Color.WHITE,16);setPadding(dp(12),dp(12),dp(12),dp(12))};val cp=LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(10);bottomMargin=dp(10)};root.addView(card,cp);time=text("",22f).apply{gravity=Gravity.CENTER};card.addView(time);wave=Wave();card.addView(wave,LinearLayout.LayoutParams(-1,dp((resources.displayMetrics.heightPixels/resources.displayMetrics.density*.4f).toInt().coerceIn(240,400))));val controls=row();add(controls,button("−5초"){jump(pos()-5000)});play=button("▶"){toggle()};play!!.background=rounded(teal,28);play!!.setTextColor(Color.WHITE);add(controls,play!!);add(controls,button("+5초"){jump(pos()+5000)});val sp=button("1.0×"){};sp.setOnClickListener{speed=if(speed==1f)1.5f else 1f;sp.text="${speed}×";val was=engine!=null;if(was){pauseEditor();startEditor()}};add(controls,sp);card.addView(controls,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(12);bottomMargin=dp(4)});card.addView(text("파형 위: 삭제 구간 생성 · 아래: 경계 조절 · 원형 핸들: 재생 위치",11f));summary=text("");root.addView(summary);cutRows=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;background=rounded(Color.WHITE,16)};val scroll=ScrollView(this);scroll.addView(cutRows);root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f));val save=button("M4A 저장"){saveDialog()};save.background=rounded(teal,12);save.setTextColor(Color.WHITE);root.addView(save);updateCuts()}
 fun merge(xs:List<Cut>):List<Cut>{val out=mutableListOf<Cut>();for(c in xs.filter{it.b>it.a}.sortedBy{it.a}){if(out.isNotEmpty()&&c.a<=out.last().b){val old=out.removeAt(out.lastIndex);out.add(Cut(old.a,max(old.b,c.b)))}else out.add(c)};return out}
 fun change(xs:List<Cut>){undo.add(cuts);redo.clear();cuts=merge(xs);updateCuts()}
 fun fine(i:Int,left:Boolean,delta:Long){if(saving)return;val c=cuts.getOrNull(i)?:return;val v=if(left)(c.a+delta).coerceIn(0,c.b-1) else (c.b+delta).coerceIn(c.a+1,duration);change(cuts.mapIndexed{j,k->if(j!=i)k else if(left)Cut(v,c.b) else Cut(c.a,v)});jump(if(left)v-2000 else v)}
 fun updateCuts(){
  val total=cuts.sumOf{it.b-it.a};summary?.text="삭제 ${fmt(total)} · 편집 후 ${fmt((duration-total).coerceAtLeast(0))}"
  cutRows?.removeAllViews()
  // Reserve fixed space for the outer columns; share remaining width equally.
  fun column(i:Int,h:Int=-2)=when(i){0->LinearLayout.LayoutParams(dp(30),h);3->LinearLayout.LayoutParams(dp(56),h);4->LinearLayout.LayoutParams(dp(30),h);else->LinearLayout.LayoutParams(0,h,1f)}
  fun compact(value:String,size:Float)=text(value,size).apply{gravity=Gravity.CENTER;setPadding(0,dp(5),0,dp(5));setSingleLine(true);setAutoSizeTextTypeUniformWithConfiguration(8,size.toInt(),1,android.util.TypedValue.COMPLEX_UNIT_SP)}
  val head=row();listOf("번호","시작","종료","길이","관리").forEachIndexed{i,label->head.addView(compact(label,11f),column(i))};cutRows?.addView(head)
  cuts.forEachIndexed{i,c->
   val r=row();r.background=rounded(0xffe9ddf5.toInt(),8);r.addView(compact("${i+1}",10f),column(0))
   for(left in listOf(true,false)){
    val cell=row().apply{setPadding(dp(3),0,dp(3),0)}
    for(d in listOf(-100L,100L)){
     val btn=button(if(d<0)"−" else "+"){fine(i,left,d)};btn.textSize=13f;btn.setPadding(0,0,0,0);btn.minimumHeight=0;btn.minHeight=0;btn.background=rounded(0xfff7f1fc.toInt(),5)
     cell.addView(btn,LinearLayout.LayoutParams(dp(18),dp(44)).apply{if(d>0)leftMargin=dp(1) else rightMargin=dp(1)})
     if(d<0)cell.addView(compact(fmt(if(left)c.a else c.b),10f),LinearLayout.LayoutParams(0,-2,1f))
    };r.addView(cell,column(if(left)1 else 2))
   }
   r.addView(compact(fmt(c.b-c.a),10f),column(3));r.addView(button("×"){change(cuts.filterIndexed{j,_->j!=i})}.apply{setPadding(0,0,0,0)},column(4,dp(44)));cutRows?.addView(r)
  };wave?.invalidate();if(engine!=null&&engineCuts!=cuts){pauseEditor();startEditor()}
 }
 val ticker=object:Runnable{override fun run(){if(selected!=null){time?.text=if(loading)"음성 준비 중…" else "${fmt(pos())} / ${fmt(duration)}";play?.text=if(engine!=null)"Ⅱ" else "▶";wave?.invalidate()}else try{seek?.progress=player?.currentPosition?:0}catch(_:Exception){};handler.postDelayed(this,30)}}
 inner class Wave:View(this){val paint=Paint(3);var dragging=false;var start=0L;var end=0L;var index=-1;var left=false;var down=0f;var resume=false;var original=listOf<Cut>();var offset=0L;var zone=0;fun top()=dp(24).toFloat();fun bottom()=height-dp(40).toFloat()
 fun t(x:Float)=(x/width.coerceAtLeast(1)*duration).toLong().coerceIn(0,duration);fun x(t:Long)=t.toFloat()/duration.coerceAtLeast(1)*width
 override fun onDraw(c:Canvas){super.onDraw(c);val mid=(top()+bottom())/2; c.drawColor(Color.WHITE);paint.color=0xff667577.toInt();paint.textSize=dp(12).toFloat();for(i in 0..5){val xx=width*i/5f;val seconds=(duration*i/5+500)/1000;val label="%02d:%02d".format(seconds/60,seconds%60);c.drawText(label,(xx-paint.measureText(label)/2).coerceIn(0f,(width-paint.measureText(label)).coerceAtLeast(0f)),dp(16).toFloat(),paint)};paint.color=0xfffcecf4.toInt();c.drawRect(0f,bottom(),width.toFloat(),height.toFloat(),paint);paint.color=0xffce8eac.toInt();paint.strokeWidth=dp(1).toFloat();for(i in peaks.indices){val xx=i.toFloat()/peaks.size*width;val h=peaks[i]*(bottom()-top())*.45f;c.drawLine(xx,mid-h,xx,mid+h,paint)};val display=if(dragging&&zone!=3)original.filterIndexed{i,_->i!=index}+Cut(min(start,end),max(start,end)) else cuts;for(k in display){paint.color=0x99e9ddf5.toInt();c.drawRect(x(k.a),top(),x(k.b),bottom(),paint);paint.color=0xffab90c5.toInt();paint.strokeWidth=dp(2).toFloat();for(v in listOf(k.a,k.b)){c.drawLine(x(v),top(),x(v),bottom(),paint);c.drawRect(x(v)-dp(3),mid+dp(5),x(v)+dp(4),bottom()-dp(5),paint)}};paint.color=0xffad6687.toInt();paint.strokeWidth=dp(2).toFloat();c.drawLine(x(pos()),top(),x(pos()),height.toFloat(),paint);c.drawCircle(x(pos()).coerceIn(1f,(width-1).toFloat().coerceAtLeast(1f)),bottom()+dp(20),dp(8).toFloat(),paint)}
 override fun onTouchEvent(e:MotionEvent):Boolean{if(saving)return true;when(e.actionMasked){MotionEvent.ACTION_DOWN->{down=e.x;resume=false;original=cuts;index=-1;dragging=false;zone=if(e.y<top())0 else if(e.y<(top()+bottom())/2)1 else if(e.y<bottom())2 else if(kotlin.math.hypot(e.x-x(pos()),e.y-(bottom()+dp(20)))<=dp(15))3 else 0;if(zone==2){var best=dp(7).toFloat();for((i,k) in cuts.withIndex())for(l in listOf(true,false)){val dist=abs(e.x-x(if(l)k.a else k.b));if(dist<best){best=dist;index=i;left=l}};if(index<0)zone=0};if(index>=0){val k=cuts[index];start=k.a;end=k.b;offset=(if(left)start else end)-t(e.x)}else{start=t(e.x);end=start;offset=0};return true};MotionEvent.ACTION_MOVE->{if(zone==0)return true;if(zone==3){if(!dragging){dragging=true;resume=engine!=null;pauseEditor()};editorPos=t(e.x);invalidate();return true};if(abs(e.x-down)>=(if(zone==1)dp(3).toFloat() else .01f)||dragging){if(!dragging){dragging=true;if(zone==2){resume=engine!=null;pauseEditor()}};val v=(t(e.x)+offset).coerceIn(0,duration);if(index<0)end=v else if(left)start=min(v,end-1).coerceAtLeast(0) else end=max(v,start+1).coerceAtMost(duration);invalidate()};return true};MotionEvent.ACTION_UP->{if(zone==3){dragging=false;if(resume&&editorPos<duration)startEditor();invalidate();return true};if(dragging){val a=min(start,end);val b=max(start,end);dragging=false;if(b>a){change(original.filterIndexed{i,_->i!=index}+Cut(a,b));jump(if(index>=0&&!left)b else a-2000)};if(resume&&editorPos<duration)startEditor()}else if(zone==3){val k=original.getOrNull(index);jump(if(k!=null){if(left)k.a-2000 else k.b}else cuts.firstOrNull{t(e.x) in it.a until it.b}?.b?:t(e.x))};invalidate();return true};MotionEvent.ACTION_CANCEL->{dragging=false;if(resume&&editorPos<duration)startEditor();invalidate();return true}};return true}}
 fun decodePcm(r:Rec, optimized:Boolean=false, memory:java.io.ByteArrayOutputStream?=null, pure:Boolean=false, fastLoop:Boolean=false, firstPcm:((Long)->Unit)?=null, waveOnly:Boolean=false, fromUs:Long=0, untilUs:Long=Long.MAX_VALUE, cancel:()->Boolean={false},exact:Boolean=false,peakUpdate:((FloatArray)->Unit)?=null):Pcm{val ex=MediaExtractor();var codec:MediaCodec?=null;val file=File.createTempFile("preview-",".pcm",cacheDir);var success=false;var rate=0;var channels=0;try{ex.setDataSource(this,r.uri,null);val track=(0 until ex.trackCount).first{ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true};ex.selectTrack(track);val f=ex.getTrackFormat(track);val total=f.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(1);if(fromUs>0)ex.seekTo(if(exact)(fromUs-100000).coerceAtLeast(0) else fromUs,MediaExtractor.SEEK_TO_PREVIOUS_SYNC);val dec=MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!);codec=dec;dec.configure(f,null,null,0);dec.start();val out=FloatArray(1000);(if(pure||waveOnly) object:java.io.OutputStream(){override fun write(b:Int){};override fun write(b:ByteArray,off:Int,len:Int){}} else memory ?: file.outputStream().buffered(if(optimized) 262144 else 8192)).use{stream->var scratch=ByteArray(0);var checkedAt=0L;var written=0L;val info=MediaCodec.BufferInfo();var inputDone=false;var outputDone=false;var idle=0;var lastPeak=0L;while(!outputDone&&idle<500){if(cancel()||Thread.currentThread().isInterrupted)throw InterruptedException("측정 중단");var progress=false;if(!inputDone){val i=dec.dequeueInputBuffer(if(fastLoop) 0L else 10000L);if(i>=0){val b=dec.getInputBuffer(i)!!;b.clear();val n=ex.readSampleData(b,0);if(n<0){dec.queueInputBuffer(i,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputDone=true}else{dec.queueInputBuffer(i,0,n,ex.sampleTime,0);ex.advance()};progress=true}};val j=dec.dequeueOutputBuffer(info,if(fastLoop) 1000L else 10000L);if(j==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){val fmt=dec.outputFormat;rate=fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);channels=fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT);require(channels in 1..2){"모노/스테레오만 지원"};require(!fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)||fmt.getInteger(MediaFormat.KEY_PCM_ENCODING)==AudioFormat.ENCODING_PCM_16BIT){"16비트 PCM만 지원"};progress=true};if(j>=0){val b=dec.getOutputBuffer(j);if(b!=null&&info.size>1){b.position(info.offset);b.limit(info.offset+info.size);if(written==0L)firstPcm?.invoke(info.presentationTimeUs);if(exact){val frame=channels*2;val n=info.size/frame;val lo=ceil((fromUs-info.presentationTimeUs)*rate/1000000.0).toInt().coerceIn(0,n);val hi=ceil((untilUs-info.presentationTimeUs)*rate/1000000.0).toInt().coerceIn(lo,n);b.position(info.offset+lo*frame);b.limit(info.offset+hi*frame)};val actual=b.remaining();if(!pure){if(!waveOnly){if(!optimized||written-checkedAt>=4L*1024*1024||written==0L){require(memory!=null||cacheDir.usableSpace>16L*1024*1024){"임시 저장 공간 부족"};checkedAt=written};if(memory!=null)require(written+info.size<=memoryLimit()){"메모리 안전 한도 초과"};val raw=if(optimized){if(scratch.size<actual)scratch=ByteArray(actual);scratch}else ByteArray(actual);b.duplicate().get(raw,0,actual);stream.write(raw,0,actual)};val samples=b.slice().order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer();val bucket=(info.presentationTimeUs*1000/total).toInt().coerceIn(0,999);var peak=0f;while(samples.hasRemaining())peak=max(peak,abs(samples.get().toInt())/32768f);out[bucket]=max(out[bucket],peak);if(peakUpdate!=null&&SystemClock.elapsedRealtime()-lastPeak>=150){lastPeak=SystemClock.elapsedRealtime();peakUpdate(out.copyOf())}};written+=actual};outputDone=info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0||(info.size>0&&info.presentationTimeUs>=untilUs);dec.releaseOutputBuffer(j,false);progress=true};idle=if(progress)0 else idle+1;if(fastLoop&&!progress)Thread.sleep(1)};require(outputDone){"디코딩 시간 초과"}};require(rate>0&&channels>0&&(pure||waveOnly||(memory?.size()?.toLong()?:file.length())>0)){"PCM 데이터 없음"};success=true;return Pcm(file,rate,channels,out)}finally{codec?.release();ex.release();if(!success)file.delete()}}
 fun saveDialog(){if(saving)return;val r=selected?:return;if(cuts.isEmpty()){toast("삭제 구간을 지정해 주세요");return};if(cuts.sumOf{it.b-it.a}>=duration){toast("전체 음성을 삭제할 수 없습니다");return};val input=EditText(this).apply{setSingleLine();setText(r.name.substringBeforeLast('.'));selectAll()};AlertDialog.Builder(this).setTitle("파일 이름 (.m4a)").setView(input).setNegativeButton("취소",null).setPositiveButton("저장"){_,_->val name=input.text.toString().trim().removeSuffix(".m4a");if(name.isBlank()||name.any{it=='/'||it=='\\'||it.code<32})toast("파일 이름을 확인해 주세요")else save(r,name,cuts.toList())}.show()}
 fun createSafeOutput(tree:Uri,parent:Uri,name:String,knownNames:Set<String>):Pair<Uri,String>{
  val names=knownNames.map{it.lowercase(Locale.ROOT)}.toMutableSet()
  val uri=mediaUri(tree)
  var fast=uri!=null&&allowed()&&!forceSaf
  fun fullLookup(){contentResolver.query(children(tree),arrayOf(D.Document.COLUMN_DISPLAY_NAME),null,null,null)?.use{while(it.moveToNext())names.add(it.getString(0).lowercase(Locale.ROOT))}?:error("폴더 조회 실패")}
  if(!fast)fullLookup()
  var n=0
  while(n<100000){
   val candidate=if(n==0)"$name.m4a" else "$name ($n).m4a";n++
   if(candidate.lowercase(Locale.ROOT) in names)continue
   if(fast){try{val path=D.getTreeDocumentId(tree).substringAfter(':').trim('/')+"/";val exists=contentResolver.query(uri!!,arrayOf("_display_name"),"relative_path = ? AND _display_name = ?",arrayOf(path,candidate),null)?.use{it.moveToFirst()}?:error("조회 실패");if(exists)continue}catch(_:Exception){fast=false;fullLookup();if(candidate.lowercase(Locale.ROOT) in names)continue}}
   // createDocument creates a new document, never opens an existing file for overwrite.
   val dest=D.createDocument(contentResolver,parent,"audio/mp4",candidate)?:error("파일 생성 실패")
   var accepted=false
   try{val actual=contentResolver.query(dest,arrayOf(D.Document.COLUMN_DISPLAY_NAME),null,null,null)?.use{if(it.moveToFirst())it.getString(0) else null}?:error("생성 파일명 확인 실패");if(actual==candidate){accepted=true;return dest to actual}}
   finally{if(!accepted)require(D.deleteDocument(contentResolver,dest)){"임시 파일 삭제 실패"}}
  };error("사용 가능한 파일 이름 없음")
 }
 fun save(r:Rec,name:String,regions:List<Cut>){val tree=folder?:return;val knownNames=records.map{it.name}.toSet()+pending.keys;saving=true;pauseEditor();val dialog=ProgressDialog.show(this,"저장 중","재인코딩 없이 음성 복사 중",true,false);worker.execute{var tmp:File?=null;var created:Uri?=null;try{val file=File.createTempFile("edited-",".m4a",cacheDir);tmp=file;remux(r,regions,file);require(file.length() in 1L until 20_000_000L){"저장 파일은 20MB 미만이어야 합니다"};val parent=D.buildDocumentUriUsingTree(tree,D.getTreeDocumentId(tree));val destAndName=createSafeOutput(tree,parent,name,knownNames);val dest=destAndName.first;val candidate=destAndName.second;created=dest;contentResolver.openOutputStream(dest,"w")?.use{out->file.inputStream().use{it.copyTo(out)}}?:error("파일 쓰기 실패");val saved=Rec(dest,candidate,System.currentTimeMillis(),file.length());created=null;runOnUiThread{pending[candidate]=saved;records=(listOf(saved)+records.filter{it.name!=candidate}).sortedByDescending{it.date};saving=false;dialog.dismiss();search="";listPosition=0;showList();refresh(false,false);handler.postDelayed(refreshTask,1000);toast("저장 완료: $candidate")}}catch(e:Exception){created?.let{try{D.deleteDocument(contentResolver,it)}catch(_:Exception){}};runOnUiThread{saving=false;dialog.dismiss();toast("저장 실패: ${e.message}")}}finally{tmp?.delete()}}}
 fun remux(r:Rec,regions:List<Cut>,file:File,fd:java.io.FileDescriptor?=null){val ex=MediaExtractor();var mux:MediaMuxer?=null;var started=false;try{ex.setDataSource(this,r.uri,null);val track=(0 until ex.trackCount).first{ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true};val f=ex.getTrackFormat(track);require(f.getString(MediaFormat.KEY_MIME)=="audio/mp4a-latm"){"AAC M4A만 무손실 복사 지원"};ex.selectTrack(track);val m=if(fd==null)MediaMuxer(file.absolutePath,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4) else MediaMuxer(fd,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);mux=m;val output=m.addTrack(f);m.start();started=true;val buf=ByteBuffer.allocateDirect(max(1024*1024,if(f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE))f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0));val info=MediaCodec.BufferInfo();var previous=-1L;var lastOut=-1L;var skipped=false;var count=0;val rate=f.getInteger(MediaFormat.KEY_SAMPLE_RATE);var step=1024_000_000L/rate;while(true){val pts=ex.sampleTime;if(pts<0)break;buf.clear();val size=ex.readSampleData(buf,0);if(size<0)break;require(ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED==0){"암호화된 음성은 지원하지 않습니다"};val delta=if(previous>=0)pts-previous else step;if(delta in 1..200000)step=delta;val remove=regions.any{pts>=it.a*1000&&pts<it.b*1000};if(remove){skipped=true}else{val outPts=if(lastOut<0)0 else lastOut+if(skipped)step else delta.coerceAtLeast(1);info.set(0,size,outPts,if(ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC!=0)MediaCodec.BUFFER_FLAG_KEY_FRAME else 0);buf.position(0);buf.limit(size);m.writeSampleData(output,buf,info);lastOut=outPts;skipped=false;count++};previous=pts;ex.advance()};require(count>0){"남은 음성 없음"};m.stop();started=false}finally{if(started)try{mux?.stop()}catch(_:Exception){};mux?.release();ex.release()}}

 fun memoryLimit():Long { val rt=Runtime.getRuntime();return min(32L*1024*1024,(rt.maxMemory()-rt.totalMemory()+rt.freeMemory()).coerceAtLeast(0)/4) }
 fun benchmarkDialog(){
  val r=selected?:return
  if(loading||saving){toast("음성 준비 완료 후 실행해 주세요");return}
  val testDuration=duration
  val testCuts=cuts.toList()
  fun runBenchmark(){
   pauseEditor();saving=true
   val labels=listOf("M MediaPlayer 재생","N 부분 PCM 연속 재생","P 삭제 구간 연결")
   val total=labels.size*3
   val cancelled=java.util.concurrent.atomic.AtomicBoolean(false)
   val started=SystemClock.elapsedRealtime()
   val panel=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(16),dp(12),dp(16),dp(8));background=rounded(0xfffff5f9.toInt(),20)}
   val current=text("측정 준비",16f);val count=text("0 / $total · 0%",14f);val elapsed=text("경과 00:00",14f)
   val bar=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply{max=total;progressTintList=android.content.res.ColorStateList.valueOf(teal)}
   panel.addView(current);panel.addView(bar,LinearLayout.LayoutParams(-1,dp(16)));panel.addView(count)
   val statuses=labels.map{label->text("$label · 대기 중",13f).also{panel.addView(it)}}
   panel.addView(elapsed)
   val stopButton=button("테스트 중단"){cancelled.set(true);current.text="중단 처리 중…"};panel.addView(stopButton)
   val scroll=ScrollView(this).apply{addView(panel)}
   val progress=AlertDialog.Builder(this).setTitle("속도 테스트 (BETA)").setView(scroll).setCancelable(false).create();progress.show()
   val clock=object:Runnable{override fun run(){if(!progress.isShowing)return;val sec=(SystemClock.elapsedRealtime()-started)/1000;elapsed.text="경과 %02d:%02d".format(sec/60,sec%60);handler.postDelayed(this,250)}};handler.post(clock)
   worker.execute{
    val report=StringBuilder("속도 테스트 · ${r.name}\n${duration/1000}초 · ${r.size} bytes\n중앙값 (3회, ms)\n")
    var done=0
    fun checkCancel(){if(cancelled.get()||Thread.currentThread().isInterrupted)throw InterruptedException("측정 중단")}
    fun measure(index:Int,task:()->Long?){val times=mutableListOf<Long>();try{repeat(3){trial->checkCancel();handler.post{if(!cancelled.get()){current.text="${labels[index]} · ${trial+1}/3회";statuses[index].text="${labels[index]} · 측정 중"}};val t=SystemClock.elapsedRealtimeNanos();val custom=task();times.add(custom?:((SystemClock.elapsedRealtimeNanos()-t)/1000000));done++;val n=done;handler.post{bar.progress=n;count.text="$n / $total · ${n*100/total}%"}};report.append("${labels[index]}: ${times.sorted()[1]} ms (${times.joinToString()})\n");handler.post{statuses[index].text="${labels[index]} · 완료"}}catch(e:InterruptedException){if(times.isNotEmpty())report.append("${labels[index]}: 부분 결과 ${times.joinToString()} ms\n");throw e}catch(e:Exception){report.append("${labels[index]}: 실패 · ${e.message}\n");done=(index+1)*3;val n=done;handler.post{statuses[index].text="${labels[index]} · 실패";bar.progress=n;count.text="$n / $total · ${n*100/total}%"}}}
    fun waitUntil(limit:Long, condition:()->Boolean){val end=SystemClock.elapsedRealtime()+limit;while(!condition()){checkCancel();require(SystemClock.elapsedRealtime()<end){"재생 확인 시간 초과"};Thread.sleep(5)}}
    fun mpStart():Long{val p=MediaPlayer();val t=SystemClock.elapsedRealtimeNanos();try{p.setDataSource(this,r.uri);p.prepare();p.start();waitUntil(5000){p.currentPosition>0};return (SystemClock.elapsedRealtimeNanos()-t)/1000000}finally{p.release()}}
    fun trackTest(skip:Boolean):Long{
     val t=SystemClock.elapsedRealtimeNanos();val files=mutableListOf<Pcm>();var track:AudioTrack?=null
     val pool=java.util.concurrent.Executors.newSingleThreadExecutor()
     val stop=java.util.concurrent.atomic.AtomicBoolean(false)
     fun part(a:Long,b:Long):Pcm=decodePcm(r,fromUs=a*1000,untilUs=b*1000,cancel={cancelled.get()||stop.get()})
     var pending:java.util.concurrent.Future<Pcm>?=null
     try{
      require(testDuration>=3000){"3초 이상 녹음 필요"}
      val cut=testCuts.firstOrNull{it.a>=500&&it.b+500<=testDuration&&it.b>it.a}
      val edge=if(skip) cut?.a?:testDuration/3 else 1000L
      val after=if(skip) cut?.b?:testDuration*2/3 else edge
      val before=(edge-1000).coerceAtLeast(0)
      val end=(after+1000).coerceAtMost(testDuration)
      val first=part(before,edge);files.add(first);checkCancel()
      pending=pool.submit<Pcm>{part(after,end)}
      val mask=if(first.channels==1)AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
      val minBuffer=AudioTrack.getMinBufferSize(first.rate,mask,AudioFormat.ENCODING_PCM_16BIT);require(minBuffer>0)
      val at=AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).setAudioFormat(AudioFormat.Builder().setSampleRate(first.rate).setChannelMask(mask).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()).setBufferSizeInBytes(max(minBuffer,first.rate*first.channels/5)).setTransferMode(AudioTrack.MODE_STREAM).build();track=at;require(at.state==AudioTrack.STATE_INITIALIZED)
      val bytesPerFrame=first.channels*2;val chunk=ByteArray(4096);var frames=0L;var firstMs=-1L
      fun feed(p:Pcm){require(p.rate==first.rate&&p.channels==first.channels);p.file.inputStream().use{input->while(true){checkCancel();val n=input.read(chunk);if(n<0)break;var off=0;while(off<n){checkCancel();val w=at.write(chunk,off,n-off,AudioTrack.WRITE_NON_BLOCKING);require(w>=0){"AudioTrack 기록 실패 $w"};off+=w;frames+=w/bytesPerFrame;if(firstMs<0&&at.playbackHeadPosition>0)firstMs=(SystemClock.elapsedRealtimeNanos()-t)/1000000;if(w==0)Thread.sleep(5)}}}}
      at.play();feed(first);waitUntil(5000){at.playbackHeadPosition>0};if(firstMs<0)firstMs=(SystemClock.elapsedRealtimeNanos()-t)/1000000
      val boundaryFrames=frames;val underruns=at.underrunCount
      waitUntil(10000){pending!!.isDone};val second=pending!!.get();pending=null;files.add(second)
      val late=(at.playbackHeadPosition.toLong()>=boundaryFrames);feed(second);waitUntil(5000){at.playbackHeadPosition.toLong()>=frames}
      report.append("  ${if(skip) "삭제 연결 ${edge}→${after}ms (${if(cut!=null) "설정 구간" else "시험 구간"})" else "연속 연결"}: 버퍼 고갈 증가 ${at.underrunCount-underruns}, 다음 구간 준비 지연 가능 $late\n")
      return firstMs
     }finally{stop.set(true);try{track?.stop()}catch(_:Exception){};track?.release();pool.shutdownNow();try{pool.awaitTermination(12,java.util.concurrent.TimeUnit.SECONDS)}catch(_:InterruptedException){};try{if(pending?.isDone==true)pending?.get()?.file?.delete()}catch(_:Exception){};files.forEach{it.file.delete()}}
    }
    try{
     measure(0){mpStart()}
     measure(1){trackTest(false)}
     measure(2){trackTest(true)}
    }catch(e:InterruptedException){report.append("사용자 중단\n")}finally{
     report.append("M: 재생 위치 증가까지, N/P: AudioTrack 재생 헤드 증가까지 측정 (실제 스피커 출력 아님). N/P는 약 1초씩 두 구간을 연결하는 실험이며 디코더 탐색 경계 오차 가능. 버퍼 고갈 및 준비 지연은 참고 지표이며 청감상 무끊김을 보장하지 않음.\n")
     handler.post{saving=false;handler.removeCallbacks(clock);progress.dismiss();if(!isFinishing&&!isDestroyed){val result=report.toString();val view=ScrollView(this).apply{addView(text(result,14f).apply{setTextIsSelectable(true)})};AlertDialog.Builder(this).setTitle("측정 결과").setView(view).setPositiveButton("결과 복사"){_,_->(getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(ClipData.newPlainText("속도 테스트",result));toast("복사 완료")}.setNegativeButton("닫기",null).show()}}
    }
   }
  }
  val panel=LinearLayout(this).apply{
   orientation=LinearLayout.VERTICAL
   background=rounded(0xfffff5f9.toInt(),20)
   setPadding(dp(16),dp(12),dp(16),dp(8))
  }
  panel.addView(text("속도 테스트 (BETA)",20f).apply{setTypeface(typeface,Typeface.BOLD)})
  panel.addView(text("현재 녹음파일 기준으로 측정",14f))
  val dialog=AlertDialog.Builder(this).setView(panel).create()
  listOf("재생 성능 테스트").forEach{label->
   panel.addView(button(label){dialog.dismiss();runBenchmark()},LinearLayout.LayoutParams(-1,dp(52)).apply{topMargin=dp(8)})
  }
  panel.addView(text("각 방식 3회 측정 · 재생 일시정지",12f))
  val cancelRow=row().apply{gravity=Gravity.END}
  cancelRow.addView(button("취소"){dialog.dismiss()}.apply{background=rounded(0xfffff5f9.toInt(),12)},LinearLayout.LayoutParams(dp(76),dp(48)))
  panel.addView(cancelRow,LinearLayout.LayoutParams(-1,-2))
  dialog.show()
  dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
 }
 override fun onBackPressed(){if(saving)return;if(selected!=null)showList() else super.onBackPressed()}
 override fun onStop(){active=false;handler.removeCallbacks(refreshTask);try{contentResolver.unregisterContentObserver(observer)}catch(_:Exception){};super.onStop();pauseEditor();player?.pause()}
 override fun onDestroy(){handler.removeCallbacks(ticker);stop();worker.shutdownNow();analysisWorker.shutdownNow();super.onDestroy()}
}
