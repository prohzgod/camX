package com.alfred.camx.analysis

import kotlin.math.ceil

/** Số đo trong vài giây gần nhất. Null khi chưa có mẫu nào. */
data class Performance(
    val fps: Float,
    /** Thời gian chạy model, trung vị. */
    val modelMillis: Float?,
    /** Từ lúc cảm biến chụp tới lúc vẽ khung xương. Chưa tính khoảng 1 đến 2 khung để màn hình hiện ra. */
    val latencyMillis: Float?,
    /** 95% khung hình có độ trễ không quá số này. */
    val latencyP95Millis: Float?,
)

/** Gom số đo từ luồng phân tích và luồng vẽ. */
internal class PerformanceTracker {
    private val results = ArrayDeque<Long>()
    private val model = Samples()
    private val latency = Samples()

    @Synchronized
    fun recordResult(nowNanos: Long, modelNanos: Long) {
        results.addLast(nowNanos)
        model.add(modelNanos)
    }

    @Synchronized
    fun recordDrawn(latencyNanos: Long) = latency.add(latencyNanos)

    @Synchronized
    fun snapshot(nowNanos: Long): Performance {
        while (results.isNotEmpty() && nowNanos - results.first() > FPS_WINDOW_NANOS) results.removeFirst()
        val span = if (results.size > 1) results.last() - results.first() else 0
        return Performance(
            fps = if (span > 0) (results.size - 1) * 1e9f / span else 0f,
            modelMillis = model.percentileMillis(0.5),
            latencyMillis = latency.percentileMillis(0.5),
            latencyP95Millis = latency.percentileMillis(0.95),
        )
    }

    @Synchronized
    fun reset() {
        results.clear()
        model.clear()
        latency.clear()
    }

    private class Samples {
        private val values = ArrayDeque<Long>()

        fun add(value: Long) {
            if (values.size == CAPACITY) values.removeFirst()
            values.addLast(value)
        }

        fun clear() = values.clear()

        fun percentileMillis(fraction: Double): Float? {
            if (values.isEmpty()) return null
            val rank = ceil(fraction * values.size).toInt().coerceAtLeast(1)
            return values.sorted()[rank - 1] / 1e6f
        }
    }

    private companion object {
        const val FPS_WINDOW_NANOS = 3_000_000_000L

        /** Khoảng 10 giây ở 15 fps. */
        const val CAPACITY = 150
    }
}
