package edu.interview.domain.usecase

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Domain: M7 音频预处理。
 * 负责将 PCM16 小端字节流转为归一化浮点采样、执行线性重采样至目标采样率（16000Hz），
 * 并提供简单的 RMS 静音过滤辅助。
 */
object AudioPreprocessor {

    const val TARGET_SAMPLE_RATE = 16000

    fun pcm16ToFloat(pcmBytes: ByteArray, length: Int = pcmBytes.size): FloatArray {
        val sampleCount = length / 2
        val output = FloatArray(sampleCount)
        for (i in 0 until sampleCount) {
            val lo = pcmBytes[i * 2].toInt() and 0xFF
            val hi = pcmBytes[i * 2 + 1].toInt()
            val sample = (hi shl 8) or lo
            output[i] = (sample / 32768.0f).coerceIn(-1.0f, 1.0f)
        }
        return output
    }

    fun resampleLinear(
        samples: FloatArray,
        sourceRateHz: Int,
        targetRateHz: Int = TARGET_SAMPLE_RATE
    ): FloatArray {
        if (samples.isEmpty() || sourceRateHz <= 0 || sourceRateHz == targetRateHz) {
            return samples
        }
        val ratio = sourceRateHz.toDouble() / targetRateHz.toDouble()
        val outLength = maxOf(1, (samples.size / ratio).roundToInt())
        val resampled = FloatArray(outLength)
        for (i in 0 until outLength) {
            val srcPos = i * ratio
            val idx = srcPos.toInt().coerceIn(0, samples.lastIndex)
            val nextIdx = minOf(idx + 1, samples.lastIndex)
            val frac = (srcPos - idx).toFloat()
            resampled[i] = samples[idx] + (samples[nextIdx] - samples[idx]) * frac
        }
        return resampled
    }

    fun peakAmplitude(samples: FloatArray): Float {
        var peak = 0f
        for (s in samples) {
            val a = abs(s)
            if (a > peak) peak = a
        }
        return peak
    }
}
