package com.alfred.camx.guidance.scene

import com.alfred.camx.analysis.SceneImage
import com.alfred.camx.guidance.Vec
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Mọi bố cục rõ trong cảnh, đáng theo nhất đứng đầu.
 *
 * @param person người đứng trong cảnh. Đường nét của họ không được tính, và họ luôn là chủ thể.
 */
fun findCompositions(scene: SceneImage, person: PersonInScene? = null): List<Composition> {
    val erased = person?.let { scene.without(it.mask) }
    val image = erased?.image ?: scene
    val hidden = erased?.hidden
    val gray = Gray(
        image.width,
        image.height,
        FloatArray(image.width * image.height) { 0.299f * image.red[it] + 0.587f * image.green[it] + 0.114f * image.blue[it] },
    )
    val segments = findSegments(gray, minLength = MIN_LENGTH * gray.diagonal)
        .filter { hidden == null || it.isMostlyOutside(hidden, gray.width) }
    val strokes = findStrokes(gray, segments)
    // Bờ biển hay triền đồi có mép gồ ghề, phải nhìn từ xa mới thấy thành đường.
    val small = gray.reduced(FAR)
    val masses = findSegments(small, minLength = 0.12f * small.diagonal)
        .filter { hidden == null || it.isMostlyOutside(hidden, gray.width, scale = gray.width / small.width) }
    val broad = findStrokes(small, masses, loose = true)
    val horizon = findHorizon(image, segments)
    val leading = findLeadingLines(gray, segments)?.takeIf { it.strength >= MIN_STRENGTH }
    // Lối đi nào cũng có vài đường chéo và cạnh chữ V, nhắc thêm chúng chỉ làm rối.
    val diagonal = if (leading != null) null else {
        findDiagonal(strokes.map(gray::normalized) + broad.map(small::normalized))?.takeIf { it.strength >= MIN_STRENGTH }
    }
    val lines = listOf(
        leading,
        diagonal,
        if (leading == null) findValley(small, broad) else null,
        findParallelLines(gray, segments),
        // Hành lang có trần giống sàn, trông y như phản chiếu.
        if (leading == null) findMirror(gray, hidden, acrossWater = true) else null,
    )
    val around = if (person == null) {
        val subject = findSubject(image)
        listOf(
            findMirror(gray, hidden = null, acrossWater = false),
            findUpright(gray, strokes, horizon),
            subject?.let { findFocalMass(it) },
        ) + framesFor(subject?.takeIf { it.strength > 0.4f }, horizon, image.aspectRatio, diagonal)
    } else {
        // Không tìm đối xứng: người mẫu thường che ngay trục giữa, phần còn lại quá ít để biết có đối xứng thật không.
        val body = bodyOf(person)
        listOf(
            body?.let { findUpright(it, horizon) },
            body?.let { findFocalMass(small, it) },
        ) + framesFor(person.head, null, MIN_STRENGTH, image.aspectRatio, diagonal)
    }
    return (lines + around).filterNotNull().filter { it.strength >= MIN_STRENGTH }.sortedByDescending { it.score }
}

/** Kiểu vừa rõ vừa hiếm gặp thì đáng theo hơn. Lưới thì cảnh nào cũng có, nên chỉ dùng khi không còn gì đặc biệt. */
internal val Composition.score: Float
    get() = strength + when (this) {
        is Composition.Reflection -> 0.5f
        is Composition.LeadingLines -> 0.4f
        is Composition.VShape -> 0.3f
        is Composition.Symmetry, is Composition.Diagonal -> 0.2f
        is Composition.ParallelLines, is Composition.Upright, is Composition.FocalMass -> 0.1f
        is Composition.Framed -> 0.2f * fit - 0.2f
    }

private const val MIN_LENGTH = 0.06f
private const val MIN_STRENGTH = 0.5f

/** Đoạn thẳng chạy ngang sau lưng người thì vẫn tính, miễn là quá nửa của nó còn nhìn thấy. */
private fun Segment.isMostlyOutside(hidden: BooleanArray, width: Int, scale: Int = 1): Boolean {
    val steps = length.toInt().coerceAtLeast(1)
    val covered = (0..steps).count { step ->
        val point = from + (to - from) * (step / steps.toFloat())
        hidden.getOrElse((point.y * scale).toInt() * width + (point.x * scale).toInt().coerceIn(0, width - 1)) { false }
    }
    return 2 * covered < steps
}

