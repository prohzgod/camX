package com.alfred.camx

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import kotlin.math.roundToInt

private val RING_SIZE = 84.dp
private val SLIDER_WIDTH = 44.dp
private val SLIDER_HEIGHT = 184.dp

/** Chạm để lấy nét, giữ để khóa, chụm hai ngón để zoom. */
@Composable
fun ViewfinderGestures(viewModel: CameraViewModel, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    val label = stringResource(R.string.viewfinder)
    Box(
        modifier
            .semantics { contentDescription = label }
            .pointerInput(viewModel) {
                detectTransformGestures { _, _, zoomChange, _ ->
                    if (zoomChange != 1f) viewModel.zoomTo(viewModel.zoom.value * zoomChange)
                }
            }
            .pointerInput(viewModel) {
                detectTapGestures(
                    onTap = { viewModel.focusAt(it.x / size.width, it.y / size.height, locked = false) },
                    onLongPress = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        viewModel.focusAt(it.x / size.width, it.y / size.height, locked = true)
                    },
                )
            },
    )
}

/** Ô lấy nét và thanh chỉnh sáng bên cạnh. Chạm vào ô để trở về tự động. */
@Composable
fun FocusControls(
    viewModel: CameraViewModel,
    exposureRange: ClosedFloatingPointRange<Float>,
    quarterTurn: Int,
    modifier: Modifier = Modifier,
) {
    val mark = viewModel.focus.collectAsStateWithLifecycle().value ?: return
    BoxWithConstraints(modifier) {
        val ringX = (maxWidth * mark.x - RING_SIZE / 2).coerceIn(4.dp, maxWidth - RING_SIZE - 4.dp)
        val ringY = (maxHeight * mark.y - RING_SIZE / 2).coerceIn(4.dp, maxHeight - RING_SIZE - 4.dp)
        FocusRing(mark.locked, quarterTurn, onClick = viewModel::clearFocus, Modifier.offset(ringX, ringY))

        if (exposureRange.endInclusive > exposureRange.start) {
            val right = ringX + RING_SIZE + 8.dp
            val fitsRight = right + SLIDER_WIDTH + 4.dp <= maxWidth
            ExposureSlider(
                viewModel = viewModel,
                range = exposureRange,
                quarterTurn = quarterTurn,
                modifier = Modifier.offset(
                    x = if (fitsRight) right else ringX - SLIDER_WIDTH - 8.dp,
                    y = (ringY - (SLIDER_HEIGHT - RING_SIZE) / 2).coerceIn(4.dp, maxHeight - SLIDER_HEIGHT - 4.dp),
                ),
            )
        }
    }
}

@Composable
private fun FocusRing(locked: Boolean, quarterTurn: Int, onClick: () -> Unit, modifier: Modifier) {
    val label = stringResource(R.string.clear_focus)
    val accent = LocalAppTheme.current.frameAccent
    Box(
        modifier
            .size(RING_SIZE)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
    ) {
        Canvas(Modifier.fillMaxSize().padding(4.dp)) {
            val radius = CornerRadius(9.dp.toPx())
            // Chỉ hiện bốn góc: nét đứt dài bằng một góc, lệch để rơi đúng vào góc.
            val corner = 44.dp.toPx()
            val perimeter = 4 * size.width - 8 * radius.x + 2 * Math.PI.toFloat() * radius.x
            val dash = PathEffect.dashPathEffect(
                floatArrayOf(corner, perimeter / 4 - corner),
                (corner - (perimeter / 4 - (size.width - 2 * radius.x))) / 2,
            )
            for ((color, width) in listOf(Color.Black.copy(alpha = 0.45f) to 5.dp, accent to 2.5.dp)) {
                drawRoundRect(
                    color = color,
                    cornerRadius = radius,
                    style = Stroke(width.toPx(), cap = StrokeCap.Round, pathEffect = if (locked) null else dash),
                )
            }
        }
        if (locked) {
            Icon(
                painter = painterResource(R.drawable.ic_lock),
                contentDescription = null,
                tint = accent,
                modifier = Modifier.align(Alignment.Center).size(22.dp).upright(quarterTurn),
            )
        }
    }
}

