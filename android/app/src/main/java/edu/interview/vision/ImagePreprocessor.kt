package edu.interview.vision

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageProxy

/**
 * Data/Vision: M2 图像预处理。
 * 使用 CameraX 原生转换生成软件 ARGB_8888 Bitmap，避免 Kotlin 层逐像素循环拷贝。
 */
object ImagePreprocessor {

    fun convert(frame: ImageProxy): Bitmap {
        val raw = frame.toBitmap()
        val rotation = frame.imageInfo.rotationDegrees
        if (rotation == 0) {
            return raw
        }
        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, false)
        if (rotated !== raw) {
            raw.recycle()
        }
        return rotated
    }
}
