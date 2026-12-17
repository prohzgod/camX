package com.alfred.camx.guidance.outline

/**
 * Giữ lại vóc dáng thấy rõ nhất của người đang đứng trước máy. Đổi hình liên tục thì viền sẽ run, mà lúc người ta đã
 * khoanh tay theo gợi ý thì hình cắt ra lại xấu hơn lúc đầu.
 */
class ShapeKeeper {
    private var shape: BodyShape? = null
    private var lastSeenNanos = 0L

    /** Đã có hình rõ của người đang đứng đây, không cần tốn công cắt thêm. */
    fun isSatisfied(nowNanos: Long): Boolean = (shape?.quality ?: 0f) >= GOOD && nowNanos - lastSeenNanos <= GONE_NANOS

    /** @param traced null khi không thấy người, hoặc thấy mà không cắt ra được. */
    fun update(traced: BodyShape?, personSeen: Boolean, nowNanos: Long): BodyShape {
        // Vắng mặt một lúc thì có thể là người khác, hoặc vẫn người đó nhưng đã khoác thêm áo.
        val returned = nowNanos - lastSeenNanos > GONE_NANOS
        if (traced != null && (returned || traced.quality > (shape?.quality ?: 0f) + 0.1f)) {
            shape = traced
            lastSeenNanos = nowNanos
        } else if (personSeen && !returned) {
            lastSeenNanos = nowNanos
        }
        return shape ?: BodyShape.generic
    }

    private companion object {
        const val GOOD = 0.9f
        const val GONE_NANOS = 4_000_000_000L
    }
}
