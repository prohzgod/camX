package com.alfred.camx.effects

import kotlin.math.exp

/** Cách cắt khung hình lúc quay. */
enum class Framing {
    /** Giữ nguyên cả khung. */
    WIDE,

    /** Cắt gần lại và luôn giữ người ở giữa. */
    FOLLOW,

    /** Người giữ nguyên cỡ trong khi người quay lùi ra, nên nền như phình lên phía sau. */
    DOLLY,
}

/** Phần khung hình được giữ lại: tâm 0..1 và phóng bao nhiêu lần. */
internal data class Crop(val x: Float = 0.5f, val y: Float = 0.5f, val zoom: Float = 1f)

/** Chỗ đứng của người, 0..1. [size] là chiều dài từ vai tới hông theo chiều cao ảnh. */
internal class Subject(val x: Float, val y: Float, val size: Float)

/** Đổi vị trí của người thành khung cắt, đủ êm để không thấy giật. */
internal class CameraMan {
    private var crop = Crop()
    private var start: Subject? = null
    private var lastNanos = 0L

    /** Lấy cỡ và chỗ đứng của người lúc này làm mốc cho [Framing.DOLLY]. */
    fun restart() {
        start = null
    }

    /** @param recording chưa quay thì DOLLY chỉ ngắm, chưa phóng. */
    fun frame(mode: Framing, person: Subject?, nanos: Long, recording: Boolean): Crop {
        val seconds = ((nanos - lastNanos) / 1e9f).coerceIn(0f, 0.2f)
        lastNanos = nanos
        if (!recording) start = null
        val goal = when (mode) {
            Framing.WIDE -> Crop()
            Framing.FOLLOW -> person?.let { inside(Crop(it.x, it.y, FOLLOW_ZOOM)) } ?: crop.copy(zoom = maxOf(crop.zoom, 1f))
            Framing.DOLLY -> dolly(person, recording)
        }
        // Đi theo người thì chậm rãi như có người cầm máy, còn DOLLY phải bám sát mới ra hiệu ứng.
        val settle = if (mode == Framing.DOLLY) 0.12f else 0.4f
        val share = 1 - exp(-seconds / settle)
        crop = inside(
            Crop(
                crop.x + (goal.x - crop.x) * share,
                crop.y + (goal.y - crop.y) * share,
                crop.zoom + (goal.zoom - crop.zoom) * share,
            ),
        )
        return crop
    }

    private fun dolly(person: Subject?, recording: Boolean): Crop {
        if (!recording) return Crop()
        if (person == null) return crop
        val first = start ?: person.also { start = it }
        val zoom = (first.size / person.size.coerceAtLeast(0.01f)).coerceIn(1f, MAX_DOLLY_ZOOM)
        return inside(Crop(person.x - (first.x - 0.5f) / zoom, person.y - (first.y - 0.5f) / zoom, zoom))
    }

    private fun inside(crop: Crop): Crop {
        val half = 0.5f / crop.zoom
        return crop.copy(x = crop.x.coerceIn(half, 1 - half), y = crop.y.coerceIn(half, 1 - half))
    }

    companion object {
        const val FOLLOW_ZOOM = 1.5f
        const val MAX_DOLLY_ZOOM = 2.5f
    }
}

/** Quay nhanh: giữ lại một trong nhiều khung rồi xếp chúng sát nhau, 30 khung mỗi giây. */
internal class TimeLapse(private val speed: Int) {
    private var firstNanos = -1L
    private var lastIndex = -1L

    /** Giờ mới của khung hình trong video, hoặc null nếu bỏ khung này. */
    fun place(nanos: Long): Long? {
        if (firstNanos < 0) firstNanos = nanos
        val index = (nanos - firstNanos) / (FRAME_NANOS * speed)
        if (index <= lastIndex) return null
        lastIndex = index
        return firstNanos + index * FRAME_NANOS
    }

    private companion object {
        const val FRAME_NANOS = 33_333_333L
    }
}
