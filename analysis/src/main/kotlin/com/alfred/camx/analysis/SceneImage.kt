package com.alfred.camx.analysis

import android.graphics.Bitmap

/**
 * Ảnh thu nhỏ, khớp và phần có người của cùng một khung hình.
 *
 * @param landmarks rỗng khi không có người.
 * @param mask null khi không có người.
 * @param photoToPreviewDegrees giống như trong [PoseFrame].
 */
class SceneFrame(
    val image: SceneImage,
    val photoToPreviewDegrees: Int,
    val landmarks: List<PoseLandmark> = emptyList(),
    val mask: PersonMask? = null,
)

/** Khung hình thu nhỏ, đủ để tìm đường nét và chủ thể của cảnh. Đã xoay đúng chiều như ảnh sẽ chụp. */
class SceneImage(val width: Int, val height: Int, val red: FloatArray, val green: FloatArray, val blue: FloatArray) {
    val aspectRatio: Float get() = width.toFloat() / height

    companion object {
        /** Cạnh dài tối thiểu sau khi thu nhỏ; khung 640 × 480 thì ra 320 × 240. Nhỏ hơn nữa là mất các đường mảnh. */
        const val LONG_SIDE = 240

        /** Trung bình từng ô vuông pixel, để đường chéo không bị răng cưa. */
        fun from(bitmap: Bitmap): SceneImage {
            val step = (maxOf(bitmap.width, bitmap.height) / LONG_SIDE).coerceAtLeast(1)
            val width = bitmap.width / step
            val height = bitmap.height / step
            val red = FloatArray(width * height)
            val green = FloatArray(width * height)
            val blue = FloatArray(width * height)
            val rows = IntArray(bitmap.width * step)
            val share = 1f / (step * step)
            for (y in 0 until height) {
                bitmap.getPixels(rows, 0, bitmap.width, 0, y * step, bitmap.width, step)
                for (x in 0 until width) {
                    var r = 0
                    var g = 0
                    var b = 0
                    for (dy in 0 until step) {
                        for (dx in 0 until step) {
                            val color = rows[dy * bitmap.width + x * step + dx]
                            r += color shr 16 and 0xFF
                            g += color shr 8 and 0xFF
                            b += color and 0xFF
                        }
                    }
                    val at = y * width + x
                    red[at] = r * share
                    green[at] = g * share
                    blue[at] = b * share
                }
            }
            return SceneImage(width, height, red, green, blue)
        }
    }
}