/** Cạnh dài của ảnh khi chỉ cần thấy các mảng lớn. */
private const val FAR = 48

internal fun Gray.normalized(point: Vec) = Vec(point.x / width, point.y / height)

private fun Gray.lines(segments: List<Segment>) =
    segments.sortedByDescending { it.length }.take(24).map { Line(normalized(it.from), normalized(it.to)) }

/** 0 khi [value] bằng [low], 1 khi bằng [high]. */
internal fun ramp(value: Float, low: Float, high: Float) = ((value - low) / (high - low)).coerceIn(0f, 1f)

// ---- Đường dẫn ----

/**
 * Tìm điểm mà nhiều đường cùng chạy về. Thử giao điểm của từng cặp đường dài, điểm nào được nhiều đường
 * ủng hộ nhất thì thắng.
 */
internal fun findLeadingLines(image: Gray, segments: List<Segment>): Composition.LeadingLines? {
    // Đường ngang và dọc có ở mọi ngôi nhà, không nói lên chiều sâu.
    val slanted = segments.filter { abs(it.angle) in 0.12f..1.45f }.sortedByDescending { it.length }.take(60)
    if (slanted.size < 4) return null
    val candidates = slanted.take(32)
    var best = Vec(0f, 0f)
    var bestSupport = 0f
    for (i in candidates.indices) {
        for (j in 0 until i) {
            val point = crossing(candidates[i], candidates[j]) ?: continue
            if (point.x !in 0.02f * image.width..0.98f * image.width) continue
            if (point.y !in 0.05f * image.height..0.95f * image.height) continue
            var support = 0f
            for (segment in slanted) support += segment.length * pull(segment, point)
            if (support > bestSupport) {
                bestSupport = support
                best = point
            }
        }
    }
    if (bestSupport == 0f) return null
    val members = slanted.filter { pull(it, best) > 0.35f }
    val refined = leastSquares(members) ?: best
    val followers = slanted.filter { pull(it, refined) > 0.35f }
    if (followers.size < 5) return null

    // Đường dẫn phải tới từ nhiều phía. Một hàng rào đơn lẻ hay vài cạnh mái nhà thì chưa phải.
    val bearings = followers.map { segment ->
        val toMiddle = segment.middle - refined
        atan2(toMiddle.y, toMiddle.x) to segment.length
    }
    val spread = angularSpread(bearings)
    val share = followers.sumOf { it.length.toDouble() }.toFloat() / slanted.sumOf { it.length.toDouble() }.toFloat()
    val reach = followers.sumOf { it.length.toDouble() }.toFloat() / image.diagonal
    val strength = minOf(ramp(share, 0.3f, 0.7f), ramp(reach, 0.4f, 1.3f), ramp(spread, 0.25f, 0.7f))
    return Composition.LeadingLines(strength, image.normalized(refined), image.lines(followers), isRadial(segments, refined))
}

/** Các nan tỏa ra đủ mọi phía. Lối đi thì chỉ có ở các góc, còn ngay trên, dưới và hai bên điểm tụ thì trống. */
private fun isRadial(segments: List<Segment>, center: Vec): Boolean {
    val filled = BooleanArray(12)
    for (segment in segments) {
        if (pull(segment, center) < 0.35f) continue
        val offset = segment.middle - center
        // Phần đầu tiên nằm cân hai bên phương ngang, vì đó là chỗ lối đi để trống.
        filled[((atan2(offset.y, offset.x) / PI + 1) * 6 + 0.5).toInt() % 12] = true
    }
    return filled.count { it } >= 10
}

/** Đường này chỉ đúng về [point] tới đâu, 0..1. */
private fun pull(segment: Segment, point: Vec): Float {
    val offset = segment.middle - point
    val distance = offset.length
    // Đường đi xuyên qua điểm tụ thì không phải đang chạy về đó.
    if (distance < 0.42f * segment.length) return 0f
    val direction = segment.direction
    val sine = abs(offset.x * direction.y - offset.y * direction.x) / distance
    val error = sine / (AIM + 0.7f / segment.length)
    return exp(-error * error)
}

