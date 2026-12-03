package edu.interview.domain.model

import edu.interview.vision.ActionScore
import edu.interview.vision.Pose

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
