package com.alfred.camx

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.alfred.camx.analysis.PoseLandmark
import com.alfred.camx.analysis.rotated
import com.alfred.camx.guidance.Vec
import com.alfred.camx.guidance.scene.Composition
import com.alfred.camx.guidance.scene.CompositionKind
import com.alfred.camx.guidance.scene.Line
import com.alfred.camx.guidance.scene.SceneAction
import com.alfred.camx.guidance.scene.SceneAdvice
import com.alfred.camx.guidance.scene.anchor
import com.alfred.camx.guidance.scene.goldenSpiral

const val SCENE_OVERLAY_TAG = "scene_overlay"

/**
 * Gợi ý cho cảnh đang ngắm.
 *
 * @param photoToPreviewDegrees góc xoay từ ảnh sẽ chụp sang khung hình trên màn hình, khác 0 khi cầm máy ngang.
 */
class SceneView(val advice: SceneAdvice, val photoToPreviewDegrees: Int, val aspectRatio: Float)

/** Đường nét của bố cục trong cảnh, và chỗ cần đưa nó tới. Đúng chỗ rồi thì tất cả đổi sang xanh. */
@Composable
fun SceneOverlay(scene: SceneView, modifier: Modifier = Modifier) {
    val accent = LocalAppTheme.current.frameAccent
    Canvas(modifier.testTag(SCENE_OVERLAY_TAG)) {
        val advice = scene.advice
        val color = if (advice.aligned) FrameColors.Good else accent
        fun place(point: Vec): Offset {
            val onPreview = PoseLandmark(point.x, point.y, 1f).rotated(scene.photoToPreviewDegrees)
            return Offset(onPreview.x * size.width, onPreview.y * size.height)
        }
        when (val composition = advice.composition) {
            is Composition.LeadingLines -> {
                drawLines(composition.lines, color, ::place)
                drawTarget(place(Vec(advice.target.x ?: 0.5f, advice.target.y ?: 0.5f)), place(composition.vanishing), color)
            }
            is Composition.ParallelLines -> drawLines(composition.lines, color, ::place)
            is Composition.Reflection -> {
                drawLevel(place(Vec(0f, composition.axis)), place(Vec(1f, composition.axis)), color, dashed = false)
                advice.target.y?.let { drawLevel(place(Vec(0f, it)), place(Vec(1f, it)), Color.White, dashed = true) }
            }
            is Composition.Symmetry -> {
                drawLevel(place(Vec(composition.axis, 0f)), place(Vec(composition.axis, 1f)), color, dashed = false)
                advice.target.x?.let { drawLevel(place(Vec(it, 0f)), place(Vec(it, 1f)), Color.White, dashed = true) }
            }
            is Composition.GoldenRatio -> {
                val (x, y) = advice.target
                if (x != null && y != null) {
                    drawSpiral(goldenSpiral(eyeOnRight = x > 0.5f, eyeAtBottom = y > 0.5f, landscape = scene.aspectRatio > 1), ::place)
                    drawTarget(place(Vec(x, y)), place(composition.anchor), color)
                } else if (y != null) {
                    val horizon = composition.anchor.y
                    drawLevel(place(Vec(0f, horizon)), place(Vec(1f, horizon)), color, dashed = false)
                    drawLevel(place(Vec(0f, y)), place(Vec(1f, y)), Color.White, dashed = true)
                }
            }
        }
    }
}

private val SHADOW = Color.Black.copy(alpha = 0.35f)

private fun DrawScope.drawLines(lines: List<Line>, color: Color, place: (Vec) -> Offset) {
    for (line in lines) {
        val (from, to) = place(line.from) to place(line.to)
        drawLine(SHADOW, from, to, 4.dp.toPx(), StrokeCap.Round)
        drawLine(color, from, to, 2.dp.toPx(), StrokeCap.Round)
    }
}

