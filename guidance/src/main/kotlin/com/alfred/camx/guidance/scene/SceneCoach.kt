package com.alfred.camx.guidance.scene

import com.alfred.camx.guidance.Vec
import kotlin.math.PI
import kotlin.math.abs

/** Việc người cầm máy cần làm. Trái phải theo hướng của họ. */
enum class SceneAction {
    PAN_LEFT,
    PAN_RIGHT,
    TILT_UP,
    TILT_DOWN,

    /** Đứng chếch so với bức tường nên các đường bị xiên, dù máy đã cầm thẳng. */
    FACE_SQUARELY,
}

/** Chỗ cần đưa bố cục tới. Chiều nào null là chiều đó để đâu cũng được. */
data class SceneTarget(val x: Float?, val y: Float?)

/**
 * @param action null khi đã đúng chỗ, chụp được rồi.
 * @param kinds mọi kiểu bố cục đang thấy, để người dùng chọn kiểu khác.
 */
class SceneAdvice(
    val composition: Composition,
    val target: SceneTarget,
    val action: SceneAction?,
    val kinds: List<CompositionKind>,
) {
    val aligned: Boolean get() = action == null
}

/** Chọn một bố cục để dẫn người chụp, và giữ cho nó không nhảy qua lại giữa các khung hình. */
class SceneCoach {
    private class Sighting(var composition: Composition, firstNanos: Long) {
        var lastNanos = firstNanos
        var count = 1
        var score = composition.score
    }

    private val sightings = mutableMapOf<CompositionKind, Sighting>()
    private var shown: CompositionKind? = null
    private var chosen: CompositionKind? = null

    /** Kiểu đang tỏ ra hợp hơn hẳn kiểu đang hiện, và từ lúc nào. */
    private var better: CompositionKind? = null
    private var betterSinceNanos = 0L
    private var target: SceneTarget? = null
    private var aligned = false

    fun reset() {
        sightings.clear()
        chosen = null
        show(null)
    }

    /** Người dùng tự chọn kiểu bố cục. Giữ lựa chọn này tới khi cảnh không còn kiểu đó nữa. */
    fun choose(kind: CompositionKind) {
        chosen = kind
        if (kind in sightings) show(kind)
    }

    /**
     * @param found kết quả của [findCompositions].
     * @param aspectRatio chiều rộng chia chiều cao của ảnh.
     */
    fun update(found: List<Composition>, nowNanos: Long, aspectRatio: Float = 3f / 4f): SceneAdvice? {
        for (composition in found) {
            val known = sightings[composition.kind]
            if (known == null) {
                sightings[composition.kind] = Sighting(composition, nowNanos)
            } else {
                known.composition = composition.smoothedFrom(known.composition)
                known.score += (composition.score - known.score) * SMOOTHING
                known.lastNanos = nowNanos
                known.count++
            }
        }
        sightings.values.removeAll { nowNanos - it.lastNanos > FORGET_NANOS }
        if (chosen !in sightings) chosen = null
        if (shown !in sightings) show(null)

        val settled = sightings.filterValues { it.count >= MIN_SIGHTINGS }.keys
        val best = settled.maxByOrNull { sightings.getValue(it).score }
        if (shown == null) show(chosen?.takeIf { it in settled } ?: best)
        if (chosen == null && best != null) preferIfBetter(best, nowNanos)
        val kind = shown ?: return null
        val composition = sightings.getValue(kind).composition
        val goal = targetOf(composition, target, aspectRatio).also { target = it }
        val error = errorOf(composition, goal)
        // Hai ngưỡng khác nhau, để tay rung nhẹ không làm câu nhắc bật tắt.
        aligned = error.size <= if (aligned) LEAVE else ENTER
        return SceneAdvice(composition, goal, if (aligned) null else error.action, CompositionKind.entries.filter { it in settled })
    }

