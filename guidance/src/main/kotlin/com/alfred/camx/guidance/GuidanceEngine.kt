package com.alfred.camx.guidance

/**
 * Chọn một gợi ý để hiện, và giữ cho nó không nhấp nháy.
 *
 * Lỗi phải kéo dài mới được hiện, và hết lỗi thì tắt nhanh để người dùng biết mình vừa sửa đúng.
 */
class GuidanceEngine {
    private class Sighting(val firstNanos: Long, var lastNanos: Long)

    private val sightings = mutableMapOf<Suggestion, Sighting>()
    private var shown: Suggestion? = null
    private var shownSinceNanos = 0L
    private var cleanSinceNanos: Long? = null

    fun update(scene: Scene, nowNanos: Long): Guidance {
        val found = checkComposition(scene)
        sightings.values.removeAll { nowNanos - it.lastNanos > RELEASE_NANOS }
        for (suggestion in found) {
            sightings.getOrPut(suggestion) { Sighting(nowNanos, nowNanos) }.lastNanos = nowNanos
        }

        if (shown !in sightings) shown = null
        val best = sightings.filterValues { it.lastNanos - it.firstNanos >= HOLD_NANOS }.keys.minOrNull()
        val current = shown
        val mayReplace = current == null ||
            (best != null && best < current && nowNanos - shownSinceNanos >= MIN_SHOWN_NANOS)
        if (mayReplace && best != current) {
            shown = best
            shownSinceNanos = nowNanos
        }

        val clean = scene.person != null && found.isEmpty() && shown == null
        cleanSinceNanos = if (clean) cleanSinceNanos ?: nowNanos else null
        return shown?.let(Guidance::Fix)
            ?: Guidance.Good.takeIf { cleanSinceNanos?.let { nowNanos - it >= GOOD_AFTER_NANOS } == true }
            ?: Guidance.None
    }

    private companion object {
        /** Lỗi phải kéo dài chừng này mới hiện. */
        const val HOLD_NANOS = 500_000_000L

        /** Lỗi vắng mặt chừng này thì coi như đã sửa. Ngắn hơn thì một khung nhận sai làm mất gợi ý. */
        const val RELEASE_NANOS = 350_000_000L

        /** Không đổi sang gợi ý khác khi người dùng còn chưa kịp đọc. */
        const val MIN_SHOWN_NANOS = 1_500_000_000L
        const val GOOD_AFTER_NANOS = 800_000_000L
    }
}