private const val AIM = 0.03f

private fun crossing(a: Segment, b: Segment): Vec? {
    val (p, r) = a.from to a.direction
    val (q, s) = b.from to b.direction
    val cross = r.x * s.y - r.y * s.x
    if (abs(cross) < 0.08f) return null
    val t = ((q.x - p.x) * s.y - (q.y - p.y) * s.x) / cross
    return p + r * t
}

/** Điểm gần mọi đường nhất. */
private fun leastSquares(segments: List<Segment>): Vec? {
    var xx = 0f
    var xy = 0f
    var yy = 0f
    var x = 0f
    var y = 0f
    for (segment in segments) {
        val normal = segment.direction.let { Vec(-it.y, it.x) }
        val offset = normal.x * segment.from.x + normal.y * segment.from.y
        val weight = segment.length
        xx += weight * normal.x * normal.x
        xy += weight * normal.x * normal.y
        yy += weight * normal.y * normal.y
        x += weight * normal.x * offset
        y += weight * normal.y * offset
    }
    val determinant = xx * yy - xy * xy
    if (abs(determinant) < 1e-3f * (xx + yy) * (xx + yy)) return null
    return Vec((yy * x - xy * y) / determinant, (xx * y - xy * x) / determinant)
}

/** Các hướng (radian, kèm trọng số) tỏa ra rộng tới đâu: 0 là cùng một hướng hoặc hai hướng ngược nhau. */
private fun angularSpread(bearings: List<Pair<Float, Float>>): Float {
    // Nhân đôi góc để hai hướng ngược nhau trùng làm một, vì chúng nằm trên cùng một đường thẳng.
    var x = 0f
    var y = 0f
    var total = 0f
    for ((angle, weight) in bearings) {
        x += weight * cos(2 * angle)
        y += weight * sin(2 * angle)
        total += weight
    }
    val mean = atan2(y, x) / 2
    val variance = bearings.sumOf { (angle, weight) ->
        val difference = lineAngle(angle - mean)
        (weight * difference * difference).toDouble()
    } / total
    return 2 * sqrt(variance.toFloat())
}

// ---- Đường song song ----

internal fun findParallelLines(image: Gray, all: List<Segment>): Composition.ParallelLines? {
    // Dải mây và gợn sóng cũng song song, nhưng mờ, và chẳng ai muốn ngắm máy theo chúng.
    val segments = all.filter { it.contrast >= CRISP }
    if (segments.size < MIN_PARALLELS) return null
    val total = segments.sumOf { it.length.toDouble() }.toFloat()
    // Hướng có nhiều đường nhất, thử từng độ một.
    var bestAngle = 0f
    var bestLength = 0f
    for (step in 0 until 180) {
        val angle = lineAngle(Math.toRadians(step.toDouble()).toFloat())
        val length = segments.sumOf { if (abs(lineAngle(it.angle - angle)) < SAME_WAY) it.length.toDouble() else 0.0 }.toFloat()
        if (length > bestLength) {
            bestLength = length
            bestAngle = angle
        }
    }
    val members = segments.filter { abs(lineAngle(it.angle - bestAngle)) < SAME_WAY }
    if (members.size < MIN_PARALLELS) return null
    val turn = members.sumOf { (it.length * lineAngle(it.angle - bestAngle)).toDouble() }.toFloat() / bestLength
    val angle = lineAngle(bestAngle + turn)

    // Đếm số đường khác nhau: những đoạn nằm nối nhau trên một đường chỉ tính là một.
    val normal = Vec(-sin(angle), cos(angle))
    val offsets = members.sortedBy { it.middle.x * normal.x + it.middle.y * normal.y }
        .map { it.middle.x * normal.x + it.middle.y * normal.y }
    var distinct = 1
    var last = offsets.first()
    for (offset in offsets) {
        if (offset - last > MIN_GAP * image.diagonal) {
            distinct++
            last = offset
        }
    }
    val extent = (offsets.last() - offsets.first()) / image.diagonal
    val strength = minOf(
        ramp(bestLength / total, 0.4f, 0.85f),
        ramp(distinct.toFloat(), 3f, 9f),
        ramp(bestLength / image.diagonal, 1f, 4f),
        ramp(extent, 0.15f, 0.45f),
    )
    return Composition.ParallelLines(strength, angle, image.lines(members))
}

