package edu.interview.data.audio

import android.content.Context
import android.os.SystemClock
import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import edu.interview.domain.model.AsrSegment
import edu.interview.domain.repository.AsrRepository
import edu.interview.domain.usecase.AudioPreprocessor
import java.io.File

/**
 * Data/Audio: M8 本地流式语音识别实现，基于 sherpa-onnx OnlineRecognizer。
 * 优先从 app/src/main/assets/sherpa-onnx-streaming-zipformer-zh 加载模型，
 * 若未打包在 assets 中，则回退检查应用私有目录 files/models/sherpa-onnx-streaming-zipformer-zh。
 */
class SherpaOnnxAsrRepository(private val context: Context) : AsrRepository {

    private var recognizer: OnlineRecognizer? = null
    private var stream: OnlineStream? = null
    private var segmentStartMs: Long = 0L
    private var lastText: String = ""

    @Synchronized
    override fun initialize(): Result<Unit> = runCatching {
        if (recognizer != null) return@runCatching

        val useAssets = hasAssetsModel()
        val diskDir = File(context.filesDir, "models/$MODEL_DIR_NAME")
        if (!useAssets && !hasDiskModel(diskDir)) {
            error("缺少中文流式 ASR 模型（$MODEL_DIR_NAME），请按 README 说明放入 assets 或推送至 ${diskDir.absolutePath}")
        }

        val prefix = if (useAssets) MODEL_DIR_NAME else diskDir.absolutePath
        val modelConfig = OnlineModelConfig(
            transducer = OnlineTransducerModelConfig(
                encoder = "$prefix/$ENCODER_FILE",
                decoder = "$prefix/$DECODER_FILE",
                joiner = "$prefix/$JOINER_FILE"
            ),
            tokens = "$prefix/$TOKENS_FILE",
            numThreads = 2,
            provider = "cpu",
            modelType = "transducer"
        )
        val config = OnlineRecognizerConfig(
            featConfig = FeatureConfig(
                sampleRate = AudioPreprocessor.TARGET_SAMPLE_RATE,
                featureDim = 80
            ),
            modelConfig = modelConfig,
            endpointConfig = EndpointConfig(),
            decodingMethod = "greedy_search",
            enableEndpoint = true
        )

        val assetManager = if (useAssets) context.assets else null
        val created = OnlineRecognizer(assetManager = assetManager, config = config)
        recognizer = created
        stream = created.createStream()
        segmentStartMs = 0L
        lastText = ""
    }

    @Synchronized
    override fun acceptAudio(
        samples: FloatArray,
        sampleRateHz: Int,
        timestampMs: Long
    ): Result<AsrSegment?> = runCatching {
        val rec = recognizer ?: error("ASR 引擎尚未初始化")
        val currentStream = stream ?: rec.createStream().also { stream = it }

        if (segmentStartMs == 0L) {
            segmentStartMs = timestampMs
        }

        val beginNs = SystemClock.elapsedRealtimeNanos()
        val normalized = AudioPreprocessor.resampleLinear(
            samples = samples,
            sourceRateHz = sampleRateHz,
            targetRateHz = AudioPreprocessor.TARGET_SAMPLE_RATE
        )
        currentStream.acceptWaveform(normalized, AudioPreprocessor.TARGET_SAMPLE_RATE)
        while (rec.isReady(currentStream)) {
            rec.decode(currentStream)
        }
        val text = rec.getResult(currentStream).text.trim()
        val isEndpoint = rec.isEndpoint(currentStream)
        val latencyMs = (SystemClock.elapsedRealtimeNanos() - beginNs) / 1e6

        if (isEndpoint) {
            rec.reset(currentStream)
            val finalSegment = if (text.isNotEmpty()) {
                AsrSegment(
                    startMs = segmentStartMs,
                    endMs = timestampMs,
                    text = text,
                    isFinal = true,
                    latencyMs = latencyMs
                )
            } else {
                null
            }
            segmentStartMs = timestampMs
            lastText = ""
            return@runCatching finalSegment
        }

        if (text.isNotEmpty() && text != lastText) {
            lastText = text
            return@runCatching AsrSegment(
                startMs = segmentStartMs,
                endMs = timestampMs,
                text = text,
                isFinal = false,
                latencyMs = latencyMs
            )
        }
        null
    }

    @Synchronized
    override fun finishStream(timestampMs: Long): Result<AsrSegment?> = runCatching {
        val rec = recognizer ?: return@runCatching null
        val currentStream = stream ?: return@runCatching null

        val beginNs = SystemClock.elapsedRealtimeNanos()
        currentStream.inputFinished()
        while (rec.isReady(currentStream)) {
            rec.decode(currentStream)
        }
        val text = rec.getResult(currentStream).text.trim()
        val latencyMs = (SystemClock.elapsedRealtimeNanos() - beginNs) / 1e6
        rec.reset(currentStream)
        val start = if (segmentStartMs > 0L) segmentStartMs else timestampMs
        segmentStartMs = 0L
        lastText = ""

        if (text.isEmpty()) null else AsrSegment(
            startMs = start,
            endMs = timestampMs,
            text = text,
            isFinal = true,
            latencyMs = latencyMs
        )
    }

    @Synchronized
    override fun release() {
        stream?.release()
        stream = null
        recognizer?.release()
        recognizer = null
        segmentStartMs = 0L
        lastText = ""
    }

    private fun hasAssetsModel(): Boolean {
        val files = runCatching { context.assets.list(MODEL_DIR_NAME)?.toSet() }.getOrNull()
            ?: return false
        return REQUIRED_FILES.all { it in files }
    }

    private fun hasDiskModel(dir: File): Boolean {
        return dir.isDirectory && REQUIRED_FILES.all { File(dir, it).isFile }
    }

    companion object {
        const val MODEL_DIR_NAME = "sherpa-onnx-streaming-zipformer-zh"
        private const val ENCODER_FILE = "encoder.int8.onnx"
        private const val DECODER_FILE = "decoder.onnx"
        private const val JOINER_FILE = "joiner.onnx"
        private const val TOKENS_FILE = "tokens.txt"
        private val REQUIRED_FILES = listOf(ENCODER_FILE, DECODER_FILE, JOINER_FILE, TOKENS_FILE)
    }
}