    /** Lưới lúc nào cũng dùng được, nên nếu không chủ động đổi thì nó sẽ chiếm chỗ của mọi kiểu tới sau. */
    private fun preferIfBetter(best: CompositionKind, nowNanos: Long) {
        val current = shown ?: return
        if (sightings.getValue(best).score < sightings.getValue(current).score + WORTH_SWITCHING) {
            better = null
        } else if (better != best) {
            better = best
            betterSinceNanos = nowNanos
        } else if (nowNanos - betterSinceNanos >= SWITCH_AFTER_NANOS) {
            show(best)
        }
    }

    private fun show(kind: CompositionKind?) {
        better = null
        if (kind == shown) return
        shown = kind
        target = null
        aligned = false
    }

    private companion object {
        /** Thấy ngần này lần mới tin. Phân tích khoảng ba lần mỗi giây, nên là gần một giây. */
        const val MIN_SIGHTINGS = 3
        const val FORGET_NANOS = 1_500_000_000L

        /** Phải hơn hẳn và hơn liên tục một lúc thì mới đổi, để gợi ý không nhảy qua nhảy lại. */
        const val WORTH_SWITCHING = 0.15f
        const val SWITCH_AFTER_NANOS = 1_200_000_000L
        const val ENTER = 0.035f
        const val LEAVE = 0.06f
    }
}

/** @param size lệch bao xa so với cạnh ảnh. */
private class Misplacement(val size: Float, val action: SceneAction)

private fun errorOf(composition: Composition, target: SceneTarget): Misplacement {
    if (composition is Composition.ParallelLines) {
        // Đổi sang cùng thang với vị trí: lệch khoảng 2,5 độ thì vừa chạm ngưỡng.
        return Misplacement(offAxis(composition.angle) * 0.8f, SceneAction.FACE_SQUARELY)
    }
    val at = composition.anchor
    val dx = target.x?.let { at.x - it } ?: 0f
    val dy = target.y?.let { at.y - it } ?: 0f
    // Xoay máy sang phải thì mọi thứ trong ảnh chạy sang trái.
    return if (abs(dx) >= abs(dy)) {
        Misplacement(abs(dx), if (dx > 0) SceneAction.PAN_RIGHT else SceneAction.PAN_LEFT)
    } else {
        Misplacement(abs(dy), if (dy > 0) SceneAction.TILT_DOWN else SceneAction.TILT_UP)
    }
}

/** Các đường lệch khỏi phương ngang hoặc dọc bao nhiêu radian. Xiên hẳn là cố ý chụp chéo, nên không tính là lệch. */
private fun offAxis(angle: Float): Float {
    val off = minOf(abs(angle), abs(HALF_PI - abs(angle)))
    return if (off > DIAGONAL) 0f else off
}

private val DIAGONAL = (14 * PI / 180).toFloat()

/** Điểm cần đưa vào đúng chỗ. */
val Composition.anchor: Vec
    get() = when (this) {
        is Composition.LeadingLines -> vanishing
        is Composition.ParallelLines -> Vec(0.5f, 0.5f)
        is Composition.Reflection -> Vec(0.5f, axis)
        is Composition.Symmetry -> Vec(axis, 0.5f)
        is Composition.Diagonal -> line.thirdPoint()
        is Composition.VShape -> apex
        is Composition.Upright -> joint
        is Composition.FocalMass -> center
        is Composition.Framed -> subject ?: Vec(0.5f, checkNotNull(horizon))
    }

