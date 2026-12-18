package com.alfred.camx

import android.content.Context
import androidx.core.content.edit
import com.alfred.camx.camera.FlashMode

/** Cài đặt được nhớ giữa các lần mở app. Hẹn giờ và tự chụp thì không, để app không chụp bất ngờ. */
data class CameraSettings(
    val language: AppLanguage = AppLanguage.VIETNAMESE,
    val theme: AppTheme = AppTheme.FILM_GOLD,
    val flash: FlashMode = FlashMode.AUTO,
    val grid: Boolean = true,
    val autoFace: Boolean = true,
    val volumeShutter: Boolean = true,
    /** Hiện gợi ý dáng ở mép khung hình. */
    val poses: Boolean = true,
    /** Tìm bố cục và gợi ý khi trong khung không có người. */
    val scenes: Boolean = true,
    /** Ghi tọa độ vào ảnh. Mặc định tắt: ảnh gửi đi dễ lộ chỗ ở. */
    val saveLocation: Boolean = false,
    /** Lưu thêm một bản có dấu CamX mỗi khi chụp. */
    val stampOnCapture: Boolean = false,
    /** Khung xương và bảng số đo, dành cho lúc thử nghiệm. */
    val measurements: Boolean = false,
    /** Giơ tay lên quá đầu để bắt đầu hẹn giờ chụp hoặc quay. */
    val gesture: Boolean = false,
    /** Chờ một điện thoại khác nối vào qua Bluetooth để làm remote. */
    val remote: Boolean = false,
)

class CameraSettingsStore(context: Context) {
    private val preferences = context.getSharedPreferences("camera_settings", Context.MODE_PRIVATE)

    fun load(): CameraSettings {
        val defaults = CameraSettings()
        return CameraSettings(
            language = AppLanguage.entries.firstOrNull { it.tag == preferences.getString(LANGUAGE, null) }
                ?: defaults.language,
            theme = AppTheme.entries.firstOrNull { it.name == preferences.getString(THEME, null) } ?: defaults.theme,
            flash = FlashMode.entries.firstOrNull { it.name == preferences.getString(FLASH, null) } ?: defaults.flash,
            grid = preferences.getBoolean(GRID, defaults.grid),
            autoFace = preferences.getBoolean(AUTO_FACE, defaults.autoFace),
            volumeShutter = preferences.getBoolean(VOLUME_SHUTTER, defaults.volumeShutter),
            poses = preferences.getBoolean(POSES, defaults.poses),
            scenes = preferences.getBoolean(SCENES, defaults.scenes),
            saveLocation = preferences.getBoolean(SAVE_LOCATION, defaults.saveLocation),
            stampOnCapture = preferences.getBoolean(STAMP_ON_CAPTURE, defaults.stampOnCapture),
            measurements = preferences.getBoolean(MEASUREMENTS, defaults.measurements),
            gesture = preferences.getBoolean(GESTURE, defaults.gesture),
            // Remote phải bật lại mỗi lần, để máy không âm thầm chờ ai nối vào.
            remote = false,
        )
    }

    fun save(settings: CameraSettings) = preferences.edit {
        putString(LANGUAGE, settings.language.tag)
        putString(THEME, settings.theme.name)
        putString(FLASH, settings.flash.name)
        putBoolean(GRID, settings.grid)
        putBoolean(AUTO_FACE, settings.autoFace)
        putBoolean(VOLUME_SHUTTER, settings.volumeShutter)
        putBoolean(POSES, settings.poses)
        putBoolean(SCENES, settings.scenes)
        putBoolean(SAVE_LOCATION, settings.saveLocation)
        putBoolean(STAMP_ON_CAPTURE, settings.stampOnCapture)
        putBoolean(MEASUREMENTS, settings.measurements)
        putBoolean(GESTURE, settings.gesture)
    }

    private companion object {
        const val LANGUAGE = "language"
        const val THEME = "theme"
        const val FLASH = "flash"
        const val GRID = "grid"
        const val AUTO_FACE = "auto_face"
        const val VOLUME_SHUTTER = "volume_shutter"
        const val POSES = "poses"
        const val SCENES = "scenes"
        const val SAVE_LOCATION = "save_location"
        const val STAMP_ON_CAPTURE = "stamp_on_capture"
        const val MEASUREMENTS = "measurements"
        const val GESTURE = "gesture"
    }
}