/** Nét liền là chỗ đường đó đang nằm, nét đứt là chỗ cần tới. */
private fun DrawScope.drawLevel(from: Offset, to: Offset, color: Color, dashed: Boolean) {
    val dash = if (dashed) PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 7.dp.toPx())) else null
    drawLine(SHADOW, from, to, 4.dp.toPx(), pathEffect = dash)
    drawLine(color, from, to, 2.dp.toPx(), pathEffect = dash)
}

/** Chấm là chỗ đang nằm, vòng tròn là chỗ cần tới. */
private fun DrawScope.drawTarget(target: Offset, current: Offset, color: Color) {
    val ring = 16.dp.toPx()
    drawCircle(SHADOW, ring, target, style = Stroke(5.dp.toPx()))
    drawCircle(Color.White, ring, target, style = Stroke(2.5.dp.toPx()))
    drawCircle(SHADOW, 8.dp.toPx(), current)
    drawCircle(color, 6.dp.toPx(), current)
}

private fun DrawScope.drawSpiral(points: List<Vec>, place: (Vec) -> Offset) {
    val path = Path()
    points.forEachIndexed { index, point ->
        val at = place(point)
        if (index == 0) path.moveTo(at.x, at.y) else path.lineTo(at.x, at.y)
    }
    drawPath(path, SHADOW, style = Stroke(3.5.dp.toPx(), join = StrokeJoin.Round))
    drawPath(path, Color.White.copy(alpha = 0.8f), style = Stroke(1.5.dp.toPx(), join = StrokeJoin.Round))
}

/** Các kiểu bố cục máy đang thấy. Chạm để chuyển sang kiểu khác. */
@Composable
fun SceneKinds(advice: SceneAdvice, onChoose: (CompositionKind) -> Unit, modifier: Modifier = Modifier) {
    val accent = LocalAppTheme.current.frameAccent
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (kind in advice.kinds) {
            val active = kind == advice.composition.kind
            Box(
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .clip(CircleShape)
                    .background(FrameColors.Scrim)
                    .selectable(active, role = Role.RadioButton) { onChoose(kind) }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(kind.label),
                    color = if (active) accent else Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun sceneAdviceText(advice: SceneAdvice): String {
    val action = advice.action ?: return stringResource(advice.composition.kind.ready)
    // Có chấm và vòng tròn thì nói theo chúng, còn lại là đường liền và đường đứt.
    val goal = stringResource(if (advice.target.x != null && advice.target.y != null) R.string.scene_goal_dot else R.string.scene_goal_line)
    return stringResource(
        when (action) {
            SceneAction.PAN_LEFT -> R.string.scene_pan_left
            SceneAction.PAN_RIGHT -> R.string.scene_pan_right
            SceneAction.TILT_UP -> R.string.scene_tilt_up
            SceneAction.TILT_DOWN -> R.string.scene_tilt_down
            SceneAction.FACE_SQUARELY -> R.string.scene_face_squarely
        },
        goal,
    )
}

@get:StringRes
private val CompositionKind.label: Int
    get() = when (this) {
        CompositionKind.LEADING_LINES -> R.string.scene_leading_lines
        CompositionKind.PARALLEL_LINES -> R.string.scene_parallel_lines
        CompositionKind.REFLECTION -> R.string.scene_reflection
        CompositionKind.SYMMETRY -> R.string.scene_symmetry
        CompositionKind.GOLDEN_RATIO -> R.string.scene_golden_ratio
    }

@get:StringRes
private val CompositionKind.ready: Int
    get() = when (this) {
        CompositionKind.LEADING_LINES -> R.string.scene_leading_lines_ready
        CompositionKind.PARALLEL_LINES -> R.string.scene_parallel_lines_ready
        CompositionKind.REFLECTION -> R.string.scene_reflection_ready
        CompositionKind.SYMMETRY -> R.string.scene_symmetry_ready
        CompositionKind.GOLDEN_RATIO -> R.string.scene_golden_ratio_ready
    }