private const val CRISP = 10f
private const val MIN_PARALLELS = 5
private const val SAME_WAY = 0.09f
private const val MIN_GAP = 0.02f

// ---- Phản chiếu và đối xứng ----

/**
 * Tìm đường mà hai bên của nó là hình soi gương của nhau.
 *
 * So độ dốc sáng tối dọc theo đường đó chứ không so độ sáng, vì nước luôn tối hơn cảnh thật, và vì bầu trời
 * hay mặt biển trơn thì nửa nào cũng giống nửa nào mà không hề có phản chiếu.
 *
 * @param hidden những ô bị người che, không đem so.
 * @param acrossWater tìm đường ngang (mặt nước). Nếu không thì tìm đường dọc (hai bên cân nhau).
 */
internal fun findMirror(image: Gray, hidden: BooleanArray?, acrossWater: Boolean): Composition? {
    val small = image.reduced()
    val (along, across) = if (acrossWater) small.width to small.height else small.height to small.width
    // edges[a][b]: a chạy vuông góc với trục soi gương.
    val edges = Array(across) { a ->
        FloatArray(along) { b ->
            val before = (b - 1).coerceAtLeast(0)
            val after = (b + 1).coerceAtMost(along - 1)
            if (acrossWater) {
                small.values[a * small.width + after] - small.values[a * small.width + before]
            } else {
                small.values[after * small.width + a] - small.values[before * small.width + a]
            }
        }
    }
    // Nền trơn chuyển màu dần thì hàng nào cũng giống hàng nào, nên chỉ xét hàng có chi tiết so với cả ảnh.
    val texture = maxOf(MIN_TEXTURE, 0.06f * edges.sumOf { row -> row.sumOf { (it * it).toDouble() } / along }.toFloat() / across)
    val tones = Array(across) { a ->
        FloatArray(along) { b -> if (acrossWater) small.values[a * small.width + b] else small.values[b * small.width + a] }
    }
    val covered = hidden?.let { cells ->
        val share = reduce(FloatArray(cells.size) { if (cells[it]) 1f else 0f }, image.width, image.width / small.width, small.width, small.height)
        Array(across) { a -> BooleanArray(along) { b -> share[if (acrossWater) a * small.width + b else b * small.width + a] > 0f } }
    }
    val scores = FloatArray(across)
    // Mặt nước có thể ở cao hay thấp. Còn hai bên cân nhau thì trục phải gần giữa, không thì nửa kia chẳng còn gì.
    val margin = if (acrossWater) 0.22f else 0.32f
    for (axis in (across * margin).toInt()..(across * (1 - margin)).toInt()) {
        val reach = minOf(axis, across - 1 - axis, (across * 0.35f).toInt())
        // Cần cả hai: đường nét khớp từng hàng, và mảng sáng tối cũng khớp.
        scores[axis] = edgeMatch(edges, covered, axis, reach, texture) *
            ramp(toneMatch(tones, covered, axis, reach), 0.1f, 0.6f)
    }
    val axis = scores.indices.maxBy { scores[it] }
    // Họa tiết lặp lại thì chỗ nào cũng khớp. Phản chiếu thật chỉ khớp ở đúng một chỗ.
    val elsewhere = scores.indices.filter { abs(it - axis) > across / 12 }.maxOf { scores[it] }
    val score = scores[axis]
    val position = (axis + 0.5f) / across
    return if (acrossWater) {
        Composition.Reflection(minOf(ramp(score, 0.45f, 0.65f), ramp(score - elsewhere, 0.2f, 0.4f)), position)
    } else {
        Composition.Symmetry(minOf(ramp(score, 0.5f, 0.75f), ramp(score - elsewhere, 0.15f, 0.35f)), position)
    }
}

