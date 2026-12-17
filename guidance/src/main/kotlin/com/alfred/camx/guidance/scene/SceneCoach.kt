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
    private class Sighting(var composition: Composition, val firstNanos: Long) {
        var lastNanos = firstNanos
        var count = 1
    }

    private val sightings = mutableMapOf<CompositionKind, Sighting>()
    private var shown: CompositionKind? = null
    private var chosen: CompositionKind? = null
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

    /** @param found kết quả của [findCompositions], rõ nhất đứng đầu. */
    fun update(found: List<Composition>, nowNanos: Long): SceneAdvice? {
        for (composition in found) {
            val known = sightings[composition.kind]
            if (known == null) {
                sightings[composition.kind] = Sighting(composition, nowNanos)
            } else {
                known.composition = composition.smoothedFrom(known.composition)
                known.lastNanos = nowNanos
                known.count++
            }
        }
        sightings.values.removeAll { nowNanos - it.lastNanos > FORGET_NANOS }
        if (chosen !in sightings) chosen = null
        if (shown !in sightings) show(null)

        val settled = sightings.filterValues { it.count >= MIN_SIGHTINGS }.keys
        if (shown == null) show(chosen?.takeIf { it in settled } ?: found.map { it.kind }.firstOrNull { it in settled })
        val kind = shown ?: return null
        val composition = sightings.getValue(kind).composition
        val goal = targetOf(composition, target).also { target = it }
        val error = errorOf(composition, goal)
        // Hai ngưỡng khác nhau, để tay rung nhẹ không làm câu nhắc bật tắt.
        aligned = error.size <= if (aligned) LEAVE else ENTER
        return SceneAdvice(composition, goal, if (aligned) null else error.action, CompositionKind.entries.filter { it in settled })
    }

    private fun show(kind: CompositionKind?) {
        if (kind == shown) return
        shown = kind
        target = null
        aligned = false
    }

    private companion object {
        /** Thấy ngần này lần mới tin. Phân tích khoảng ba lần mỗi giây, nên là gần một giây. */
        const val MIN_SIGHTINGS = 3
        const val FORGET_NANOS = 1_500_000_000L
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
        is Composition.GoldenRatio -> subject ?: Vec(0.5f, checkNotNull(horizon))
    }

/** Chỗ đẹp gần nhất. Đang nhắm chỗ nào thì giữ chỗ đó, trừ khi chỗ khác gần hơn hẳn. */
private fun targetOf(composition: Composition, previous: SceneTarget?): SceneTarget {
    val at = composition.anchor
    return when (composition) {
        is Composition.LeadingLines ->
            // Điểm tụ cao thấp tùy ý, miễn đừng sát mép trên hoặc mép dưới.
            SceneTarget(nearest(at.x, previous?.x, GOLDEN_LINES + 0.5f), at.y.coerceIn(0.3f, 0.7f))
        is Composition.ParallelLines -> SceneTarget(null, null)
        is Composition.Reflection -> SceneTarget(null, nearest(at.y, previous?.y, GOLDEN_LINES + 0.5f))
        is Composition.Symmetry -> SceneTarget(0.5f, null)
        is Composition.GoldenRatio -> if (composition.subject != null) {
            SceneTarget(nearest(at.x, previous?.x, SPIRAL_EYES), nearest(at.y, previous?.y, SPIRAL_EYES))
        } else {
            SceneTarget(null, nearest(at.y, previous?.y, GOLDEN_LINES))
        }
    }
}

private fun nearest(value: Float, previous: Float?, options: List<Float>): Float =
    options.minBy { abs(value - it) - if (it == previous) STICK else 0f }

private const val STICK = 0.08f

/** Đường chia cạnh ảnh theo tỉ lệ vàng. */
private val GOLDEN_LINES = listOf(0.382f, 0.618f)

/** Mắt của đường xoắn ốc vàng, xem [goldenSpiral]. */
private val SPIRAL_EYES = listOf(0.2764f, 0.7236f)

private fun Composition.smoothedFrom(before: Composition): Composition {
    fun mix(new: Float, old: Float) = if (abs(new - old) > JUMP) new else old + (new - old) * SMOOTHING
    fun mix(new: Vec, old: Vec) = Vec(mix(new.x, old.x), mix(new.y, old.y))
    return when (this) {
        is Composition.LeadingLines ->
            Composition.LeadingLines(strength, mix(vanishing, (before as Composition.LeadingLines).vanishing), lines)
        is Composition.ParallelLines ->
            Composition.ParallelLines(strength, mix(angle, (before as Composition.ParallelLines).angle), lines)
        is Composition.Reflection -> Composition.Reflection(strength, mix(axis, (before as Composition.Reflection).axis))
        is Composition.Symmetry -> Composition.Symmetry(strength, mix(axis, (before as Composition.Symmetry).axis))
        is Composition.GoldenRatio -> {
            val old = before as Composition.GoldenRatio
            Composition.GoldenRatio(
                strength = strength,
                subject = subject?.let { new -> old.subject?.let { mix(new, it) } ?: new },
                horizon = horizon?.let { new -> old.horizon?.let { mix(new, it) } ?: new },
            )
        }
    }
}

private const val SMOOTHING = 0.5f

/** Nhảy xa hơn mức này là cảnh đã đổi, không phải rung tay. */
private const val JUMP = 0.12f
