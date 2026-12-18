package com.alfred.camx

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alfred.camx.camera.FlashMode
import com.alfred.camx.modes.CaptureMode
import com.alfred.camx.remote.RemoteActivity
import com.alfred.camx.remote.RemoteLink
import com.alfred.camx.remote.granted
import com.alfred.camx.remote.hostPermissions

private val TIMERS = listOf(0, 3, 10)

/** Hàng nút trên cùng: flash, hẹn giờ, lưới, tự chụp, cài đặt nhanh. */
@Composable
fun TopBar(state: CameraUiState, viewModel: CameraViewModel, onOpenSettings: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val flash = state.settings.flash
        if (state.modes.films) {
            // Quay thì đèn phải sáng liên tục, không có chuyện chớp một cái.
            BarButton(
                icon = if (state.torch) R.drawable.ic_flash_on else R.drawable.ic_flash_off,
                label = stringResource(R.string.torch),
                active = state.torch,
                quarterTurn = state.quarterTurn,
                enabled = state.hasFlash && state.ready,
                onClick = { viewModel.setTorch(!state.torch) },
            )
        } else {
            BarButton(
                icon = flash.icon,
                label = stringResource(R.string.flash_state, flashLabel(flash)),
                active = flash == FlashMode.ON,
                quarterTurn = state.quarterTurn,
                enabled = state.hasFlash,
                onClick = {
                    val next = FlashMode.entries[(flash.ordinal + 1) % FlashMode.entries.size]
                    viewModel.updateSettings { it.copy(flash = next) }
                },
            )
        }
        BarButton(
            icon = R.drawable.ic_timer,
            label = stringResource(R.string.timer_state, timerLabel(state.timerSeconds)),
            active = state.timerSeconds > 0,
            quarterTurn = state.quarterTurn,
            onClick = { viewModel.setTimer(TIMERS[(TIMERS.indexOf(state.timerSeconds) + 1) % TIMERS.size]) },
            badge = state.timerSeconds.takeIf { it > 0 }?.toString(),
        )
        BarButton(
            icon = R.drawable.ic_grid,
            label = stringResource(R.string.grid),
            active = state.settings.grid,
            quarterTurn = state.quarterTurn,
            onClick = { viewModel.updateSettings { it.copy(grid = !it.grid) } },
        )
        if (state.modes.mode == CaptureMode.PHOTO) {
            BarButton(
                icon = R.drawable.ic_moon,
                label = stringResource(R.string.night_mode),
                active = state.modes.night,
                quarterTurn = state.quarterTurn,
                enabled = state.ready && !state.capturing,
                onClick = { viewModel.changeModes { it.copy(night = !it.night) } },
            )
        }
        if (state.modes.mode == CaptureMode.PHOTO && !state.modes.night) {
            BarButton(
                icon = R.drawable.ic_sparkle,
                label = stringResource(R.string.light_beauty),
                active = state.modes.lightBeauty,
                quarterTurn = state.quarterTurn,
                onClick = { viewModel.changeModes { it.copy(lightBeauty = !it.lightBeauty) } },
            )
        }
        if (state.modes.guides) {
            BarButton(
                icon = R.drawable.ic_pose,
                label = stringResource(R.string.auto_shutter),
                active = state.autoShutter,
                quarterTurn = state.quarterTurn,
                onClick = { viewModel.setAutoShutter(!state.autoShutter) },
            )
        }
        BarButton(
            icon = R.drawable.ic_tune,
            label = stringResource(R.string.quick_settings),
            active = false,
            quarterTurn = state.quarterTurn,
            onClick = onOpenSettings,
        )
    }
}

@Composable
private fun BarButton(
    @DrawableRes icon: Int,
    label: String,
    active: Boolean,
    quarterTurn: Int,
    onClick: () -> Unit,
    enabled: Boolean = true,
    badge: String? = null,
) {
    val theme = LocalAppTheme.current
    val color = when {
        !enabled -> theme.icon.copy(alpha = 0.35f)
        active -> theme.accent
        else -> theme.icon
    }
    IconButton(onClick = onClick, enabled = enabled) {
        Row(Modifier.upright(quarterTurn), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), contentDescription = label, tint = color)
            if (badge != null) Text(badge, color = color, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickSettings(state: CameraUiState, viewModel: CameraViewModel, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.quick_settings), style = MaterialTheme.typography.titleLarge)
            ThemePicker(state.settings.theme) { theme -> viewModel.updateSettings { it.copy(theme = theme) } }
            val activity = LocalActivity.current
            Choice(
                title = stringResource(R.string.language),
                options = AppLanguage.entries,
                selected = state.settings.language,
                label = { it.label },
                onSelect = { language ->
                    viewModel.updateSettings { it.copy(language = language) }
                    activity?.recreate()
                },
            )
            if (state.hasFlash) {
                Choice(
                    title = stringResource(R.string.flash),
                    options = FlashMode.entries,
                    selected = state.settings.flash,
                    label = { flashLabel(it) },
                    onSelect = { mode -> viewModel.updateSettings { it.copy(flash = mode) } },
                )
            }
            Choice(
                title = stringResource(R.string.timer),
                options = TIMERS,
                selected = state.timerSeconds,
                label = { timerLabel(it) },
                onSelect = viewModel::setTimer,
            )
            Toggle(stringResource(R.string.grid), state.settings.grid) { on ->
                viewModel.updateSettings { it.copy(grid = on) }
            }
            Toggle(
                title = stringResource(R.string.scenes),
                checked = state.settings.scenes,
                note = stringResource(R.string.scenes_note),
            ) { on ->
                viewModel.updateSettings { it.copy(scenes = on) }
            }
            Toggle(stringResource(R.string.auto_face), state.settings.autoFace) { on ->
                viewModel.updateSettings { it.copy(autoFace = on) }
            }
            Toggle(stringResource(R.string.auto_shutter), state.autoShutter, onChange = viewModel::setAutoShutter)
            Toggle(stringResource(R.string.volume_shutter), state.settings.volumeShutter) { on ->
                viewModel.updateSettings { it.copy(volumeShutter = on) }
            }
            Toggle(
                title = stringResource(R.string.gesture_shutter),
                checked = state.settings.gesture,
                note = stringResource(R.string.gesture_shutter_note),
            ) { on ->
                viewModel.updateSettings { it.copy(gesture = on) }
            }
            RemoteToggle(viewModel, state.settings.remote) { on -> viewModel.updateSettings { it.copy(remote = on) } }
            SaveLocationToggle(state.settings.saveLocation) { on -> viewModel.updateSettings { it.copy(saveLocation = on) } }
            Toggle(
                title = stringResource(R.string.stamp_on_capture),
                checked = state.settings.stampOnCapture,
                note = stringResource(R.string.stamp_on_capture_note),
            ) { on ->
                viewModel.updateSettings { it.copy(stampOnCapture = on) }
            }
            Toggle(
                title = stringResource(R.string.measurements),
                checked = state.settings.measurements,
                note = stringResource(R.string.measurements_note),
            ) { on ->
                viewModel.updateSettings { it.copy(measurements = on) }
            }
        }
    }
}

