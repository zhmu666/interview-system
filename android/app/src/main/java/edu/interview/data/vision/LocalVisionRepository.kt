package edu.interview.data.vision

import android.content.Context
import android.graphics.Bitmap
import edu.interview.domain.repository.VisionRepository
import edu.interview.vision.FaceLandmarkerProcessor
import edu.interview.vision.VisionResult

/**
 * Data/Vision: 本地视觉推理仓库实现（封装 MediaPipe FaceLandmarkerProcessor）。
 */
class LocalVisionRepository(private val context: Context) : VisionRepository {

    @Volatile
    private var processor: FaceLandmarkerProcessor? = null

    override fun initialize(): Result<Unit> = runCatching {
        if (processor == null) {
            processor = FaceLandmarkerProcessor(context)
        }
    }

    override fun analyzeFrame(bitmap: Bitmap, timestampMs: Long): Result<VisionResult> = runCatching {
        val active = processor ?: error("视觉推理模型尚未初始化")
        active.process(bitmap, timestampMs)
    }

    override fun release() {
        processor?.close()
        processor = null
    }
}
