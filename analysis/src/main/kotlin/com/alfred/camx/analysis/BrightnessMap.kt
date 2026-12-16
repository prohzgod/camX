package com.alfred.camx.analysis

import android.graphics.Bitmap
import kotlin.math.pow

/** Độ sáng của khung hình trên lưới thô, đủ để so mặt với nền. Giá trị tuyến tính theo ánh sáng, 0..1. */
class BrightnessMap(private val columns: Int, private val values: FloatArray) {
    private val rows = values.size / columns

    /** Trung bình các ô có tâm thỏa [include], tọa độ 0..1. Null nếu không có ô nào. */
    fun average(include: (x: Float, y: Float) -> Boolean): Float? {
        var sum = 0f
        var count = 0
        for (row in 0 until rows) {
            for (column in 0 until columns) {
                if (include((column + 0.5f) / columns, (row + 0.5f) / rows)) {
                    sum += values[row * columns + column]
                    count++
                }
            }
        }
        return if (count > 0) sum / count else null
    }

    companion object {
        /** Cạnh của mỗi ô, tính bằng pixel. */
        private const val STEP = 10

        private val LINEAR = FloatArray(256) { value ->
            val encoded = value / 255f
            if (encoded <= 0.04045f) encoded / 12.92f else ((encoded + 0.055f) / 1.055f).pow(2.4f)
        }

        /** Lấy một pixel ở giữa mỗi ô. */
        fun from(bitmap: Bitmap): BrightnessMap {
            val columns = bitmap.width / STEP
            val rows = bitmap.height / STEP
            val line = IntArray(bitmap.width)
            val values = FloatArray(columns * rows)
            for (row in 0 until rows) {
                bitmap.getPixels(line, 0, bitmap.width, 0, row * STEP + STEP / 2, bitmap.width, 1)
                for (column in 0 until columns) {
                    val color = line[column * STEP + STEP / 2]
                    values[row * columns + column] = 0.2126f * LINEAR[color shr 16 and 0xFF] +
                        0.7152f * LINEAR[color shr 8 and 0xFF] +
                        0.0722f * LINEAR[color and 0xFF]
                }
            }
            return BrightnessMap(columns, values)
        }
    }
}
