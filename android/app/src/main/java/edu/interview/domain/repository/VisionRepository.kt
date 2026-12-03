package edu.interview.domain.repository

import android.graphics.Bitmap
import edu.interview.vision.VisionResult

/**
 * Domain: 视觉推理仓库契约（M3–M5），便于后续 Part B/C 切换本地与远程执行。
 */
interface VisionRepository {
    fun initialize(): Result<Unit>
    fun analyzeFrame(bitmap: Bitmap, timestampMs: Long): Result<VisionResult>
    fun release()
}
