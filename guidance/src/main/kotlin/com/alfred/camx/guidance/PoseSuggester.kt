package com.alfred.camx.guidance

/**
 * Giữ ba dáng gợi ý đứng yên trên màn hình. Chỉ xếp lại khi người mẫu đổi hẳn tư thế, ví dụ từ đứng sang ngồi,
 * nếu không các dáng sẽ nhảy chỗ đúng lúc người dùng định chạm.
 */
class PoseSuggester(private val library: List<ModelPose>) {
    /** Đổi danh sách này không làm các dáng đang hiện nhảy chỗ, chỉ có tác dụng từ lần xếp sau. */
    var favorites: Set<String> = emptySet()

    private var ranked: List<ModelPose> = emptyList()
    private var group = 0
    private var posture: Posture? = null
    private var candidate: Posture? = null
    private var candidateSinceNanos = 0L
    private var lastSeenNanos = 0L

    /** Ba dáng đang gợi ý, rỗng khi không có người. */
    fun update(figure: Figure?, nowNanos: Long): List<ModelPose> {
        if (figure == null) {
            if (posture != null && nowNanos - lastSeenNanos > FORGET_NANOS) reset()
            return current()
        }
        lastSeenNanos = nowNanos
        // Không thấy chân thì coi như đang đứng, để ra vào khung nửa người không làm đổi gợi ý.
        val seen = figure.posture() ?: Posture.STANDING
        if (seen != candidate) {
            candidate = seen
            candidateSinceNanos = nowNanos
        }
        // Bước đi hay cúi nhặt đồ trông thoáng qua giống ngồi, nên phải chờ lâu hơn mới tin là đã ngồi.
        val settle = if (posture == Posture.STANDING) LEAVE_STANDING_NANOS else SETTLE_NANOS
        if (seen != posture && nowNanos - candidateSinceNanos >= settle) {
            posture = seen
            ranked = rankPoses(library, figure, favorites)
            group = 0
        }
        return current()
    }

    /** Chuyển sang ba dáng kế tiếp, hết thì quay lại từ đầu. */
    fun next() {
        val groups = (ranked.size + GROUP_SIZE - 1) / GROUP_SIZE
        if (groups > 0) group = (group + 1) % groups
    }

    private fun current() = ranked.drop(group * GROUP_SIZE).take(GROUP_SIZE)

    private fun reset() {
        ranked = emptyList()
        posture = null
        candidate = null
        group = 0
    }

    private companion object {
        const val SETTLE_NANOS = 800_000_000L
        const val LEAVE_STANDING_NANOS = 1_500_000_000L

        /** Người mẫu bước ra một chút rồi quay lại thì vẫn thấy đúng ba dáng cũ. */
        const val FORGET_NANOS = 4_000_000_000L
    }
}
