package com.alfred.camx.guidance.scene

import com.alfred.camx.guidance.Vec
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Nét dài ghép từ nhiều đoạn gần thẳng hàng, vì một sống núi hay lan can thường bị đứt thành nhiều khúc.
 *
 * @param from đầu nằm cao hơn trong ảnh.
 * @param filled phần chiều dài thật sự có đường nét, không tính các khe.
 */
internal class Stroke(val from: Vec, val to: Vec, val filled: Float) {
    val length: Float = (to - from).length
}

/** @param loose sống núi gồ ghề thì cho lệch nhiều hơn mép tường. */
internal fun findStrokes(image: Gray, segments: List<Segment>, loose: Boolean = false): List<Stroke> {
    val angle = if (loose) 0.3f else 0.1f
    val sideways = image.diagonal * if (loose) 0.035f else 0.012f
    val gap = image.diagonal * if (loose) 0.08f else 0.05f
    val left = segments.sortedByDescending { it.length }.toMutableList()
    val strokes = mutableListOf<Stroke>()
    while (left.isNotEmpty() && strokes.size < MAX_STROKES) {
        val base = left.first()
        val along = base.direction
        fun position(point: Vec) = (point.x - base.from.x) * along.x + (point.y - base.from.y) * along.y
        val aligned = left.filter { other ->
            val offset = other.middle - base.middle
            other === base ||
                (abs(lineAngle(other.angle - base.angle)) < angle && abs(offset.x * along.y - offset.y * along.x) < sideways)
        }
        val spans = aligned.map { other ->
            val (a, b) = position(other.from) to position(other.to)
            minOf(a, b)..maxOf(a, b)
        }.sortedBy { it.start }
        // Chỉ nối những đoạn kề nhau, hai mái nhà thẳng hàng ở hai đầu ảnh không phải là một nét.
        var start = spans.first().start
        var end = spans.first().endInclusive
        var filled = end - start
        var best = Triple(start, end, filled)
        for (span in spans.drop(1)) {
            if (span.start - end > gap) {
                start = span.start
                end = span.endInclusive
                filled = end - start
            } else if (span.endInclusive > end) {
                filled += span.endInclusive - maxOf(end, span.start)
                end = span.endInclusive
            }
            if (filled > best.third) best = Triple(start, end, filled)
        }
        val a = base.from + along * best.first
        val b = base.from + along * best.second
        strokes += if (a.y <= b.y) Stroke(a, b, best.third) else Stroke(b, a, best.third)
        left.removeAll(aligned.toSet())
    }
    return strokes.sortedByDescending { it.filled }
}

/** Đổi sang tọa độ 0..1 theo từng chiều, để gộp được nét tìm từ các cỡ ảnh khác nhau. */
internal fun Gray.normalized(stroke: Stroke): Stroke {
    val (from, to) = normalized(stroke.from) to normalized(stroke.to)
    return Stroke(from, to, stroke.filled / stroke.length * (to - from).length)
}

private const val MAX_STROKES = 24

/**
 * Một đường chéo lớn, gần song song với đường chéo của ảnh và đi qua khu vực giữa.
 *
 * @param strokes tọa độ 0..1 theo từng chiều của ảnh, gộp từ nhiều cỡ ảnh.
 */
internal fun findDiagonal(strokes: List<Stroke>): Composition.Diagonal? {
    class Candidate(val line: Line, val size: Float, val falling: Boolean)

    val candidates = strokes.mapNotNull { stroke ->
        val (from, to) = stroke.from to stroke.to
        val across = to.x - from.x
        val down = to.y - from.y
        if (abs(across) < 0.1f || down / abs(across) !in 0.45f..2.2f) return@mapNotNull null
        val length = hypot(across, down)
        val offCenter = abs((0.5f - from.x) * down - (0.5f - from.y) * across) / length
        if (offCenter > 0.25f) return@mapNotNull null
        Candidate(Line(from, to), stroke.filled, across > 0)
    }
    val best = candidates.maxByOrNull { it.size } ?: return null
    // Có đường chéo kia dài tương đương thì đó là hình chữ V, chữ X hoặc mái nhà.
    val rival = candidates.filter { it.falling != best.falling }.maxOfOrNull { it.size } ?: 0f
    return Composition.Diagonal(minOf(ramp(best.size, 0.33f, 0.7f), 1 - ramp(rival / best.size, 0.35f, 0.75f)), best.line)
}

/**
 * Hai sườn dốc đổ về một đáy chung: khe núi, dòng sông giữa hai hàng cây, dãy phố nhìn từ dưới lên.
 *
 * @param strokes nét của các mảng lớn, tìm trong ảnh [small].
 */
