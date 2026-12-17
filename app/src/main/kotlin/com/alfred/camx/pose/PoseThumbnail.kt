package com.alfred.camx.pose

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.alfred.camx.guidance.Figure
import com.alfred.camx.guidance.ModelPose
import com.alfred.camx.guidance.Side

private val OUTLINE = Color(0xFF333333)

/** Sau gáy chỉ thấy tóc, nên đầu tô sẫm để phân biệt dáng quay lưng với dáng nhìn vào máy. */
private val HAIR = Color(0xFF6B6B6B)

/** Hình nhỏ của một dáng, vừa khít chỗ được cho. */
@Composable
internal fun PoseThumbnail(pose: ModelPose, mirrored: Boolean, modifier: Modifier = Modifier) {
    // Camera trước hiện hình như soi gương, nên hình nhỏ cũng phải lật theo cho giống bóng.
    val shown = remember(pose, mirrored) { if (mirrored) pose.mirrored() else pose }
    val parts = remember(shown) { silhouetteOf(shown.figure, shown.hiddenArms) }
    val bounds = remember(shown) { FigureBounds(shown.figure) }
    Canvas(modifier) {
        val unit = minOf(size.width / bounds.width, size.height / bounds.height)
        val corner = Offset((size.width - bounds.width * unit) / 2, (size.height - bounds.height * unit) / 2)
        for (part in parts) {
            val fill = if (part is SilhouettePart.Head && shown.figure.fromBehind) HAIR else Color.White
            // Viền tối tách tay khỏi thân, nếu không cả người thành một mảng trắng.
            for ((color, grow) in listOf(OUTLINE to 1.dp.toPx(), fill to 0f)) {
                drawPart(part, color, unit, grow) { corner + Offset((it.x - bounds.left) * unit, (it.y - bounds.top) * unit) }
            }
        }
    }
}

/** Khung bao quanh cả người, kể cả tóc, bàn tay và bàn chân. Đơn vị là chiều dài thân. */
private class FigureBounds(figure: Figure) {
    private val points = Side.entries.map { figure[it] }
        .flatMap { listOf(it.shoulder, it.elbow, it.wrist, it.hip, it.knee, it.ankle) } + figure.face
    val left = points.minOf { it.x } - 0.25f
    val top = points.minOf { it.y } - 0.3f
    val width = points.maxOf { it.x } + 0.25f - left
    val height = points.maxOf { it.y } + 0.22f - top
}
