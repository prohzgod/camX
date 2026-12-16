package com.alfred.camx.imaging

/** Kính lọc màu gắn trước ống kính khi chụp đen trắng. Thứ tự khớp với `LensFilter` trong Rust. */
enum class LensFilter { NONE, YELLOW, ORANGE, RED, GREEN }

private val NO_CHANGE = List(8) { 0f }

/**
 * Phần người dùng chỉnh thêm lên một bộ lọc có sẵn, đa số từ -1 tới 1.
 *
 * Ba danh sách cuối có 8 giá trị cho 8 dải màu: đỏ, cam, vàng, lục, lam lục, lam, tím, hồng.
 */
data class LookTweaks(
    val contrast: Float = 0f,
    val midtones: Float = 0f,
    val fade: Float = 0f,
    val saturation: Float = 0f,
    /** Sắc độ ám vào vùng tối, 0..360. */
    val shadowHue: Float = 230f,
    val shadowTint: Float = 0f,
    val highlightHue: Float = 75f,
    val highlightTint: Float = 0f,
    val lensFilter: LensFilter = LensFilter.NONE,
    /** Null là giữ theo bộ lọc. */
    val grain: Float? = null,
    val grainSize: Float? = null,
    val halation: Float? = null,
    val hueShift: List<Float> = NO_CHANGE,
    val hueSaturation: List<Float> = NO_CHANGE,
    val hueLightness: List<Float> = NO_CHANGE,
) {
    /** Thứ tự khớp với `read_tweaks` trong Rust. */
    fun toFloats(): FloatArray = (
        listOf(
            contrast,
            midtones,
            fade,
            saturation,
            shadowHue,
            shadowTint,
            highlightHue,
            highlightTint,
            lensFilter.ordinal.toFloat(),
            grain ?: Float.NaN,
            grainSize ?: Float.NaN,
            halation ?: Float.NaN,
        ) + hueShift + hueSaturation + hueLightness
        ).toFloatArray()

    companion object {
        /** Đọc lại kết quả của [toFloats]. Trả về null nếu dữ liệu không đúng dạng. */
        fun fromFloats(values: List<Float>): LookTweaks? {
            if (values.size != 36) return null
            return LookTweaks(
                contrast = values[0],
                midtones = values[1],
                fade = values[2],
                saturation = values[3],
                shadowHue = values[4],
                shadowTint = values[5],
                highlightHue = values[6],
                highlightTint = values[7],
                lensFilter = LensFilter.entries.getOrNull(values[8].toInt()) ?: return null,
                grain = values[9].takeUnless(Float::isNaN),
                grainSize = values[10].takeUnless(Float::isNaN),
                halation = values[11].takeUnless(Float::isNaN),
                hueShift = values.subList(12, 20),
                hueSaturation = values.subList(20, 28),
                hueLightness = values.subList(28, 36),
            )
        }
    }
}

/** Bảng màu 3D đã dựng xong. */
class Lut internal constructor(internal val bytes: ByteArray)

/** Hạt phim và quầng sáng của một bộ lọc, áp sau khi tra bảng màu. */
data class LookTexture(val grain: Float = 0f, val grainSize: Float = 1f, val halation: Float = 0f)
