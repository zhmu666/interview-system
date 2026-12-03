package edu.interview.capture

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Domain/Capture: 录音状态机，防止重复启动与并发状态竞争。
 */
class RecordingState {
    private val active = AtomicBoolean(false)

    fun start(): Boolean = active.compareAndSet(false, true)

    fun stop() {
        active.set(false)
    }

    fun running(): Boolean = active.get()
}

/**
 * Data/Capture: M6 音频采集管理器。
 * 采集 16000Hz 单声道 PCM16 写入私有缓存，同时支持将实时音频块回调给 M7/M8 流式识别管线。
 */
class AudioCaptureManager(private val context: Context) : AutoCloseable {

    private val busy = AtomicBoolean(false)
    private val state = RecordingState()
    private val executor = Executors.newSingleThreadExecutor()

    @Volatile
    private var recorder: AudioRecord? = null

    @SuppressLint("MissingPermission")
    fun start(
        onStatus: (String) -> Unit,
        onPcmChunk: ((bytes: ByteArray, length: Int, timestampMs: Long) -> Unit)? = null
    ) {
        if (!busy.compareAndSet(false, true)) return
        state.start()
        executor.execute {
            var audio: AudioRecord? = null
            try {
                val minBuf = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val bufferSize = maxOf(3200, minBuf)
                audio = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
                check(audio.state == AudioRecord.STATE_INITIALIZED) { "音频初始化失败" }
                recorder = audio

                val file = File(context.cacheDir, "audio_${System.currentTimeMillis()}.pcm")
                audio.startRecording()
                val buffer = ByteArray(bufferSize)
                var totalBytes = 0L

                file.outputStream().use { out ->
                    while (state.running()) {
                        val read = audio.read(buffer, 0, buffer.size)
                        if (read < 0) {
                            if (!state.running()) break
                            error("AudioRecord读取错误：$read")
                        }
                        if (read > 0) {
                            out.write(buffer, 0, read)
                            totalBytes += read
                            onPcmChunk?.invoke(buffer.copyOf(read), read, SystemClock.elapsedRealtime())
                            onStatus("录音 %.1fs / 16000Hz PCM16 mono / %d bytes".format(totalBytes / 32000.0, totalBytes))
                        }
                    }
                }
                onStatus("已停止：${file.name} / $totalBytes bytes")
            } catch (e: Exception) {
                onStatus("录音失败：${e.message}")
            } finally {
                state.stop()
                runCatching { audio?.stop() }
                audio?.release()
                recorder = null
                busy.set(false)
            }
        }
    }

    fun stop() {
        state.stop()
        runCatching { recorder?.stop() }
    }

    override fun close() {
        stop()
        executor.shutdown()
    }

    companion object {
        const val SAMPLE_RATE_HZ = 16000
    }
}
