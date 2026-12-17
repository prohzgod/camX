package com.alfred.camx.pose

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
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
import com.alfred.camx.guidance.Vec
import com.alfred.camx.guidance.outline.BodyShape
import com.alfred.camx.guidance.outline.GuideAnchor
import com.alfred.camx.guidance.outline.PoseOutline
import com.alfred.camx.guidance.outline.towards
import com.alfred.camx.guidance.scene.StageAdvice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

const val POSE_GUIDE_TAG = "pose_guide"

/**
 * Hình dạng của ảnh sẽ chụp.
 *
 * @param photoToPreviewDegrees góc xoay từ ảnh sang khung hình trên màn hình, khác 0 khi cầm máy ngang.
 */
data class PhotoFrame(val photoToPreviewDegrees: Int = 0, val aspectRatio: Float = 3f / 4f)

/**
 * Viền của chính người mẫu trong dáng đã chọn, đặt ở chỗ họ nên đứng.
 *
 * Lúc vừa chọn dáng, viền ôm lấy người thật rồi mới uốn sang dáng mới, để thấy ngay đó là mình và cần làm gì.
 * Phần đang nhắc được tô màu nhấn. Khớp dáng thì viền đổi sang xanh.
 *
 * @param photo dùng khi trong khung chưa có người.
 */
@Composable
fun PoseGuide(
    goal: ModelPose,
    shape: BodyShape,
    pose: StateFlow<PoseFrame?>,
    progress: StateFlow<PoseProgress?>,
    stage: StateFlow<StageAdvice?>,
    photo: StateFlow<PhotoFrame>,
    mirrored: Boolean,
    modifier: Modifier = Modifier,
) {
    val frame by pose.collectAsStateWithLifecycle()
    val current by progress.collectAsStateWithLifecycle()
    val place by stage.collectAsStateWithLifecycle()
    val lastPhoto by photo.collectAsStateWithLifecycle()
    val accent = LocalAppTheme.current.frameAccent
    val follower = remember { Follower() }
    var outline by remember { mutableStateOf<PoseOutline?>(null) }
    // 0 là viền còn ở chỗ người thật, 1 là đã tới chỗ cần đứng.
    var travelled by remember { mutableFloatStateOf(0f) }
    var settledGoal by remember { mutableStateOf<ModelPose?>(null) }
    val latestShape by rememberUpdatedState(shape)
    val latestGoal by rememberUpdatedState(goal)
    // null khi chưa biết đặt ở đâu.
    var slide by remember { mutableStateOf<Animatable<Float, AnimationVector1D>?>(null) }

    // Chạy theo thời gian chứ không theo khung hình mới, vì lúc chưa có ai trong khung thì không có khung hình nào cả.
    LaunchedEffect(Unit) {
        snapshotFlow {
            follower.see(frame)
            follower.anchor.standingX(latestShape.fit(latestGoal.figure), place, (frame?.photoFrame() ?: lastPhoto).aspectRatio)
        }.collect { wanted ->
            val moving = slide
            when {
                moving == null -> slide = Animatable(wanted)
                // Bỏ qua các dao động nhỏ, để viền đứng yên và màn hình không phải vẽ lại liên tục.
                abs(wanted - moving.targetValue) > STEADY -> launch { moving.animateTo(wanted, spring(stiffness = Spring.StiffnessLow)) }
            }
        }
    }

    LaunchedEffect(goal) {
        follower.see(pose.value)
        val start = outline?.figure ?: follower.figure
        if (start != null && ValueAnimator.areAnimatorsEnabled()) {
            val body = latestShape
            val end = body.fit(goal.figure)
            val began = withFrameNanos { it }
            var done: Float
            do {
                val elapsed = (withFrameNanos { it } - began) / 1e9f
                done = ((elapsed - HOLD_SECONDS) / MORPH_SECONDS).coerceIn(0f, 1f)
                val eased = done * done * (3 - 2 * done)
                outline = withContext(Dispatchers.Default) { body.outline(start.towards(end, eased), goal.hiddenArms) }
                travelled = maxOf(travelled, eased)
            } while (done < 1f)
        }
        travelled = 1f
        settledGoal = goal
    }
    val marked = current?.tip?.part
    LaunchedEffect(settledGoal, shape, marked) {
        val settled = settledGoal?.takeIf { it === goal } ?: return@LaunchedEffect
        outline = withContext(Dispatchers.Default) { shape.inPose(settled, marked) }
    }

    Canvas(modifier.testTag(POSE_GUIDE_TAG).graphicsLayer().clipToBounds()) {
        val drawn = outline ?: return@Canvas
        val x = slide?.value ?: return@Canvas
        val photoFrame = frame?.photoFrame() ?: lastPhoto
        follower.see(frame)
        val target = follower.anchor.place(shape.fit(goal.figure), x)
        val person = follower.anchor.person ?: target
        val origin = person.origin + (target.origin - person.origin) * travelled
        val photoHeight = if (photoFrame.photoToPreviewDegrees % 180 == 0) size.height else size.width
        drawOutline(
            outline = drawn,
            color = if (current?.matched == true) FrameColors.Good else Color.White,
            accent = accent.copy(alpha = if (marked == BodyPart.TORSO) 0.28f else 0.42f),
            unit = target.torso * photoHeight,
        ) { point ->
            val onPhoto = origin + point * target.torso
            val landmark = PoseLandmark(onPhoto.x / photoFrame.aspectRatio, onPhoto.y, 1f).rotated(photoFrame.photoToPreviewDegrees)
            Offset((if (mirrored) 1 - landmark.x else landmark.x) * size.width, landmark.y * size.height)
        }
    }
}

