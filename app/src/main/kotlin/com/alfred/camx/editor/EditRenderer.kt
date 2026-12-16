package com.alfred.camx.editor

import android.content.Context
import android.graphics.Bitmap
import com.alfred.camx.imaging.CropRect
import com.alfred.camx.imaging.LookTexture
import com.alfred.camx.imaging.PhotoProcessor
import com.alfred.camx.imaging.PixelSize
import com.alfred.camx.pixelSize
import com.alfred.camx.stamp.StampRenderer
import com.alfred.camx.stamp.StampStyle

/** Dựng [Edit] thành ảnh. Không dùng chung một đối tượng cho nhiều luồng. */
class EditRenderer(context: Context, private val library: LookLibrary) {
    private val stamps = StampRenderer(context)
    private var cachedKey: Any? = null
    private var cachedLook: ReadyLook? = null

    /**
     * @param customLook bộ lọc tự tạo ứng với [Edit.lookId], nếu có.
     * @param wholeFrame bỏ qua vùng cắt và dấu, dùng khi đang chọn vùng cắt.
     * @param allocate cấp Bitmap ARGB_8888 đúng cỡ, nội dung cũ sẽ bị ghi đè hết.
     */
    fun render(
        source: Bitmap,
        edit: Edit,
        customLook: CustomLook?,
        lutSize: Int = PhotoProcessor.FULL_LUT,
        wholeFrame: Boolean = false,
        allocate: (PixelSize) -> Bitmap = ::newBitmap,
    ): Bitmap {
        val geometry = if (wholeFrame) edit.geometry.copy(crop = CropRect()) else edit.geometry
        val look = look(edit, customLook, lutSize)
        val result = allocate(geometry.outputSize(source.pixelSize))
        PhotoProcessor.render(
            source = source,
            target = result,
            geometry = geometry,
            adjustments = edit.adjustments,
            lut = look?.lut,
            texture = look?.texture ?: LookTexture(),
            amount = edit.lookAmount,
        )
        if (wholeFrame || edit.stamp.style == StampStyle.NONE) return result
        return stamps.draw(result, edit.stamp, edit.info) { width, height -> allocate(PixelSize(width, height)) }
    }

    /** Dựng bảng màu mất vài mili giây, nên giữ lại bản gần nhất. */
    private fun look(edit: Edit, customLook: CustomLook?, size: Int): ReadyLook? {
        val id = edit.lookId ?: return null
        val key = Triple(id, edit.tweaks, size)
        if (key != cachedKey) {
            cachedLook = library.prepare(customLook, BuiltInLook.find(id), edit.tweaks, size)
            cachedKey = key
        }
        return cachedLook
    }

    companion object {
        fun newBitmap(size: PixelSize): Bitmap =
            Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
    }
}

/**
 * Dùng lại vài Bitmap thay phiên, để kéo thanh chỉnh không phải cấp phát hàng chục MB mỗi giây.
 *
 * Bitmap vừa trả ra có thể đang được màn hình vẽ, nên [size] phải đủ lớn để không ghi đè lên nó.
 */
class BitmapPool(private val size: Int) {
    private val slots = arrayOfNulls<Bitmap>(size)
    private var next = 0

    fun take(wanted: PixelSize): Bitmap {
        val index = next
        next = (next + 1) % size
        // Bản khác cỡ để bộ dọn rác lo: gọi recycle ở đây có thể làm hỏng khung hình đang vẽ.
        return slots[index]?.takeIf { it.pixelSize == wanted }
            ?: EditRenderer.newBitmap(wanted).also { slots[index] = it }
    }
}
