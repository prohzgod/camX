package com.alfred.camx.effects

import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** Gộp nhiều tấm chụp liền nhau cùng một cảnh. */
enum class Merge {
    /** Lấy giá trị ở giữa: ai đi ngang qua mà không đứng yên thì biến mất. */
    MEDIAN,

    /** Lấy trung bình: nhiễu của ảnh tối giảm đi. */
    MEAN,
}

/**
 * Căn các tấm theo tấm đầu rồi gộp từng điểm ảnh. Máy cầm tay luôn xê dịch, nên phải căn trước.
 *
 * Chạy trên CPU, chia theo hàng cho nhiều nhân. Ảnh 4 MP với 6 tấm mất khoảng một tới hai giây.
 */
suspend fun mergeBurst(frames: List<Bitmap>, merge: Merge): Bitmap = coroutineScope {
    require(frames.isNotEmpty())
    val first = frames.first()
    val width = first.width
    val height = first.height
    val sized = frames.map { if (it.width == width && it.height == height) it else Bitmap.createScaledBitmap(it, width, height, true) }
    val reference = grayOf(first, null)
    val shifts = sized.map { frame ->
        if (frame === sized.first()) 0 to 0 else findShift(reference, grayOf(frame, null)).let { (it.x * width).toInt() to (it.y * height).toInt() }
    }
    val out = IntArray(width * height)
    val bands = Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
    (0 until bands).map { band ->
        async(Dispatchers.Default) {
            val lines = Array(sized.size) { IntArray(width) }
            val values = IntArray(sized.size)
            for (y in band until height step bands) {
                sized.forEachIndexed { k, frame ->
                    frame.getPixels(lines[k], 0, width, 0, (y + shifts[k].second).coerceIn(0, height - 1), width, 1)
                }
                for (x in 0 until width) {
                    var color = 0xFF shl 24
                    for (shift in CHANNELS) {
                        for (k in sized.indices) {
                            val at = (x + shifts[k].first).coerceIn(0, width - 1)
                            values[k] = lines[k][at] shr shift and 0xFF
                        }
                        color = color or (combine(values, merge) shl shift)
                    }
                    out[y * width + x] = color
                }
            }
        }
    }.awaitAll()
    Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { setPixels(out, 0, width, 0, 0, width, height) }
}

private val CHANNELS = intArrayOf(16, 8, 0)

private fun combine(values: IntArray, merge: Merge): Int {
    if (merge == Merge.MEAN) return values.sum() / values.size
    // Ít phần tử nên sắp xếp chèn là nhanh nhất.
    for (i in 1 until values.size) {
        val value = values[i]
        var j = i - 1
        while (j >= 0 && values[j] > value) {
            values[j + 1] = values[j]
            j--
        }
        values[j + 1] = value
    }
    return values[values.size / 2]
}
