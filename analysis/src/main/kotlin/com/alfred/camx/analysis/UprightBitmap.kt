package com.alfred.camx.analysis

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint

/**
 * Xoay khung hình cho người đứng thẳng, dùng lại một vùng nhớ cho mọi khung.
 *
 * Không dùng `ImageProcessingOptions.setRotationDegrees` của MediaPipe: với Pose Landmarker 1.3.0,
 * ảnh nằm nghiêng hoặc lộn ngược cho ra khung xương sai. Xem PoseDetectorTest.
 */
internal class UprightBitmap {
    private val paint = Paint().apply {
        blendMode = BlendMode.SRC
        isFilterBitmap = false
    }
    private val matrix = Matrix()
    private var target: Bitmap? = null

    /** Ảnh trả về chỉ dùng được tới lần gọi kế tiếp. [degrees] là bội của 90, theo chiều kim đồng hồ. */
    fun rotate(source: Bitmap, degrees: Int): Bitmap {
        if (degrees == 0) return source
        val width = if (degrees == 180) source.width else source.height
        val height = if (degrees == 180) source.height else source.width
        val result = target?.takeIf { it.width == width && it.height == height }
            ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { target = it }

        matrix.setRotate(degrees.toFloat())
        // Xoay quanh gốc tọa độ đẩy ảnh ra ngoài khung, nên phải kéo lại.
        matrix.postTranslate(
            if (degrees == 270) 0f else width.toFloat(),
            if (degrees == 90) 0f else height.toFloat(),
        )
        Canvas(result).drawBitmap(source, matrix, paint)
        return result
    }
}
