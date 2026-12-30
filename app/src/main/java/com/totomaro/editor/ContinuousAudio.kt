package com.totomaro.editor

import android.media.*
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.*

data class Pcm(val file:File,val rate:Int,val channels:Int,val peaks:FloatArray){
 val frameBytes get()=channels*2
 val frames get()=file.length()/frameBytes
}
data class Span(val start:Long,val end:Long)
internal fun retained(start:Long,end:Long,cuts:List<Span>):List<Span>{
 var cursor=start.coerceIn(0,end);val result=mutableListOf<Span>()
 for(c in cuts.sortedBy{it.start}){if(c.end<=cursor)continue;if(c.start>=end)break;if(c.start>cursor)result.add(Span(cursor,min(c.start,end)));cursor=max(cursor,c.end).coerceAtMost(end)}
 if(cursor<end)result.add(Span(cursor,end));return result
}
internal fun sourceFrame(spans:List<Span>,played:Long,end:Long):Long{var n=played.coerceAtLeast(0);for(s in spans){val len=s.end-s.start;if(n<len)return s.start+n;n-=len};return end}
interface EditorPlayback { val position:Long; fun cancel(); fun start() }
class ContinuousAudio(private val pcm:Pcm,private val spans:List<Span>,private val speed:Float,private val finished:(String?)->Unit):EditorPlayback{
 @Volatile private var cancelled=false
 @Volatile private var played=0L
 override val position:Long get()=sourceFrame(spans,played,pcm.frames)*1000/pcm.rate
 override fun cancel(){cancelled=true}
 override fun start(){Thread({run()},"continuous-pcm").start()}
 private fun run(){var track:AudioTrack?=null;var failure:String?=null
 try{android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
 val mask=if(pcm.channels==1)AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
 val minBytes=AudioTrack.getMinBufferSize(pcm.rate,mask,AudioFormat.ENCODING_PCM_16BIT);require(minBytes>0){"지원되지 않는 PCM 형식"}
 val bytes=pcm.frameBytes;val capacity=max(minBytes,pcm.rate*bytes/2).let{it-it%bytes}
 val t=AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).setAudioFormat(AudioFormat.Builder().setSampleRate(pcm.rate).setChannelMask(mask).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()).setBufferSizeInBytes(capacity).setTransferMode(AudioTrack.MODE_STREAM).build();track=t
 require(t.state==AudioTrack.STATE_INITIALIZED){"AudioTrack 초기화 실패"}
 val buffer=ByteArray(max(bytes,pcm.rate*bytes/10));var idx=0;var cursor=spans.first().start;var written=0L;var started=false
 RandomAccessFile(pcm.file,"r").use{f->
 while(!cancelled&&idx<spans.size){var count=0
 while(count+bytes<=buffer.size&&idx<spans.size){val s=spans[idx];val take=min((buffer.size-count)/bytes.toLong(),s.end-cursor).toInt();if(take>0){f.seek(cursor*bytes);f.readFully(buffer,count,take*bytes);count+=take*bytes;cursor+=take};if(cursor>=s.end){idx++;if(idx<spans.size)cursor=spans[idx].start}}
 var offset=0;var lastWrite=android.os.SystemClock.elapsedRealtime();while(offset<count&&!cancelled){val n=t.write(buffer,offset,count-offset,AudioTrack.WRITE_NON_BLOCKING);check(n>=0){"PCM 출력 오류 $n"};offset+=n;written+=n/bytes;if(!started&&(written*bytes>=capacity/2||n==0||(idx==spans.size&&offset==count))){t.playbackParams=PlaybackParams().setSpeed(speed).setPitch(1f);t.play();started=true};if(started)played=t.playbackHeadPosition.toLong() and 0xffffffffL;if(n>0)lastWrite=android.os.SystemClock.elapsedRealtime();if(n==0){check(android.os.SystemClock.elapsedRealtime()-lastWrite<5000){"오디오 버퍼 정지"};Thread.sleep(3)}}
 }
 var lastProgress=android.os.SystemClock.elapsedRealtime();while(!cancelled&&started&&played<written){val head=t.playbackHeadPosition.toLong() and 0xffffffffL;if(head>played)lastProgress=android.os.SystemClock.elapsedRealtime();played=head;check(android.os.SystemClock.elapsedRealtime()-lastProgress<5000){"오디오 출력 정지"};Thread.sleep(5)}
 }
 }catch(e:Exception){failure=e.message?:e.toString()}finally{try{track?.pause();track?.flush()}catch(_:Exception){};track?.release();if(!cancelled)finished(failure)}
 }
}