@Composable
private fun ExposureSlider(
    viewModel: CameraViewModel,
    range: ClosedFloatingPointRange<Float>,
    quarterTurn: Int,
    modifier: Modifier,
) {
    val ev by viewModel.exposure.collectAsStateWithLifecycle()
    // Máy cho chỉnh rộng hơn, nhưng quá 2 EV thì ảnh thường cháy hoặc tối đen.
    val shown = maxOf(range.start, -2f)..minOf(range.endInclusive, 2f)
    val currentEv by rememberUpdatedState(ev)
    val label = stringResource(R.string.exposure)
    val accent = LocalAppTheme.current.frameAccent
    Column(
        modifier = modifier
            .size(SLIDER_WIDTH, SLIDER_HEIGHT)
            .background(FrameColors.Scrim, RoundedCornerShape(22.dp))
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(currentEv, shown)
                setProgress { value ->
                    viewModel.setExposure(value.coerceIn(shown))
                    true
                }
            }
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_sun),
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(22.dp),
        )
        Canvas(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(shown) {
                    detectVerticalDragGestures { change, dragAmount ->
                        change.consume()
                        val perPixel = (shown.endInclusive - shown.start) / size.height
                        viewModel.setExposure((currentEv - dragAmount * perPixel).coerceIn(shown))
                    }
                },
        ) {
            val stroke = 3.dp.toPx()
            val knob = 7.dp.toPx()
            val span = size.height - 2 * knob
            fun yOf(value: Float) = knob + span * (shown.endInclusive - value) / (shown.endInclusive - shown.start)
            drawLine(Color.White.copy(alpha = 0.35f), Offset(center.x, knob), Offset(center.x, size.height - knob), stroke, StrokeCap.Round)
            drawLine(accent, Offset(center.x, yOf(0f)), Offset(center.x, yOf(ev)), stroke, StrokeCap.Round)
            drawCircle(accent, knob, Offset(center.x, yOf(ev)))
        }
        Text(
            text = formatEv(ev),
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.upright(quarterTurn),
        )
    }
}

@Composable
private fun formatEv(ev: Float): String {
    val sign = if (ev >= 0.05f) "+" else if (ev <= -0.05f) "−" else ""
    return sign + stringResource(R.string.one_decimal, abs(ev))
}

/**
 * Nút zoom: mức rộng nhất của máy nếu có, 1× và 2×. Nút đang chọn hiện đúng mức zoom hiện tại.
 *
 * @param onFrame nằm đè lên khung hình, nên phải dùng màu đọc được trên mọi ảnh.
 */
@Composable
fun ZoomButtons(
    viewModel: CameraViewModel,
    range: ClosedFloatingPointRange<Float>,
    quarterTurn: Int,
    onFrame: Boolean,
    modifier: Modifier = Modifier,
) {
    val presets = listOfNotNull(range.start.takeIf { it < 0.95f }, 1f, 2f.takeIf { it <= range.endInclusive })
    if (presets.size < 2) return
    val zoom by viewModel.zoom.collectAsStateWithLifecycle()
    val theme = LocalAppTheme.current
    val background = if (onFrame) FrameColors.Scrim else theme.chip
    val text = if (onFrame) Color.White else theme.onBody
    val activeBackground = if (onFrame) Color(0xFF111111) else theme.action
    val activeText = if (onFrame) theme.frameAccent else theme.onAction
    val active = presets.lastOrNull { zoom >= it - 0.05f } ?: presets.first()
    Row(
        modifier = modifier.background(background, CircleShape).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for (preset in presets) {
            val isActive = preset == active
            val label = stringResource(R.string.zoom_to, formatZoom(preset))
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(if (isActive) activeBackground else Color.Transparent)
                    .clickable(role = Role.Button) { viewModel.zoomTo(preset) }
                    .semantics {
                        contentDescription = label
                        selected = isActive
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = formatZoom(if (isActive) zoom else preset) + if (isActive) "×" else "",
                    color = if (isActive) activeText else text,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.upright(quarterTurn),
                )
            }
        }
    }
}

@Composable
private fun formatZoom(ratio: Float): String =
    if (abs(ratio - ratio.roundToInt()) < 0.05f) ratio.roundToInt().toString() else stringResource(R.string.one_decimal, ratio)
