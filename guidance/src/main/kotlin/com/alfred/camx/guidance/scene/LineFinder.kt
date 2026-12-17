package com.alfred.camx.guidance.scene

import com.alfred.camx.guidance.Vec
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** Ảnh xám. Tọa độ trong cả gói này tính bằng pixel của nó. */
internal class Gray(val width: Int, val height: Int, val values: FloatArray) {
    val diagonal: Float get() = hypot(width.toFloat(), height.toFloat())
}

/**
 * Đoạn thẳng tìm thấy trong ảnh.
 *
 * @param contrast chênh lệch sáng tối giữa hai bên, thang 0..255 cho mỗi pixel. Mây mờ khoảng 6, mép tường trên 15.
 */
class Segment(val from: Vec, val to: Vec, val contrast: Float = 255f) {
    val length: Float = (to - from).length
    val middle: Vec get() = Vec((from.x + to.x) / 2, (from.y + to.y) / 2)
    val direction: Vec get() = (to - from) * (1 / length)

    /** Góc so với phương ngang, -π/2..π/2. Dương là dốc xuống về bên phải ảnh. */
    val angle: Float = lineAngle(atan2(to.y - from.y, to.x - from.x))
}

/** Đường thẳng không có đầu đuôi, nên góc của nó chỉ chạy trong nửa vòng. */
internal fun lineAngle(radians: Float): Float {
    var angle = radians
    while (angle > HALF_PI) angle -= PI.toFloat()
    while (angle <= -HALF_PI) angle += PI.toFloat()
    return angle
}

internal const val HALF_PI = (PI / 2).toFloat()

/**
 * Tìm các đoạn thẳng: từ chỗ tương phản mạnh nhất, gom dần những pixel kề nhau có cùng hướng biên,
 * rồi khớp một đoạn vào mỗi vùng. Theo ý tưởng của LSD (von Gioi và cộng sự, 2010), bản rút gọn.
 */
internal fun findSegments(image: Gray, minLength: Float): List<Segment> {
    val (width, height) = image.width to image.height
    val pixels = image.values
    val strength = FloatArray(width * height)
    val angles = FloatArray(width * height)
    for (y in 1 until height - 1) {
        for (x in 1 until width - 1) {
            val at = y * width + x
            val falling = pixels[at + width + 1] - pixels[at - width - 1]
            val rising = pixels[at - width + 1] - pixels[at + width - 1]
            val gx = (falling + rising + 2 * (pixels[at + 1] - pixels[at - 1])) / 8
            val gy = (falling - rising + 2 * (pixels[at + width] - pixels[at - width])) / 8
            strength[at] = sqrt(gx * gx + gy * gy)
            angles[at] = atan2(gy, gx)
        }
    }

    val used = BooleanArray(width * height)
    val region = IntArray(width * height)
    val found = mutableListOf<Segment>()
    for (seed in byStrength(strength)) {
        if (used[seed]) continue
        val size = grow(seed, width, strength, angles, used, region)
        if (size < minLength) continue
        fit(region, size, width, strength)?.let { if (it.length >= minLength) found += it }
    }
    return found
}

/** Các pixel đủ tương phản, từ mạnh tới yếu. Xếp theo ngăn, vì không cần đúng thứ tự tuyệt đối. */
private fun byStrength(strength: FloatArray): IntArray {
    val counts = IntArray(BINS + 1)
    fun bin(value: Float) = BINS - 1 - (value * 2).toInt().coerceAtMost(BINS - 1)
    for (value in strength) if (value >= MIN_STRENGTH) counts[bin(value) + 1]++
    for (index in 1..BINS) counts[index] += counts[index - 1]
    val order = IntArray(counts[BINS])
    for (at in strength.indices) if (strength[at] >= MIN_STRENGTH) order[counts[bin(strength[at])]++] = at
    return order
}

private fun grow(seed: Int, width: Int, strength: FloatArray, angles: FloatArray, used: BooleanArray, region: IntArray): Int {
    var size = 1
    region[0] = seed
    used[seed] = true
    var sumX = cos(angles[seed])
    var sumY = sin(angles[seed])
    var next = 0
    while (next < size) {
        val at = region[next++]
        val mean = atan2(sumY, sumX)
        for (dy in -1..1) {
            for (dx in -1..1) {
                val neighbour = at + dy * width + dx
                if (neighbour !in strength.indices || used[neighbour] || strength[neighbour] < MIN_STRENGTH) continue
                var difference = abs(angles[neighbour] - mean)
                if (difference > PI) difference = (2 * PI).toFloat() - difference
                if (difference > ALIGNED) continue
                used[neighbour] = true
                region[size++] = neighbour
                sumX += cos(angles[neighbour])
                sumY += sin(angles[neighbour])
            }
        }
    }
    return size
}

private fun fit(region: IntArray, size: Int, width: Int, strength: FloatArray): Segment? {
    var total = 0f
    var centerX = 0f
    var centerY = 0f
    for (index in 0 until size) {
        val at = region[index]
        val weight = strength[at]
        total += weight
        centerX += weight * (at % width)
        centerY += weight * (at / width)
    }
    centerX /= total
    centerY /= total
    var xx = 0f
    var yy = 0f
    var xy = 0f
    for (index in 0 until size) {
        val dx = region[index] % width - centerX
        val dy = region[index] / width - centerY
        val weight = strength[region[index]]
        xx += weight * dx * dx
        yy += weight * dy * dy
        xy += weight * dx * dy
    }
    val angle = atan2(2 * xy, xx - yy) / 2
    val (cos, sin) = cos(angle) to sin(angle)
    var start = 0f
    var end = 0f
    var across = 0f
    for (index in 0 until size) {
        val dx = region[index] % width - centerX
        val dy = region[index] / width - centerY
        val along = dx * cos + dy * sin
        start = minOf(start, along)
        end = maxOf(end, along)
        across += abs(dy * cos - dx * sin)
    }
    val length = end - start
    // Vùng loang rộng hoặc cong thì không phải đường thẳng.
    if (length < 1 || across / size > MAX_SPREAD || size < MIN_FILL * length) return null
    val center = Vec(centerX, centerY)
    val direction = Vec(cos, sin)
    return Segment(center + direction * start, center + direction * end, total / size)
}

private const val BINS = 256

/** Chênh lệch sáng tối giữa hai pixel kề nhau, thang 0..255. Thấp hơn thì phần lớn là nhiễu. */
private const val MIN_STRENGTH = 5f
private const val ALIGNED = 0.39f

/** Pixel cách đường khớp trung bình bao xa. */
private const val MAX_SPREAD = 1.6f
private const val MIN_FILL = 0.8f
