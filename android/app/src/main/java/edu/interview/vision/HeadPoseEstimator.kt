package edu.interview.vision

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.pow
import kotlin.math.sqrt

data class Pose(val yaw: Double, val pitch: Double, val roll: Double)

/**
 * Domain/Vision: M5 头部姿态估计，将列主序 4×4 变换矩阵分解为欧拉角（度）。
 */
object HeadPoseEstimator {

    // MediaPipe matrix: column-major; R = Rz(roll) * Ry(yaw) * Rx(pitch).
    fun estimate(m: FloatArray): Pose? {
        if (m.size != 16 || m.any { !it.isFinite() }) return null

        val r = DoubleArray(9)
        for (c in 0..2) {
            val norm = sqrt((0..2).sumOf { m[c * 4 + it].toDouble().pow(2) })
            if (norm < 1e-6) return null
            for (i in 0..2) {
                r[c * 3 + i] = m[c * 4 + i] / norm
            }
        }

        val yaw = asin((-r[2]).coerceIn(-1.0, 1.0))
        val pitch: Double
        val roll: Double
        if (abs(kotlin.math.cos(yaw)) > 1e-6) {
            pitch = atan2(r[5], r[8])
            roll = atan2(r[1], r[0])
        } else {
            pitch = atan2(-r[7], r[4])
            roll = 0.0
        }

        return Pose(
            yaw = Math.toDegrees(yaw),
            pitch = Math.toDegrees(pitch),
            roll = Math.toDegrees(roll)
        )
    }
}

data class ActionScore(val name: String, val score: Float)

object BlendshapeExtractor {
    fun top(scores: List<ActionScore>): List<ActionScore> {
        return scores.filter { it.score.isFinite() }
            .sortedByDescending { it.score }
            .take(5)
    }
}
