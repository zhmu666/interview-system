package edu.interview.vision

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker

/**
 * Data/Vision: M3/M4/M5 本地共享推理处理器，封装 MediaPipe FaceLandmarker。
 */
class FaceLandmarkerProcessor(context: Context) : AutoCloseable {

    private val model = FaceLandmarker.createFromOptions(
        context,
        FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("face_landmarker.task").build())
            .setRunningMode(RunningMode.VIDEO)
            .setNumFaces(1)
            .setOutputFaceBlendshapes(true)
            .setOutputFacialTransformationMatrixes(true)
            .build()
    )

    fun process(bitmap: Bitmap, timeMs: Long): VisionResult {
        val raw = extractRawFeatures(bitmap, timeMs)
        val m4StartNs = SystemClock.elapsedRealtimeNanos()
        val topActions = BlendshapeExtractor.top(raw.rawBlendshapes)
        val m4EndNs = SystemClock.elapsedRealtimeNanos()

        val pose = raw.matrix?.let { HeadPoseEstimator.estimate(it) }
        val m5EndNs = SystemClock.elapsedRealtimeNanos()

        return VisionResult(
            points = raw.points,
            actions = topActions,
            pose = pose,
            inferenceMs = raw.m3Ms,
            m4Ms = (m4EndNs - m4StartNs) / 1e6,
            m5Ms = (m5EndNs - m4EndNs) / 1e6
        )
    }

    /**
     * 仅执行 M3，返回原始特征供 SPLIT_AFTER_M3 模式上传服务端做 M4/M5。
     */
    fun extractRawFeatures(bitmap: Bitmap, timeMs: Long): RawVisionFeatures {
        val image = BitmapImageBuilder(bitmap).build()
        try {
            val beginNs = SystemClock.elapsedRealtimeNanos()
            val result = model.detectForVideo(image, timeMs)
            val inferredNs = SystemClock.elapsedRealtimeNanos()

            val points = result.faceLandmarks().firstOrNull()
                ?.map { Triple(it.x(), it.y(), it.z()) }
                ?: emptyList()

            val blendshapes = if (result.faceBlendshapes().isPresent) {
                result.faceBlendshapes().get().firstOrNull()
                    ?.map { ActionScore(it.categoryName(), it.score()) }
                    ?: emptyList()
            } else {
                emptyList()
            }

            val matrix = if (result.facialTransformationMatrixes().isPresent) {
                result.facialTransformationMatrixes().get().firstOrNull()
            } else {
                null
            }

            return RawVisionFeatures(
                points = points,
                rawBlendshapes = blendshapes,
                matrix = matrix,
                m3Ms = (inferredNs - beginNs) / 1e6
            )
        } finally {
            image.close()
        }
    }

    override fun close() {
        model.close()
    }
}

data class RawVisionFeatures(
    val points: List<Triple<Float, Float, Float>>,
    val rawBlendshapes: List<ActionScore>,
    val matrix: FloatArray?,
    val m3Ms: Double
)

data class VisionResult(
    val points: List<Triple<Float, Float, Float>>,
    val actions: List<ActionScore>,
    val pose: Pose?,
    val inferenceMs: Double,
    val m4Ms: Double,
    val m5Ms: Double
)
