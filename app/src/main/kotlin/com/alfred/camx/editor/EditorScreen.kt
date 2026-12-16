package com.alfred.camx.editor

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alfred.camx.FrameColors
import com.alfred.camx.LocalAppTheme
import com.alfred.camx.R
import com.alfred.camx.stamp.StampStyle
import kotlinx.coroutines.delay

private const val MESSAGE_MILLIS = 5_000L

/** Ảnh cần chọn để làm gì: mở ra chỉnh, hoặc đặt vào một ô ghép. */
private const val OPEN_PHOTO = -1

/** @param pickPhotoFirst mở ngay bảng chọn ảnh khi vừa vào màn hình. */
@Composable
fun EditorScreen(viewModel: EditorViewModel, pickPhotoFirst: Boolean, onClose: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var pickTarget by rememberSaveable { mutableIntStateOf(OPEN_PHOTO) }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        when {
            uri == null -> Unit
            pickTarget == OPEN_PHOTO -> viewModel.open(uri)
            else -> viewModel.fillCell(pickTarget, uri)
        }
    }
    fun pickPhoto(target: Int) {
        pickTarget = target
        picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
    }
    LaunchedEffect(Unit) { if (pickPhotoFirst) pickPhoto(OPEN_PHOTO) }

    // Việc sẽ làm sau khi người dùng đồng ý bỏ chỉnh sửa.
    var discardThen by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun leaveEdits(action: () -> Unit) {
        if (viewModel.hasUnsavedWork()) discardThen = action else action()
    }
    BackHandler { if (state.tuning) viewModel.setTuning(false) else leaveEdits(onClose) }

    Column(
        Modifier
            .fillMaxSize()
            .background(LocalAppTheme.current.body)
            .safeDrawingPadding(),
    ) {
        EditorBar(
            state = state,
            viewModel = viewModel,
            onClose = { leaveEdits(onClose) },
            onOpen = { leaveEdits { pickPhoto(OPEN_PHOTO) } },
        )
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds(), contentAlignment = Alignment.Center) {
            Stage(state, viewModel, onPickPhoto = ::pickPhoto)
        }
        if (state.hasPhoto) EditorPanels(state, viewModel, onPickPhoto = ::pickPhoto)
    }
    discardThen?.let { action ->
        DiscardDialog(
            onConfirm = {
                discardThen = null
                action()
            },
            onDismiss = { discardThen = null },
        )
    }
}

@Composable
private fun EditorBar(state: EditorState, viewModel: EditorViewModel, onClose: () -> Unit, onOpen: () -> Unit) {
    val onCollage = state.tab == EditorTab.COLLAGE
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarIcon(R.drawable.ic_close, stringResource(R.string.close), onClose)
        BarIcon(R.drawable.ic_photo, stringResource(R.string.choose_photo), onOpen, enabled = !state.loading)
        Spacer(Modifier.weight(1f))
        if (state.hasPhoto) {
            BarIcon(R.drawable.ic_undo, stringResource(R.string.undo), viewModel::undo, state.canUndo && !onCollage)
            BarIcon(R.drawable.ic_redo, stringResource(R.string.redo), viewModel::redo, state.canRedo && !onCollage)
            BarIcon(R.drawable.ic_reset, stringResource(R.string.reset), viewModel::reset, state.canUndo && !onCollage)
            Spacer(Modifier.width(8.dp))
            if (state.saving) {
                Box(Modifier.width(72.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 3.dp)
                }
            } else {
                val collage by viewModel.collage.collectAsStateWithLifecycle()
                Pill(
                    text = stringResource(R.string.save),
                    onClick = viewModel::save,
                    modifier = Modifier.width(72.dp),
                    look = PillLook.PRIMARY,
                    enabled = !state.loading && (!onCollage || collage.isFull),
                )
            }
        }
    }
}

@Composable
private fun BarIcon(@DrawableRes icon: Int, label: String, onClick: () -> Unit, enabled: Boolean = true) {
    val color = LocalAppTheme.current.onBody
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(painterResource(icon), contentDescription = label, tint = if (enabled) color else color.copy(alpha = 0.3f))
    }
}

