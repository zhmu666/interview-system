package edu.interview.domain.repository

import edu.interview.domain.model.AsrSegment

/**
 * Domain: 流式语音识别仓库契约（M8），便于后续 Part B/C 切换本地与远程 ASR。
 */
interface AsrRepository {
    fun initialize(): Result<Unit>
    fun acceptAudio(samples: FloatArray, sampleRateHz: Int, timestampMs: Long): Result<AsrSegment?>
    fun finishStream(timestampMs: Long): Result<AsrSegment?>
    fun release()
}
