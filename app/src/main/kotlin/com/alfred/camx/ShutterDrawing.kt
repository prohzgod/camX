package com.alfred.camx

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Số khía trên vành nút thép. */
private const val KNURLS = 72

/** Màu số đếm ngược trên mặt nút. */
val AppTheme.onShutter: Color
    get() = when (this) {
        AppTheme.FILM_GOLD, AppTheme.MACHINED_SILVER, AppTheme.FOREST_GREEN -> Color(0xFF111111)
        AppTheme.CLASSIC_RED, AppTheme.TECH_ORANGE, AppTheme.MONOCHROME -> Color.White
    }

/**
 * Vẽ nút chụp của từng chủ đề trên lưới 96 đơn vị. Đặt trong lớp vẽ riêng để không phải vẽ lại theo khung xương.
 *
 * @param plain bỏ chi tiết ở tâm nút để nhường chỗ cho số đếm ngược.
 */
fun DrawScope.drawShutter(theme: AppTheme, plain: Boolean) {
    val unit = size.minDimension / 96
    fun disc(radius: Float, color: Color) = drawCircle(color, radius * unit)
    fun disc(radius: Float, brush: Brush) = drawCircle(brush, radius * unit)
    fun ring(radius: Float, width: Float, color: Color) = drawCircle(color, radius * unit, style = Stroke(width * unit))

    when (theme) {
        AppTheme.FILM_GOLD -> {
            ring(42f, 4f, Color.White)
            disc(34f, Color.White)
        }

        AppTheme.CLASSIC_RED -> {
            disc(45f, Brush.verticalGradient(listOf(Color(0xFFF4F4F2), Color(0xFFA9A9A6), Color(0xFFDADAD7))))
            disc(37f, Color(0xFF141414))
            disc(33.5f, theme.action)
            val highlight = 27 * unit
            drawArc(
                color = Color.White.copy(alpha = 0.35f),
                startAngle = 202f,
                sweepAngle = 136f,
                useCenter = false,
                topLeft = Offset(center.x - highlight, center.y - highlight),
                size = Size(2 * highlight, 2 * highlight),
                style = Stroke(3 * unit, cap = StrokeCap.Round),
            )
        }

        AppTheme.MACHINED_SILVER -> {
            disc(46f, Color(0xFF8C8C88))
            for (index in 0 until KNURLS) {
                val angle = (2 * PI * index / KNURLS).toFloat()
                val direction = Offset(cos(angle), sin(angle))
                drawLine(Color(0xFF3B3B39), center + direction * (40 * unit), center + direction * (45.5f * unit), 1.6f * unit)
            }
            disc(39.5f, Brush.linearGradient(listOf(Color(0xFFFBFBF9), Color(0xFFB4B4B0), Color(0xFFEDEDEA))))
            ring(39.5f, 1f, Color(0xFF6F6F6B))
            // Mặt lõm: sáng ở phía ngược với vành.
            disc(25f, Brush.linearGradient(listOf(Color(0xFF9C9C98), Color.White)))
            if (!plain) {
                // Lỗ ren gắn dây bấm mềm.
                disc(6.5f, Color(0xFF2A2A28))
                disc(3.5f, Color(0xFF0E0E0D))
            }
        }

        AppTheme.FOREST_GREEN -> {
            ring(43f, 4f, theme.accent)
            disc(35f, theme.onBody)
            ring(28f, 1.5f, Color(0xFFCDBF98))
        }

        AppTheme.TECH_ORANGE -> {
            disc(42f, Color(0xFF1E1E1E))
            ring(42f, 6f, theme.accent)
            disc(30f, Color(0xFF2C2C2C))
            ring(30f, 1.5f, Color(0xFF4A4A4A))
            if (!plain) disc(4f, theme.accent)
        }

        AppTheme.MONOCHROME -> {
            ring(43f, 3f, Color.White)
            ring(35f, 1.5f, Color.White)
            if (!plain) disc(11f, Color.White)
        }
    }
}
