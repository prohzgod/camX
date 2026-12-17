package com.alfred.camx.effects

import android.graphics.Bitmap
import com.alfred.camx.analysis.PersonMask
import kotlin.math.abs

/** Ảnh xám nhỏ để so hai lần bấm máy. @param weight 0 ở chỗ có người, vì người thì đã đi chỗ khác. */
internal class GrayImage(val width: Int, val height: Int, val values: IntArray, val weight: IntArray)

/** Ảnh thứ hai bị xê dịch bao nhiêu so với ảnh đầu, tính theo phần của chiều rộng và chiều cao. */
internal data class Shift(val x: Float, val y: Float)

/**
 * Cầm máy bằng tay thì hai lần bấm không bao giờ trùng nhau. Tìm độ lệch làm cho phần nền khớp nhất, từ ảnh thật nhỏ
 * tới ảnh lớn hơn để nhanh mà vẫn chính xác.
 */
internal fun findShift(first: GrayImage, second: GrayImage): Shift {
    val levels = generateSequence(first to second) { (a, b) -> half(a) to half(b) }
        .takeWhile { (a, _) -> minOf(a.width, a.height) >= 16 }.toList()
    var x = 0
    var y = 0
    for ((depth, pair) in levels.reversed().withIndex()) {
        val (a, b) = pair
        x *= 2
        y *= 2
        // Ở ảnh nhỏ nhất thì tìm rộng, sau đó mỗi bậc chỉ chỉnh lại một hai điểm ảnh.
        val reach = if (depth == 0) maxOf(a.width, a.height) / 8 else 2
        val centerX = x
        val centerY = y
        var best = Float.MAX_VALUE
        for (dy in centerY - reach..centerY + reach) {
            for (dx in centerX - reach..centerX + reach) {
                // Bằng nhau thì chọn độ lệch nhỏ, để nền trơn không bị kéo đi vô cớ.
                val score = difference(a, b, dx, dy) + (abs(dx) + abs(dy)) * 0.01f
                if (score < best) {
                    best = score
                    x = dx
                    y = dy
                }
            }
        }
    }
    return Shift(x.toFloat() / first.width, y.toFloat() / first.height)
}

private fun difference(a: GrayImage, b: GrayImage, dx: Int, dy: Int): Float {
    var sum = 0L
    var count = 0L
    for (row in maxOf(0, -dy) until minOf(a.height, a.height - dy)) {
        for (column in maxOf(0, -dx) until minOf(a.width, a.width - dx)) {
            val at = row * a.width + column
            val other = (row + dy) * a.width + column + dx
            if (a.weight[at] == 0 || b.weight[other] == 0) continue
            sum += abs(a.values[at] - b.values[other])
            count++
        }
    }
    // Phần chồng lên nhau quá ít thì điểm số không đáng tin.
    return if (count * 5 < a.values.size) Float.MAX_VALUE / 2 else sum.toFloat() / count
}

private fun half(image: GrayImage): GrayImage {
    val width = image.width / 2
    val height = image.height / 2
    fun shrink(from: IntArray, join: (Int, Int, Int, Int) -> Int) = IntArray(width * height) { at ->
        val start = at / width * 2 * image.width + at % width * 2
        join(from[start], from[start + 1], from[start + image.width], from[start + image.width + 1])
    }
    return GrayImage(
        width, height,
        shrink(image.values) { a, b, c, d -> (a + b + c + d) / 4 },
        shrink(image.weight) { a, b, c, d -> minOf(a, b, c, d) },
    )
}

internal fun grayOf(photo: Bitmap, mask: PersonMask?): GrayImage {
    val scale = 256f / maxOf(photo.width, photo.height)
    val width = (photo.width * scale).toInt().coerceAtLeast(16)
    val height = (photo.height * scale).toInt().coerceAtLeast(16)
    val small = Bitmap.createScaledBitmap(photo, width, height, true)
    val pixels = IntArray(width * height).also { small.getPixels(it, 0, width, 0, 0, width, height) }
    return GrayImage(
        width, height,
        IntArray(pixels.size) { ((red(pixels[it]) * 0.299f + green(pixels[it]) * 0.587f + blue(pixels[it]) * 0.114f) * 255).toInt() },
        IntArray(pixels.size) { at ->
            val person = mask?.at((at % width + 0.5f) / width, (at / width + 0.5f) / height) ?: 0f
            if (person > 0.2f) 0 else 1
        },
    )
}