/** Tương quan của mảng sáng tối hai bên trục, -1..1. Mỗi bên có độ sáng riêng vì nước luôn tối hơn cảnh thật. */
private fun toneMatch(tones: Array<FloatArray>, covered: Array<BooleanArray>?, axis: Int, reach: Int): Float {
    fun hides(distance: Int, index: Int) =
        covered != null && (covered[axis - distance][index] || covered[axis + distance][index])
    var cells = 0
    var firstMean = 0f
    var secondMean = 0f
    for (distance in 1..reach) {
        for (index in tones[0].indices) {
            if (hides(distance, index)) continue
            firstMean += tones[axis - distance][index]
            secondMean += tones[axis + distance][index]
            cells++
        }
    }
    if (cells == 0) return 0f
    firstMean /= cells
    secondMean /= cells
    var product = 0f
    var first = 0f
    var second = 0f
    for (distance in 1..reach) {
        for (index in tones[0].indices) {
            if (hides(distance, index)) continue
            val a = tones[axis - distance][index] - firstMean
            val b = tones[axis + distance][index] - secondMean
            product += a * b
            first += a * a
            second += b * b
        }
    }
    return if (first == 0f || second == 0f) 0f else product / sqrt(first * second)
}

/**
 * Trung bình độ giống nhau của từng cặp hàng cách đều trục, 0..1.
 *
 * Chấm riêng từng cặp, vì một vật thấp nằm ngang trục luôn tự đối xứng với chính nó: nó chỉ khớp ở vài hàng
 * gần trục, còn phản chiếu thật thì khớp cả ở xa.
 */
private fun edgeMatch(edges: Array<FloatArray>, covered: Array<BooleanArray>?, axis: Int, reach: Int, texture: Float): Float {
    var sum = 0f
    var compared = 0
    for (distance in 1..reach) {
        val a = edges[axis - distance]
        val b = edges[axis + distance]
        var product = 0f
        var first = 0f
        var second = 0f
        var visible = 0
        for (index in 1 until a.size - 1) {
            if (covered != null && (covered[axis - distance][index] || covered[axis + distance][index])) continue
            visible++
            // Làm nhòe nhẹ để chịu được gợn sóng và máy hơi nghiêng.
            val here = (a[index - 1] + 2 * a[index] + a[index + 1]) / 4
            val there = (b[index - 1] + 2 * b[index] + b[index + 1]) / 4
            product += here * there
            first += here * here
            second += there * there
        }
        // Hàng trơn như bầu trời thì không nói lên điều gì, coi như không khớp.
        if (visible < 0.3f * a.size) continue
        compared++
        if (minOf(first, second) > texture * (visible + 2)) sum += (product / sqrt(first * second)).coerceAtLeast(0f)
    }
    // Người che gần hết thì phần còn lại không đủ để kết luận.
    return if (compared < 0.4f * reach) 0f else sum / compared
}

/** Bình phương độ dốc trung bình của một hàng có chi tiết, thang 0..255. */
private const val MIN_TEXTURE = 15f

/** Ảnh nhỏ khoảng 60 pixel cạnh dài. Phản chiếu là chuyện của mảng lớn, chi tiết nhỏ chỉ thêm nhiễu. */
private fun Gray.reduced(longSide: Int = 60): Gray {
    val step = (maxOf(width, height) / longSide).coerceAtLeast(1)
    val (columns, rows) = width / step to height / step
    return Gray(columns, rows, reduce(values, width, step, columns, rows))
}

private fun reduce(values: FloatArray, width: Int, step: Int, columns: Int, rows: Int) = FloatArray(columns * rows) { at ->
    val (left, top) = at % columns * step to at / columns * step
    var sum = 0f
    for (y in top until top + step) for (x in left until left + step) sum += values[y * width + x]
    sum / (step * step)
}

// ---- Chủ thể và lưới ----

private fun framesFor(subject: Subject?, horizon: Pair<Float, Float>?, aspectRatio: Float, diagonal: Composition.Diagonal?) =
    framesFor(subject?.center, horizon?.first, maxOf(subject?.strength ?: 0f, horizon?.second ?: 0f), aspectRatio, diagonal)

