package com.alfred.camx

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.alfred.camx.analysis.PoseLandmark
import com.alfred.camx.analysis.rotated
import com.alfred.camx.guidance.Vec
import com.alfred.camx.guidance.scene.Composition
import com.alfred.camx.guidance.scene.CompositionKind
import com.alfred.camx.guidance.scene.Line
import com.alfred.camx.guidance.scene.SceneAction
import com.alfred.camx.guidance.scene.SceneAdvice
import com.alfred.camx.guidance.scene.StageAdvice
import com.alfred.camx.guidance.scene.StageMove
import com.alfred.camx.guidance.scene.anchor
import com.alfred.camx.guidance.scene.frameLines
import com.alfred.camx.guidance.scene.goldenSpiral

const val SCENE_OVERLAY_TAG = "scene_overlay"

/**
 * Gợi ý cho cảnh đang ngắm.
 *
 * @param photoToPreviewDegrees góc xoay từ ảnh sẽ chụp sang khung hình trên màn hình, khác 0 khi cầm máy ngang.
 */
class SceneView(val advice: SceneAdvice, val photoToPreviewDegrees: Int, val aspectRatio: Float)

/**
 * Đường nét của bố cục trong cảnh, và chỗ cần đưa nó tới. Đúng chỗ rồi thì tất cả đổi sang xanh.
 *
 * @param stage chỗ người mẫu nên đứng. Null khi không có người, lúc đó người cầm máy mới là người phải xoay sở.
 */
@Composable
fun SceneOverlay(scene: SceneView, stage: StageAdvice?, modifier: Modifier = Modifier) {
    val accent = LocalAppTheme.current.frameAccent
    Canvas(modifier.testTag(SCENE_OVERLAY_TAG)) {
        if (stage != null) {
            drawStage(scene, stage, if (stage.ready) FrameColors.Good else accent)
        } else {
            drawAdvice(scene, if (scene.advice.aligned) FrameColors.Good else accent)
        }
    }
}

private fun DrawScope.onPreview(scene: SceneView, point: Vec): Offset {
    val landmark = PoseLandmark(point.x, point.y, 1f).rotated(scene.photoToPreviewDegrees)
    return Offset(landmark.x * size.width, landmark.y * size.height)
}

private fun DrawScope.drawAdvice(scene: SceneView, color: Color) {
    val advice = scene.advice
    val (x, y) = advice.target
    val composition = advice.composition
    val at = composition.anchor
    fun place(point: Vec) = onPreview(scene, point)
    drawShape(composition, Vec(x ?: at.x, y ?: at.y), color, 2.dp.toPx(), scene.aspectRatio, ::place)
    when {
        x != null && y != null -> drawTarget(place(Vec(x, y)), place(at), color)
        x != null -> {
            // Nét liền là chỗ đang nằm, nét đứt là chỗ cần tới.
            drawLevel(place(Vec(at.x, 0f)), place(Vec(at.x, 1f)), color, dashed = false)
            drawLevel(place(Vec(x, 0f)), place(Vec(x, 1f)), Color.White, dashed = true)
        }
        y != null -> {
            drawLevel(place(Vec(0f, at.y)), place(Vec(1f, at.y)), color, dashed = false)
            drawLevel(place(Vec(0f, y)), place(Vec(1f, y)), Color.White, dashed = true)
        }
    }
}

/** Có người thì nét bố cục mảnh hơn, nhường chỗ cho viền dáng. Chỗ cần đứng là một vạch dọc, hoặc vòng tròn cho khuôn mặt. */
private fun DrawScope.drawStage(scene: SceneView, stage: StageAdvice, color: Color) {
    fun place(point: Vec) = onPreview(scene, point)
    val y = stage.y
    drawShape(scene.advice.composition, Vec(stage.x, y ?: 0f), color, 1.5.dp.toPx(), scene.aspectRatio, ::place)
    if (y != null) {
        drawRing(place(Vec(stage.x, y)), if (stage.ready) color else Color.White)
    } else {
        drawLevel(place(Vec(stage.x, 0f)), place(Vec(stage.x, 1f)), if (stage.ready) color else Color.White, dashed = true)
    }
}

