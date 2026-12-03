package edu.interview.benchmark

import android.content.Context
import android.os.Environment
import java.io.File

/**
 * Data/Benchmark: 普通预览模式下使用的轻量耗时 CSV 记录器。
 */
class VisionMetricsRecorder(context: Context) : AutoCloseable {

    val file: File = File(
        context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir,
        "vision_${System.currentTimeMillis()}.csv"
    )

    private val writer = file.bufferedWriter().apply {
        write("frame_timestamp,image_conversion_ms,inference_ms,total_processing_ms,face_detected,frame_width,frame_height,processed_fps\n")
    }

    fun record(
        timestamp: Long,
        conversionMs: Double,
        inferenceMs: Double,
        totalMs: Double,
        faceDetected: Boolean,
        width: Int,
        height: Int,
        fps: Double
    ) {
        writer.write("$timestamp,$conversionMs,$inferenceMs,$totalMs,$faceDetected,$width,$height,$fps\n")
    }

    override fun close() {
        writer.flush()
        writer.close()
    }
}
