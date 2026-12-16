package com.alfred.camx.guidance

/** Đếm thời gian bố cục ổn liên tục để tự chụp. */
class AutoShutter {
    private var goodSinceNanos: Long? = null
    private var readyAtNanos = Long.MIN_VALUE

    /** Tiến độ 0..1. Trả về 1 đúng một lần, là lúc chụp; sau đó nghỉ rồi mới đếm lại. */
    fun update(good: Boolean, nowNanos: Long): Float {
        if (!good || nowNanos < readyAtNanos) {
            goodSinceNanos = null
            return 0f
        }
        val since = goodSinceNanos ?: nowNanos.also { goodSinceNanos = it }
        val progress = (nowNanos - since).toFloat() / HOLD_NANOS
        if (progress < 1) return progress
        goodSinceNanos = null
        readyAtNanos = nowNanos + REST_NANOS
        return 1f
    }

    companion object {
        /** Đủ lâu để người được chụp kịp đứng yên. */
        const val HOLD_NANOS = 2_000_000_000L

        /** Đủ lâu để đổi dáng trước tấm kế tiếp. */
        private const val REST_NANOS = 5_000_000_000L
    }
}
