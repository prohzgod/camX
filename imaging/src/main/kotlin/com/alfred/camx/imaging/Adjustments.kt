package com.alfred.camx.imaging

/** Các thanh chỉnh, từ [min] tới 1, 0 là giữ nguyên. Thứ tự khớp với `read_adjustments` trong Rust. */
enum class Adjustment(val min: Float = -1f) {
    BRIGHTNESS,
    CONTRAST,
    HIGHLIGHTS,
    SHADOWS,
    WARMTH,
    TINT,
    SATURATION,
    VIBRANCE,
    SHARPNESS(min = 0f),
    CLARITY,
    GRAIN(min = 0f),
    VIGNETTE,
}

data class Adjustments(private val values: List<Float> = List(Adjustment.entries.size) { 0f }) {
    operator fun get(adjustment: Adjustment): Float = values[adjustment.ordinal]

    fun with(adjustment: Adjustment, value: Float): Adjustments = Adjustments(
        values.mapIndexed { index, old -> if (index == adjustment.ordinal) value.coerceIn(adjustment.min, 1f) else old },
    )

    internal fun toFloats(): FloatArray = values.toFloatArray()
}
