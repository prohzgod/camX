package com.alfred.camx.editor

import androidx.annotation.StringRes
import com.alfred.camx.R
import com.alfred.camx.imaging.CropRect
import com.alfred.camx.imaging.PixelSize
import kotlin.math.max
import kotlin.math.min

/** Tỉ lệ khung cắt. [value] là rộng chia cao; null là tự do, 0 là theo ảnh gốc. */
enum class CropRatio(val value: Float?, val label: String?, @get:StringRes val labelId: Int = 0) {
    FREE(null, null, R.string.crop_free),
    ORIGINAL(0f, null, R.string.crop_original),
    SQUARE(1f, "1:1"),
    PORTRAIT_4_5(4 / 5f, "4:5"),
    PORTRAIT_3_4(3 / 4f, "3:4"),
    LANDSCAPE_4_3(4 / 3f, "4:3"),
    PORTRAIT_9_16(9 / 16f, "9:16"),
    LANDSCAPE_16_9(16 / 9f, "16:9"),
    ;

    /** Tỉ lệ sau khi xoay ảnh 90 độ. */
    fun turned(): CropRatio = when (this) {
        PORTRAIT_3_4 -> LANDSCAPE_4_3
        LANDSCAPE_4_3 -> PORTRAIT_3_4
        PORTRAIT_9_16 -> LANDSCAPE_16_9
        LANDSCAPE_16_9 -> PORTRAIT_9_16
        PORTRAIT_4_5 -> FREE
        else -> this
    }

    /** Rộng chia cao trong hệ 0..1 của ảnh cỡ [frame], hoặc null nếu tự do. */
    fun within(frame: PixelSize): Float? = when (value) {
        null -> null
        0f -> 1f
        else -> value * frame.height / frame.width
    }
}

/** Góc hoặc cạnh đang kéo. [x], [y] là vị trí trên khung: 0 trái/trên, 1 phải/dưới, 0,5 ở giữa. */
enum class CropHandle(val x: Float, val y: Float) {
    TOP_LEFT(0f, 0f),
    TOP_RIGHT(1f, 0f),
    BOTTOM_LEFT(0f, 1f),
    BOTTOM_RIGHT(1f, 1f),
    TOP(0.5f, 0f),
    BOTTOM(0.5f, 1f),
    LEFT(0f, 0.5f),
    RIGHT(1f, 0.5f),
}

private const val MIN_SIDE = 0.06f

/** Khung lớn nhất có tỉ lệ [ratio], giữ tâm gần chỗ cũ nhất có thể. */
fun CropRect.fitted(ratio: Float): CropRect {
    val newWidth = min(1f, ratio)
    val newHeight = min(1f, 1 / ratio)
    return CropRect(
        x = (x + width / 2 - newWidth / 2).coerceIn(0f, 1 - newWidth),
        y = (y + height / 2 - newHeight / 2).coerceIn(0f, 1 - newHeight),
        width = newWidth,
        height = newHeight,
    )
}

fun CropRect.moved(dx: Float, dy: Float): CropRect =
    copy(x = (x + dx).coerceIn(0f, max(0f, 1 - width)), y = (y + dy).coerceIn(0f, max(0f, 1 - height)))

/**
 * Kéo [handle] đi ([dx], [dy]), điểm đối diện đứng yên.
 *
 * @param ratio tỉ lệ phải giữ trong hệ 0..1, xem [CropRatio.within]. Null là tự do.
 */
fun CropRect.resized(handle: CropHandle, dx: Float, dy: Float, ratio: Float?): CropRect {
    var left = x
    var top = y
    var right = x + width
    var bottom = y + height
    if (handle.x == 0f) left = (left + dx).coerceIn(0f, right - MIN_SIDE)
    if (handle.x == 1f) right = (right + dx).coerceIn(left + MIN_SIDE, 1f)
    if (handle.y == 0f) top = (top + dy).coerceIn(0f, bottom - MIN_SIDE)
    if (handle.y == 1f) bottom = (bottom + dy).coerceIn(top + MIN_SIDE, 1f)
    if (ratio == null) return CropRect(left, top, right - left, bottom - top)

    // Điểm đứng yên: góc đối diện, hoặc giữa cạnh nếu đang kéo cạnh bên kia.
    val anchorX = x + (1 - handle.x) * width
    val anchorY = y + (1 - handle.y) * height
    val roomX = when (handle.x) {
        0f -> anchorX
        1f -> 1 - anchorX
        else -> 2 * min(anchorX, 1 - anchorX)
    }
    val roomY = when (handle.y) {
        0f -> anchorY
        1f -> 1 - anchorY
        else -> 2 * min(anchorY, 1 - anchorY)
    }
    val wanted = if (handle.x == 0.5f) (bottom - top) * ratio else right - left
    val newWidth = max(min(wanted, min(roomX, roomY * ratio)), min(MIN_SIDE, min(roomX, roomY * ratio)))
    val newHeight = newWidth / ratio
    return CropRect(anchorX - (1 - handle.x) * newWidth, anchorY - (1 - handle.y) * newHeight, newWidth, newHeight)
}
