package com.alfred.camx.stamp

import androidx.annotation.StringRes
import com.alfred.camx.R
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class StampStyle(@get:StringRes val label: Int) {
    NONE(R.string.stamp_none),

    /** Dải màu nối thêm bên dưới ảnh. */
    STRIP(R.string.stamp_strip),

    /** Viền quanh ảnh, logo ở giữa bên dưới. */
    FRAME(R.string.stamp_frame),

    /** Viền dày phía dưới và chữ viết tay. */
    INSTANT(R.string.stamp_instant),

    /** Logo và chữ in thẳng lên ảnh. */
    OVERLAY(R.string.stamp_overlay),

    /** Ngày giờ số cam như máy phim ngày trước. */
    FILM_DATE(R.string.stamp_film_date),
}

enum class StampField(@get:StringRes val label: Int) {
    LOGO(R.string.field_logo),
    DATE(R.string.field_date),
    TIME(R.string.field_time),
    PLACE(R.string.field_place),
    COORDINATES(R.string.field_coordinates),
    SHOT(R.string.field_shot),
    DEVICE(R.string.field_device),
    TEXT(R.string.field_text),
}

/** Màu nền của dải hoặc khung. [color] null là lấy theo màu ảnh. */
enum class StampPaper(@get:StringRes val label: Int, val color: Int?) {
    WHITE(R.string.paper_white, 0xFFFFFFFF.toInt()),
    BLACK(R.string.paper_black, 0xFF0E0E0E.toInt()),
    CREAM(R.string.paper_cream, 0xFFF1E9DA.toInt()),
    PHOTO(R.string.paper_photo, null),
}

enum class StampAlign(@get:StringRes val label: Int) {
    LEFT(R.string.align_left),
    CENTER(R.string.align_center),
    RIGHT(R.string.align_right),
}

enum class DateStyle(val pattern: String) {
    DOTS("dd.MM.yyyy"),
    SLASHES("dd/MM/yyyy"),
    ISO("yyyy-MM-dd"),
    ;

    fun format(date: LocalDate): String = date.format(DateTimeFormatter.ofPattern(pattern, Locale.ROOT))
}

/** Kiểu dáng của dấu. Nội dung nằm trong [ShotInfo]. */
data class Stamp(
    val style: StampStyle = StampStyle.NONE,
    // Địa điểm và tọa độ mặc định tắt: ảnh đăng lên mạng dễ lộ chỗ ở.
    val fields: Set<StampField> = setOf(StampField.LOGO, StampField.DATE, StampField.TIME, StampField.SHOT),
    val paper: StampPaper = StampPaper.WHITE,
    val align: StampAlign = StampAlign.LEFT,
    val size: Float = 1f,
    val opacity: Float = 1f,
    val dateStyle: DateStyle = DateStyle.DOTS,
) {
    val showsLocation: Boolean
        get() = style != StampStyle.NONE && style != StampStyle.FILM_DATE &&
            (StampField.PLACE in fields || StampField.COORDINATES in fields)

    companion object {
        val SIZES = 0.6f..1.6f
        val OPACITIES = 0.2f..1f
    }
}

/** Thông tin của một tấm ảnh, lấy từ EXIF và sửa được. */
data class ShotInfo(
    val date: LocalDate? = null,
    val time: LocalTime? = null,
    val place: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    /** Tiêu cự, khẩu độ, tốc độ, ISO. */
    val shot: String = "",
    val device: String = "",
    val text: String = "",
) {
    fun has(field: StampField): Boolean = when (field) {
        StampField.LOGO -> true
        StampField.DATE -> date != null
        StampField.TIME -> time != null
        StampField.PLACE -> place.isNotBlank()
        StampField.COORDINATES -> latitude != null && longitude != null
        StampField.SHOT -> shot.isNotBlank()
        StampField.DEVICE -> device.isNotBlank()
        StampField.TEXT -> text.isNotBlank()
    }
}

/** Các dòng chữ sẽ in. Mục đang tắt hoặc chưa có dữ liệu thì rỗng. */
class StampText(stamp: Stamp, info: ShotInfo) {
    private val shown = stamp.fields.filterTo(mutableSetOf(), info::has)

    val text = info.text.trim().takeIf { StampField.TEXT in shown }.orEmpty()
    val device = info.device.trim().takeIf { StampField.DEVICE in shown }.orEmpty()
    val shot = info.shot.trim().takeIf { StampField.SHOT in shown }.orEmpty()
    val place = info.place.trim().takeIf { StampField.PLACE in shown }.orEmpty()
    val coordinates = if (StampField.COORDINATES in shown) {
        formatCoordinates(info.latitude!!, info.longitude!!)
    } else {
        ""
    }
    val time = info.time?.takeIf { StampField.TIME in shown }?.format(TIME).orEmpty()

    /** Ngày và giờ trên một dòng. */
    val moment = listOfNotNull(info.date?.takeIf { StampField.DATE in shown }?.let(stamp.dateStyle::format), time)
        .filter(String::isNotEmpty)
        .joinToString("  ")

    /** Ngày kiểu `'26 12 16` của máy phim. */
    val filmMoment = listOfNotNull(info.date?.takeIf { StampField.DATE in shown }?.format(FILM_DATE), time)
        .filter(String::isNotEmpty)
        .joinToString("  ")

    private companion object {
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
        val FILM_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("''yy MM dd", Locale.ROOT)
    }
}

/** Nối các phần có chữ bằng dấu chấm giữa. */
internal fun joinParts(vararg parts: String): String = parts.filter(String::isNotEmpty).joinToString("  ·  ")

/** Ví dụ `21°01′43″N 105°51′15″E`. */
internal fun formatCoordinates(latitude: Double, longitude: Double): String =
    formatAngle(latitude, 'N', 'S') + " " + formatAngle(longitude, 'E', 'W')

private fun formatAngle(value: Double, positive: Char, negative: Char): String {
    val seconds = (abs(value) * 3600).roundToInt()
    val side = if (value < 0) negative else positive
    return String.format(Locale.ROOT, "%d°%02d′%02d″%c", seconds / 3600, seconds / 60 % 60, seconds % 60, side)
}

/** Đọc vĩ độ hoặc kinh độ người dùng gõ, nhận cả dấu phẩy thập phân. Null nếu sai hoặc vượt [limit]. */
internal fun parseAngle(text: String, limit: Double): Double? =
    text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { abs(it) <= limit }