/** Chỗ đẹp gần nhất. Đang nhắm chỗ nào thì giữ chỗ đó, trừ khi chỗ khác gần hơn hẳn. */
private fun targetOf(composition: Composition, previous: SceneTarget?, aspectRatio: Float): SceneTarget {
    val at = composition.anchor
    return when (composition) {
        is Composition.LeadingLines ->
            // Điểm tụ cao thấp tùy ý, miễn đừng sát mép trên hoặc mép dưới.
            SceneTarget(nearest(at.x, previous?.x, GOLDEN_LINES + 0.5f), at.y.coerceIn(0.3f, 0.7f))
        is Composition.ParallelLines -> SceneTarget(null, null)
        is Composition.Reflection -> SceneTarget(null, nearest(at.y, previous?.y, GOLDEN_LINES + 0.5f))
        is Composition.Symmetry -> SceneTarget(0.5f, null)
        // Đường chéo nằm đâu cũng được, miễn là không lệch hẳn về một góc.
        is Composition.Diagonal -> SceneTarget(null, null)
        is Composition.VShape -> SceneTarget(nearest(at.x, previous?.x, GOLDEN_LINES + 0.5f), null)
        is Composition.Upright -> if (composition.cross) {
            SceneTarget(nearest(at.x, previous?.x, GOLDEN_LINES + 0.5f), null)
        } else {
            SceneTarget(nearest(at.x, previous?.x, SIDES), null)
        }
        is Composition.FocalMass -> {
            val spots = GOLDEN_LINES + 0.5f
            SceneTarget(nearest(at.x, previous?.x, spots), nearest(at.y, previous?.y, spots))
        }
        is Composition.Framed -> {
            val spots = composition.kind.strongSpots(aspectRatio)
            SceneTarget(
                x = if (composition.subject == null) null else nearest(at.x, previous?.x, spots),
                y = nearest(at.y, previous?.y, spots),
            )
        }
    }
}

private fun nearest(value: Float, previous: Float?, options: List<Float>): Float =
    options.minBy { abs(value - it) - if (it == previous) STICK else 0f }

private const val STICK = 0.08f

/** Đường chia cạnh ảnh theo tỉ lệ vàng. */
private val GOLDEN_LINES = listOf(0.382f, 0.618f)

/** Nét đứng của chữ L nằm gần một bên, chừa khoảng trống cho bên kia. */
internal val SIDES = listOf(0.25f, 0.75f)

/** Chỗ đường chéo đi qua độ cao một phần ba của ảnh, nơi hợp để đặt một gương mặt. */
internal fun Line.thirdPoint(): Vec {
    val down = to.y - from.y
    val along = if (abs(down) < 0.01f) 0.5f else (1 / 3f - from.y) / down
    return Vec((from.x + (to.x - from.x) * along).coerceIn(0.25f, 0.75f), 1 / 3f)
}

private fun Composition.smoothedFrom(before: Composition): Composition {
    fun mix(new: Float, old: Float) = if (abs(new - old) > JUMP) new else old + (new - old) * SMOOTHING
    fun mix(new: Vec, old: Vec) = Vec(mix(new.x, old.x), mix(new.y, old.y))
    return when (this) {
        is Composition.LeadingLines ->
            Composition.LeadingLines(strength, mix(vanishing, (before as Composition.LeadingLines).vanishing), lines, radial)
        is Composition.ParallelLines ->
            Composition.ParallelLines(strength, mix(angle, (before as Composition.ParallelLines).angle), lines)
        is Composition.Reflection -> Composition.Reflection(strength, mix(axis, (before as Composition.Reflection).axis))
        is Composition.Symmetry -> Composition.Symmetry(strength, mix(axis, (before as Composition.Symmetry).axis))
        is Composition.Diagonal -> {
            val old = (before as Composition.Diagonal).line
            Composition.Diagonal(strength, Line(mix(line.from, old.from), mix(line.to, old.to)))
        }
        is Composition.VShape -> {
            val old = before as Composition.VShape
            Composition.VShape(strength, mix(apex, old.apex), mix(left, old.left), mix(right, old.right))
        }
        is Composition.Upright -> {
            val old = before as Composition.Upright
            Composition.Upright(strength, mix(joint, old.joint), mix(top, old.top), cross)
        }
        is Composition.FocalMass -> {
            val old = before as Composition.FocalMass
            Composition.FocalMass(strength, mix(center, old.center), mix(radius, old.radius))
        }
        is Composition.Framed -> {
            val old = before as Composition.Framed
            Composition.Framed(
                kind = kind,
                strength = strength,
                subject = subject?.let { new -> old.subject?.let { mix(new, it) } ?: new },
                horizon = horizon?.let { new -> old.horizon?.let { mix(new, it) } ?: new },
                fit = fit,
            )
        }
    }
}

private const val SMOOTHING = 0.5f

/** Nhảy xa hơn mức này là cảnh đã đổi, không phải rung tay. */
private const val JUMP = 0.12f
