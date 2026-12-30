package com.totomaro.editor

import android.media.*
import android.os.SystemClock
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.*

/** Bounded look-ahead: decode short source intervals, concatenate retained PCM into one track. */
class PartialAudio(private val spans:List<Span>,private val speed:Float,private val decode:(Long,Long,()->Boolean)->Pcm,private val finished:(String?)->Unit):EditorPlayback {
 @Volatile private var cancelled=false
 @Volatile private var producerDone=false
 @Volatile private var failure:String?=null
 @Volatile private var played=0L
 @Volatile private var rate=0
 private val queue=ArrayBlockingQueue<Pcm>(3)
 override val position:Long get()=if(rate==0)spans.first().start else sourceFrame(spans,played*1000/rate,spans.last().end)
 override fun cancel(){cancelled=true}
 override fun start(){Thread({produce()},"partial-decode").start();Thread({consume()},"partial-output").start()}
 private fun produce(){try{for(s in spans){var a=s.start;while(a<s.end&&!cancelled){val b=min(a+1000,s.end);val p=decode(a,b){cancelled};var offered=false;try{while(!cancelled&&!offered)offered=queue.offer(p,50,TimeUnit.MILLISECONDS)}finally{if(!offered)p.file.delete()};a=b}}}catch(e:Exception){if(!cancelled)failure=e.message?:e.toString()}finally{producerDone=true;if(cancelled)drain()}}
 private fun drain(){while(true){val p=queue.poll()?:break;p.file.delete()}}
 private fun next():Pcm?{while(!cancelled){queue.poll(50,TimeUnit.MILLISECONDS)?.let{return it};if(producerDone){failure?.let{error(it)};return null}};return null}
 private fun consume(){var track:AudioTrack?=null;var current:Pcm?=null;var err:String?=null;try{
  val first=next()?:return;current=first;rate=first.rate;val bytes=first.frameBytes;val mask=if(first.channels==1)AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
  val capacity=max(AudioTrack.getMinBufferSize(rate,mask,AudioFormat.ENCODING_PCM_16BIT),rate*bytes/2);val t=AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(mask).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()).setBufferSizeInBytes(capacity).setTransferMode(AudioTrack.MODE_STREAM).build();track=t;require(t.state==AudioTrack.STATE_INITIALIZED)
  val buf=ByteArray(8192/bytes*bytes);var written=0L;var started=false
  while(current!=null&&!cancelled){val p=current;require(p.rate==rate&&p.channels==first.channels);p.file.inputStream().use{input->while(!cancelled){val n=input.read(buf);if(n<0)break;var off=0;var last=SystemClock.elapsedRealtime();while(off<n&&!cancelled){val w=t.write(buf,off,n-off,AudioTrack.WRITE_NON_BLOCKING);require(w>=0);off+=w;written+=w/bytes;if(!started&&(written*bytes>=capacity/2||w==0)){t.playbackParams=PlaybackParams().setSpeed(speed).setPitch(1f);t.play();started=true};if(started)played=t.playbackHeadPosition.toLong() and 0xffffffffL;if(w>0)last=SystemClock.elapsedRealtime() else {require(SystemClock.elapsedRealtime()-last<5000);Thread.sleep(3)}}}};p.file.delete();current=null;if(!started&&written>0){t.playbackParams=PlaybackParams().setSpeed(speed).setPitch(1f);t.play();started=true};current=next()}
  var last=SystemClock.elapsedRealtime();while(!cancelled&&started&&played<written){val h=t.playbackHeadPosition.toLong() and 0xffffffffL;if(h>played)last=SystemClock.elapsedRealtime();played=h;require(SystemClock.elapsedRealtime()-last<5000);Thread.sleep(5)}
 }catch(e:Exception){err=e.message?:e.toString()}finally{current?.file?.delete();try{track?.pause();track?.flush()}catch(_:Exception){};track?.release();val notify=!cancelled;cancelled=true;drain();if(notify)finished(err)}}
}
