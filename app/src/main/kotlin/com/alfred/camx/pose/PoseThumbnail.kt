package com.alfred.camx.pose

import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.alfred.camx.guidance.BodyPart
import com.alfred.camx.guidance.ModelPose
import com.alfred.camx.guidance.Vec
import com.alfred.camx.guidance.outline.BodyShape
import com.alfred.camx.guidance.outline.PoseOutline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Vóc dáng dùng để vẽ mọi hình nhỏ. Null cho tới khi dựng xong hình đầu tiên. */
val LocalBodyShape = staticCompositionLocalOf<BodyShape?> { null }

/** Sau gáy chỉ thấy tóc, nên đầu tô xám để phân biệt dáng quay lưng với dáng nhìn vào máy. */
private val HAIR = Color(0xFF7A7A7A)

private data class ThumbnailKey(val pose: ModelPose, val mirrored: Boolean, val shape: BodyShape)

/** Cuộn kho dáng lên xuống thì không phải vẽ lại từ đầu. Đủ chỗ cho cả thư viện. */
private val cache = LruCache<ThumbnailKey, PoseOutline>(200)

/** Hình nhỏ của một dáng, vừa khít chỗ được cho. */
@Composable
internal fun PoseThumbnail(pose: ModelPose, mirrored: Boolean, modifier: Modifier = Modifier) {
    val shape = LocalBodyShape.current ?: return
    val key = ThumbnailKey(pose, mirrored, shape)
    val outline by produceState(cache[key], key) {
        value = cache[key] ?: withContext(Dispatchers.Default) {
            // Camera trước hiện hình như soi gương, nên hình nhỏ cũng phải lật theo.
            shape.inPose(if (mirrored) pose.mirrored() else pose, BodyPart.HEAD.takeIf { pose.figure.fromBehind })
        }.also { cache.put(key, it) }
    }
    Canvas(modifier) {
        val drawn = outline ?: return@Canvas
        val points = drawn.loops.flatten()
        if (points.isEmpty()) return@Canvas
        val (left, right) = points.minOf { it.x } to points.maxOf { it.x }
        val (top, bottom) = points.minOf { it.y } to points.maxOf { it.y }
        val stroke = 1.6.dp.toPx()
        val unit = minOf((size.width - stroke) / (right - left), (size.height - stroke) / (bottom - top))
        val corner = Offset((size.width - (right - left) * unit) / 2, (size.height - (bottom - top) * unit) / 2)

        fun path(lines: List<List<Vec>>, closed: Boolean) =
            pathOf(lines, closed) { corner + Offset((it.x - left) * unit, (it.y - top) * unit) }
        if (drawn.marked.isNotEmpty()) drawPath(path(drawn.marked, closed = true), HAIR)
        drawPath(path(drawn.loops, closed = true), Color.White, style = Stroke(stroke, join = StrokeJoin.Round))
        drawPath(
            path = path(drawn.arms, closed = false),
            color = Color.White,
            style = Stroke(stroke * 0.7f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}
