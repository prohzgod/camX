package com.alfred.camx

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alfred.camx.guidance.Guidance
import com.alfred.camx.guidance.Suggestion
import kotlinx.coroutines.flow.StateFlow

private val GoodColor = Color(0xFFB9F2C4)

/** Một câu gợi ý ở mép dưới của ảnh, quay theo hướng cầm máy để luôn đọc xuôi. */
@Composable
fun GuidanceBanner(guidance: StateFlow<Guidance>, quarterTurn: Int, modifier: Modifier = Modifier) {
    val current by guidance.collectAsStateWithLifecycle()
    val text = when (val shown = current) {
        Guidance.None -> return
        Guidance.Good -> stringResource(R.string.guide_good)
        is Guidance.Fix -> stringResource(shown.suggestion.text)
    }
    Box(modifier) {
        Text(
            text = text,
            color = if (current == Guidance.Good) GoodColor else Color.White,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .align(bottomOfPhoto(quarterTurn))
                .rotatedInLayout((360 - quarterTurn) % 360)
                .padding(16.dp)
                .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/** Mép dưới của ảnh nằm ở đâu trên màn hình khóa dọc, khi máy xoay [quarterTurn] độ theo chiều kim đồng hồ. */
private fun bottomOfPhoto(quarterTurn: Int): Alignment = when (quarterTurn) {
    90 -> Alignment.CenterEnd
    180 -> Alignment.TopCenter
    270 -> Alignment.CenterStart
    else -> Alignment.BottomCenter
}

/** Xoay nội dung và đổi luôn chỗ nó chiếm, khác với `Modifier.rotate` chỉ xoay lúc vẽ. */
private fun Modifier.rotatedInLayout(degrees: Int): Modifier = layout { measurable, constraints ->
    val sideways = degrees % 180 != 0
    val placeable = measurable.measure(
        if (sideways) {
            Constraints(maxWidth = constraints.maxHeight, maxHeight = constraints.maxWidth)
        } else {
            constraints
        },
    )
    val width = if (sideways) placeable.height else placeable.width
    val height = if (sideways) placeable.width else placeable.height
    layout(width, height) {
        placeable.placeWithLayer((width - placeable.width) / 2, (height - placeable.height) / 2) {
            rotationZ = degrees.toFloat()
        }
    }
}

@get:StringRes
private val Suggestion.text: Int
    get() = when (this) {
        Suggestion.HEAD_AT_EDGE -> R.string.guide_head_at_edge
        Suggestion.HANDS_CUT -> R.string.guide_hands_cut
        Suggestion.KNEES_CUT -> R.string.guide_knees_cut
        Suggestion.FEET_CUT -> R.string.guide_feet_cut
        Suggestion.LEANING_LEFT -> R.string.guide_leaning_left
        Suggestion.LEANING_RIGHT -> R.string.guide_leaning_right
        Suggestion.BACKLIT -> R.string.guide_backlit
        Suggestion.TOO_MUCH_HEADROOM -> R.string.guide_too_much_headroom
        Suggestion.TURN_LEFT -> R.string.guide_turn_left
        Suggestion.TURN_RIGHT -> R.string.guide_turn_right
    }