/** Các lưới dùng được cho chủ thể này. Lưới nào có điểm mạnh gần chủ thể hơn thì hợp hơn, vì đỡ phải dịch. */
private fun framesFor(
    subject: Vec?,
    horizon: Float?,
    strength: Float,
    aspectRatio: Float,
    diagonal: Composition.Diagonal?,
): List<Composition> {
    // Chỉ có đường chân trời thì không có điểm nào để đặt vào tam giác hay xoắn ốc.
    val kinds = when {
        subject != null -> listOf(
            CompositionKind.THIRDS,
            CompositionKind.GOLDEN_GRID,
            CompositionKind.GOLDEN_TRIANGLES,
            CompositionKind.GOLDEN_SPIRAL,
        )
        horizon != null -> listOf(CompositionKind.THIRDS, CompositionKind.GOLDEN_GRID)
        else -> return emptyList()
    }
    return kinds.map { kind ->
        val spots = kind.strongSpots(aspectRatio)
        fun away(value: Float) = spots.minOf { abs(value - it) }
        val distance = if (subject != null) hypot(away(subject.x), away(subject.y)) else away(checkNotNull(horizon))
        val bonus = when (kind) {
            CompositionKind.THIRDS -> 0.2f
            CompositionKind.GOLDEN_TRIANGLES -> if (diagonal != null) 0.4f else -0.1f
            else -> 0f
        }
        // Còn xa mọi điểm mạnh thì lưới nào cũng như nhau, lấy một phần ba vì ai cũng quen.
        val fits = kind == CompositionKind.THIRDS || distance < 0.12f
        Composition.Framed(kind, strength, subject, horizon, if (fits) (0.8f - distance / 0.25f + bonus).coerceIn(0f, 1f) else 0f)
    }
}

/** Đường gần ngang, dài gần hết ảnh. Trả về độ cao 0..1 và độ rõ. */
private fun findHorizon(image: SceneImage, segments: List<Segment>): Pair<Float, Float>? {
    val flat = segments.filter { abs(it.angle) < 0.14f }
    val height = image.height.toFloat()
    val candidates = flat.map { base ->
        val level = base.middle.y
        val same = flat.filter { abs(it.middle.y - level) < 0.02f * height }
        val covered = BooleanArray(image.width)
        for (segment in same) {
            val left = minOf(segment.from.x, segment.to.x).toInt().coerceIn(0, image.width - 1)
            val right = maxOf(segment.from.x, segment.to.x).toInt().coerceIn(0, image.width - 1)
            covered.fill(true, left, right + 1)
        }
        level / height to covered.count { it } / image.width.toFloat()
    }.filter { it.first in 0.1f..0.9f }
    val (level, cover) = candidates.maxByOrNull { it.second } ?: return null
    // Nhiều đường ngang như nhau là tường hay bậc thang, không phải chân trời.
    if (candidates.any { abs(it.first - level) > 0.08f && it.second > 0.7f * cover }) return null
    return (level to 0.75f * ramp(cover, 0.35f, 0.85f)).takeIf { it.second > 0.4f }
}

/**
 * @param share phần của mọi chỗ nổi bật trong ảnh nằm gọn ở đây.
 * @param contrast nổi hơn mức trung bình của ảnh bao nhiêu lần.
 * @param size phần diện tích ảnh.
 * @param compactness gọn trong lòng ảnh thì gần 1. Một dải dài hay vùng tràn ra mép ảnh thì gần 0.
 */
internal class Subject(val center: Vec, share: Float, contrast: Float, val size: Float, val compactness: Float) {
    val clarity: Float = minOf(ramp(share, 0.35f, 0.75f), ramp(contrast, 2.5f, 5f))

    /** Chủ thể để đặt vào một điểm thì phải nhỏ. Khối to thì xem [findFocalMass]. */
    val strength: Float get() = minOf(clarity, 1 - ramp(size, 0.1f, 0.2f)) * 0.85f
}