private const val HOLD_SECONDS = 0.35f
private const val MORPH_SECONDS = 0.9f

/** Viền chỉ dịch khi chỗ đứng đổi quá mức này, tính theo chiều cao ảnh. */
private const val STEADY = 0.01f

private fun PoseFrame.photoFrame() = PhotoFrame(photoToPreviewDegrees, aspectRatio)

/** Theo dõi người trong khung. Canvas có thể vẽ lại cùng một khung hình, lúc đó không được tính thêm lần nữa. */
private class Follower {
    val anchor = GuideAnchor()
    var figure: Figure? = null
        private set
    private var last: PoseFrame? = null

    fun see(frame: PoseFrame?) {
        if (frame == null || frame === last) return
        last = frame
        val seen = Person.from(frame.landmarks, frame.aspectRatio)?.figure() ?: return
        figure = seen.figure
        anchor.see(seen)
    }
}

/**
 * @param unit chiều dài thân, tính bằng pixel.
 * @param place đổi tọa độ trong [PoseOutline] sang pixel.
 */
internal fun DrawScope.drawOutline(outline: PoseOutline, color: Color, accent: Color, unit: Float, place: (Vec) -> Offset) {
    // Người đứng xa thì nét mảnh lại một chút, không thì các nét tay dính vào nhau.
    val thickness = (unit / 34).coerceIn(1.6.dp.toPx(), 3.dp.toPx())
    val body = pathOf(outline.loops, closed = true, place)
    drawPath(body, SHADOW, style = Stroke(thickness + 2.5.dp.toPx(), join = StrokeJoin.Round))
    if (outline.marked.isNotEmpty()) drawPath(pathOf(outline.marked, closed = true, place), accent)
    drawPath(body, color, style = Stroke(thickness, join = StrokeJoin.Round))
    drawPath(
        path = pathOf(outline.arms, closed = false, place),
        color = color,
        style = Stroke(thickness * 0.65f, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}

private val SHADOW = Color.Black.copy(alpha = 0.4f)

internal fun pathOf(lines: List<List<Vec>>, closed: Boolean, place: (Vec) -> Offset) = Path().apply {
    for (line in lines) {
        line.forEachIndexed { index, point ->
            val at = place(point)
            if (index == 0) moveTo(at.x, at.y) else lineTo(at.x, at.y)
        }
        if (closed) close()
    }
}
