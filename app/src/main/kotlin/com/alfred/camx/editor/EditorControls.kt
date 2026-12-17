package com.alfred.camx.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.alfred.camx.AppTheme
import com.alfred.camx.LocalAppTheme
import com.alfred.camx.R
import kotlin.math.abs
import kotlin.math.roundToInt

/** Chữ phụ trên nền [AppTheme.body]. */
internal val AppTheme.quiet: Color get() = onBody.copy(alpha = 0.74f)

internal enum class PillLook { NORMAL, PRIMARY }

@Composable
internal fun Pill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    look: PillLook = PillLook.NORMAL,
    enabled: Boolean = true,
) {
    val theme = LocalAppTheme.current
    val filled = active || look == PillLook.PRIMARY
    Box(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .background(if (filled) theme.action else theme.chip)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { if (active) selected = true }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        val color = if (filled) theme.onAction else theme.onBody
        Text(
            text = text,
            color = if (enabled) color else color.copy(alpha = 0.4f),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
        )
    }
}

/** Hàng nút cuộn ngang, lề đều hai bên. */
@Composable
internal fun ScrollingRow(
    modifier: Modifier = Modifier,
    verticalAlignment: Alignment.Vertical = Alignment.CenterVertically,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = verticalAlignment,
        content = content,
    )
}

/** Một hàng nút mà chỉ một nút được chọn. */
@Composable
internal fun <T> ChoicePills(options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit) {
    ScrollingRow {
        for (option in options) Pill(label(option), { onSelect(option) }, active = option == selected)
    }
}

@Composable
internal fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = LocalAppTheme.current.quiet,
        style = MaterialTheme.typography.bodySmall,
        modifier = modifier.padding(horizontal = 16.dp),
    )
}

/** Cách hiện số của thanh trượt. */
internal object SliderText {
    /** -100..100, có dấu cộng. */
    fun signed(value: Float): String {
        val percent = (value * 100).roundToInt()
        return if (percent > 0) "+$percent" else percent.toString()
    }

    fun percent(value: Float): String = (value * 100).roundToInt().toString()
}

/**
 * Thanh trượt tô màu từ [fillFrom] tới giá trị hiện tại. Chạm vào con số để về [rest].
 *
 * @param onChange gọi liên tục khi đang kéo. @param onDone gọi một lần khi thả tay.
 * @param name tên cho trình đọc màn hình, khi [label] để trống vì chật chỗ.
 * @param track màu của rãnh, dùng cho thanh chọn sắc độ. Null là tô theo chủ đề.
 */
@Composable
internal fun EditorSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    rest: Float = 0f,
    fillFrom: Float = rest,
    text: String = SliderText.signed(value),
    labelWidth: Dp = 92.dp,
    track: Brush? = null,
    name: String = label,
) {
    val theme = LocalAppTheme.current
    val currentOnChange by rememberUpdatedState(onChange)
    val currentOnDone by rememberUpdatedState(onDone)
    val resetLabel = stringResource(R.string.reset_value, name)

    fun snapped(raw: Float): Float {
        val span = range.endInclusive - range.start
        return if (abs(raw - rest) < span * 0.012f) rest else raw.coerceIn(range)
    }
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = theme.onBody,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(labelWidth),
        )
        Canvas(
            Modifier
                .weight(1f)
                .height(44.dp)
                .semantics {
                    contentDescription = name
                    stateDescription = text
                    progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(range), range)
                    setProgress { target ->
                        currentOnChange(target.coerceIn(range))
                        currentOnDone()
                        true
                    }
                }
                .pointerInput(range, rest) {
                    detectTapGestures {
                        currentOnChange(snapped(valueAt(it.x, size.width.toFloat(), KNOB_RADIUS.toPx(), range)))
                        currentOnDone()
                    }
                }
                .pointerInput(range, rest) {
                    detectHorizontalDragGestures(
                        onDragEnd = { currentOnDone() },
                        onDragCancel = { currentOnDone() },
                    ) { change, _ ->
                        change.consume()
                        currentOnChange(snapped(valueAt(change.position.x, size.width.toFloat(), KNOB_RADIUS.toPx(), range)))
                    }
                },
        ) {
            val knob = KNOB_RADIUS.toPx()
            val stroke = 4.dp.toPx()
            fun xOf(at: Float) =
                knob + (size.width - 2 * knob) * (at - range.start) / (range.endInclusive - range.start)
            if (track != null) {
                drawRoundRect(
                    brush = track,
                    topLeft = Offset(knob, center.y - stroke),
                    size = Size(size.width - 2 * knob, 2 * stroke),
                    cornerRadius = CornerRadius(stroke),
                )
            } else {
                val quiet = theme.onBody.copy(alpha = 0.24f)
                drawLine(quiet, Offset(knob, center.y), Offset(size.width - knob, center.y), stroke, StrokeCap.Round)
                val from = Offset(xOf(fillFrom.coerceIn(range)), center.y)
                drawLine(theme.accent, from, Offset(xOf(value.coerceIn(range)), center.y), stroke, StrokeCap.Round)
            }
            val at = Offset(xOf(value.coerceIn(range)), center.y)
            // Viền mờ để nút trắng vẫn thấy được ở chủ đề nền sáng.
            drawCircle(Color.Black.copy(alpha = 0.3f), knob + 1.dp.toPx(), at)
            drawCircle(Color.White, knob, at)
        }
        Text(
            text = text,
            color = theme.quiet,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier
                .width(48.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClickLabel = resetLabel, role = Role.Button) {
                    onChange(rest)
                    onDone()
                }
                .padding(vertical = 12.dp),
        )
    }
}

private val KNOB_RADIUS = 11.dp

private fun valueAt(x: Float, width: Float, knob: Float, range: ClosedFloatingPointRange<Float>): Float {
    val part = ((x - knob) / (width - 2 * knob)).coerceIn(0f, 1f)
    return range.start + part * (range.endInclusive - range.start)
}