/**
 * Hình của một bố cục, không kèm chỗ cần tới.
 *
 * @param focus điểm đang nhắm, để biết vẽ xoắn ốc và tam giác theo chiều nào.
 */
private fun DrawScope.drawShape(
    composition: Composition,
    focus: Vec,
    color: Color,
    width: Float,
    aspectRatio: Float,
    place: (Vec) -> Offset,
) {
    when (composition) {
        is Composition.LeadingLines -> drawLines(composition.lines, color, width, place)
        is Composition.ParallelLines -> drawLines(composition.lines, color, width, place)
        is Composition.Diagonal -> drawLines(listOf(composition.line), color, 1.5f * width, place)
        is Composition.VShape ->
            drawLines(listOf(Line(composition.left, composition.apex), Line(composition.right, composition.apex)), color, 1.5f * width, place)
        is Composition.Reflection -> drawLevel(place(Vec(0f, composition.axis)), place(Vec(1f, composition.axis)), color, dashed = false)
        is Composition.Upright -> {
            val (x, y) = composition.joint
            drawLevel(place(Vec(0f, y)), place(Vec(1f, y)), color, dashed = false)
            drawLevel(place(Vec(x, composition.top)), place(Vec(x, if (composition.cross) 1f else y)), color, dashed = false)
        }
        is Composition.FocalMass -> {
            val edge = place(composition.center + Vec(0f, composition.radius))
            val radius = (edge - place(composition.center)).getDistance()
            drawCircle(SHADOW, radius, place(composition.center), style = Stroke(width + 2.dp.toPx()))
            drawCircle(color, radius, place(composition.center), style = Stroke(width))
        }
        // Trục được vẽ cùng với chỗ cần tới.
        is Composition.Symmetry -> Unit
        is Composition.Framed -> if (composition.kind == CompositionKind.GOLDEN_SPIRAL) {
            drawSpiral(goldenSpiral(eyeOnRight = focus.x > 0.5f, eyeAtBottom = focus.y > 0.5f, landscape = aspectRatio > 1), place)
        } else {
            drawLines(frameLines(composition.kind, focus, aspectRatio), Color.White.copy(alpha = 0.8f), 1.dp.toPx(), place)
        }
    }
}

private val SHADOW = Color.Black.copy(alpha = 0.35f)