internal fun findValley(small: Gray, strokes: List<Stroke>): Composition.VShape? =
    listOfNotNull(valleyUnderSky(small), valleyBetween(small, strokes)).maxByOrNull { it.strength }

private fun valleyBetween(image: Gray, strokes: List<Stroke>): Composition.VShape? {
    val slopes = strokes.filter { abs(it.to.y - it.from.y) > 0.45f * abs(it.to.x - it.from.x) && it.length > 0.15f * image.diagonal }
    var best: Composition.VShape? = null
    for (left in slopes) {
        if (left.to.x <= left.from.x) continue
        for (right in slopes) {
            if (right.to.x >= right.from.x || right.to.x < left.to.x - 0.08f * image.width) continue
            val apex = meeting(left, right) ?: continue
            if (apex.x !in 0.2f * image.width..0.8f * image.width || apex.y !in 0.25f * image.height..image.height.toFloat()) continue
            // Đáy phải nằm ngay chỗ hai sườn kết thúc, không phải ở tít bên dưới.
            val loss = maxOf((apex - left.to).length, (apex - right.to).length) / image.diagonal
            val size = minOf(left.filled, right.filled) / image.diagonal
            val strength = minOf(ramp(size, 0.12f, 0.28f), 1 - ramp(loss, 0.04f, 0.16f))
            if (strength > (best?.strength ?: 0f)) {
                best = Composition.VShape(strength, image.normalized(apex), image.normalized(left.from), image.normalized(right.from))
            }
        }
    }
    return best
}

private fun meeting(a: Stroke, b: Stroke): Vec? {
    val r = a.to - a.from
    val s = b.to - b.from
    val cross = r.x * s.y - r.y * s.x
    if (abs(cross) < 0.2f * a.length * b.length) return null
    val between = b.from - a.from
    return a.from + r * ((between.x * s.y - between.y * s.x) / cross)
}

/**
 * Dò theo mép dưới của bầu trời chứ không theo đường nét, vì sườn núi và ngọn cây quá gồ ghề để thành đoạn thẳng.
 *
 * @param small ảnh đã thu nhỏ, để chi tiết vụn không làm bầu trời bị đứt.
 */
private fun valleyUnderSky(small: Gray): Composition.VShape? {
    val sky = skyDepths(small) ?: return null
    val last = sky.size - 1
    var best: Composition.VShape? = null
    for (apex in (0.2f * last).toInt()..(0.8f * last).toInt()) {
        val left = fitLine(sky, 0, apex) ?: continue
        val right = fitLine(sky, apex, last) ?: continue
        val (leftTop, leftBottom) = left.start to left.end
        val (rightBottom, rightTop) = right.start to right.end
        val depth = (leftBottom + rightBottom) / 2
        val strength = minOf(
            ramp(minOf(leftBottom - leftTop, rightBottom - rightTop), 0.1f, 0.25f),
            ramp(minOf(left.straightness, right.straightness), 0.55f, 0.9f),
            // Hai sườn phải gặp nhau.
            1 - ramp(abs(leftBottom - rightBottom), 0.05f, 0.2f),
        )
        if (depth < 0.95f && strength > (best?.strength ?: 0f)) {
            best = Composition.VShape(strength, Vec((apex + 0.5f) / sky.size, depth), Vec(0f, leftTop), Vec(1f, rightTop))
        }
    }
    return best
}

/** Trời xuống thấp tới đâu ở mỗi cột, 0..1. Null khi phía trên không có khoảng trống nào đáng kể. */
private fun skyDepths(small: Gray): FloatArray? {
    val (width, height) = small.width to small.height
    val sky = BooleanArray(width * height)
    val queue = ArrayDeque<Int>()
    for (x in 0 until width) {
        sky[x] = true
        queue += x
    }
    while (queue.isNotEmpty()) {
        val at = queue.removeFirst()
        val (x, y) = at % width to at / width
        for ((nx, ny) in listOf(x to y + 1, x - 1 to y, x + 1 to y)) {
            if (nx !in 0 until width || ny >= height) continue
            val next = ny * width + nx
            if (sky[next] || abs(small.values[next] - small.values[at]) > SKY_STEP) continue
            // Trời chuyển màu dần thì được, nhưng phải cùng sáng hơn mặt đất.
            if (small.values[next] < small.values[x.coerceIn(0, width - 1)] - SKY_FADE) continue
            sky[next] = true
            queue += next
        }
    }
    val depths = FloatArray(width) { x -> (0 until height).firstOrNull { !sky[it * width + x] }?.let { it / height.toFloat() } ?: 1f }
    return depths.takeIf { found -> found.count { it > 0.15f } > 0.4f * width && found.count { it >= 1f } < 0.2f * width }
}

