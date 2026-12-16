package com.alfred.camx

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color

/** Màu của giao diện chụp ảnh. Màu nhấn chỉ dùng cho thứ đang bật hoặc cần bấm. */
object Palette {
    val Accent = Color(0xFFF4B942)
    val OnAccent = Color(0xFF1B1404)
    val Good = Color(0xFFB9F2C4)

    /** Nền nút phụ trên nền đen. */
    val Chip = Color(0xFF242424)

    /** Lớp phủ trên preview. Màu phẳng, không làm nhòe, để GPU không phải xử lý thêm. */
    val Scrim = Color(0xB8111111)

    val Scheme = darkColorScheme(
        primary = Accent,
        onPrimary = OnAccent,
        secondaryContainer = Accent,
        onSecondaryContainer = OnAccent,
        surface = Color(0xFF1B1B1B),
        surfaceContainerLow = Color(0xFF1B1B1B),
    )
}
