package edu.interview.domain.model

import edu.interview.vision.ActionScore
import edu.interview.vision.Pose
import edu.interview.vision.VisionResult

/**
 * Domain: Part B 支持的 4 种计算切分模式。
 */
enum class PartitionMode(val label: String, val modeCode: Int) {
    LOCAL_ALL("全本地", 0),
    REMOTE_ALL("全远程", 1),
    SPLIT_AFTER_M2("M2后切分", 2),
    SPLIT_AFTER_M3("M3后切分", 3)
}

/**
 * Domain: 可控网络带宽与 RTT 模拟档位。
 */
enum class NetworkProfile(val wireName: String, val label: String) {
    UNLIMITED("UNLIMITED", "局域网无限制"),
    WIFI_20M("WIFI_20M", "WiFi 20M"),
    MOBILE_4G_5M("4G_5M", "4G 5M"),
    WEAK_1M("WEAK_1M", "弱网 1M")
}

/**
 * Domain: 切分执行单帧结果与各段成本明细。
 */
data class PartitionFrameResult(
    val visionResult: VisionResult,
    val mode: PartitionMode,
    val networkProfile: NetworkProfile,
    val localConversionMs: Double,
    val localInferenceMs: Double,
    val networkRoundtripMs: Double,
    val remoteComputeMs: Double,
    val simulatedNetworkMs: Double,
    val uploadBytes: Int,
    val downloadBytes: Int,
    val outputWidth: Int,
    val outputHeight: Int
)

/**
 * Domain: 单帧视觉分析采样（M3–M5 输出）。
 */
data class VisionFrameSample(
    val timestampMs: Long,
    val faceDetected: Boolean,
    val pose: Pose?,
    val actions: List<ActionScore>
)

/**
 * Domain: 语音识别分片输出（M8 输出）。
 */
data class AsrSegment(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val isFinal: Boolean,
    val latencyMs: Double
)

/**
 * Domain: 1 秒滑动窗口对齐后的多模态状态（M9 输出）。
 */
data class AlignedWindowSample(
    val windowStartMs: Long,
    val windowEndMs: Long,
    val avgYaw: Double?,
    val avgPitch: Double?,
    val avgRoll: Double?,
    val faceRate: Double,
    val topActions: List<ActionScore>,
    val transcriptText: String,
    val charsPerMinute: Double
)

enum class AlertType {
    POSTURE_PITCH_LOW,
    POSTURE_YAW_OFF,
    SPEECH_TOO_SLOW,
    SPEECH_TOO_FAST
}

/**
 * Domain: M10 实时面试训练提醒。
 */
data class FeedbackAlert(
    val timestampMs: Long,
    val type: AlertType,
    val message: String
)

/**
 * Domain: 停止录制后的面试多模态复盘汇总（M10 输出）。
 */
data class InterviewSummary(
    val durationMs: Long,
    val totalChars: Int,
    val avgCharsPerMinute: Double,
    val postureDeviationCount: Int,
    val faceDetectedRate: Double,
    val observableActionNotes: List<String>,
    val timeline: List<AlignedWindowSample>,
    val fullTranscript: String
)

/**
 * Domain: Part C 运行时状态遥测快照（网络、电量、负载/热状态）。
 */
data class RuntimeTelemetry(
    val timestampMs: Long,
    val networkAvailable: Boolean,
    val rttMs: Double?,
    val batteryPct: Int,
    val isCharging: Boolean,
    val thermalStatus: Int,
    val localAvgMs: Double?,
    val simulatedLowBattery: Boolean = false
)

/**
 * Domain: Part C 运行时重切分事件记录。
 */
data class PartitionSwitchEvent(
    val timestampMs: Long,
    val fromMode: PartitionMode,
    val toMode: PartitionMode,
    val reason: String,
    val rttMs: Double?,
    val batteryPct: Int
)
