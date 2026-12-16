package com.alfred.camx

import android.content.Context
import androidx.core.content.edit
import com.alfred.camx.camera.FlashMode

/** Cài đặt được nhớ giữa các lần mở app. Hẹn giờ và tự chụp thì không, để app không chụp bất ngờ. */
data class CameraSettings(
    val theme: AppTheme = AppTheme.FILM_GOLD,
    val flash: FlashMode = FlashMode.AUTO,
    val grid: Boolean = true,
    val autoFace: Boolean = true,
    val volumeShutter: Boolean = true,
    /** Khung xương và bảng số đo, dành cho lúc thử nghiệm. */
    val measurements: Boolean = false,
)

class CameraSettingsStore(context: Context) {
    private val preferences = context.getSharedPreferences("camera_settings", Context.MODE_PRIVATE)

    fun load(): CameraSettings {
        val defaults = CameraSettings()
        return CameraSettings(
            theme = AppTheme.entries.firstOrNull { it.name == preferences.getString(THEME, null) } ?: defaults.theme,
            flash = FlashMode.entries.firstOrNull { it.name == preferences.getString(FLASH, null) } ?: defaults.flash,
            grid = preferences.getBoolean(GRID, defaults.grid),
            autoFace = preferences.getBoolean(AUTO_FACE, defaults.autoFace),
            volumeShutter = preferences.getBoolean(VOLUME_SHUTTER, defaults.volumeShutter),
            measurements = preferences.getBoolean(MEASUREMENTS, defaults.measurements),
        )
    }

    fun save(settings: CameraSettings) = preferences.edit {
        putString(THEME, settings.theme.name)
        putString(FLASH, settings.flash.name)
        putBoolean(GRID, settings.grid)
        putBoolean(AUTO_FACE, settings.autoFace)
        putBoolean(VOLUME_SHUTTER, settings.volumeShutter)
        putBoolean(MEASUREMENTS, settings.measurements)
    }

    private companion object {
        const val THEME = "theme"
        const val FLASH = "flash"
        const val GRID = "grid"
        const val AUTO_FACE = "auto_face"
        const val VOLUME_SHUTTER = "volume_shutter"
        const val MEASUREMENTS = "measurements"
    }
}
