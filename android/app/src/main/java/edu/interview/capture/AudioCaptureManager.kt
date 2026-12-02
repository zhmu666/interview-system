package edu.interview.capture
import android.annotation.SuppressLint
import android.content.Context
import android.media.*
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
class RecordingState {
 private val active=AtomicBoolean(false)
 fun start()=active.compareAndSet(false,true)
 fun stop(){active.set(false)}
 fun running()=active.get()
}
class AudioCaptureManager(private val context:Context) : AutoCloseable {
 private val busy=AtomicBoolean(false);private val state=RecordingState();private val executor=Executors.newSingleThreadExecutor()
 @Volatile private var recorder:AudioRecord?=null
 @SuppressLint("MissingPermission")
 fun start(update:(String)->Unit){if(!busy.compareAndSet(false,true))return;state.start()
  executor.execute { var audio:AudioRecord?=null
   try {val size=maxOf(3200,AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT));audio=AudioRecord(MediaRecorder.AudioSource.MIC,16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,size)
    check(audio.state==AudioRecord.STATE_INITIALIZED){"音频初始化失败"};recorder=audio
    val file=File(context.cacheDir,"audio_${System.currentTimeMillis()}.pcm");audio.startRecording();val buffer=ByteArray(size);var bytes=0L
    file.outputStream().use{out -> while(state.running()){val n=audio.read(buffer,0,buffer.size);if(n<0){if(!state.running())break;error("AudioRecord错误$n")};if(n>0){out.write(buffer,0,n);bytes+=n;update("录音 %.1fs / 16000Hz PCM16 mono / %d bytes".format(bytes/32000.0,bytes))}}}
    update("已停止：${file.name} / $bytes bytes")
   }catch(e:Exception){update("录音失败：${e.message}")}finally{state.stop();runCatching{audio?.stop()};audio?.release();recorder=null;busy.set(false)}
  }
 }
 fun stop(){state.stop();runCatching{recorder?.stop()}}
 override fun close(){stop();executor.shutdown()}
}
