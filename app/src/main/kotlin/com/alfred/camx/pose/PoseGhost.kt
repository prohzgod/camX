package com.alfred.camx.pose

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alfred.camx.FrameColors
import com.alfred.camx.LocalAppTheme
import com.alfred.camx.analysis.PoseFrame
import com.alfred.camx.analysis.PoseLandmark
import com.alfred.camx.analysis.rotated
import com.alfred.camx.guidance.BodyPart
import com.alfred.camx.guidance.Figure
import com.alfred.camx.guidance.ModelPose
import com.alfred.camx.guidance.Person
import com.alfred.camx.guidance.PoseProgress
import com.alfred.camx.guidance.SeenFigure
import com.alfred.camx.guidance.SideJoints
import com.alfred.camx.guidance.Vec
import kotlinx.coroutines.flow.StateFlow

const val POSE_GHOST_TAG = "pose_ghost"

/**
 * Bóng của dáng đã chọn, đè lên người trong khung hình: chỉ có viền để vẫn thấy người mẫu, và phần đang nhắc
 * được tô đậm. Khớp dáng thì viền đổi sang xanh.
 */
@Composable
fun PoseGhost(
    goal: ModelPose,
    pose: StateFlow<PoseFrame?>,
    progress: StateFlow<PoseProgress?>,
    mirrored: Boolean,
    modifier: Modifier = Modifier,
) {
    val frame by pose.collectAsStateWithLifecycle()
    val current by progress.collectAsStateWithLifecycle()
    val accent = LocalAppTheme.current.frameAccent
    val anchor = remember(goal) { GhostAnchor(goal.figure) }
    // Lớp riêng để phần ruột xóa được viền bên dưới nó mà không đụng tới hình camera.
    Canvas(modifier.testTag(POSE_GHOST_TAG).graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).clipToBounds()) {
        val seenFrame = frame ?: return@Canvas
        val placed = anchor.follow(seenFrame) ?: return@Canvas
        drawGhost(
            parts = silhouetteOf(placed.figure, goal.hiddenArms, placed.withLegs),
            highlighted = current?.tip?.part,
            matched = current?.matched == true,
            accent = accent,
            unit = placed.torso * photoHeight(seenFrame),
        ) { point ->
            val onPhoto = placed.origin + point * placed.torso
            val landmark = PoseLandmark(onPhoto.x / seenFrame.aspectRatio, onPhoto.y, 1f).rotated(seenFrame.photoToPreviewDegrees)
            Offset((if (mirrored) 1 - landmark.x else landmark.x) * size.width, landmark.y * size.height)
        }
    }
}

/** Chiều cao của ảnh sẽ chụp, tính bằng pixel trên màn hình. Cầm máy ngang thì nó nằm theo chiều ngang. */
private fun DrawScope.photoHeight(frame: PoseFrame): Float =
    if (frame.photoToPreviewDegrees % 180 == 0) size.height else size.width

private fun DrawScope.drawGhost(
    parts: List<SilhouettePart>,
    highlighted: BodyPart?,
    matched: Boolean,
    accent: Color,
    unit: Float,
    place: (Vec) -> Offset,
) {
    val outline = if (matched) FrameColors.Good else Color.White
    // Mỗi lượt ghi đè lượt trước, nên chỗ các phần chồng lên nhau không bị đậm hơn.
    fun paint(color: Color, grow: Float, only: BodyPart? = null) {
        for (part in parts) {
            if (only == null || part.part == only) drawPart(part, color, unit, grow, BlendMode.Src, place)
        }
    }
    paint(Color.Black.copy(alpha = 0.4f), grow = 4.dp.toPx())
    paint(outline, grow = 2.5.dp.toPx())
    paint(outline.copy(alpha = if (matched) 0.28f else 0.14f), grow = 0f)
    if (highlighted != null) {
        // Thân chiếm chỗ lớn nhất, tô đậm sẽ che mất người mẫu.
        paint(accent.copy(alpha = if (highlighted == BodyPart.TORSO) 0.5f else 0.85f), grow = 0f, only = highlighted)
    }
}

/** Đặt dáng mẫu lên người: theo tâm hông và cỡ người, làm mượt để bóng không rung theo từng khung hình. */
private class GhostAnchor(private val goal: Figure) {
    class Placement(val figure: Figure, val origin: Vec, val torso: Float, val withLegs: Boolean)

    private var lastFrame: PoseFrame? = null
    private var origin: Vec? = null
    private var torso = 0f
    private var legScale = 1f
    private var placement: Placement? = null

    fun follow(frame: PoseFrame): Placement? {
        // Canvas có thể vẽ lại cùng một khung hình, lúc đó không được làm mượt thêm lần nữa.
        if (frame === lastFrame) return placement
        lastFrame = frame
        val seen = Person.from(frame.landmarks, frame.aspectRatio)?.figure() ?: return placement
        val previous = origin
        if (previous == null) {
            origin = seen.origin
            torso = seen.torso
            legScale = legScaleOf(seen)
        } else {
            origin = previous + (seen.origin - previous) * SMOOTHING
            torso += (seen.torso - torso) * SMOOTHING
            legScale += (legScaleOf(seen) - legScale) * SMOOTHING
        }
        return Placement(goal.withLegs(legScale), checkNotNull(origin), torso, seen.figure.seesLegs).also { placement = it }
    }

    /** Chân người mẫu dài hơn hay ngắn hơn dáng mẫu bao nhiêu, để bàn chân của bóng chạm đúng mặt đất. */
    private fun legScaleOf(seen: SeenFigure): Float {
        if (!seen.figure.seesLegs) return 1f
        fun reach(figure: Figure) = maxOf(figure.left.ankle.y, figure.right.ankle.y)
        val wanted = reach(goal)
        return if (wanted < 0.5f) 1f else (reach(seen.figure) / wanted).coerceIn(0.8f, 1.25f)
    }

    private fun Figure.withLegs(scale: Float): Figure {
        fun stretch(side: SideJoints) = side.copy(
            knee = side.hip + (side.knee - side.hip) * scale,
            ankle = side.hip + (side.ankle - side.hip) * scale,
        )
        return Figure(stretch(left), stretch(right), face, facing, parts)
    }

    private companion object {
        /** Phần của khung hình mới trong vị trí bóng. Nhỏ hơn thì mượt hơn nhưng bám chậm hơn. */
        const val SMOOTHING = 0.35f
    }
}
