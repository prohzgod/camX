package com.alfred.camx.camera

import android.hardware.camera2.CaptureRequest
import android.util.Range
import androidx.camera.core.CameraEffect
import androidx.camera.video.Quality

/** Độ phân giải quay, từ thấp tới cao. [lines] là cạnh ngắn của video. */
enum class VideoQuality(val lines: Int) {
    HD(720),
    FHD(1080),
    QHD(1440),
    UHD(2160),
    ;

    internal val quality: Quality
        get() = when (this) {
            HD -> Quality.HD
            FHD -> Quality.FHD
            QHD -> Quality.QHD
            UHD -> Quality.UHD
        }
}

/**
 * Cách quay video.
 *
 * @param fps khung hình mỗi giây khi phát. Với quay chậm thì là số khung lúc ghi, từ 120 trở lên.
 */
data class VideoSpec(
    val quality: VideoQuality = VideoQuality.FHD,
    val fps: Int = 30,
    val stabilized: Boolean = false,
    val slowMotion: Boolean = false,
)

/** Một độ phân giải và những tốc độ mà camera này quay được ở đó. */
data class VideoChoice(val quality: VideoQuality, val fps: List<Int>)

/**
 * Camera được mở để làm gì.
 *
 * @param video null là chụp ảnh.
 * @param effect vẽ lại từng khung hình. Có nó thì bộ phân tích không nhận khung từ camera nữa, mà từ chính hiệu ứng.
 * @param raw lưu thêm file DNG bên cạnh ảnh JPEG.
 * @param largePreview khung ngắm to hơn màn hình cần, cho những chế độ lấy ảnh ngay từ khung ngắm.
 * @param night dùng chế độ chụp đêm của hãng máy nếu có. Khi đó không có bộ phân tích và hiệu ứng.
 * @param dual quay cùng lúc camera trước và sau, camera kia nằm ở góc. Chỉ dùng với [video].
 */
class CameraSetup(
    val video: VideoSpec? = null,
    val effect: CameraEffect? = null,
    val raw: Boolean = false,
    val largePreview: Boolean = false,
    val night: Boolean = false,
    val dual: Boolean = false,
)

enum class WhiteBalance(internal val mode: Int) {
    AUTO(CaptureRequest.CONTROL_AWB_MODE_AUTO),
    INCANDESCENT(CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT),
    FLUORESCENT(CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT),
    DAYLIGHT(CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT),
    CLOUDY(CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT),
}

/** Những thứ người dùng tự chỉnh. null là để máy tự lo. */
data class ManualControls(
    val iso: Int? = null,
    val exposureNanos: Long? = null,
    /** Độ tụ của ống kính: 0 là nét ở vô cực, càng lớn càng gần. */
    val focusDiopters: Float? = null,
    val whiteBalance: WhiteBalance = WhiteBalance.AUTO,
) {
    val isAuto: Boolean get() = this == ManualControls()
}

/** Thông số của khung hình vừa rồi, để hiện cho người dùng và để làm điểm bắt đầu khi họ tự chỉnh. */
data class Metering(val iso: Int, val exposureNanos: Long)

/** Những gì chỉnh tay được, null là máy không cho. */
class ManualRange(
    val iso: IntRange?,
    val exposureNanos: LongRange?,
    val nearestDiopters: Float?,
    val whiteBalances: List<WhiteBalance>,
    val raw: Boolean,
)

/**
 * ISO và tốc độ phải đặt cùng nhau. Người dùng mới chỉnh một thứ thì thứ còn lại được tính sao cho ảnh vẫn sáng
 * như lúc máy tự đo.
 */
internal fun completeExposure(controls: ManualControls, measured: Metering, range: ManualRange): Metering? {
    val isoRange = range.iso ?: return null
    val timeRange = range.exposureNanos ?: return null
    if (controls.iso == null && controls.exposureNanos == null) return null
    val light = measured.iso.toDouble() * measured.exposureNanos
    val time = controls.exposureNanos ?: (light / controls.iso!!).toLong()
    val iso = controls.iso ?: (light / time).toInt()
    return Metering(iso.coerceIn(isoRange), time.coerceIn(timeRange))
}

/** Chọn khoảng tốc độ khung hình: giữ đều đúng [fps] thì tốt nhất, không thì khoảng hẹp nhất có đỉnh là [fps]. */
internal fun bestRange(fps: Int, ranges: Collection<Range<Int>>): Range<Int>? =
    ranges.filter { it.upper == fps }.maxByOrNull { it.lower }