/** Vùng có màu và độ sáng khác hẳn phần còn lại, gọn trong một chỗ. */
internal fun findSubject(image: SceneImage): Subject? {
    val step = (maxOf(image.width, image.height) / 48).coerceAtLeast(1)
    val (columns, rows) = image.width / step to image.height / step
    val channels = listOf(image.red, image.green, image.blue).map { reduce(it, image.width, step, columns, rows) }
    // Đổi sang độ sáng và hai trục màu, vì mắt để ý khác màu nhiều hơn khác từng kênh.
    val light = FloatArray(columns * rows) { (channels[0][it] + channels[1][it] + channels[2][it]) / 3 }
    val warm = FloatArray(columns * rows) { channels[0][it] - channels[2][it] }
    val lively = FloatArray(columns * rows) { channels[1][it] - (channels[0][it] + channels[2][it]) / 2 }
    val salience = FloatArray(columns * rows)
    for (feature in listOf(light, warm, lively)) {
        for (radius in intArrayOf(rows / 4, rows / 7)) {
            val around = blurred(feature, columns, rows, radius.coerceAtLeast(2))
            val here = blurred(feature, columns, rows, 1)
            for (at in salience.indices) salience[at] += abs(here[at] - around[at])
        }
    }
    val mean = salience.average().toFloat()
    val peak = salience.max()
    if (peak < 40) return null
    val limit = maxOf(0.5f * peak, 2 * mean)
    val (cells, sum) = largestRegion(salience, columns, rows, limit) ?: return null
    val share = sum / salience.sumOf { if (it >= limit) it.toDouble() else 0.0 }.toFloat()
    val size = cells.size / (columns * rows).toFloat()
    var x = 0f
    var y = 0f
    for (at in cells) {
        x += salience[at] * (at % columns + 0.5f)
        y += salience[at] * (at / columns + 0.5f)
    }
    val across = cells.minOf { it % columns }..cells.maxOf { it % columns }
    val down = cells.minOf { it / columns }..cells.maxOf { it / columns }
    val sides = (across.last - across.first + 1f) to (down.last - down.first + 1f)
    val touching = cells.count { it % columns == 0 || it % columns == columns - 1 || it < columns || it >= columns * (rows - 1) }
    val compactness = minOf(
        ramp(cells.size / (sides.first * sides.second), 0.3f, 0.55f),
        ramp(minOf(sides.first, sides.second) / maxOf(sides.first, sides.second), 0.2f, 0.5f),
        1 - ramp(touching / maxOf(sides.first, sides.second), 0f, 0.25f),
    )
    return Subject(Vec(x / sum / columns, y / sum / rows), share, peak / mean, size, compactness)
}

private fun blurred(values: FloatArray, columns: Int, rows: Int, radius: Int): FloatArray {
    fun pass(source: FloatArray, length: Int, lines: Int, at: (line: Int, index: Int) -> Int): FloatArray {
        val result = FloatArray(source.size)
        for (line in 0 until lines) {
            for (index in 0 until length) {
                val (from, to) = maxOf(0, index - radius) to minOf(length - 1, index + radius)
                var sum = 0f
                for (other in from..to) sum += source[at(line, other)]
                result[at(line, index)] = sum / (to - from + 1)
            }
        }
        return result
    }
    val horizontal = pass(values, columns, rows) { line, index -> line * columns + index }
    return pass(horizontal, rows, columns) { line, index -> index * columns + line }
}

private fun largestRegion(values: FloatArray, columns: Int, rows: Int, limit: Float): Pair<List<Int>, Float>? {
    val seen = BooleanArray(values.size)
    var best: Pair<List<Int>, Float>? = null
    for (start in values.indices) {
        if (seen[start] || values[start] < limit) continue
        val cells = mutableListOf(start)
        seen[start] = true
        var next = 0
        while (next < cells.size) {
            val at = cells[next++]
            val (x, y) = at % columns to at / columns
            for ((nx, ny) in listOf(x - 1 to y, x + 1 to y, x to y - 1, x to y + 1)) {
                if (nx !in 0 until columns || ny !in 0 until rows) continue
                val neighbour = ny * columns + nx
                if (!seen[neighbour] && values[neighbour] >= limit) {
                    seen[neighbour] = true
                    cells += neighbour
                }
            }
        }
        val sum = cells.sumOf { values[it].toDouble() }.toFloat()
        if (best == null || sum > best.second) best = cells to sum
    }
    return best
}
