package com.alfred.camx

import android.content.pm.ApplicationInfo
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alfred.camx.analysis.AnalysisStatus
import com.alfred.camx.analysis.PoseFrame
import com.alfred.camx.analysis.PoseJoint
import com.alfred.camx.analysis.rotated
import kotlinx.coroutines.flow.StateFlow

private val BoneColor = Color(0xFFF4B942)
private val OutlineColor = Color.Black.copy(alpha = 0.55f)

/** Khớp mờ hơn mức này thường là model đoán, vẽ ra sẽ nhảy lung tung. */
private const val MIN_VISIBILITY = 0.5f

/** Vẽ khung xương đè lên preview. [onDrawn] được gọi một lần cho mỗi khung hình. */
@Composable
fun SkeletonOverlay(
    pose: StateFlow<PoseFrame?>,
    mirrored: Boolean,
    onDrawn: (PoseFrame) -> Unit,
    modifier: Modifier = Modifier,
) {
    val frame by pose.collectAsStateWithLifecycle()
    val lastDrawn = remember { arrayOfNulls<PoseFrame>(1) }
    Canvas(modifier.clipToBounds()) {
        // Chỉ đọc state trong lúc vẽ, nên mỗi khung hình mới chỉ vẽ lại chứ không dựng lại giao diện.
        val current = frame ?: return@Canvas
        drawSkeleton(current, mirrored)
        if (lastDrawn[0] !== current) {
            lastDrawn[0] = current
            onDrawn(current)
        }
    }
}

private fun DrawScope.drawSkeleton(frame: PoseFrame, mirrored: Boolean) {
    val points = frame.landmarks.map { landmark ->
        if (landmark.visibility < MIN_VISIBILITY) return@map null
        val onPreview = landmark.rotated(frame.photoToPreviewDegrees)
        // Preview của camera trước bị lật như soi gương, còn khung hình phân tích thì không.
        val x = if (mirrored) 1 - onPreview.x else onPreview.x
        Offset(x * size.width, onPreview.y * size.height)
    }
    val bones = PoseJoint.BONES.mapNotNull { (from, to) ->
        val start = points[from] ?: return@mapNotNull null
        val end = points[to] ?: return@mapNotNull null
        start to end
    }
    // Viền tối vẽ trước để khung xương vẫn rõ trên nền sáng.
    for ((color, width) in listOf(OutlineColor to 7.dp, BoneColor to 4.dp)) {
        for ((start, end) in bones) drawLine(color, start, end, width.toPx(), StrokeCap.Round)
        points[PoseJoint.NOSE]?.let { drawCircle(color, radius = width.toPx(), center = it) }
    }
}

/** Số đo để thử nghiệm: nơi chạy model, nhịp, độ trễ từng khâu và nhiệt. */
@Composable
fun AnalysisPanel(status: StateFlow<AnalysisStatus>, modifier: Modifier = Modifier) {
    val current by status.collectAsStateWithLifecycle()
    Column(
        modifier = modifier
            .padding(8.dp)
            .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        for (line in statusLines(current)) {
            Text(text = line, color = Color.White, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun statusLines(status: AnalysisStatus): List<String> = when (status) {
    AnalysisStatus.Starting -> listOf(stringResource(R.string.analysis_starting))
    AnalysisStatus.Failed -> listOf(stringResource(R.string.analysis_failed))
    AnalysisStatus.Overheated -> listOf(stringResource(R.string.analysis_overheated))
    is AnalysisStatus.Running -> {
        val performance = status.performance
        val latency = performance.latencyMillis
        val latencyP95 = performance.latencyP95Millis
        listOf(
            stringResource(R.string.analysis_rate, if (status.onGpu) "GPU" else "CPU", performance.fps) +
                // Bản debug vẽ chậm hơn nhiều, nên số đo phải ghi rõ lấy từ bản nào.
                if (isDebugBuild()) " · debug" else "",
            if (latency != null && latencyP95 != null) {
                stringResource(R.string.analysis_latency, latency, latencyP95)
            } else {
                stringResource(R.string.analysis_no_person)
            },
            stringResource(
                R.string.analysis_stages,
                performance.cameraMillis ?: 0f,
                performance.modelMillis ?: 0f,
                performance.drawMillis ?: 0f,
            ),
            stringResource(R.string.analysis_thermal, status.thermalStatus),
        )
    }
}

@Composable
private fun isDebugBuild(): Boolean =
    LocalContext.current.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

@Composable
fun SkeletonToggle(checked: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    IconToggleButton(checked = checked, onCheckedChange = { onToggle() }, modifier = modifier.padding(4.dp)) {
        Icon(
            painter = painterResource(R.drawable.ic_skeleton),
            contentDescription = stringResource(R.string.skeleton),
            tint = if (checked) BoneColor else Color.White,
        )
    }
}
