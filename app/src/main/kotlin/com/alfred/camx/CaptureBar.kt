package com.alfred.camx

import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import android.util.Size
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as DrawSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alfred.camx.guidance.PoseProgress
import com.alfred.camx.modes.RecordRed
import com.alfred.camx.modes.RecordingState
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

private const val THUMBNAIL_PIXELS = 256

/** Hàng dưới cùng: ảnh vừa chụp, nút chụp, đổi camera. */
@Composable
fun CaptureBar(
    state: CameraUiState,
    recording: RecordingState?,
    /** Tiến độ lấy loạt khung hình, 0 khi không lấy. */
    burst: StateFlow<Float>,
    autoProgress: StateFlow<Float>,
    poseChoice: StateFlow<PoseChoice>,
    poseProgress: StateFlow<PoseProgress?>,
    onShutter: () -> Unit,
    onSwitchLens: () -> Unit,
    onPause: () -> Unit,
    onMute: () -> Unit,
    /** Mở ảnh hoặc video vừa chụp, hoặc để người dùng chọn ảnh nếu chưa chụp gì. */
    onOpenLast: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 40.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(56.dp).upright(state.quarterTurn)) {
            val photo = state.lastPhoto
            when {
                recording != null -> if (recording.canPause) {
                    RoundButton(
                        icon = if (recording.paused) R.drawable.ic_play else R.drawable.ic_pause,
                        label = if (recording.paused) R.string.recording_resume else R.string.recording_pause,
                        onClick = onPause,
                        enabled = recording.started && !recording.stopping,
                    )
                }
                photo != null -> LastPhoto(photo, onOpenLast)
                else -> RoundButton(R.drawable.ic_photo, R.string.edit_photo, onOpenLast)
            }
        }
        Box(contentAlignment = Alignment.Center) {
            val choice by poseChoice.collectAsStateWithLifecycle()
            val taken by burst.collectAsStateWithLifecycle()
            if (taken > 0f) {
                ShutterRing(burst, poseProgress, Modifier.size(90.dp))
            } else if (state.modes.guides && (state.autoShutter || choice.picked != null)) {
                ShutterRing(autoProgress, poseProgress, Modifier.size(90.dp))
            }
            ShutterButton(state, recording, onShutter)
        }
        Box(Modifier.size(56.dp)) {
            if (recording != null) {
                if (recording.muted != null) {
                    RoundButton(
                        icon = if (recording.muted) R.drawable.ic_mic_off else R.drawable.ic_mic,
                        label = if (recording.muted) R.string.recording_unmute else R.string.recording_mute,
                        onClick = onMute,
                        iconModifier = Modifier.upright(state.quarterTurn),
                    )
                }
            } else if (state.lenses.size > 1) {
                RoundButton(
                    icon = R.drawable.ic_switch_camera,
                    label = R.string.switch_camera,
                    onClick = onSwitchLens,
                    enabled = !state.capturing && !state.stacking,
                    iconModifier = Modifier.upright(state.quarterTurn),
                )
            }
        }
    }
}

@Composable
private fun RoundButton(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    onClick: () -> Unit,
    enabled: Boolean = true,
    iconModifier: Modifier = Modifier,
) {
    val theme = LocalAppTheme.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(CircleShape)
            .background(theme.chip)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = stringResource(label),
            tint = theme.onBody,
            modifier = Modifier.size(26.dp).then(iconModifier),
        )
    }
}

@Composable
private fun ShutterButton(state: CameraUiState, recording: RecordingState?, onClick: () -> Unit) {
    val running = recording != null || state.stacking || state.boothRunning
    val enabled = if (recording != null) recording.started && !recording.stopping else state.ready && (!state.capturing || state.boothRunning)
    val theme = LocalAppTheme.current
    val counting = state.countdown > 0
    val films = state.modes.films
    val label = stringResource(
        when {
            counting -> R.string.cancel_timer
            recording != null -> R.string.recording_stop
            state.stacking -> R.string.stacking_stop
            state.boothRunning -> R.string.booth_stop
            films -> R.string.recording_start
            else -> R.string.take_photo
        },
    )
    Box(
        modifier = Modifier
            .size(76.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(CircleShape)
            .graphicsLayer()
            .drawBehind {
                drawShutter(theme, plain = counting || running || films)
                if (running && !counting) drawStop() else if (films && !counting) drawRecord()
            }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        if (counting) {
            Text(
                text = state.countdown.toString(),
                color = theme.onShutter,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.upright(state.quarterTurn),
            )
        }
    }
}

/** Chấm đỏ: bấm để quay. */
private fun DrawScope.drawRecord() {
    drawCircle(Color.White, radius = size.minDimension * 0.31f)
    drawCircle(RecordRed, radius = size.minDimension * 0.28f)
}

/** Ô vuông: bấm để dừng. */
private fun DrawScope.drawStop() {
    val side = size.minDimension * 0.34f
    val edge = side * 1.14f
    fun square(color: Color, length: Float) = drawRoundRect(
        color = color,
        topLeft = Offset(center.x - length / 2, center.y - length / 2),
        size = DrawSize(length, length),
        cornerRadius = CornerRadius(length * 0.2f),
    )
    square(Color.White, edge)
    square(RecordRed, side)
}

/** Vòng quanh nút chụp: mức khớp dáng, rồi tới tiến độ tự chụp. Chỉ đọc tiến độ lúc vẽ. */
@Composable
private fun ShutterRing(autoProgress: StateFlow<Float>, poseProgress: StateFlow<PoseProgress?>, modifier: Modifier) {
    val auto by autoProgress.collectAsStateWithLifecycle()
    val pose by poseProgress.collectAsStateWithLifecycle()
    val theme = LocalAppTheme.current
    Canvas(modifier.graphicsLayer().padding(3.dp)) {
        fun arc(color: Color, part: Float) {
            if (part > 0f) {
                drawArc(color, -90f, 360 * part, useCenter = false, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
            }
        }
        drawCircle(theme.chip, style = Stroke(4.dp.toPx()), radius = size.minDimension / 2)
        // Đang đếm để tự chụp thì chỉ hiện phần đếm, vì lúc đó dáng đã khớp rồi.
        if (auto == 0f) pose?.let { arc(if (it.matched) theme.good else theme.accent, it.match) }
        arc(theme.good, auto)
    }
}

@Composable
private fun LastPhoto(uri: Uri, onClick: () -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val thumbnail by produceState<Bitmap?>(initialValue = null, uri) {
        value = withContext(Dispatchers.IO) {
            try {
                resolver.loadThumbnail(uri, Size(THUMBNAIL_PIXELS, THUMBNAIL_PIXELS), null)
            } catch (e: IOException) {
                Log.w("CamX", "Cannot load thumbnail", e)
                null
            }
        }
    }
    thumbnail?.let { bitmap ->
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = stringResource(R.string.open_last_photo),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .border(2.dp, Color.White, RoundedCornerShape(14.dp))
                .clip(RoundedCornerShape(14.dp))
                .clickable(role = Role.Button, onClick = onClick),
        )
    }
}