private fun DrawScope.drawLines(lines: List<Line>, color: Color, width: Float, place: (Vec) -> Offset) {
    for (line in lines) {
        val (from, to) = place(line.from) to place(line.to)
        drawLine(SHADOW, from, to, 2 * width, StrokeCap.Round)
        drawLine(color, from, to, width, StrokeCap.Round)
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
    drawRing(target, Color.White)
    drawCircle(SHADOW, 8.dp.toPx(), current)
    drawCircle(color, 6.dp.toPx(), current)
}

private fun DrawScope.drawRing(center: Offset, color: Color) {
    drawCircle(SHADOW, 16.dp.toPx(), center, style = Stroke(5.dp.toPx()))
    drawCircle(color, 16.dp.toPx(), center, style = Stroke(2.5.dp.toPx()))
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

/**
 * Các kiểu bố cục hợp với cảnh này. Chạm để chuyển sang kiểu khác. Chỉ kiểu đang dùng mới có tên, còn lại là hình nhỏ,
 * để mười mấy kiểu vẫn vừa một hàng.
 */
@Composable
fun SceneKinds(advice: SceneAdvice, quarterTurn: Int, onChoose: (CompositionKind) -> Unit, modifier: Modifier = Modifier) {
    val accent = LocalAppTheme.current.frameAccent
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        for (kind in advice.kinds) {
            val active = kind == advice.composition.kind
            val name = stringResource(kind.label)
            val color = if (active) accent else Color.White
            Row(
                modifier = Modifier
                    .rotatedInLayout((360 - quarterTurn) % 360)
                    .clip(CircleShape)
                    .background(FrameColors.Scrim)
                    .selectable(active, role = Role.RadioButton) { onChoose(kind) }
                    .semantics { if (!active) contentDescription = name }
                    .heightIn(min = 44.dp)
                    .padding(horizontal = if (active) 14.dp else 11.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CompositionIcon(kind, color)
                if (active) Text(name, color = color, style = MaterialTheme.typography.labelLarge, maxLines = 1)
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

/** Câu nói khi bố cục này đã vào đúng chỗ. */
@Composable
fun readyText(kind: CompositionKind): String = stringResource(kind.ready)

/** Null khi người mẫu đã đứng đúng chỗ. */
@Composable
fun stageText(stage: StageAdvice): String? = when (stage.move) {
    StageMove.LEFT -> stringResource(R.string.stage_move_left, stringResource(stage.kind.place))
    StageMove.RIGHT -> stringResource(R.string.stage_move_right, stringResource(stage.kind.place))
    StageMove.TILT_UP -> stringResource(R.string.stage_tilt_up)
    StageMove.TILT_DOWN -> stringResource(R.string.stage_tilt_down)
    null -> null
}

@get:StringRes
private val CompositionKind.place: Int
    get() = when (this) {
        CompositionKind.LEADING_LINES -> R.string.stage_vanishing_point
        CompositionKind.RADIAL -> R.string.stage_radial_center
        CompositionKind.DIAGONAL -> R.string.stage_diagonal
        CompositionKind.V_SHAPE -> R.string.stage_v_bottom
        CompositionKind.SYMMETRY, CompositionKind.CROSS -> R.string.stage_center_line
        CompositionKind.L_SHAPE -> R.string.stage_one_side
        CompositionKind.PARALLEL_LINES, CompositionKind.REFLECTION, CompositionKind.FOCAL_MASS -> R.string.stage_golden_line
        CompositionKind.THIRDS, CompositionKind.GOLDEN_GRID, CompositionKind.GOLDEN_TRIANGLES -> R.string.stage_strong_point
        CompositionKind.GOLDEN_SPIRAL -> R.string.stage_spiral_eye
    }

@get:StringRes
private val CompositionKind.label: Int
    get() = when (this) {
        CompositionKind.LEADING_LINES -> R.string.scene_leading_lines
        CompositionKind.RADIAL -> R.string.scene_radial
        CompositionKind.DIAGONAL -> R.string.scene_diagonal
        CompositionKind.V_SHAPE -> R.string.scene_v_shape
        CompositionKind.PARALLEL_LINES -> R.string.scene_parallel_lines
        CompositionKind.REFLECTION -> R.string.scene_reflection
        CompositionKind.SYMMETRY -> R.string.scene_symmetry
        CompositionKind.CROSS -> R.string.scene_cross
        CompositionKind.L_SHAPE -> R.string.scene_l_shape
        CompositionKind.FOCAL_MASS -> R.string.scene_focal_mass
        CompositionKind.THIRDS -> R.string.scene_thirds
        CompositionKind.GOLDEN_GRID -> R.string.scene_golden_grid
        CompositionKind.GOLDEN_TRIANGLES -> R.string.scene_golden_triangles
        CompositionKind.GOLDEN_SPIRAL -> R.string.scene_golden_spiral
    }

@get:StringRes
private val CompositionKind.ready: Int
    get() = when (this) {
        CompositionKind.LEADING_LINES -> R.string.scene_leading_lines_ready
        CompositionKind.PARALLEL_LINES -> R.string.scene_parallel_lines_ready
        CompositionKind.REFLECTION -> R.string.scene_reflection_ready
        CompositionKind.SYMMETRY -> R.string.scene_symmetry_ready
        CompositionKind.RADIAL -> R.string.scene_radial_ready
        CompositionKind.DIAGONAL -> R.string.scene_diagonal_ready
        CompositionKind.V_SHAPE -> R.string.scene_v_shape_ready
        CompositionKind.CROSS -> R.string.scene_cross_ready
        CompositionKind.L_SHAPE -> R.string.scene_l_shape_ready
        CompositionKind.FOCAL_MASS -> R.string.scene_focal_mass_ready
        CompositionKind.THIRDS,
        CompositionKind.GOLDEN_GRID,
        CompositionKind.GOLDEN_TRIANGLES,
        CompositionKind.GOLDEN_SPIRAL,
        -> R.string.scene_strong_point_ready
    }