/** Máy này chờ một máy khác nối vào làm remote, hoặc tự làm remote cho máy khác. */
@SuppressLint("MissingPermission")
@Composable
private fun RemoteToggle(viewModel: CameraViewModel, checked: Boolean, onChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    val link by viewModel.remoteLink.collectAsStateWithLifecycle()
    var denied by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(RequestMultiplePermissions()) {
        denied = !context.granted(hostPermissions())
        if (!denied) onChange(true)
    }
    val note = when {
        denied -> stringResource(R.string.remote_denied)
        !checked -> stringResource(R.string.remote_host_note)
        else -> when (val current = link) {
            is RemoteLink.Connected -> stringResource(R.string.remote_connected, current.name)
            RemoteLink.Failed -> stringResource(R.string.remote_bluetooth_off)
            else -> stringResource(R.string.remote_waiting)
        }
    }
    Toggle(stringResource(R.string.remote_host), checked, note) { on ->
        if (on && !context.granted(hostPermissions())) launcher.launch(hostPermissions()) else onChange(on)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (checked && link !is RemoteLink.Connected) {
            // Máy chưa từng ghép đôi thì phải cho tìm thấy một lúc, máy kia mới thấy tên mà nối vào.
            TextButton(
                onClick = {
                    val visible = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                        .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, DISCOVERABLE_SECONDS)
                    runCatching { context.startActivity(visible) }
                },
            ) {
                Text(stringResource(R.string.remote_make_visible))
            }
        }
        TextButton(onClick = { context.startActivity(Intent(context, RemoteActivity::class.java)) }) {
            Text(stringResource(R.string.remote_be_remote))
        }
    }
}

private const val DISCOVERABLE_SECONDS = 120

/** Chỉ bật được khi đã có quyền vị trí. Chưa có thì xin ngay lúc bật. */
@Composable
private fun SaveLocationToggle(checked: Boolean, onChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    var denied by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(RequestMultiplePermissions()) { results ->
        denied = true !in results.values
        if (!denied) onChange(true)
    }
    Toggle(
        title = stringResource(R.string.save_location),
        checked = checked,
        note = stringResource(if (denied) R.string.location_denied else R.string.save_location_note),
    ) { on ->
        if (on && !LocationSource(context).isAllowed()) launcher.launch(LocationSource.PERMISSIONS) else onChange(on)
    }
}

@Composable
private fun ThemePicker(selected: AppTheme, onSelect: (AppTheme) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.theme_title, stringResource(selected.label)),
            style = MaterialTheme.typography.bodyLarge,
        )
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.SpaceBetween) {
            for (theme in AppTheme.entries) {
                val label = stringResource(theme.label)
                val isSelected = theme == selected
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .selectable(isSelected, role = Role.RadioButton) { onSelect(theme) }
                        .semantics { contentDescription = label }
                        .border(2.dp, if (isSelected) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape)
                        .padding(6.dp)
                        .border(1.dp, Color(0xFF8A8A8A), CircleShape)
                        .background(theme.body, CircleShape)
                        .padding(8.dp)
                        .background(theme.action, CircleShape),
                )
            }
        }
    }
}

@Composable
private fun <T> Choice(title: String, options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.width(92.dp), style = MaterialTheme.typography.bodyLarge)
        SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
            options.forEachIndexed { index, option ->
                SegmentedButton(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    shape = SegmentedButtonDefaults.itemShape(index, options.size),
                    icon = {},
                ) {
                    Text(label(option), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun Toggle(title: String, checked: Boolean, note: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(checked, role = Role.Switch, onValueChange = onChange),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (note != null) {
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@get:DrawableRes
private val FlashMode.icon: Int
    get() = when (this) {
        FlashMode.OFF -> R.drawable.ic_flash_off
        FlashMode.AUTO -> R.drawable.ic_flash_auto
        FlashMode.ON -> R.drawable.ic_flash_on
    }

@Composable
private fun flashLabel(mode: FlashMode): String = stringResource(
    when (mode) {
        FlashMode.OFF -> R.string.flash_off
        FlashMode.AUTO -> R.string.flash_auto
        FlashMode.ON -> R.string.flash_on
    },
)

@Composable
private fun timerLabel(seconds: Int): String =
    if (seconds == 0) stringResource(R.string.timer_off) else stringResource(R.string.timer_seconds, seconds)
