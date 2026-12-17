package com.alfred.camx.guidance.outline

import com.alfred.camx.guidance.Vec
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Lưới ô vuông quanh một người, dùng chung cho mọi phép tính viền. Gốc là giữa hai hông, và chiều dài thân luôn là
 * [UNIT] ô, nên người đứng gần hay xa đều tốn công như nhau.
 */
internal object Raster {
    const val UNIT = 48
    const val WIDTH = 200
    const val HEIGHT = 248
    const val SIZE = WIDTH * HEIGHT
    private const val CENTER_X = WIDTH / 2f

    /** Phía trên hông cần chỗ cho tay giơ cao, phía dưới cần chỗ cho chân và bàn chân. */
    private const val CENTER_Y = 118f

    fun toCell(point: Vec) = Vec(CENTER_X + point.x * UNIT, CENTER_Y + point.y * UNIT)

    fun fromCell(x: Float, y: Float) = Vec((x - CENTER_X) / UNIT, (y - CENTER_Y) / UNIT)

    inline fun around(a: Vec, b: Vec, reach: Float, visit: (x: Int, y: Int) -> Unit) {
        val rows = (minOf(a.y, b.y) - reach).toInt().coerceAtLeast(0)..(maxOf(a.y, b.y) + reach).toInt().coerceAtMost(HEIGHT - 1)
        val columns = (minOf(a.x, b.x) - reach).toInt().coerceAtLeast(0)..(maxOf(a.x, b.x) + reach).toInt().coerceAtMost(WIDTH - 1)
        for (y in rows) for (x in columns) visit(x, y)
    }
}

/** Khoảng cách từ điểm tới đoạn thẳng. */
internal fun distanceTo(x: Float, y: Float, a: Vec, b: Vec): Float {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val square = dx * dx + dy * dy
    val along = if (square < 1e-6f) 0f else (((x - a.x) * dx + (y - a.y) * dy) / square).coerceIn(0f, 1f)
    return hypot(x - a.x - along * dx, y - a.y - along * dy)
}

/** Trung bình trong hình vuông cạnh 2 × [radius] + 1, hai lượt để gần giống làm nhòe Gauss. */
internal fun blurred(source: FloatArray, radius: Int): FloatArray {
    var current = source
    repeat(2) { current = boxBlur(current, radius) }
    return current
}

private fun boxBlur(source: FloatArray, radius: Int): FloatArray {
    val (width, height) = Raster.WIDTH to Raster.HEIGHT
    val across = FloatArray(Raster.SIZE)
    val share = 1f / (2 * radius + 1)
    for (y in 0 until height) {
        val row = y * width
        var sum = source[row] * radius
        for (x in 0..radius) sum += source[row + x]
        for (x in 0 until width) {
            across[row + x] = sum * share
            sum += source[row + minOf(width - 1, x + radius + 1)] - source[row + maxOf(0, x - radius)]
        }
    }
    val result = FloatArray(Raster.SIZE)
    for (x in 0 until width) {
        var sum = across[x] * radius
        for (y in 0..radius) sum += across[y * width + x]
        for (y in 0 until height) {
            result[y * width + x] = sum * share
            sum += across[minOf(height - 1, y + radius + 1) * width + x] - across[maxOf(0, y - radius) * width + x]
        }
    }
    return result
}

/**
 * Đường bao quanh những ô có giá trị trên 0,5, theo thuật toán marching squares. Mỗi đường là một vòng kín,
 * tọa độ tính bằng ô.
 *
 * @param minLength bỏ các vòng ngắn hơn chừng này ô, thường là vụn.
 */
internal fun contours(field: FloatArray, minLength: Int): List<List<Vec>> {
    // Nới thêm một ô mỗi phía, để người chạm mép lưới vẫn có vòng kín. Mỗi cạnh ô lưới có một số riêng.
    val stride = Raster.WIDTH + 2
    val next = IntArray(2 * stride * (Raster.HEIGHT + 2)) { -1 }
    val xs = FloatArray(next.size)
    val ys = FloatArray(next.size)

    fun value(x: Int, y: Int) =
        if (x < 0 || y < 0 || x >= Raster.WIDTH || y >= Raster.HEIGHT) 0f else field[y * Raster.WIDTH + x]

    fun cross(a: Float, b: Float) = (0.5f - a) / (b - a)

    for (y in -1 until Raster.HEIGHT) {
        for (x in -1 until Raster.WIDTH) {
            val a = value(x, y)
            val b = value(x + 1, y)
            val c = value(x + 1, y + 1)
            val d = value(x, y + 1)
            val case = (if (a > 0.5f) 1 else 0) or (if (b > 0.5f) 2 else 0) or (if (c > 0.5f) 4 else 0) or (if (d > 0.5f) 8 else 0)
            if (case == 0 || case == 15) continue
            val cell = (y + 1) * stride + x + 1
            val top = 2 * cell
            val left = 2 * cell + 1
            val bottom = 2 * (cell + stride)
            val right = 2 * (cell + 1) + 1

            fun link(from: Int, to: Int) {
                next[from] = to
                when (from) {
                    top -> { xs[from] = x + cross(a, b); ys[from] = y.toFloat() }
                    right -> { xs[from] = x + 1f; ys[from] = y + cross(b, c) }
                    bottom -> { xs[from] = x + cross(d, c); ys[from] = y + 1f }
                    else -> { xs[from] = x.toFloat(); ys[from] = y + cross(a, d) }
                }
            }
            // Đi sao cho phần bên trong luôn nằm cùng một phía.
            when (case) {
                1 -> link(left, top)
                2 -> link(top, right)
                3 -> link(left, right)
                4 -> link(right, bottom)
                5 -> { link(left, top); link(right, bottom) }
                6 -> link(top, bottom)
                7 -> link(left, bottom)
                8 -> link(bottom, left)
                9 -> link(bottom, top)
                10 -> { link(top, right); link(bottom, left) }
                11 -> link(bottom, right)
                12 -> link(right, left)
                13 -> link(right, top)
                14 -> link(top, left)
            }
        }
    }

    val loops = mutableListOf<List<Vec>>()
    for (start in next.indices) {
        if (next[start] < 0) continue
        val loop = mutableListOf<Vec>()
        var at = start
        while (next[at] >= 0) {
            loop += Vec(xs[at], ys[at])
            val following = next[at]
            next[at] = -1
            at = following
        }
        if (loop.size >= minLength) loops += loop
    }
    return loops.sortedByDescending { it.size }
}

/** Làm trơn một vòng kín: mỗi điểm là trung bình có trọng số của các điểm quanh nó. */
internal fun smoothed(loop: List<Vec>, reach: Int = 3): List<Vec> {
    val weights = (reach + 1) * (reach + 1)
    return loop.indices.map { index ->
        var x = 0f
        var y = 0f
        for (offset in -reach..reach) {
            val point = loop[(index + offset).mod(loop.size)]
            val weight = reach + 1 - abs(offset)
            x += point.x * weight
            y += point.y * weight
        }
        Vec(x / weights, y / weights)
    }
}
