package com.alfred.camx.modes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.alfred.camx.LocalAppTheme
import com.alfred.camx.R

/** Hàng cuộn ngang của các bảng dưới khung hình. */
@Composable
internal fun PanelRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** Tên một nhóm, gạch chân khi đang mở. */
@Composable
internal fun PanelTab(text: String, selected: Boolean, onClick: () -> Unit) {
    val theme = LocalAppTheme.current
    Box(
        modifier = Modifier
            .heightIn(min = 36.dp)
            .selectable(selected, role = Role.Tab, onClick = onClick)
            .drawBehind {
                if (selected) {
                    val inset = 10.dp.toPx()
                    val y = size.height - 3.dp.toPx()
                    drawLine(theme.accent, Offset(inset, y), Offset(size.width - inset, y), 2.dp.toPx())
                }
            }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (selected) theme.onBody else theme.onBody.copy(alpha = 0.7f),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

/** Một lựa chọn trong nhiều cái. */
@Composable
internal fun PanelChip(text: String, selected: Boolean, onClick: () -> Unit, enabled: Boolean = true) {
    ChipBody(text, selected, enabled, Modifier.selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick))
}

/** Một thứ bật tắt riêng. */
@Composable
internal fun PanelSwitch(text: String, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    ChipBody(text, on, enabled, Modifier.toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = onChange))
}

@Composable
private fun ChipBody(text: String, filled: Boolean, enabled: Boolean, interaction: Modifier) {
    val theme = LocalAppTheme.current
    Box(
        modifier = Modifier
            .heightIn(min = 36.dp)
            .clip(CircleShape)
            .background(if (filled) theme.action else theme.chip)
            .then(interaction)
            .padding(horizontal = 13.dp),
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

/** Các ô màu để chọn. @param colors 0xRRGGBB. */
@Composable
internal fun RowScope.Swatches(colors: List<Int>, selected: Int, onSelect: (Int) -> Unit) {
    val ring = LocalAppTheme.current.onBody
    colors.forEachIndexed { index, color ->
        val label = stringResource(R.string.color_number, index + 1)
        val chosen = color == selected
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .selectable(chosen, role = Role.RadioButton) { onSelect(color) }
                .semantics { contentDescription = label }
                .border(2.dp, if (chosen) ring else Color.Transparent, CircleShape)
                .padding(5.dp)
                .background(Color(0xFF000000 or color.toLong()), CircleShape),
        )
    }
}

