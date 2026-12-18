package com.alfred.camx.modes

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alfred.camx.CameraUiState
import com.alfred.camx.CameraViewModel
import com.alfred.camx.LocalAppTheme
import com.alfred.camx.R
import com.alfred.camx.camera.ManualControls
import com.alfred.camx.camera.VideoQuality
import com.alfred.camx.camera.WhiteBalance
import com.alfred.camx.editor.EditorSlider
import com.alfred.camx.editor.Pill
import com.alfred.camx.editor.PillLook
import com.alfred.camx.effects.PortraitLook
import com.alfred.camx.effects.Stacking
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

private val SPEEDS = listOf(4, 8, 15, 30)

/** Hàng tên các chế độ, ngay trên nút chụp. */
@Composable
fun ModeStrip(selected: CaptureMode, enabled: Boolean, onSelect: (CaptureMode) -> Unit, modifier: Modifier = Modifier) {
    val theme = LocalAppTheme.current
    // Sáu chế độ không vừa màn hình hẹp, nên cho vuốt ngang. Vừa thì vẫn chia đều như cũ.
    BoxWithConstraints(modifier.fillMaxWidth()) {
    Row(
        modifier = Modifier
            .horizontalScroll(rememberScrollState())
            .widthIn(min = maxWidth)
            .padding(horizontal = 4.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (mode in CaptureMode.entries) {
            val chosen = mode == selected
            Box(
                modifier = Modifier
                    .heightIn(min = 34.dp)
                    .selectable(chosen, enabled = enabled, role = Role.Tab) { onSelect(mode) }
                    .padding(horizontal = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(mode.label),
                    color = when {
                        chosen -> theme.accent
                        enabled -> theme.onBody
                        else -> theme.onBody.copy(alpha = 0.35f)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
    }
}

/** Bảng của chế độ đang chọn. Chế độ chụp ảnh thường không có bảng nào. */
@Composable
fun ModePanel(viewModel: CameraViewModel, state: CameraUiState, modifier: Modifier = Modifier) {
    val looks by viewModel.looks.collectAsStateWithLifecycle()
    when (state.modes.mode) {
        CaptureMode.PHOTO -> Unit
        CaptureMode.PORTRAIT -> PortraitPanel(
            look = looks.portrait,
            onChange = { look -> viewModel.changeLooks { it.copy(portrait = look) } },
            onDone = viewModel::saveLooks,
            modifier = modifier,
        )
        CaptureMode.VIDEO -> VideoPanel(viewModel, state, looks.video, modifier)
        CaptureMode.CREATIVE -> CreativePanel(viewModel, state, modifier)
        CaptureMode.PRO -> ProPanel(viewModel, state, modifier)
        CaptureMode.BOOTH -> BoothPanel(viewModel, state, modifier)
    }
}

@get:StringRes
private val VideoQuality.label: Int
    get() = when (this) {
        VideoQuality.HD -> R.string.quality_hd
        VideoQuality.FHD -> R.string.quality_fhd
        VideoQuality.QHD -> R.string.quality_qhd
        VideoQuality.UHD -> R.string.quality_uhd
    }

@Composable
private fun VideoPanel(viewModel: CameraViewModel, state: CameraUiState, look: PortraitLook, modifier: Modifier) {
    val paints = state.modes.video.style != VideoStyle.SLOW
    if (!paints) {
        // Quay chậm không vẽ thêm được gì lên khung hình, nên ẩn luôn các thẻ làm đẹp.
        Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) { VideoChoices(viewModel, state) }
        return
    }
    PortraitPanel(
        look = look,
        onChange = { next -> viewModel.changeLooks { it.copy(video = next) } },
        onDone = viewModel::saveLooks,
        modifier = modifier,
        leadingTab = stringResource(R.string.video_options),
        leadingContent = { VideoChoices(viewModel, state) },
    )
}

@Composable
private fun VideoChoices(viewModel: CameraViewModel, state: CameraUiState) {
    val modes = state.modes
    val video = modes.video
    fun change(transform: (VideoOptions) -> VideoOptions) = viewModel.changeModes { it.copy(video = transform(it.video)) }
    // Hiện đúng cách camera đang chạy, có thể khác ý người dùng nếu máy không làm được.
    val running = state.plan.video ?: return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        PanelRow {
            for (style in VideoStyle.entries) {
                if (style == VideoStyle.SLOW && modes.abilities.slow.isEmpty()) continue
                PanelChip(stringResource(style.label), video.style == style, { change { it.copy(style = style) } })
            }
            if (video.style == VideoStyle.LAPSE) {
                for (speed in SPEEDS) {
                    PanelChip(stringResource(R.string.video_speed, speed), video.speedUp == speed, { change { it.copy(speedUp = speed) } })
                }
            }
            if (video.style == VideoStyle.NORMAL) {
                SoundSwitch(viewModel, video.sound) { on -> change { it.copy(sound = on) } }
                PanelSwitch(stringResource(R.string.video_follow), video.followPerson && !modes.dualVideo, enabled = !video.dual) { on ->
                    change { it.copy(followPerson = on) }
                }
                if (modes.abilities.dual) {
                    PanelSwitch(stringResource(R.string.video_dual), video.dual) { on -> change { it.copy(dual = on) } }
                }
            }
            if (state.stabilizes && video.style != VideoStyle.SLOW) {
                PanelSwitch(stringResource(R.string.video_stabilize), video.stabilized) { on -> change { it.copy(stabilized = on) } }
            }
        }
        PanelRow {
            val choices = if (video.style == VideoStyle.SLOW) modes.abilities.slow else modes.abilities.normal
            for (choice in choices.reversed()) {
                val painted = state.plan.effects && (modes.videoLook || video.followPerson)
                PanelChip(
                    text = stringResource(choice.quality.label),
                    selected = running.quality == choice.quality,
                    onClick = { change { it.copy(quality = choice.quality) } },
                    enabled = !painted || choice.quality <= VideoQuality.FHD,
                )
            }
            val speeds = choices.firstOrNull { it.quality == running.quality }?.fps.orEmpty()
            if (!state.plan.effects && speeds.size > 1) {
                for (fps in speeds) {
                    PanelChip(stringResource(R.string.video_fps, fps), running.fps == fps, { change { it.copy(fps = fps) } })
                }
            }
        }
    }
}

/** Chỉ xin quyền micro khi đã vào chế độ quay và đang muốn có tiếng. */
@Composable
private fun SoundSwitch(viewModel: CameraViewModel, on: Boolean, onChange: (Boolean) -> Unit) {
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(RequestPermission()) { granted -> onChange(granted) }
    LaunchedEffect(Unit) {
        if (on && !asked && !viewModel.soundAllowed()) {
            asked = true
            launcher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    PanelSwitch(stringResource(R.string.video_sound), on) { wanted ->
        if (wanted && !viewModel.soundAllowed()) launcher.launch(Manifest.permission.RECORD_AUDIO) else onChange(wanted)
    }
}

@Composable
private fun CreativePanel(viewModel: CameraViewModel, state: CameraUiState, modifier: Modifier) {
    val modes = state.modes
    val unfinished by viewModel.unfinished.collectAsStateWithLifecycle()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        PanelRow {
            for (creative in Creative.entries) {
                PanelChip(stringResource(creative.label), modes.creative == creative, { viewModel.changeModes { it.copy(creative = creative) } })
            }
        }
        val shots = unfinished.photos.size
        if (shots > 0) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PanelHint(
                    if (modes.creative == Creative.DOUBLE) {
                        stringResource(R.string.creative_double_next)
                    } else {
                        stringResource(R.string.creative_clone_next, shots)
                    },
                    Modifier.weight(1f),
                )
                Pill(stringResource(R.string.creative_restart), viewModel::discardUnfinished, enabled = !state.capturing)
                if (modes.creative == Creative.CLONE) {
                    Pill(
                        text = stringResource(R.string.creative_join),
                        onClick = viewModel::finishClones,
                        look = PillLook.PRIMARY,
                        enabled = shots > 1 && !state.capturing,
                    )
                }
            }
            return@Column
        }
        when {
            modes.creative == Creative.LIGHT -> PanelRow {
                for (stacking in Stacking.entries) {
                    val label = if (stacking == Stacking.LIGHT_TRAILS) R.string.stack_light else R.string.stack_water
                    PanelChip(stringResource(label), modes.stacking == stacking, { viewModel.changeModes { it.copy(stacking = stacking) } }, !state.stacking)
                }
            }
            modes.creative.films && modes.creative != Creative.DOLLY -> PanelRow {
                PanelChip(stringResource(R.string.mode_photo), !modes.creativeFilms, { viewModel.changeModes { it.copy(creativeFilms = false) } })
                PanelChip(stringResource(R.string.mode_video), modes.creativeFilms, { viewModel.changeModes { it.copy(creativeFilms = true) } })
            }
            modes.creative == Creative.COPY -> ReferenceRow(viewModel)
            modes.creative == Creative.DAILY -> DailyRow(viewModel, state)
        }
        PanelHint(stringResource(modes.creative.hint), Modifier.fillMaxWidth().padding(horizontal = 16.dp))
    }
}

/** Chọn ảnh mẫu từ thư viện bằng bộ chọn ảnh của hệ thống, không cần quyền đọc ảnh. */
@Composable
private fun ReferenceRow(viewModel: CameraViewModel) {
    val ghost by viewModel.ghost.collectAsStateWithLifecycle()
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> uri?.let(viewModel::setReference) }
    PanelRow {
        Pill(
            text = stringResource(if (ghost == null) R.string.copy_pick else R.string.copy_change),
            onClick = { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
            look = if (ghost == null) PillLook.PRIMARY else PillLook.NORMAL,
        )
        if (ghost != null) Pill(stringResource(R.string.copy_clear), viewModel::clearReference)
    }
    if (ghost != null) GhostSlider(viewModel)
}

@Composable
private fun DailyRow(viewModel: CameraViewModel, state: CameraUiState) {
    val count by viewModel.dailyCount.collectAsStateWithLifecycle()
    PanelRow {
        Text(
            text = stringResource(R.string.daily_count, count),
            color = LocalAppTheme.current.onBody,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        Pill(
            text = stringResource(R.string.daily_video),
            onClick = viewModel::makeDailyVideo,
            look = PillLook.PRIMARY,
            enabled = count >= 2 && state.processing == 0,
        )
        if (count > 0) Pill(stringResource(R.string.daily_clear), viewModel::clearDaily)
    }
    if (count > 0) GhostSlider(viewModel)
}

@Composable
private fun GhostSlider(viewModel: CameraViewModel) {
    val alpha by viewModel.ghostAlpha.collectAsStateWithLifecycle()
    EditorSlider(
        label = stringResource(R.string.ghost_strength),
        value = alpha,
        range = 0.1f..0.9f,
        onChange = viewModel::setGhostAlpha,
        onDone = {},
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        rest = 0.1f,
        text = "${(alpha * 100).roundToInt()}%",
    )
}

@Composable
private fun PanelHint(text: String, modifier: Modifier) {
    Text(
        text = text,
        color = LocalAppTheme.current.onBody.copy(alpha = 0.8f),
        style = MaterialTheme.typography.bodySmall,
        textAlign = TextAlign.Center,
        maxLines = 3,
        modifier = modifier,
    )
}

private enum class ProTab(@get:StringRes val label: Int) {
    EXPOSURE(R.string.pro_ev),
    ISO(R.string.pro_iso),
    SHUTTER(R.string.pro_shutter),
    BALANCE(R.string.pro_balance),
    FOCUS(R.string.pro_focus),
    TOOLS(R.string.pro_tools),
}

@Composable
private fun ProPanel(viewModel: CameraViewModel, state: CameraUiState, modifier: Modifier) {
    var tab by rememberSaveable { mutableStateOf(ProTab.EXPOSURE) }
    val range = state.manual
    val available = ProTab.entries.filter {
        when (it) {
            ProTab.ISO -> range?.iso != null
            ProTab.SHUTTER -> range?.exposureNanos != null
            ProTab.FOCUS -> range?.nearestDiopters != null
            ProTab.BALANCE -> (range?.whiteBalances?.size ?: 0) > 1
            else -> true
        }
    }
    val shown = tab.takeIf { it in available } ?: ProTab.EXPOSURE
    val manual by viewModel.manual.collectAsStateWithLifecycle()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        PanelRow { for (item in available) PanelTab(stringResource(item.label), shown == item) { tab = item } }
        when (shown) {
            ProTab.EXPOSURE -> ExposureRow(viewModel, state, automatic = manual.iso == null && manual.exposureNanos == null)
            ProTab.ISO -> range?.iso?.let { IsoRow(viewModel, manual, it) }
            ProTab.SHUTTER -> range?.exposureNanos?.let { ShutterRow(viewModel, manual, it) }
            ProTab.FOCUS -> range?.nearestDiopters?.let { FocusRow(viewModel, manual, it) }
            ProTab.BALANCE -> PanelRow {
                for (balance in range?.whiteBalances.orEmpty()) {
                    PanelChip(
                        stringResource(balance.label), manual.whiteBalance == balance,
                        { viewModel.setManual(manual.copy(whiteBalance = balance)) },
                    )
                }
            }
            ProTab.TOOLS -> PanelRow {
                val pro = state.modes.pro
                fun change(transform: (ProOptions) -> ProOptions) = viewModel.changeModes { it.copy(pro = transform(it.pro)) }
                PanelSwitch(stringResource(R.string.pro_peaking), pro.focusPeaking) { on -> change { it.copy(focusPeaking = on) } }
                PanelSwitch(stringResource(R.string.pro_zebra), pro.zebra) { on -> change { it.copy(zebra = on) } }
                PanelSwitch(stringResource(R.string.pro_histogram), pro.histogram) { on -> change { it.copy(histogram = on) } }
                if (range?.raw == true) PanelSwitch(stringResource(R.string.pro_raw), pro.raw) { on -> change { it.copy(raw = on) } }
            }
        }
        MeteringLine(viewModel, manual)
    }
}

/** ISO và tốc độ máy đang dùng thật. */
@Composable
private fun MeteringLine(viewModel: CameraViewModel, manual: ManualControls) {
    val metering by viewModel.metering.collectAsStateWithLifecycle()
    val now = metering ?: return
    val source = stringResource(if (manual.iso == null && manual.exposureNanos == null) R.string.pro_auto else R.string.pro_manual)
    PanelHint(stringResource(R.string.pro_metering, source, now.iso, shutterText(now.exposureNanos)), Modifier.fillMaxWidth())
}

@Composable
private fun ExposureRow(viewModel: CameraViewModel, state: CameraUiState, automatic: Boolean) {
    val ev by viewModel.exposure.collectAsStateWithLifecycle()
    if (!automatic || state.exposureRange.start == state.exposureRange.endInclusive) {
        PanelHint(stringResource(R.string.pro_ev_manual), Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        return
    }
    EditorSlider(
        label = stringResource(R.string.exposure),
        value = ev,
        range = state.exposureRange.start.coerceAtLeast(-3f)..state.exposureRange.endInclusive.coerceAtMost(3f),
        onChange = viewModel::holdExposure,
        onDone = {},
        text = stringResource(R.string.ev_value, ev),
        labelWidth = 76.dp,
    )
}

/** Thanh chỉnh theo thang nhân: mỗi đoạn bằng nhau là sáng lên cùng một số nấc. Chạm vào con số để trả về tự động. */
@Composable
private fun StopSlider(
    label: String,
    value: Float?,
    range: ClosedFloatingPointRange<Float>,
    text: String,
    onChange: (Float?) -> Unit,
) {
    // Nấc đầu tiên của thanh là "tự động", nằm ngay trước giá trị nhỏ nhất.
    val from = ln(range.start)
    val to = ln(range.endInclusive)
    val auto = from - (to - from) * 0.08f
    EditorSlider(
        label = label,
        value = value?.let { ln(it) } ?: auto,
        range = auto..to,
        rest = auto,
        onChange = { at -> onChange(if (at < from - (to - from) * 0.04f) null else exp(at.coerceAtLeast(from))) },
        onDone = {},
        text = if (value == null) stringResource(R.string.pro_auto) else text,
        labelWidth = 60.dp,
    )
}

@Composable
private fun IsoRow(viewModel: CameraViewModel, manual: ManualControls, range: IntRange) = StopSlider(
    label = stringResource(R.string.pro_iso),
    value = manual.iso?.toFloat(),
    range = range.first.toFloat()..range.last.toFloat(),
    text = manual.iso.toString(),
    onChange = { iso -> viewModel.setManual(manual.copy(iso = iso?.roundToInt()?.coerceIn(range))) },
)

@Composable
private fun ShutterRow(viewModel: CameraViewModel, manual: ManualControls, range: LongRange) = StopSlider(
    label = stringResource(R.string.pro_shutter),
    value = manual.exposureNanos?.toFloat(),
    // Dưới 1/8000 giây thì chẳng dùng tới, còn quá 4 giây thì không ai cầm tay nổi.
    range = range.first.coerceAtLeast(125_000).toFloat()..range.last.coerceAtMost(4_000_000_000).toFloat(),
    text = manual.exposureNanos?.let(::shutterText).orEmpty(),
    onChange = { nanos -> viewModel.setManual(manual.copy(exposureNanos = nanos?.toLong()?.coerceIn(range))) },
)

@Composable
private fun FocusRow(viewModel: CameraViewModel, manual: ManualControls, nearest: Float) {
    // -0,08 là tự động, 0 là vô cực, 1 là gần nhất. Bình phương để phần xa, hay dùng hơn, không bị dồn vào một góc.
    val diopters = manual.focusDiopters
    val at = diopters?.let { sqrt(it / nearest) } ?: -0.08f
    EditorSlider(
        label = stringResource(R.string.pro_focus),
        value = at,
        range = -0.08f..1f,
        rest = -0.08f,
        onChange = { to -> viewModel.setManual(manual.copy(focusDiopters = if (to < -0.04f) null else to.coerceAtLeast(0f).let { it * it * nearest })) },
        onDone = {},
        text = when {
            diopters == null -> stringResource(R.string.pro_auto)
            diopters < 0.05f -> "∞"
            else -> stringResource(R.string.meters, 1 / diopters)
        },
        labelWidth = 60.dp,
    )
}

/** Ví dụ 1/250 hoặc 2″. */
internal fun shutterText(nanos: Long): String {
    val seconds = nanos / 1e9
    return if (seconds < 0.4) "1/${(1 / seconds).roundToInt()}" else "${(seconds * 10).roundToInt() / 10.0}″".replace(".0″", "″")
}

@get:StringRes
private val WhiteBalance.label: Int
    get() = when (this) {
        WhiteBalance.AUTO -> R.string.pro_auto
        WhiteBalance.INCANDESCENT -> R.string.balance_incandescent
        WhiteBalance.FLUORESCENT -> R.string.balance_fluorescent
        WhiteBalance.DAYLIGHT -> R.string.balance_daylight
        WhiteBalance.CLOUDY -> R.string.balance_cloudy
    }
