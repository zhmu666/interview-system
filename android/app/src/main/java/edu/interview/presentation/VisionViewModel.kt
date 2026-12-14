package edu.interview.presentation

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import edu.interview.di.AppContainer
import edu.interview.domain.model.AsrSegment
import edu.interview.domain.model.FeedbackAlert
import edu.interview.domain.model.InterviewSummary
import edu.interview.domain.model.NetworkProfile
import edu.interview.domain.model.PartitionFrameResult
import edu.interview.domain.model.PartitionMode
import edu.interview.domain.model.PartitionSwitchEvent
import edu.interview.domain.model.RuntimeTelemetry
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Presentation: 视觉分析、Part B 切分配置、Part C 运行时动态自适应、流式语音识别与反馈状态。
 */
data class VisionUiState(
    val serverUrl: String = "http://10.0.2.2:8000",
    val autoAdaptive: Boolean = false,
    val simulatedLowBattery: Boolean = false,
    val partitionMode: PartitionMode = PartitionMode.LOCAL_ALL,
    val networkProfile: NetworkProfile = NetworkProfile.UNLIMITED,
    val telemetry: RuntimeTelemetry? = null,
    val switchLogs: List<String> = emptyList(),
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
 * Presentation: 协调端云切分、Part C 动态重切分调度、流式音频识别与多模态反馈。
 */
class VisionViewModel(
    private val container: AppContainer,
    initialServerUrl: String = "http://10.0.2.2:8000"
) : ViewModel() {

    private val _uiState = MutableStateFlow(VisionUiState(serverUrl = initialServerUrl))
    val uiState: StateFlow<VisionUiState> = _uiState.asStateFlow()

    val benchmark = container.createBenchmarkControl()
    val visionRepository = container.createPartitionedVisionRepository()
    private val stateMonitor = container.createRuntimeStateMonitor()
    private val decider = container.createAdaptiveDecider()
    private val audio = container.createAudioCaptureManager()
    private val asr = container.createAsrRepository()
    private val aligner = container.createMultimodalAligner()
    private val feedbackEngine = container.createFeedbackEngine()
    private val asrExecutor = Executors.newSingleThreadExecutor()

    private var alignJob: Job? = null
    private var adaptiveJob: Job? = null
    private var sessionStartMs: Long = 0L
    private val committedTranscript = StringBuilder()

    init {
        stateMonitor.start()
        viewModelScope.launch {
            while (isActive) {
                benchmark.tick()
                _uiState.update { it.copy(benchStatus = benchmark.status) }
                delay(250)
            }
        }
        viewModelScope.launch {
            stateMonitor.telemetry.collect { snap ->
                _uiState.update { it.copy(telemetry = snap) }
            }
        }
    }

    fun updateServerUrl(url: String) {
        _uiState.update { it.copy(serverUrl = url) }
        syncPartitionConfig()
    }

    fun toggleAutoAdaptive(enabled: Boolean) {
        decider.reset()
        _uiState.update { it.copy(autoAdaptive = enabled) }
        syncPartitionConfig()
        if (enabled) {
            startAdaptiveLoop()
        } else {
            adaptiveJob?.cancel()
            adaptiveJob = null
        }
    }

    fun toggleSimulatedLowBattery(enabled: Boolean) {
        stateMonitor.setSimulatedLowBattery(enabled)
        _uiState.update { it.copy(simulatedLowBattery = enabled) }
        if (_uiState.value.autoAdaptive && _uiState.value.cameraRunning) {
            evaluateAdaptiveSwitch(stateMonitor.refresh())
        }
    }

    fun selectPartitionMode(mode: PartitionMode) {
        _uiState.update { it.copy(autoAdaptive = false, partitionMode = mode) }
        adaptiveJob?.cancel()
        adaptiveJob = null
        syncPartitionConfig()
    }

    fun selectNetworkProfile(profile: NetworkProfile) {
        _uiState.update { it.copy(networkProfile = profile) }
        syncPartitionConfig()
    }

    fun selectScenario(scenario: String) {
        _uiState.update { it.copy(scenario = scenario) }
    }

    fun cycleRepeat() {
        _uiState.update { it.copy(repeat = it.repeat % 3 + 1) }
    }

    fun startBenchmark() {
        val current = _uiState.value
        runCatching {
            benchmark.start(
                scene = current.scenario,
                repeatCount = current.repeat,
                mode = current.partitionMode,
                profile = current.networkProfile
            )
        }.onFailure { err ->
            _uiState.update { it.copy(visionMessage = err.message ?: "实验启动失败") }
        }
    }

    fun stopBenchmark() {
        benchmark.stop()
    }

    fun setCameraRunning(running: Boolean) {
        if (running) {
            syncPartitionConfig()
            ensureSessionStarted()
            _uiState.update { it.copy(cameraRunning = true, summary = null) }
            if (_uiState.value.autoAdaptive) {
                startAdaptiveLoop()
            }
        } else {
            benchmark.stop()
            adaptiveJob?.cancel()
            adaptiveJob = null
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

    fun onPartitionedFrame(partResult: PartitionFrameResult, msg: String, timeText: String) {
        val value = partResult.visionResult
        if (partResult.mode == PartitionMode.LOCAL_ALL) {
            stateMonitor.recordLocalProcessingSample(
                partResult.localConversionMs + partResult.localInferenceMs
            )
        } else {
            stateMonitor.recordRttSample(partResult.networkRoundtripMs)
        }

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

    @Synchronized
    fun onRemoteFailure(attemptedMode: PartitionMode) {
        val state = _uiState.value
        if (!state.autoAdaptive || !state.cameraRunning || state.partitionMode != attemptedMode) return
        stateMonitor.markServerUnreachable()
        // Wi-Fi may still be connected while the inference service is unavailable.
        evaluateAdaptiveSwitch(stateMonitor.refresh().copy(networkAvailable = false))
    }

    fun onVisionError(errorMsg: String) {
        _uiState.update { it.copy(visionMessage = errorMsg) }
    }

    fun startAudioAndAsr() {
        ensureSessionStarted()
        _uiState.update { it.copy(audioRunning = true, summary = null, asrLatencyText = "初始化 ASR...") }

        asrExecutor.execute {
            asr.initialize()
                .onFailure { err -> _uiState.update { it.copy(asrLatencyText = "ASR 未启用：${err.message}") } }
                .onSuccess { _uiState.update { it.copy(asrLatencyText = "流式 ASR 已就绪（16kHz）") } }
        }

        audio.start(
            onStatus = { status -> _uiState.update { it.copy(audioStatus = status) } },
            onPcmChunk = { bytes, length, tsMs ->
                asrExecutor.execute {
                    val floats = AudioPreprocessor.pcm16ToFloat(bytes, length)
                    asr.acceptAudio(floats, AudioPreprocessor.TARGET_SAMPLE_RATE, tsMs)
                        .onSuccess { segment -> if (segment != null) handleAsrSegment(segment) }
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
                if (segment != null) handleAsrSegment(segment)
            }
        }
        _uiState.update { it.copy(audioRunning = false) }
        maybeFinalizeSummary()
    }

    fun onHostStop() {
        audio.stop()
        benchmark.stop()
        adaptiveJob?.cancel()
        adaptiveJob = null
        _uiState.update { it.copy(cameraRunning = false, audioRunning = false) }
        maybeFinalizeSummary()
    }

    private fun startAdaptiveLoop() {
        if (adaptiveJob?.isActive == true) return
        adaptiveJob = viewModelScope.launch(container.dispatchers.io) {
            while (isActive) {
                if (_uiState.value.autoAdaptive && _uiState.value.cameraRunning) {
                    if (_uiState.value.partitionMode == PartitionMode.LOCAL_ALL) {
                        val rtt = visionRepository.probeRttMs()
                        if (rtt != null) {
                            stateMonitor.recordRttSample(rtt)
                        } else {
                            stateMonitor.markServerUnreachable()
                        }
                    }
                    val snap = stateMonitor.refresh()
                    evaluateAdaptiveSwitch(snap)
                }
                delay(2000)
            }
        }
    }

    @Synchronized
    private fun evaluateAdaptiveSwitch(snap: RuntimeTelemetry) {
        if (!_uiState.value.autoAdaptive || !_uiState.value.cameraRunning) return
        val current = _uiState.value.partitionMode
        val event: PartitionSwitchEvent = decider.decide(current, snap) ?: return
        benchmark.recordSwitch(event)
        val timeLabel = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val logEntry = "[$timeLabel] ${event.fromMode.label} → ${event.toMode.label}：${event.reason}"
        _uiState.update { prev ->
            prev.copy(
                partitionMode = event.toMode,
                switchLogs = (listOf(logEntry) + prev.switchLogs).take(6)
            )
        }
        syncPartitionConfig()
    }

    private fun syncPartitionConfig() {
        viewModelScope.launch(container.dispatchers.io) {
            val state = _uiState.value
            visionRepository.updateNetworkConfig(
                baseUrl = state.serverUrl,
                mode = state.partitionMode,
                profile = state.networkProfile,
                keepAlive = state.autoAdaptive
            )
        }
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
        adaptiveJob?.cancel()
        stateMonitor.stop()
        benchmark.shutdown()
        audio.close()
        asrExecutor.execute { asr.release() }
        asrExecutor.shutdown()
    }
}

class VisionViewModelFactory(
    private val container: AppContainer,
    private val initialServerUrl: String
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return VisionViewModel(container, initialServerUrl) as T
    }
}
