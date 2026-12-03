package edu.interview.domain.usecase

import edu.interview.domain.model.AlignedWindowSample
import edu.interview.domain.model.AlertType
import edu.interview.domain.model.FeedbackAlert
import kotlin.math.abs

/**
 * Domain: M10 面试训练反馈规则引擎。
 * 规则：
 * 1. Pitch < -15° 或 |Yaw| > 20° 持续超过 1.5 秒触发仪态提醒；
 * 2. 有效发声时语速 < 150 字/分钟提示偏慢，> 280 字/分钟提示偏快；
 * 3. 均带冷却防抖，避免频繁刷屏。
 */
class InterviewFeedbackEngine {

    private var pitchLowSinceMs: Long? = null
    private var yawOffSinceMs: Long? = null
    private val lastAlertMs = mutableMapOf<AlertType, Long>()
    var postureDeviationCount: Int = 0
        private set

    fun reset() {
        pitchLowSinceMs = null
        yawOffSinceMs = null
        lastAlertMs.clear()
        postureDeviationCount = 0
    }

    fun evaluate(window: AlignedWindowSample): List<FeedbackAlert> {
        val nowMs = window.windowEndMs
        val alerts = mutableListOf<FeedbackAlert>()

        val pitch = window.avgPitch
        if (pitch != null && pitch < PITCH_LOW_DEG) {
            val start = pitchLowSinceMs ?: nowMs.also { pitchLowSinceMs = it }
            if (nowMs - start >= POSTURE_HOLD_MS && canEmit(AlertType.POSTURE_PITCH_LOW, nowMs)) {
                postureDeviationCount++
                alerts.add(
                    FeedbackAlert(
                        timestampMs = nowMs,
                        type = AlertType.POSTURE_PITCH_LOW,
                        message = "检测到持续低头（Pitch %.1f°），请抬头保持平视镜头".format(pitch)
                    )
                )
            }
        } else {
            pitchLowSinceMs = null
        }

        val yaw = window.avgYaw
        if (yaw != null && abs(yaw) > YAW_OFF_DEG) {
            val start = yawOffSinceMs ?: nowMs.also { yawOffSinceMs = it }
            if (nowMs - start >= POSTURE_HOLD_MS && canEmit(AlertType.POSTURE_YAW_OFF, nowMs)) {
                postureDeviationCount++
                alerts.add(
                    FeedbackAlert(
                        timestampMs = nowMs,
                        type = AlertType.POSTURE_YAW_OFF,
                        message = "检测到头部明显偏转（Yaw %.1f°），建议正对考官视角".format(yaw)
                    )
                )
            }
        } else {
            yawOffSinceMs = null
        }

        val spokenChars = MultimodalAligner.countSpokenChars(window.transcriptText)
        if (spokenChars >= MIN_CHARS_FOR_RATE) {
            when {
                window.charsPerMinute < SPEECH_SLOW_CPM && canEmit(AlertType.SPEECH_TOO_SLOW, nowMs) -> {
                    alerts.add(
                        FeedbackAlert(
                            timestampMs = nowMs,
                            type = AlertType.SPEECH_TOO_SLOW,
                            message = "当前语速偏慢（约 %.0f 字/分），可适当加快节奏".format(window.charsPerMinute)
                        )
                    )
                }
                window.charsPerMinute > SPEECH_FAST_CPM && canEmit(AlertType.SPEECH_TOO_FAST, nowMs) -> {
                    alerts.add(
                        FeedbackAlert(
                            timestampMs = nowMs,
                            type = AlertType.SPEECH_TOO_FAST,
                            message = "当前语速偏快（约 %.0f 字/分），注意停顿吐字清晰".format(window.charsPerMinute)
                        )
                    )
                }
            }
        }

        return alerts
    }

    private fun canEmit(type: AlertType, nowMs: Long): Boolean {
        val prev = lastAlertMs[type]
        if (prev != null && nowMs - prev < ALERT_COOLDOWN_MS) {
            return false
        }
        lastAlertMs[type] = nowMs
        return true
    }

    companion object {
        const val PITCH_LOW_DEG = -15.0
        const val YAW_OFF_DEG = 20.0
        const val POSTURE_HOLD_MS = 1500L
        const val SPEECH_SLOW_CPM = 150.0
        const val SPEECH_FAST_CPM = 280.0
        const val MIN_CHARS_FOR_RATE = 3
        const val ALERT_COOLDOWN_MS = 4000L
    }
}