/** @param straightness phần dao động mà đường thẳng giải thích được, 0..1. */
private class Slope(val start: Float, val end: Float, val straightness: Float)

private fun fitLine(values: FloatArray, from: Int, to: Int): Slope? {
    val count = to - from + 1
    if (count < 5) return null
    val mean = (from..to).sumOf { values[it].toDouble() }.toFloat() / count
    val middle = (from + to) / 2f
    var xx = 0f
    var xy = 0f
    var yy = 0f
    for (x in from..to) {
        xx += (x - middle) * (x - middle)
        xy += (x - middle) * (values[x] - mean)
        yy += (values[x] - mean) * (values[x] - mean)
    }
    if (yy < 1e-6f) return null
    val slope = xy / xx
    return Slope(mean + slope * (from - middle), mean + slope * (to - middle), xy * xy / (xx * yy))
}

private const val SKY_STEP = 9f
private const val SKY_FADE = 45f

/** Cảnh không có người: một cột, cây hay tòa nhà đứng một mình gặp đường chân trời. */
internal fun findUpright(image: Gray, strokes: List<Stroke>, horizon: Pair<Float, Float>?): Composition.Upright? {
    val (level, clear) = horizon ?: return null
    val posts = strokes.filter { abs(it.to.x - it.from.x) < 0.14f * it.length }
    val post = posts.maxByOrNull { it.filled } ?: return null
    fun Stroke.position() = (from.x + to.x) / 2 / image.width
    val x = post.position()
    // Nhiều cột như nhau là tường nhà hay hàng rào. Hai mép của cùng một thân cây thì không tính.
    if (posts.any { abs(it.position() - x) > 0.08f && it.filled > 0.6f * post.filled }) return null
    val strength = minOf(ramp(post.filled / image.height, 0.3f, 0.6f), clear / 0.75f)
    return uprightOf(x, post.from.y / image.height, post.to.y / image.height, level, strength)
}

/** Chỗ người đang chiếm trong ảnh, 0..1 theo từng chiều. */
internal class Body(val center: Float, val top: Float, val bottom: Float) {
    val height: Float get() = bottom - top
}

internal fun bodyOf(person: PersonInScene): Body? {
    val mask = person.mask
    val rows = IntArray(mask.height)
    var sum = 0L
    for (at in mask.values.indices) {
        if (mask.values[at] <= 0.5f) continue
        rows[at / mask.width]++
        sum += at % mask.width
    }
    val count = rows.sum()
    if (count == 0) return null
    return Body(
        center = (sum.toFloat() / count + 0.5f) / mask.width,
        top = rows.indexOfFirst { it > 0 } / mask.height.toFloat(),
        bottom = (rows.indexOfLast { it > 0 } + 1) / mask.height.toFloat(),
    )
}

/** Có người: người là nét đứng, chân trời hay tay vịn lan can là nét ngang. */
internal fun findUpright(body: Body, horizon: Pair<Float, Float>?): Composition.Upright? {
    val (level, clear) = horizon ?: return null
    return uprightOf(body.center, body.top, body.bottom, level, minOf(ramp(body.height, 0.2f, 0.4f), clear / 0.75f))
}

private fun uprightOf(x: Float, top: Float, bottom: Float, level: Float, strength: Float): Composition.Upright? {
    val along = (level - top) / (bottom - top)
    val cross = when {
        along in 0.2f..0.65f -> true
        along in 0.65f..1.15f && level > 0.55f -> false
        else -> return null
    }
    return Composition.Upright(strength, Vec(x, level), top, cross)
}

/** Một khối lớn gọn gàng, như đĩa thức ăn hay bó hoa, còn chung quanh thì trống. */
internal fun findFocalMass(subject: Subject): Composition.FocalMass {
    val strength = minOf(subject.clarity, ramp(subject.size, 0.015f, 0.04f), 1 - ramp(subject.size, 0.25f, 0.4f), subject.compactness)
    return Composition.FocalMass(strength, subject.center, sqrt(subject.size) * 0.7f)
}

/** Người nhỏ giữa nền thoáng: trời, biển, đồng cỏ. */
internal fun findFocalMass(small: Gray, body: Body): Composition.FocalMass {
    var busy = 0f
    for (y in 0 until small.height - 1) {
        for (x in 0 until small.width - 1) {
            val at = y * small.width + x
            busy += abs(small.values[at + 1] - small.values[at]) + abs(small.values[at + small.width] - small.values[at])
        }
    }
    val strength = minOf(1 - ramp(body.height, 0.3f, 0.55f), 1 - ramp(busy / small.values.size, 6f, 14f))
    return Composition.FocalMass(strength, Vec(body.center, (body.top + body.bottom) / 2), body.height * 0.6f)
}
