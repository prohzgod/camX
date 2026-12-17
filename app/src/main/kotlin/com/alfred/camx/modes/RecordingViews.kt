package com.alfred.camx.modes

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alfred.camx.FrameColors
import com.alfred.camx.R
import com.alfred.camx.analysis.Histogram
import kotlinx.coroutines.flow.StateFlow

internal val RecordRed = Color(0xFFE5342B)

/** Ví dụ 00:07 hoặc 1:02:30. */
internal fun timeText(seconds: Int): String {
    val (hours, rest) = seconds / 3600 to seconds % 3600
    return if (hours > 0) "%d:%02d:%02d".format(hours, rest / 60, rest % 60) else "%02d:%02d".format(rest / 60, rest % 60)
}

/** Chấm đỏ và thời lượng đã quay. Giữ màn hình sáng suốt lúc quay. */
@Composable
fun RecordingBadge(recording: RecordingState, modifier: Modifier = Modifier) {
    KeepScreenOn()
    val label = stringResource(if (recording.paused) R.string.recording_paused else R.string.recording)
    Row(
        modifier = modifier
            .background(FrameColors.Scrim, CircleShape)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .semantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).background(if (recording.paused) Color.White else RecordRed, CircleShape))
        Text(timeText(recording.seconds), color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

/** Báo ảnh vừa chụp đang được xử lý ở phía sau. */
@Composable
fun ProcessingBadge(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.background(FrameColors.Scrim, CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(14.dp), color = Color.White, strokeWidth = 2.dp)
        Text(stringResource(R.string.processing), color = Color.White, style = MaterialTheme.typography.labelMedium)
    }
}

/** Biểu đồ sáng tối: dồn sang trái là ảnh tối, dồn sang phải là sắp cháy. */
@Composable
fun HistogramView(histogram: StateFlow<Histogram?>, modifier: Modifier = Modifier) {
    val current by histogram.collectAsStateWithLifecycle()
    val columns = current?.columns ?: return
    val label = stringResource(R.string.pro_histogram)
    Canvas(
        modifier
            .size(96.dp, 48.dp)
            .background(FrameColors.Scrim, RoundedCornerShape(8.dp))
            .padding(6.dp)
            .semantics { contentDescription = label },
    ) {
        val width = size.width / columns.size
        columns.forEachIndexed { index, value ->
            val height = value * size.height
            // Hai cột ngoài cùng là chỗ mất hết chi tiết.
            val lost = (index == 0 || index == columns.lastIndex) && value > 0.6f
            drawRect(if (lost) RecordRed else Color.White, Offset(index * width, size.height - height), Size(width + 0.5f, height))
        }
    }
}
