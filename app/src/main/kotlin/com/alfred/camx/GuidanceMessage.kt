package com.alfred.camx

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alfred.camx.guidance.Guidance
import com.alfred.camx.guidance.Suggestion
import com.alfred.camx.pose.poseTipText

/**
 * Dải chữ dưới khung hình khi cầm máy dọc: không che người trong ảnh.
 * Cầm ngang thì chữ chuyển vào trong ảnh, xem [GuidanceInFrame].
 */
@Composable
fun GuidanceStrip(viewModel: CameraViewModel, state: CameraUiState, modifier: Modifier = Modifier) {
    val theme = LocalAppTheme.current
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        if (state.quarterTurn == 0) {
            GuidanceMessage(
                viewModel = viewModel,
                state = state,
                textColor = theme.onBody,
                goodColor = theme.good,
                // Chỗ hẹp thì dùng chữ nhỏ hơn, để câu hai dòng không bị cắt.
                textStyle = if (maxHeight < 64.dp) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium,
                roomy = maxHeight >= 72.dp,
            )
        }
    }
}

/**
 * Câu chữ nằm ở mép dưới của ảnh và quay theo hướng cầm máy. Phủ kín khung hình.
 *
 * @param always hiện cả khi cầm máy dọc, dùng khi dưới khung hình không còn chỗ cho [GuidanceStrip].
 */
@Composable
fun GuidanceInFrame(viewModel: CameraViewModel, state: CameraUiState, always: Boolean, modifier: Modifier = Modifier) {
    if (state.quarterTurn == 0 && !always) return
    Box(modifier) {
        GuidanceMessage(
            viewModel = viewModel,
            state = state,
            textColor = Color.White,
            goodColor = FrameColors.Good,
            modifier = Modifier
                .align(bottomOfPhoto(state.quarterTurn))
                .rotatedInLayout((360 - state.quarterTurn) % 360)
                .padding(16.dp)
                .background(FrameColors.Scrim, RoundedCornerShape(22.dp))
                .padding(vertical = 8.dp),
        )
    }
}

/** @param roomy đủ chỗ để nói cả dáng lẫn chỗ đứng. Không đủ thì nói chỗ đứng trước, vì đi lại sẽ làm hỏng dáng. */
@Composable
private fun GuidanceMessage(
    viewModel: CameraViewModel,
    state: CameraUiState,
    textColor: Color,
    goodColor: Color,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = MaterialTheme.typography.titleMedium,
    roomy: Boolean = true,
) {
    val guidance by viewModel.guidance.collectAsStateWithLifecycle()
    val progress by viewModel.autoProgress.collectAsStateWithLifecycle()
    // Tiến độ đổi 10 lần mỗi giây, còn câu chữ chỉ quan tâm đã bắt đầu đếm hay chưa.
    val counting by remember { derivedStateOf { progress > 0f } }
    val choice by viewModel.poseChoice.collectAsStateWithLifecycle()
    val pose by viewModel.poseProgress.collectAsStateWithLifecycle()
    val scene by viewModel.scene.collectAsStateWithLifecycle()
    val stage by viewModel.stage.collectAsStateWithLifecycle()
    val fix = (guidance as? Guidance.Fix)?.suggestion
    val matched = choice.picked != null && pose?.matched == true
    val place = stage?.let { stageText(it) }
    val tip = if (choice.picked == null || matched) null else {
        pose?.tip?.let { poseTipText(it) } ?: stringResource(R.string.pose_need_body)
    }
    // Lỗi của người cầm máy được nhắc trước, vì sửa xong thì khung hình mới đúng để so dáng.
    val text = when {
        state.countdown > 0 -> stringResource(R.string.hold_still)
        counting -> stringResource(R.string.auto_shutter_counting)
        fix != null -> stringResource(fix.text)
        tip != null && (roomy || place == null) -> tip
        place != null -> place
        matched -> stringResource(R.string.pose_matched)
        stage == null && scene != null -> scene?.advice?.let { sceneAdviceText(it) }.orEmpty()
        state.autoShutter -> stringResource(R.string.auto_shutter_waiting)
        guidance == Guidance.Good && stage?.ready == true -> stage?.let { readyText(it.kind) }.orEmpty()
        guidance == Guidance.Good -> stringResource(R.string.guide_good)
        else -> return
    }
    val framed = when {
        // Câu đang nhắc người mẫu dịch chỗ thì không được có màu xanh của lời khen.
        place != null -> false
        choice.picked != null -> matched
        stage == null && scene != null -> scene?.advice?.aligned == true
        else -> guidance == Guidance.Good && !state.autoShutter
    }
    val second = place.takeIf { text == tip }
    val positive = state.countdown == 0 && fix == null && (counting || framed)

    Row(
        modifier = modifier.padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f, fill = false).semantics { liveRegion = LiveRegionMode.Polite },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text, color = if (positive) goodColor else textColor, style = textStyle, textAlign = TextAlign.Center)
            if (second != null) {
                Text(
                    text = second,
                    color = textColor.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
            }
        }
        if (fix == Suggestion.BACKLIT && state.countdown == 0 && !counting) {
            Button(onClick = viewModel::brightenFace) {
                Icon(painterResource(R.drawable.ic_sun), contentDescription = null, modifier = Modifier.size(20.dp))
                Text(stringResource(R.string.brighten_face), Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** Mép dưới của ảnh nằm ở đâu trên màn hình khóa dọc, khi máy xoay [quarterTurn] độ theo chiều kim đồng hồ. */
private fun bottomOfPhoto(quarterTurn: Int): Alignment = when (quarterTurn) {
    90 -> Alignment.CenterEnd
    180 -> Alignment.TopCenter
    270 -> Alignment.CenterStart
    else -> Alignment.BottomCenter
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
        Suggestion.LIGHT_FROM_LEFT -> R.string.guide_light_left
        Suggestion.LIGHT_FROM_RIGHT -> R.string.guide_light_right
        Suggestion.TOO_MUCH_HEADROOM -> R.string.guide_too_much_headroom
        Suggestion.TURN_LEFT -> R.string.guide_turn_left
        Suggestion.TURN_RIGHT -> R.string.guide_turn_right
    }
