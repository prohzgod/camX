package com.alfred.camx

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import kotlinx.coroutines.flow.StateFlow

private val GridColor = Color.White.copy(alpha = 0.45f)

/** Lệch ít hơn mức này thì coi như đã thẳng. */
private const val LEVEL_TOLERANCE_DEGREES = 1f

/** Lưới 1/3. Không phụ thuộc gì thay đổi, nên chỉ vẽ một lần. */
@Composable
fun ThirdsGrid(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        for (third in 1..2) {
            val x = size.width * third / 3
            val y = size.height * third / 3
            drawLine(GridColor, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
            drawLine(GridColor, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
        }
    }
}

/** Đường chân trời thật ở giữa khung: nằm ngang và đổi màu khi máy thẳng. Có lớp vẽ riêng vì nó đổi liên tục. */
@Composable
fun LevelLine(tilt: StateFlow<Float?>, quarterTurn: Int, modifier: Modifier = Modifier) {
    val degrees by tilt.collectAsStateWithLifecycle()
    val accent = LocalAppTheme.current.frameAccent
    Canvas(modifier.graphicsLayer()) {
        val current = degrees ?: return@Canvas
        val half = 45.dp.toPx()
        val color = if (abs(current) < LEVEL_TOLERANCE_DEGREES) FrameColors.Good else accent
        rotate(-(quarterTurn + current)) {
            val start = Offset(center.x - half, center.y)
            val end = Offset(center.x + half, center.y)
            drawLine(Color.Black.copy(alpha = 0.4f), start, end, 5.dp.toPx(), StrokeCap.Round)
            drawLine(color, start, end, 2.5.dp.toPx(), StrokeCap.Round)
        }
    }
}
