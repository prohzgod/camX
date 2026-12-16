package com.alfred.camx.pose

import androidx.compose.foundation.Canvas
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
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
import com.alfred.camx.guidance.Figure
import com.alfred.camx.guidance.ModelPose
import com.alfred.camx.guidance.Side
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
 * Cột ở mép phải khung hình: các dáng gợi ý, hoặc dáng đã chọn cùng nút lật và nút đổi.
 *
 * @param count số dáng vừa với chiều cao khung hình.
 * @param mirrored camera trước hiện hình như soi gương, nên hình nhỏ cũng phải lật theo cho giống bóng.
 * @param onPick null là bỏ chọn.
 */
@Composable
fun PosePicker(
    choice: PoseChoice,
    count: Int,
    mirrored: Boolean,
    quarterTurn: Int,
    onPick: (ModelPose?) -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val picked = choice.picked
    if (picked == null && choice.suggestions.isEmpty()) return
    val turned = Modifier.upright(quarterTurn)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (picked != null) {
            PoseCard(picked, mirrored, stringResource(R.string.pose_clear), { onPick(null) }, turned, active = true)
            PoseButton(stringResource(R.string.pose_flip), { onPick(picked.mirrored()) }, turned)
            PoseButton(stringResource(R.string.pose_change), { onPick(null) }, turned)
        } else {
            choice.suggestions.take(count).forEachIndexed { index, pose ->
                PoseCard(pose, mirrored, stringResource(R.string.pose_choose, index + 1), { onPick(pose) }, turned)
            }
            PoseButton(stringResource(R.string.pose_more), onMore, turned)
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
        PoseThumbnail(if (mirrored) remember(pose) { pose.mirrored() } else pose, Modifier.fillMaxSize().padding(6.dp).then(turned))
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
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = turned,
        )
    }
}

@Composable
private fun PoseThumbnail(pose: ModelPose, modifier: Modifier) {
    val parts = remember(pose) { silhouetteOf(pose.figure, pose.hiddenArms) }
    val bounds = remember(pose) { FigureBounds(pose.figure) }
    Canvas(modifier) {
        val unit = minOf(size.width / bounds.width, size.height / bounds.height)
        val corner = Offset((size.width - bounds.width * unit) / 2, (size.height - bounds.height * unit) / 2)
        for (part in parts) {
            // Viền tối tách tay khỏi thân, nếu không cả người thành một mảng trắng.
            for ((color, grow) in listOf(OUTLINE to 1.dp.toPx(), Color.White to 0f)) {
                drawPart(part, color, unit, grow) { corner + Offset((it.x - bounds.left) * unit, (it.y - bounds.top) * unit) }
            }
        }
    }
}

private val OUTLINE = Color(0xFF333333)

/** Khung bao quanh cả người, kể cả tóc, bàn tay và bàn chân. Đơn vị là chiều dài thân. */
private class FigureBounds(figure: Figure) {
    private val points = Side.entries.map { figure[it] }
        .flatMap { listOf(it.shoulder, it.elbow, it.wrist, it.hip, it.knee, it.ankle) } + figure.face
    val left = points.minOf { it.x } - 0.25f
    val top = points.minOf { it.y } - 0.3f
    val width = points.maxOf { it.x } + 0.25f - left
    val height = points.maxOf { it.y } + 0.22f - top
}
