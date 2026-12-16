package com.alfred.camx

import androidx.annotation.StringRes
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Màu chủ đề của màn chụp. Mỗi chủ đề có nút chụp riêng, xem [drawShutter].
 *
 * @param body nền quanh khung hình, [onBody] là chữ trên nền đó.
 * @param icon biểu tượng đang tắt, [accent] là biểu tượng đang bật.
 * @param action nút cần bấm, [onAction] là chữ trên nút.
 * @param chip nền nút phụ, [sheet] là nền bảng cài đặt.
 * @param good chữ "Bố cục ổn" và vòng tự chụp.
 * @param frameAccent màu nhấn trên khung hình, nơi nền luôn tối.
 */
enum class AppTheme(
    @get:StringRes val label: Int,
    val body: Color,
    val onBody: Color,
    val icon: Color,
    val accent: Color,
    val action: Color,
    val onAction: Color,
    val chip: Color,
    val sheet: Color,
    val good: Color,
    val frameAccent: Color = accent,
    val isLight: Boolean = false,
) {
    FILM_GOLD(
        label = R.string.theme_film_gold,
        body = Color.Black,
        onBody = Color.White,
        icon = Color.White,
        accent = Color(0xFFF4B942),
        action = Color(0xFFF4B942),
        onAction = Color(0xFF1B1404),
        chip = Color(0xFF242424),
        sheet = Color(0xFF1B1B1B),
        good = FrameColors.Good,
    ),
    CLASSIC_RED(
        label = R.string.theme_classic_red,
        body = Color(0xFF0E0E0E),
        onBody = Color.White,
        icon = Color.White,
        accent = Color(0xFFFF6A61),
        action = Color(0xFFD0161B),
        onAction = Color.White,
        chip = Color(0xFF262626),
        sheet = Color(0xFF1C1C1C),
        good = Color.White,
    ),
    MACHINED_SILVER(
        label = R.string.theme_machined_silver,
        body = Color(0xFFCFCFCB),
        onBody = Color(0xFF1A1A1A),
        icon = Color(0xFF1A1A1A),
        accent = Color(0xFF9E1014),
        action = Color(0xFF1A1A1A),
        onAction = Color.White,
        chip = Color(0xFFB7B7B2),
        sheet = Color(0xFFE4E4E0),
        good = Color(0xFF1A1A1A),
        // Đỏ sẫm không đọc được trên khung hình tối.
        frameAccent = Color.White,
        isLight = true,
    ),
    FOREST_GREEN(
        label = R.string.theme_forest_green,
        body = Color(0xFF0F201A),
        onBody = Color(0xFFF3EBD3),
        icon = Color(0xFFF3EBD3),
        accent = Color(0xFF7FD6A8),
        action = Color(0xFF7FD6A8),
        onAction = Color(0xFF0B1A13),
        chip = Color(0xFF1D352B),
        sheet = Color(0xFF172C23),
        good = Color(0xFF7FD6A8),
    ),
    TECH_ORANGE(
        label = R.string.theme_tech_orange,
        body = Color(0xFF141414),
        onBody = Color.White,
        icon = Color.White,
        accent = Color(0xFFFF8A2B),
        action = Color(0xFFFF8A2B),
        onAction = Color(0xFF1B0E00),
        chip = Color(0xFF2A2A2A),
        sheet = Color(0xFF202020),
        good = Color(0xFFFFC08A),
    ),
    MONOCHROME(
        label = R.string.theme_monochrome,
        body = Color.Black,
        onBody = Color.White,
        icon = Color(0xFF9C9C9C),
        accent = Color.White,
        action = Color.White,
        onAction = Color(0xFF111111),
        chip = Color(0xFF222222),
        sheet = Color(0xFF1A1A1A),
        good = Color.White,
    ),
    ;

    val colorScheme: ColorScheme by lazy {
        val base = if (isLight) lightColorScheme() else darkColorScheme()
        base.copy(
            primary = action,
            onPrimary = onAction,
            secondaryContainer = action,
            onSecondaryContainer = onAction,
            surface = sheet,
            surfaceContainerLow = sheet,
            onSurface = onBody,
        )
    }
}

/** Màu trên khung hình, giống nhau ở mọi chủ đề vì nền là ảnh chứ không phải thân máy. */
object FrameColors {
    val Good = Color(0xFFB9F2C4)

    /** Khung xương giữ một màu dễ thấy, không đổi theo chủ đề. */
    val Skeleton = Color(0xFFF4B942)

    /** Lớp phủ dưới chữ và nút. Màu phẳng, không làm nhòe, để GPU không phải xử lý thêm. */
    val Scrim = Color(0xB8111111)
}

val LocalAppTheme = staticCompositionLocalOf { AppTheme.FILM_GOLD }
