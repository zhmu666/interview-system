package edu.interview.domain.usecase

import edu.interview.domain.model.AlignedWindowSample
import edu.interview.domain.model.AsrSegment
import edu.interview.domain.model.InterviewSummary
import edu.interview.domain.model.VisionFrameSample
import edu.interview.vision.ActionScore

/**
 * Domain: M9 多模态时间戳对齐与汇总器。
 * 将视觉帧（M3–M5）与语音识别文本（M8）按 1 秒滑动窗口对齐，并在结束时生成完整复盘时间轴。
 */
class MultimodalAligner {

    private val visionSamples = mutableListOf<VisionFrameSample>()
    private val finalSegments = mutableListOf<AsrSegment>()
    private var activePartial: AsrSegment? = null

    @Synchronized
    fun reset() {
        visionSamples.clear()
        finalSegments.clear()
        activePartial = null
    }

    @Synchronized
    fun recordVision(sample: VisionFrameSample) {
        visionSamples.add(sample)
    }

    @Synchronized
    fun recordAsr(segment: AsrSegment) {
        if (segment.isFinal) {
            finalSegments.add(segment)
            activePartial = null
        } else {
            activePartial = segment
        }
    }

    @Synchronized
    fun alignWindow(nowMs: Long, windowMs: Long = DEFAULT_WINDOW_MS): AlignedWindowSample {
        val startMs = nowMs - windowMs
        return computeWindow(startMs, nowMs)
    }

    @Synchronized
    fun buildSummary(
        sessionStartMs: Long,
        sessionEndMs: Long,
        postureDeviationCount: Int
    ): InterviewSummary {
        val durationMs = maxOf(1L, sessionEndMs - sessionStartMs)
        val timeline = mutableListOf<AlignedWindowSample>()
        var cursor = sessionStartMs
        while (cursor < sessionEndMs) {
            val next = minOf(sessionEndMs, cursor + DEFAULT_WINDOW_MS)
            timeline.add(computeWindow(cursor, next))
            cursor = next
        }

        val fullTranscript = buildString {
            finalSegments.forEach { append(it.text) }
            activePartial?.let { append(it.text) }
        }
        val totalChars = countSpokenChars(fullTranscript)
        val avgCpm = totalChars * 60_000.0 / durationMs
        val faceRate = if (visionSamples.isEmpty()) {
            0.0
        } else {
            visionSamples.count { it.faceDetected }.toDouble() / visionSamples.size
        }

        val notes = buildObservableActionNotes()
        return InterviewSummary(
            durationMs = durationMs,
            totalChars = totalChars,
            avgCharsPerMinute = avgCpm,
            postureDeviationCount = postureDeviationCount,
            faceDetectedRate = faceRate,
            observableActionNotes = notes,
            timeline = timeline,
            fullTranscript = fullTranscript
        )
    }

    private fun computeWindow(startMs: Long, endMs: Long): AlignedWindowSample {
        val frames = visionSamples.filter { it.timestampMs > startMs && it.timestampMs <= endMs }
        val poses = frames.mapNotNull { it.pose }
        val faceRate = if (frames.isEmpty()) 0.0 else frames.count { it.faceDetected }.toDouble() / frames.size

        val avgActions = frames.flatMap { it.actions }
            .groupBy { it.name }
            .map { (name, list) -> ActionScore(name, list.map { it.score }.average().toFloat()) }
            .sortedByDescending { it.score }
            .take(3)

        val allSegments = if (activePartial != null) finalSegments + activePartial!! else finalSegments
        val overlapping = allSegments.filter { seg ->
            seg.endMs > startMs && seg.endMs <= endMs
        }
        val text = overlapping.joinToString("") { it.text }
        val windowDurationMs = maxOf(1L, endMs - startMs)
        val chars = countSpokenChars(text)
        val cpm = chars * 60_000.0 / windowDurationMs

        return AlignedWindowSample(
            windowStartMs = startMs,
            windowEndMs = endMs,
            avgYaw = if (poses.isEmpty()) null else poses.map { it.yaw }.average(),
            avgPitch = if (poses.isEmpty()) null else poses.map { it.pitch }.average(),
            avgRoll = if (poses.isEmpty()) null else poses.map { it.roll }.average(),
            faceRate = faceRate,
            topActions = avgActions,
            transcriptText = text,
            charsPerMinute = cpm
        )
    }

    private fun buildObservableActionNotes(): List<String> {
        val allActions = visionSamples.flatMap { it.actions }
        if (allActions.isEmpty()) return emptyList()

        return allActions.groupBy { it.name }
            .mapValues { (_, list) -> list.map { it.score }.average() }
            .entries
            .sortedByDescending { it.value }
            .take(3)
            .map { (name, avg) -> "可观察动作特征 $name 均值 %.3f（不推断主观情绪）".format(avg) }
    }

    companion object {
        const val DEFAULT_WINDOW_MS = 1000L

        fun countSpokenChars(text: String): Int {
            return text.count { !it.isWhitespace() && it !in PUNCTUATION }
        }

        private val PUNCTUATION = setOf('，', '。', '！', '？', '、', ',', '.', '!', '?', ';', '；', ':', '：')
    }
}
