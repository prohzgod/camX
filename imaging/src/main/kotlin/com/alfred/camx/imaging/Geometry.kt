package com.alfred.camx.imaging

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Phần ảnh giữ lại, theo tỉ lệ 0..1 của ảnh sau khi xoay. */
data class CropRect(val x: Float = 0f, val y: Float = 0f, val width: Float = 1f, val height: Float = 1f)

data class PixelSize(val width: Int, val height: Int)

/**
 * Cắt, xoay và lật.
 *
 * @param quarterTurns số lần xoay phải 90 độ, 0..3.
 * @param angle nghiêng thêm -45..45 độ. Ảnh tự phóng to vừa đủ để không lộ góc trống.
 */
data class Geometry(
    val quarterTurns: Int = 0,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val angle: Float = 0f,
    val crop: CropRect = CropRect(),
) {
    /** Cỡ ảnh sau khi xoay, trước khi cắt. */
    fun frameSize(source: PixelSize): PixelSize =
        if (quarterTurns % 2 == 0) source else PixelSize(source.height, source.width)

    /** Cỡ ảnh xuất ra, cạnh dài không quá [maxSide]. */
    fun outputSize(source: PixelSize, maxSide: Int = Int.MAX_VALUE): PixelSize {
        val frame = frameSize(source)
        val width = frame.width * crop.width
        val height = frame.height * crop.height
        val scale = min(1f, maxSide / max(width, height))
        return PixelSize(max(1, (width * scale).roundToInt()), max(1, (height * scale).roundToInt()))
    }

    /** Xoay phải 90 độ. Vùng cắt xoay theo, nên vẫn giữ đúng phần ảnh cũ. */
    fun turnedRight(): Geometry = copy(
        quarterTurns = (quarterTurns + 1) % 4,
        flipHorizontal = flipVertical,
        flipVertical = flipHorizontal,
        crop = CropRect(1 - crop.y - crop.height, crop.x, crop.height, crop.width),
    )

    fun turnedLeft(): Geometry = turnedRight().turnedRight().turnedRight()

    /** Lật ngang thứ đang thấy: vùng cắt và độ nghiêng soi gương theo, nên vẫn giữ đúng phần ảnh cũ. */
    fun flippedHorizontally(): Geometry =
        copy(flipHorizontal = !flipHorizontal, angle = -angle, crop = crop.copy(x = 1 - crop.x - crop.width))

    /** Như [flippedHorizontally] nhưng lật trên xuống dưới. */
    fun flippedVertically(): Geometry =
        copy(flipVertical = !flipVertical, angle = -angle, crop = crop.copy(y = 1 - crop.y - crop.height))

    internal fun toFloats(): FloatArray = floatArrayOf(
        quarterTurns.toFloat(),
        if (flipHorizontal) 1f else 0f,
        if (flipVertical) 1f else 0f,
        angle,
        crop.x,
        crop.y,
        crop.width,
        crop.height,
    )
}
