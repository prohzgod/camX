package com.alfred.camx

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import com.alfred.camx.imaging.PixelSize
import com.alfred.camx.stamp.ShotInfo
import java.io.IOException
import java.text.NumberFormat
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Đọc và ghi ảnh trong thư viện của máy. Mọi hàm đều chậm, không gọi từ main thread. */
class PhotoFiles(private val context: Context) {
    private val resolver = context.contentResolver

    /**
     * Mở ảnh đã xoay đúng chiều, ở không gian màu sRGB.
     *
     * @param maxSide cạnh dài tối đa. Ảnh nhỏ hơn giữ nguyên cỡ.
     * @param maxPixels tổng số điểm ảnh tối đa, để ảnh quá lớn không làm cạn bộ nhớ.
     */
    @Throws(IOException::class)
    fun open(uri: Uri, maxSide: Int = Int.MAX_VALUE, maxPixels: Int = MAX_PIXELS): Bitmap {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            val (width, height) = info.size.width to info.size.height
            val scale = min(
                maxSide.toDouble() / max(width, height),
                sqrt(maxPixels.toDouble() / (width.toDouble() * height)),
            )
            if (scale < 1) {
                decoder.setTargetSize(max(1, (width * scale).roundToInt()), max(1, (height * scale).roundToInt()))
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        }
        if (bitmap.config == Bitmap.Config.ARGB_8888) return bitmap
        // Ảnh 10-bit được mở ở định dạng khác, mà lõi Rust chỉ nhận 8-bit.
        return bitmap.copy(Bitmap.Config.ARGB_8888, false).also { bitmap.recycle() }
            ?: throw IOException("Cannot convert ${bitmap.config}")
    }

    /** Tên tệp không có phần mở rộng, hoặc null nếu nguồn không cho biết. */
    fun readName(uri: Uri): String? =
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0)?.substringBeforeLast('.') else null
        }

    /** Ngày chụp, máy, thông số và tọa độ ghi trong ảnh. Thiếu mục nào thì mục đó để trống. */
    fun readInfo(uri: Uri): ShotInfo {
        val exif = try {
            resolver.openInputStream(uri)?.use(::ExifInterface)
        } catch (e: IOException) {
            Log.w(TAG, "Cannot read EXIF", e)
            null
        } ?: return ShotInfo()
        val taken = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.let { text ->
            try {
                LocalDateTime.parse(text, EXIF_DATE)
            } catch (_: DateTimeParseException) {
                null
            }
        }
        val place = exif.latLong
        return ShotInfo(
            date = taken?.toLocalDate(),
            time = taken?.toLocalTime(),
            latitude = place?.get(0),
            longitude = place?.get(1),
            shot = describeShot(exif),
            device = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim().orEmpty(),
        )
    }

    /** Ví dụ `24 mm  f/1,8  1/250  ISO 100`. */
    private fun describeShot(exif: ExifInterface): String {
        fun number(tag: String) = exif.getAttributeDouble(tag, 0.0).takeIf { it > 0 && it.isFinite() }
        val language = CameraSettingsStore(context).load().language
        val format = NumberFormat.getNumberInstance(language.locale).apply { maximumFractionDigits = 1 }
        val focal = number(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM) ?: number(ExifInterface.TAG_FOCAL_LENGTH)
        val seconds = number(ExifInterface.TAG_EXPOSURE_TIME)
        return listOfNotNull(
            focal?.let { "${it.roundToInt()} mm" },
            number(ExifInterface.TAG_F_NUMBER)?.let { "f/${format.format(it)}" },
            seconds?.let { if (it < 0.4) "1/${(1 / it).roundToInt()}" else "${format.format(it)} s" },
            number(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)?.let { "ISO ${it.roundToInt()}" },
        ).joinToString("  ")
    }

    /** Lưu thành ảnh mới trong Pictures/CamX, giữ ngày chụp và thông số của [original]. */
    @Throws(IOException::class)
    fun save(bitmap: Bitmap, original: Uri?): Uri {
        val name = "CamX_" + LocalDateTime.now().format(FILE_DATE)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/CamX")
            // App khác chỉ thấy ảnh khi đã ghi xong.
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Cannot create a photo in the gallery")
        try {
            val written = resolver.openOutputStream(uri)?.use {
                bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it)
            }
            if (written != true) throw IOException("Cannot write the photo")
            copyExif(original, uri)
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: IOException) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }

    /** Mất EXIF thì tiếc nhưng ảnh vẫn dùng được, nên lỗi ở đây chỉ ghi log. */
    private fun copyExif(from: Uri?, to: Uri) {
        try {
            val source = from?.let { uri -> resolver.openInputStream(uri)?.use(::ExifInterface) }
            resolver.openFileDescriptor(to, "rw")?.use { file ->
                val target = ExifInterface(file.fileDescriptor)
                for (tag in COPIED_TAGS) source?.getAttribute(tag)?.let { target.setAttribute(tag, it) }
                target.setAttribute(ExifInterface.TAG_SOFTWARE, "CamX")
                target.saveAttributes()
            }
        } catch (e: IOException) {
            Log.w(TAG, "Cannot copy EXIF", e)
        }
    }

    companion object {
        private const val TAG = "CamX"
        private const val JPEG_QUALITY = 95

        /** 16 MP: lớn hơn cỡ chụp thông thường, mà hai bản trong bộ nhớ vẫn chỉ khoảng 128 MB. */
        const val MAX_PIXELS = 16_000_000

        private val FILE_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS", Locale.ROOT)
        private val EXIF_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss", Locale.ROOT)
        private val COPIED_TAGS = listOf(
            ExifInterface.TAG_DATETIME,
            ExifInterface.TAG_DATETIME_ORIGINAL,
            ExifInterface.TAG_DATETIME_DIGITIZED,
            ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
            ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
            ExifInterface.TAG_MAKE,
            ExifInterface.TAG_MODEL,
            ExifInterface.TAG_F_NUMBER,
            ExifInterface.TAG_EXPOSURE_TIME,
            ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
            ExifInterface.TAG_FOCAL_LENGTH,
            ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
            ExifInterface.TAG_GPS_LATITUDE,
            ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE,
            ExifInterface.TAG_GPS_LONGITUDE_REF,
        )
    }
}

val Bitmap.pixelSize: PixelSize get() = PixelSize(width, height)
