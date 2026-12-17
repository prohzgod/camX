package com.alfred.camx.editor

import android.graphics.Bitmap
import android.net.Uri
import androidx.core.graphics.scale
import com.alfred.camx.PhotoFiles
import com.alfred.camx.effects.PhotoPeople
import com.alfred.camx.imaging.PixelSize
import com.alfred.camx.pixelSize
import com.alfred.camx.stamp.ShotInfo
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

/** Ảnh đang chỉnh, kèm các bản nhỏ để xem trước. Bản đủ cỡ chỉ mở lúc lưu. */
class LoadedPhoto private constructor(
    private val files: PhotoFiles,
    /** Null nếu ảnh được tạo trong app, như ảnh ghép. */
    private val uri: Uri?,
    private val inMemory: Bitmap?,
    /** Bản xem trước sắc nét, dùng khi đã thả tay. */
    val preview: Bitmap,
    val info: ShotInfo,
) {
    /** Bản xem trước nhẹ, dùng khi đang kéo thanh chỉnh. */
    val draft: Bitmap = preview.shrunk(DRAFT_SIDE)
    val thumbnail: Bitmap = draft.shrunk(THUMBNAIL_SIDE)
    val isInGallery: Boolean get() = uri != null
    val size: PixelSize get() = preview.pixelSize

    /** Những người trong ảnh, null khi chưa cần tìm. Xem [PortraitLayer]. */
    var people: PhotoPeople? = null

    /**
     * Đưa bản đủ cỡ cho [block]. Bản này tự giải phóng khi xong.
     *
     * @param maxPixels thu nhỏ bớt nếu ảnh lớn hơn chừng này.
     */
    @Throws(IOException::class)
    suspend fun <T> withFullSize(maxPixels: Int, block: suspend (Bitmap) -> T): T {
        if (inMemory != null) return block(inMemory)
        val full = files.open(checkNotNull(uri), maxPixels = maxPixels)
        return try {
            block(full)
        } finally {
            full.recycle()
        }
    }

    @Throws(IOException::class)
    fun save(bitmap: Bitmap): Uri = files.save(bitmap, uri)

    companion object {
        const val PREVIEW_SIDE = 1600
        private const val DRAFT_SIDE = 900
        private const val THUMBNAIL_SIDE = 220

        @Throws(IOException::class)
        fun open(files: PhotoFiles, uri: Uri): LoadedPhoto =
            LoadedPhoto(files, uri, null, files.open(uri, maxSide = PREVIEW_SIDE), files.readInfo(uri))

        fun of(files: PhotoFiles, bitmap: Bitmap, info: ShotInfo): LoadedPhoto =
            LoadedPhoto(files, null, bitmap, bitmap.shrunk(PREVIEW_SIDE), info)

        /** Thu nhỏ từng nửa một, vì thu thẳng một lần làm ảnh bị răng cưa. */
        private fun Bitmap.shrunk(maxSide: Int): Bitmap {
            var current = this
            while (max(current.width, current.height) > maxSide) {
                val side = max(current.width, current.height)
                val ratio = max(0.5f, maxSide.toFloat() / side)
                current = current.scale(
                    max(1, (current.width * ratio).roundToInt()),
                    max(1, (current.height * ratio).roundToInt()),
                )
            }
            return current
        }
    }
}
