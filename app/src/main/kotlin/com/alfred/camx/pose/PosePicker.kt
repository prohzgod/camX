package com.alfred.camx.pose

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.alfred.camx.FrameColors
import com.alfred.camx.LocalAppTheme
import com.alfred.camx.PoseChoice
import com.alfred.camx.R
import com.alfred.camx.guidance.ModelPose
import com.alfred.camx.upright

private val CARD_WIDTH = 64.dp
private val CARD_HEIGHT = 80.dp

/** Bật tắt gợi ý dáng. */
@Composable
fun PoseToggle(enabled: Boolean, onFrame: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val theme = LocalAppTheme.current
    val background = when {
        onFrame -> FrameColors.Scrim
        enabled -> theme.action
        else -> theme.chip
    }
    val color = when {
        onFrame -> if (enabled) theme.frameAccent else Color.White
        enabled -> theme.onAction
        else -> theme.onBody
    }
    Box(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .background(background)
            .toggleable(enabled, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(stringResource(R.string.poses), color = color, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

/**
 * Cột ở mép phải khung hình: các dáng gợi ý và lối vào kho dáng, hoặc dáng đã chọn cùng các nút của nó.
 *
 * @param count số dáng vừa với chiều cao khung hình.
 * @param favorite dáng đang chọn có nằm trong danh sách yêu thích không.
 * @param onPick null là bỏ chọn.
 */
@Composable
fun PosePicker(
    choice: PoseChoice,
    count: Int,
    mirrored: Boolean,
    quarterTurn: Int,
    favorite: Boolean,
    onPick: (ModelPose?) -> Unit,
    onFavorite: (id: String, favorite: Boolean) -> Unit,
    onMore: () -> Unit,
    onBrowse: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val picked = choice.picked
    val turned = Modifier.upright(quarterTurn)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (picked != null) {
            PoseCard(picked, mirrored, stringResource(R.string.pose_clear), { onPick(null) }, turned, active = true)
            FavoriteToggle(favorite, { onFavorite(picked.id, it) }, turned)
            PoseButton(stringResource(R.string.pose_flip), { onPick(picked.mirrored()) }, turned)
            PoseButton(stringResource(R.string.pose_change), { onPick(null) }, turned)
        } else {
            choice.suggestions.take(count).forEachIndexed { index, pose ->
                PoseCard(pose, mirrored, stringResource(R.string.pose_choose, index + 1), { onPick(pose) }, turned)
            }
            if (choice.suggestions.isNotEmpty()) PoseButton(stringResource(R.string.pose_more), onMore, turned)
            PoseButton(stringResource(R.string.pose_browse), onBrowse, turned)
        }
    }
}

@Composable
private fun PoseCard(
    pose: ModelPose,
    mirrored: Boolean,
    label: String,
    onClick: () -> Unit,
    turned: Modifier,
    active: Boolean = false,
) {
    val shape = RoundedCornerShape(14.dp)
    val accent = LocalAppTheme.current.frameAccent
    Box(
        Modifier
            .width(CARD_WIDTH)
            .height(CARD_HEIGHT)
            .clip(shape)
            .background(FrameColors.Scrim)
            .then(if (active) Modifier.border(2.5.dp, accent, shape) else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = label
                selected = active
            },
    ) {
        PoseThumbnail(pose, mirrored, Modifier.fillMaxSize().padding(6.dp).then(turned))
    }
}

@Composable
private fun FavoriteToggle(favorite: Boolean, onChange: (Boolean) -> Unit, turned: Modifier) {
    Box(
        modifier = Modifier
            .width(CARD_WIDTH)
            .height(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(FrameColors.Scrim)
            .toggleable(favorite, role = Role.Checkbox, onValueChange = onChange),
        contentAlignment = Alignment.Center,
    ) {
        FavoriteIcon(favorite, stringResource(if (favorite) R.string.pose_unfavorite else R.string.pose_favorite), turned)
    }
}

@Composable
private fun PoseButton(text: String, onClick: () -> Unit, turned: Modifier) {
    Box(
        modifier = Modifier
            .width(CARD_WIDTH)
            .height(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(FrameColors.Scrim)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = turned,
        )
    }
}
