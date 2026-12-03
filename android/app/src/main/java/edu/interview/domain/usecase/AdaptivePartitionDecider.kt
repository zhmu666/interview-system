package edu.interview.domain.usecase

import edu.interview.domain.model.PartitionMode
import edu.interview.domain.model.PartitionSwitchEvent
import edu.interview.domain.model.RuntimeTelemetry

/**
 * Domain: Part C 运行时动态重切分决策器。
 * 采用滞回区间（回切 RTT > 160ms，恢复 RTT < 110ms）与 5 秒冷却窗口，
 * 避免临界带宽下频繁震荡；断网或高延迟保护不受冷却限制。
 */
class AdaptivePartitionDecider {

    private var lastSwitchMs: Long = 0L
    private var highRttStreak: Int = 0
    private var goodRttStreak: Int = 0

    fun reset() {
        lastSwitchMs = 0L
        highRttStreak = 0
        goodRttStreak = 0
    }

    fun decide(
        currentMode: PartitionMode,
        telemetry: RuntimeTelemetry
    ): PartitionSwitchEvent? {
        val nowMs = telemetry.timestampMs
        val rtt = telemetry.rttMs
        val lowPowerOrHot = telemetry.simulatedLowBattery ||
            (!telemetry.isCharging && telemetry.batteryPct in 0..LOW_BATTERY_PCT) ||
            telemetry.thermalStatus >= THERMAL_MODERATE ||
            (telemetry.localAvgMs != null && telemetry.localAvgMs > LOCAL_SLOW_MS)

        if (!telemetry.networkAvailable) {
            highRttStreak = 0
            goodRttStreak = 0
            if (currentMode != PartitionMode.LOCAL_ALL) {
                lastSwitchMs = nowMs
                return PartitionSwitchEvent(
                    timestampMs = nowMs,
                    fromMode = currentMode,
                    toMode = PartitionMode.LOCAL_ALL,
                    reason = "网络不可用，立即切回全本地兜底",
                    rttMs = rtt,
                    batteryPct = telemetry.batteryPct
                )
            }
            return null
        }

        if (rtt != null && rtt > RTT_HIGH_THRESHOLD_MS) {
            highRttStreak++
            goodRttStreak = 0
        } else if (rtt != null && rtt < RTT_GOOD_THRESHOLD_MS) {
            goodRttStreak++
            highRttStreak = 0
        } else {
            highRttStreak = 0
            goodRttStreak = 0
        }

        // 1. 弱网回切本地保护（远程模式下连续 2 次高 RTT 立即回切）
        if (currentMode != PartitionMode.LOCAL_ALL && highRttStreak >= STREAK_REQUIRED) {
            lastSwitchMs = nowMs
            highRttStreak = 0
            return PartitionSwitchEvent(
                timestampMs = nowMs,
                fromMode = currentMode,
                toMode = PartitionMode.LOCAL_ALL,
                reason = "网络 RTT 连续升高（%.0f ms > 160 ms），自动切回全本地".format(rtt),
                rttMs = rtt,
                batteryPct = telemetry.batteryPct
            )
        }

        // 2. 非紧急切换遵循 5 秒防抖冷却窗口
        if (lastSwitchMs > 0L && nowMs - lastSwitchMs < COOLDOWN_MS) {
            return null
        }

        // 3. 低电/发热/端侧高负载且网络良好 -> 卸载到 M2后切分
        if (currentMode == PartitionMode.LOCAL_ALL &&
            lowPowerOrHot &&
            goodRttStreak >= STREAK_REQUIRED
        ) {
            lastSwitchMs = nowMs
            goodRttStreak = 0
            val triggerTag = when {
                telemetry.simulatedLowBattery -> "模拟低电量/高负载"
                !telemetry.isCharging && telemetry.batteryPct in 0..LOW_BATTERY_PCT ->
                    "电量偏低(${telemetry.batteryPct}%)"
                telemetry.thermalStatus >= THERMAL_MODERATE ->
                    "设备发热(thermal=${telemetry.thermalStatus})"
                else -> "端侧计算耗时较高(%.1fms)".format(telemetry.localAvgMs ?: 0.0)
            }
            val rttLabel = "%.0f".format(rtt)
            return PartitionSwitchEvent(
                timestampMs = nowMs,
                fromMode = currentMode,
                toMode = PartitionMode.SPLIT_AFTER_M2,
                reason = "$triggerTag 且网络良好（RTT $rttLabel ms），卸载至 M2后切分",
                rttMs = rtt,
                batteryPct = telemetry.batteryPct
            )
        }

        // 4. 电量充裕/插电、无发热且端侧快 -> 切回全本地获取最高帧率
        val powerAndLoadHealthy = !telemetry.simulatedLowBattery &&
            (telemetry.isCharging || telemetry.batteryPct > LOW_BATTERY_PCT + 5) &&
            telemetry.thermalStatus < THERMAL_MODERATE &&
            (telemetry.localAvgMs == null || telemetry.localAvgMs <= LOCAL_FAST_MS)

        if (currentMode != PartitionMode.LOCAL_ALL && powerAndLoadHealthy) {
            lastSwitchMs = nowMs
            return PartitionSwitchEvent(
                timestampMs = nowMs,
                fromMode = currentMode,
                toMode = PartitionMode.LOCAL_ALL,
                reason = "电量与负载恢复正常，切回全本地获取最高帧率",
                rttMs = rtt,
                batteryPct = telemetry.batteryPct
            )
        }

        return null
    }

    companion object {
        const val RTT_HIGH_THRESHOLD_MS = 160.0
        const val RTT_GOOD_THRESHOLD_MS = 110.0
        const val LOW_BATTERY_PCT = 25
        const val THERMAL_MODERATE = 2
        const val LOCAL_SLOW_MS = 55.0
        const val LOCAL_FAST_MS = 45.0
        const val COOLDOWN_MS = 5000L
        const val STREAK_REQUIRED = 2
    }
}
