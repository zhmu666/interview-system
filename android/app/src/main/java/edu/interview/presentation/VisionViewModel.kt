package edu.interview.presentation

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import edu.interview.di.AppContainer
import edu.interview.domain.model.AsrSegment
import edu.interview.domain.model.FeedbackAlert
import edu.interview.domain.model.InterviewSummary
import edu.interview.domain.model.VisionFrameSample
import edu.interview.domain.usecase.AudioPreprocessor
import edu.interview.vision.VisionResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

/**
 * Presentation: 视觉分析、流式语音识别与多模态训练反馈页面状态。
 */
data class VisionUiState(
    val scenario: String = "S1",
    val repeat: Int = 1,
    val benchStatus: String = "实验未开始",
    val cameraRunning: Boolean = false,
    val audioRunning: Boolean = false,
    val visionMessage: String = "等待开始",
    val visionTiming: String = "",
    val latestVision: VisionResult? = null,
    val audioStatus: String = "未录音",
    val liveTranscript: String = "",
    val asrLatencyText: String = "",
    val activeAlerts: List<FeedbackAlert> = emptyList(),
    val summary: InterviewSummary? = null
)

/**
 * Presentation: 协调端侧视觉（M2–M5）、流式音频识别（M6–M8）、
 * 1 秒多模态滑动对齐（M9）及面试实时/汇总反馈（M10）。
 */
class VisionViewModel(private val container: AppContainer) : ViewModel() {

    private val _uiState = MutableStateFlow(VisionUiState())
    val uiState: StateFlow<VisionUiState> = _uiState.asStateFlow()

    val benchmark = container.createBenchmarkControl()
    private val audio = container.createAudioCaptureManager()
    private val asr = container.createAsrRepository()
    private val aligner = container.createMultimodalAligner()
    private val feedbackEngine = container.createFeedbackEngine()
    private val asrExecutor = Executors.newSingleThreadExecutor()

    private var alignJob: Job? = null
    private var sessionStartMs: Long = 0L
    private val committedTranscript = StringBuilder()

    init {
        viewModelScope.launch {
            while (isActive) {
                benchmark.tick()
                _uiState.update { it.copy(benchStatus = benchmark.status) }
                delay(250)
            }
        }
    }

    fun selectScenario(scenario: String) {
        _uiState.update { it.copy(scenario = scenario) }
    }

    fun cycleRepeat() {
        _uiState.update { it.copy(repeat = it.repeat % 3 + 1) }
    }

    fun startBenchmark() {
        val current = _uiState.value
        runCatching { benchmark.start(current.scenario, current.repeat) }
            .onFailure { err ->
                _uiState.update { it.copy(visionMessage = err.message ?: "实验启动失败") }
            }
    }

    fun stopBenchmark() {
        benchmark.stop()
    }

    fun setCameraRunning(running: Boolean) {
        if (running) {
            ensureSessionStarted()
            _uiState.update { it.copy(cameraRunning = true, summary = null) }
        } else {
            benchmark.stop()
            _uiState.update {
                it.copy(
                    cameraRunning = false,
                    latestVision = null,
                    visionMessage = "已停止"
                )
            }
            maybeFinalizeSummary()
        }
    }

    fun onCameraPermissionDenied() {
        _uiState.update { it.copy(visionMessage = "摄像头权限被拒绝，请在设置中授权") }
    }

    fun onVisionFrame(value: VisionResult, msg: String, timeText: String) {
        val nowMs = SystemClock.elapsedRealtime()
        aligner.recordVision(
            VisionFrameSample(
                timestampMs = nowMs,
                faceDetected = value.points.isNotEmpty(),
                pose = value.pose,
                actions = value.actions
            )
        )
        _uiState.update {
            it.copy(
                latestVision = value,
                visionMessage = msg,
                visionTiming = timeText
            )
        }
    }

    fun onVisionError(errorMsg: String) {
        _uiState.update { it.copy(visionMessage = errorMsg) }
    }