@Composable
private fun BoxScope.Stage(state: EditorState, viewModel: EditorViewModel, onPickPhoto: (Int) -> Unit) {
    val preview by viewModel.preview.collectAsStateWithLifecycle()
    val shown = preview
    when {
        !state.hasPhoto && !state.loading -> EmptyStage(onPick = { onPickPhoto(OPEN_PHOTO) })
        state.hasPhoto && state.tab == EditorTab.COLLAGE -> {
            val collage by viewModel.collage.collectAsStateWithLifecycle()
            CollageStage(collage, viewModel::changeCollage, onPickPhoto, Modifier.fillMaxSize().padding(8.dp))
        }
        state.hasPhoto && shown != null -> {
            PhotoStage(shown, Modifier.fillMaxSize())
            if (state.tab == EditorTab.CROP) {
                // Chờ ảnh chưa cắt hiện ra rồi mới đặt khung lên, nếu không khung lệch trong một nhịp.
                if (shown.wholeFrame) {
                    CropOverlay(
                        image = shown.image,
                        crop = state.edit.geometry.crop,
                        lockedRatio = viewModel::lockedRatio,
                        onChange = { crop -> viewModel.change { it.copy(geometry = it.geometry.copy(crop = crop)) } },
                        onDone = viewModel::commit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            } else {
                // Dấu nằm ở mép dưới ảnh, nên nhãn và nút so sánh tránh lên trên.
                val stamped = state.edit.stamp.style != StampStyle.NONE
                StageLabels(state, viewModel, Modifier.align(if (stamped) Alignment.TopCenter else Alignment.BottomCenter))
            }
        }
    }
    if (state.loading) CircularProgressIndicator()
    state.message?.let { message -> MessageCard(message, viewModel, Modifier.align(Alignment.TopCenter)) }
}

@Composable
private fun EmptyStage(onPick: () -> Unit) {
    Pill(stringResource(R.string.choose_photo), onPick, look = PillLook.PRIMARY)
}

/** Tên bộ lọc đang dùng, và nút giữ để xem ảnh gốc. */
@Composable
private fun StageLabels(state: EditorState, viewModel: EditorViewModel, modifier: Modifier) {
    var comparing by remember { mutableStateOf(false) }
    Row(
        modifier = modifier.fillMaxWidth().padding(8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val text = if (comparing) stringResource(R.string.original_photo) else lookTitle(state)
        if (text == null || (state.tab == EditorTab.STAMP && !comparing)) {
            Spacer(Modifier)
        } else {
            Text(
                text = text,
                color = Color.White,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .background(FrameColors.Scrim, CircleShape)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        Box(
            modifier = Modifier
                .padding(start = 8.dp)
                .size(48.dp)
                .background(FrameColors.Scrim, CircleShape)
                .pointerInput(viewModel) {
                    detectTapGestures(
                        onPress = {
                            comparing = true
                            viewModel.setShowOriginal(true)
                            tryAwaitRelease()
                            comparing = false
                            viewModel.setShowOriginal(false)
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_compare), stringResource(R.string.compare), tint = Color.White)
        }
    }
}

@Composable
private fun lookTitle(state: EditorState): String? {
    state.customLook?.let { return it.name }
    val look = state.edit.lookId?.let(BuiltInLook::find) ?: return null
    return stringResource(R.string.look_like, stringResource(look.label), look.like)
}

/** Tự mất sau vài giây. Ảnh vừa lưu thì kèm nút xem. */
@Composable
private fun MessageCard(message: EditorMessage, viewModel: EditorViewModel, modifier: Modifier) {
    val context = LocalContext.current
    LaunchedEffect(message) {
        delay(MESSAGE_MILLIS)
        viewModel.dismissMessage()
    }
    Row(
        modifier = modifier
            .padding(12.dp)
            .background(Color.White, RoundedCornerShape(24.dp))
            .padding(start = 18.dp, end = if (message.photo == null) 18.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = messageText(message),
            color = Color(0xFF111111),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier
                .weight(1f, fill = false)
                .padding(vertical = 12.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
        message.photo?.let { photo ->
            Text(
                text = stringResource(R.string.view_photo),
                color = Color(0xFF8A5A00),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.Button) {
                        val intent = Intent(Intent.ACTION_VIEW)
                            .setDataAndType(photo, "image/jpeg")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        try {
                            context.startActivity(intent)
                        } catch (_: ActivityNotFoundException) {
                            viewModel.showMessage(EditorMessage(R.string.error_no_viewer))
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            )
        }
    }
}

@Composable
internal fun messageText(message: EditorMessage): String =
    if (message.argument == null) stringResource(message.text) else stringResource(message.text, message.argument)

/** Hàng thẻ dưới cùng. */
@Composable
internal fun EditorTabs(selected: EditorTab, onSelect: (EditorTab) -> Unit) {
    val theme = LocalAppTheme.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).selectableGroup()) {
        for (tab in EditorTab.entries) {
            val color = if (tab == selected) theme.accent else theme.quiet
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .selectable(tab == selected, role = Role.Tab) { onSelect(tab) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(painterResource(tab.icon), contentDescription = null, tint = color)
                Text(
                    text = stringResource(tab.label),
                    color = color,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (tab == selected) FontWeight.SemiBold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun DiscardDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.leave_title)) },
        text = { Text(stringResource(R.string.leave_body)) },
        confirmButton = { TextButton(onConfirm) { Text(stringResource(R.string.leave_confirm)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.leave_cancel)) } },
    )
}
