package com.alfred.camx

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp
import com.alfred.camx.guidance.Vec
import com.alfred.camx.guidance.scene.CompositionKind
import com.alfred.camx.guidance.scene.Line
import com.alfred.camx.guidance.scene.frameLines
import com.alfred.camx.guidance.scene.goldenSpiral
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Hình thu nhỏ của một kiểu bố cục, như trong các bảng dạy chụp ảnh. */
@Composable
internal fun CompositionIcon(kind: CompositionKind, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(width = 26.dp, height = 19.dp)) {
        val thin = 1.2.dp.toPx()
        fun place(point: Vec) = Offset(point.x * size.width, point.y * size.height)
        drawRoundRect(color.copy(alpha = 0.55f), cornerRadius = CornerRadius(2.dp.toPx()), style = Stroke(thin))
        clipRect {
            for ((from, to) in iconLines(kind)) drawLine(color, place(from), place(to), thin, StrokeCap.Round)
            if (kind == CompositionKind.FOCAL_MASS) {
                drawCircle(color, 4.dp.toPx(), place(Vec(0.42f, 0.5f)))
                for (crumb in listOf(Vec(0.66f, 0.38f), Vec(0.74f, 0.6f), Vec(0.88f, 0.46f))) drawCircle(color, 0.9.dp.toPx(), place(crumb))
            }
        }
    }
}

private const val ICON_ASPECT = 26f / 19f

private fun iconLines(kind: CompositionKind): List<Line> {
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) = Line(Vec(x1, y1), Vec(x2, y2))
    return when (kind) {
        CompositionKind.LEADING_LINES ->
            listOf(line(0f, 1f, 0.5f, 0.42f), line(1f, 1f, 0.5f, 0.42f), line(0.33f, 1f, 0.5f, 0.42f), line(0.67f, 1f, 0.5f, 0.42f))
        CompositionKind.RADIAL -> (0 until 4).map {
            val angle = it * PI / 4
            val arm = Vec(cos(angle).toFloat() * 0.36f / ICON_ASPECT, sin(angle).toFloat() * 0.36f)
            Line(Vec(0.5f, 0.5f) - arm, Vec(0.5f, 0.5f) + arm)
        }
        CompositionKind.DIAGONAL -> listOf(line(0f, 0f, 1f, 1f), line(0f, 0f, 1f, 0.72f))
        CompositionKind.V_SHAPE -> listOf(line(0.22f, 0f, 0.5f, 0.85f), line(0.78f, 0f, 0.5f, 0.85f))
        CompositionKind.PARALLEL_LINES -> listOf(0.26f, 0.5f, 0.74f).map { line(0.15f, it, 0.85f, it) }
        CompositionKind.REFLECTION ->
            listOf(line(0f, 0.5f, 1f, 0.5f), line(0.2f, 0.5f, 0.5f, 0.18f), line(0.5f, 0.18f, 0.8f, 0.5f), line(0.2f, 0.5f, 0.5f, 0.82f), line(0.5f, 0.82f, 0.8f, 0.5f))
        CompositionKind.SYMMETRY ->
            listOf(line(0.5f, 0f, 0.5f, 1f), line(0.36f, 0.25f, 0.14f, 0.75f), line(0.14f, 0.75f, 0.36f, 0.75f), line(0.64f, 0.25f, 0.86f, 0.75f), line(0.86f, 0.75f, 0.64f, 0.75f))
        CompositionKind.CROSS -> listOf(line(0.5f, 0.15f, 0.5f, 0.88f), line(0.26f, 0.38f, 0.74f, 0.38f))
        CompositionKind.L_SHAPE -> listOf(line(0.3f, 0.18f, 0.3f, 0.76f), line(0.3f, 0.76f, 0.84f, 0.76f))
        CompositionKind.GOLDEN_SPIRAL -> goldenSpiral(eyeOnRight = true, eyeAtBottom = false, landscape = true).zipWithNext(::Line)
        CompositionKind.FOCAL_MASS -> emptyList()
        CompositionKind.THIRDS, CompositionKind.GOLDEN_GRID, CompositionKind.GOLDEN_TRIANGLES ->
            frameLines(kind, Vec(0.7f, 0.3f), ICON_ASPECT)
    }
}