    fun startAudioAndAsr() {
        ensureSessionStarted()
        _uiState.update { it.copy(audioRunning = true, summary = null, asrLatencyText = "初始化 ASR...") }

        asrExecutor.execute {
            val initResult = asr.initialize()
            initResult.onFailure { err ->
                _uiState.update {
                    it.copy(asrLatencyText = "ASR 未启用：${err.message}")
                }
            }.onSuccess {
                _uiState.update { it.copy(asrLatencyText = "流式 ASR 已就绪（16kHz）") }
            }
        }

        audio.start(
            onStatus = { status ->
                _uiState.update { it.copy(audioStatus = status) }
            },
            onPcmChunk = { bytes, length, tsMs ->
                asrExecutor.execute {
                    val floats = AudioPreprocessor.pcm16ToFloat(bytes, length)
                    asr.acceptAudio(floats, AudioPreprocessor.TARGET_SAMPLE_RATE, tsMs)
                        .onSuccess { segment ->
                            if (segment != null) {
                                handleAsrSegment(segment)
                            }
                        }
                }
            }
        )
    }

    fun onAudioPermissionDenied() {
        _uiState.update { it.copy(audioStatus = "麦克风权限被拒绝") }
    }

    fun stopAudioAndAsr() {
        audio.stop()
        asrExecutor.execute {
            asr.finishStream(SystemClock.elapsedRealtime()).onSuccess { segment ->
                if (segment != null) {
                    handleAsrSegment(segment)
                }
            }
        }
        _uiState.update { it.copy(audioRunning = false) }
        maybeFinalizeSummary()
    }

    fun onHostStop() {
        audio.stop()
        benchmark.stop()
        _uiState.update { it.copy(cameraRunning = false, audioRunning = false) }
        maybeFinalizeSummary()
    }

    private fun handleAsrSegment(segment: AsrSegment) {
        aligner.recordAsr(segment)
        if (segment.isFinal) {
            committedTranscript.append(segment.text)
        }
        val display = if (segment.isFinal) {
            committedTranscript.toString()
        } else {
            committedTranscript.toString() + segment.text
        }
        _uiState.update {
            it.copy(
                liveTranscript = display,
                asrLatencyText = "ASR 分片耗时 %.1fms".format(segment.latencyMs)
            )
        }
    }

    private fun ensureSessionStarted() {
        if (sessionStartMs == 0L || (!_uiState.value.cameraRunning && !_uiState.value.audioRunning)) {
            sessionStartMs = SystemClock.elapsedRealtime()
            aligner.reset()
            feedbackEngine.reset()
            committedTranscript.clear()
            _uiState.update {
                it.copy(
                    liveTranscript = "",
                    activeAlerts = emptyList(),
                    summary = null
                )
            }
        }
        if (alignJob == null || alignJob?.isActive != true) {
            alignJob = viewModelScope.launch(container.dispatchers.default) {
                while (isActive) {
                    delay(1000)
                    val state = _uiState.value
                    if (!state.cameraRunning && !state.audioRunning) continue
                    val window = aligner.alignWindow(SystemClock.elapsedRealtime())
                    val newAlerts = feedbackEngine.evaluate(window)
                    if (newAlerts.isNotEmpty()) {
                        _uiState.update { prev ->
                            prev.copy(activeAlerts = (newAlerts + prev.activeAlerts).take(5))
                        }
                    }
                }
            }
        }
    }

    private fun maybeFinalizeSummary() {
        val state = _uiState.value
        if (!state.cameraRunning && !state.audioRunning && sessionStartMs > 0L) {
            val endMs = SystemClock.elapsedRealtime()
            val summary = aligner.buildSummary(
                sessionStartMs = sessionStartMs,
                sessionEndMs = endMs,
                postureDeviationCount = feedbackEngine.postureDeviationCount
            )
            _uiState.update { it.copy(summary = summary) }
        }
    }

    override fun onCleared() {
        super.onCleared()
        alignJob?.cancel()
        benchmark.shutdown()
        audio.close()
        asrExecutor.execute { asr.release() }
        asrExecutor.shutdown()
    }
}

class VisionViewModelFactory(private val container: AppContainer) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return VisionViewModel(container) as T
    }
}
