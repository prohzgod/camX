package com.alfred.camx.editor

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alfred.camx.LocalAppTheme
import com.alfred.camx.R
import com.alfred.camx.imaging.Adjustment
import com.alfred.camx.modes.PortraitPanel

private val LIGHT = listOf(
    Adjustment.BRIGHTNESS,
    Adjustment.CONTRAST,
    Adjustment.HIGHLIGHTS,
    Adjustment.SHADOWS,
    Adjustment.WARMTH,
    Adjustment.TINT,
    Adjustment.SATURATION,
    Adjustment.VIBRANCE,
)
private val DETAIL = listOf(Adjustment.SHARPNESS, Adjustment.CLARITY, Adjustment.GRAIN, Adjustment.VIGNETTE)

/** Null là "Của tôi". */
private val GROUPS: List<LookGroup?> = LookGroup.entries + null

/** Mọi bảng cao bằng nhau, để ảnh không nhảy cỡ khi đổi thẻ. */
private val PANEL_HEIGHT = 190.dp

@Composable
internal fun EditorPanels(state: EditorState, viewModel: EditorViewModel, onPickPhoto: (Int) -> Unit) {
    if (state.tuning) {
        TunePanel(state, viewModel)
        return
    }
    // Nhớ ở đây chứ không ở từng bảng, để đổi qua lại giữa các thẻ không mất chỗ đang xem.
    var group by rememberSaveable { mutableStateOf<LookGroup?>(LookGroup.FUJI) }
    var light by rememberSaveable { mutableStateOf(LIGHT.first()) }
    var detail by rememberSaveable { mutableStateOf(DETAIL.first()) }
    Column(
        modifier = Modifier.fillMaxWidth().heightIn(min = PANEL_HEIGHT).padding(top = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when (state.tab) {
            EditorTab.LOOKS -> LooksPanel(state, viewModel, group, onGroup = { group = it })
            EditorTab.PORTRAIT -> {
                PortraitPanel(
                    look = state.edit.portrait,
                    onChange = { look -> viewModel.change { it.copy(portrait = look) } },
                    onDone = viewModel::commit,
                )
                if (state.nobody) Hint(stringResource(R.string.portrait_nobody))
            }
            EditorTab.LIGHT -> AdjustPanel(state, viewModel, LIGHT, light, onSelect = { light = it })
            EditorTab.DETAIL -> AdjustPanel(state, viewModel, DETAIL, detail, onSelect = { detail = it })
            EditorTab.CROP -> CropPanel(state, viewModel)
            EditorTab.COLLAGE -> CollagePanel(viewModel, onPickPhoto)
            EditorTab.STAMP -> StampPanel(state, viewModel)
        }
    }
    EditorTabs(state.tab, viewModel::selectTab)
}

/** @param group nhóm đang xem, null là "Của tôi". */
@Composable
private fun LooksPanel(state: EditorState, viewModel: EditorViewModel, group: LookGroup?, onGroup: (LookGroup?) -> Unit) {
    val thumbnails by viewModel.thumbnails.collectAsStateWithLifecycle()
    val importer = rememberLauncherForActivityResult(OpenDocument()) { uri -> if (uri != null) viewModel.importLook(uri) }
    val builtIn = BuiltInLook.entries.filter { it.group == group }
    val custom = if (group == null) state.customLooks else emptyList()
    val ids = builtIn.map { it.id } + custom.map { it.id }

    ChoicePills(
        options = GROUPS,
        selected = group,
        label = { stringResource(it?.label ?: R.string.looks_mine) },
        onSelect = onGroup,
    )
    val list = rememberLazyListState()
    LaunchedEffect(group) {
        val index = ids.indexOf(state.edit.lookId)
        // Ô đầu là ảnh gốc, nên chừa một ô phía trước bộ lọc đang chọn.
        list.scrollToItem(if (index > 0) index else 0)
    }
    LazyRow(
        state = list,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            LookThumbnail(
                image = thumbnails[EditorViewModel.NO_LOOK],
                label = stringResource(R.string.look_none),
                active = !state.hasLook,
                onClick = { viewModel.selectLook(null) },
            )
        }
        fun tap(id: String, tunable: Boolean) =
            if (tunable && state.edit.lookId == id) viewModel.setTuning(true) else viewModel.selectLook(id)
        items(builtIn, key = { it.id }) { look ->
            LookThumbnail(
                image = thumbnails[look.id],
                label = stringResource(look.label),
                active = state.edit.lookId == look.id,
                onClick = { tap(look.id, tunable = true) },
            )
        }
        items(custom, key = { it.id }) { look ->
            LookThumbnail(
                image = thumbnails[look.id],
                label = look.name,
                active = state.edit.lookId == look.id,
                onClick = { tap(look.id, tunable = look.base != null) },
            )
        }
        if (group == null) {
            item {
                LookThumbnail(null, stringResource(R.string.look_import), active = false, showAdd = true) {
                    // Không có kiểu MIME chung cho .cube, nên phải cho chọn mọi tệp.
                    importer.launch(arrayOf("*/*"))
                }
            }
        }
    }
    LookAmount(state, viewModel, group)
}

@Composable
private fun LookAmount(state: EditorState, viewModel: EditorViewModel, group: LookGroup?) {
    if (!state.hasLook) {
        Hint(stringResource(if (group == null && state.customLooks.isEmpty()) R.string.look_mine_empty else R.string.look_hint))
        return
    }
    val custom = state.customLook
    Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        EditorSlider(
            label = stringResource(R.string.look_amount),
            value = state.edit.lookAmount,
            range = 0f..1f,
            onChange = { value -> viewModel.change { it.copy(lookAmount = value) } },
            onDone = viewModel::commit,
            modifier = Modifier.weight(1f),
            rest = 1f,
            fillFrom = 0f,
            text = SliderText.percent(state.edit.lookAmount),
            labelWidth = 64.dp,
        )
        if (custom != null && custom.base == null) {
            Pill(stringResource(R.string.look_delete), { viewModel.deleteLook(custom) })
        } else {
            Pill(stringResource(R.string.look_customise), { viewModel.setTuning(true) })
        }
    }
}

@Composable
private fun LookThumbnail(
    image: ImageBitmap?,
    label: String,
    active: Boolean,
    showAdd: Boolean = false,
    onClick: () -> Unit,
) {
    val theme = LocalAppTheme.current
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .width(74.dp)
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { selected = active },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(74.dp)
                .then(if (active) Modifier.border(2.5.dp, theme.accent, shape) else Modifier)
                .padding(if (active) 4.dp else 0.dp)
                .clip(RoundedCornerShape(if (active) 10.dp else 14.dp))
                .background(theme.chip),
            contentAlignment = Alignment.Center,
        ) {
            if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (showAdd) Icon(painterResource(R.drawable.ic_add), contentDescription = null, tint = theme.onBody)
        }
        Text(
            text = label,
            color = if (active) theme.accent else theme.onBody,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AdjustPanel(
    state: EditorState,
    viewModel: EditorViewModel,
    options: List<Adjustment>,
    selected: Adjustment,
    onSelect: (Adjustment) -> Unit,
) {
    val theme = LocalAppTheme.current
    ScrollingRow {
        for (option in options) {
            val active = option == selected
            Column(
                modifier = Modifier
                    .widthIn(min = 80.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (active) theme.chip else theme.body)
                    .clickable(role = Role.Button) { onSelect(option) }
                    .semantics { this.selected = active }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = SliderText.signed(state.edit.adjustments[option]),
                    color = if (active) theme.accent else theme.onBody,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = stringResource(option.label),
                    color = if (active) theme.onBody else theme.quiet,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                )
            }
        }
    }
    EditorSlider(
        label = stringResource(selected.label),
        value = state.edit.adjustments[selected],
        range = selected.min..1f,
        onChange = { value -> viewModel.change { it.copy(adjustments = it.adjustments.with(selected, value)) } },
        onDone = viewModel::commit,
    )
    Hint(stringResource(R.string.adjust_hint))
}

@get:StringRes
private val Adjustment.label: Int
    get() = when (this) {
        Adjustment.BRIGHTNESS -> R.string.adjust_brightness
        Adjustment.CONTRAST -> R.string.adjust_contrast
        Adjustment.HIGHLIGHTS -> R.string.adjust_highlights
        Adjustment.SHADOWS -> R.string.adjust_shadows
        Adjustment.WARMTH -> R.string.adjust_warmth
        Adjustment.TINT -> R.string.adjust_tint
        Adjustment.SATURATION -> R.string.adjust_saturation
        Adjustment.VIBRANCE -> R.string.adjust_vibrance
        Adjustment.SHARPNESS -> R.string.adjust_sharpness
        Adjustment.CLARITY -> R.string.adjust_clarity
        Adjustment.GRAIN -> R.string.adjust_grain
        Adjustment.VIGNETTE -> R.string.adjust_vignette
    }

@Composable
private fun CropPanel(state: EditorState, viewModel: EditorViewModel) {
    val geometry = state.edit.geometry
    ChoicePills(
        options = CropRatio.entries,
        selected = state.ratio,
        label = { it.label ?: stringResource(it.labelId) },
        onSelect = viewModel::setRatio,
    )
    EditorSlider(
        label = stringResource(R.string.crop_tilt),
        value = geometry.angle,
        range = -45f..45f,
        onChange = { angle -> viewModel.change { it.copy(geometry = it.geometry.copy(angle = angle)) } },
        onDone = viewModel::commit,
        text = stringResource(R.string.one_decimal, geometry.angle) + "°",
    )
    ScrollingRow {
        Pill(stringResource(R.string.crop_turn_left), { viewModel.turn(right = false) })
        Pill(stringResource(R.string.crop_turn_right), { viewModel.turn(right = true) })
        Pill(
            text = stringResource(R.string.crop_flip_horizontal),
            onClick = { viewModel.edit { it.copy(geometry = it.geometry.flippedHorizontally()) } },
            active = geometry.flipHorizontal,
        )
        Pill(
            text = stringResource(R.string.crop_flip_vertical),
            onClick = { viewModel.edit { it.copy(geometry = it.geometry.flippedVertically()) } },
            active = geometry.flipVertical,
        )
    }
}

@Composable
private fun CollagePanel(viewModel: EditorViewModel, onPickPhoto: (Int) -> Unit) {
    val collage by viewModel.collage.collectAsStateWithLifecycle()
    ChoicePills(
        options = CollageLayout.entries,
        selected = collage.layout,
        label = { stringResource(it.label) },
        onSelect = { layout ->
            viewModel.changeCollage { it.copy(layout = layout, selected = it.selected.coerceAtMost(layout.cells.size - 1)) }
        },
    )
    val cell = collage.cells[collage.selected]
    EditorSlider(
        label = stringResource(R.string.collage_zoom),
        value = cell.zoom,
        range = Collage.ZOOMS,
        onChange = { zoom -> viewModel.changeCollage { it.withCell(it.selected) { cell -> cell.copy(zoom = zoom) } } },
        onDone = {},
        rest = 1f,
        text = stringResource(R.string.one_decimal, cell.zoom) + "×",
    )
    EditorSlider(
        label = stringResource(R.string.collage_gap),
        value = collage.gap,
        range = 0f..1f,
        onChange = { gap -> viewModel.changeCollage { it.copy(gap = gap) } },
        onDone = {},
        text = SliderText.percent(collage.gap),
    )
    EditorSlider(
        label = stringResource(R.string.collage_corner),
        value = collage.corner,
        range = 0f..1f,
        onChange = { corner -> viewModel.changeCollage { it.copy(corner = corner) } },
        onDone = {},
        text = SliderText.percent(collage.corner),
    )
    ScrollingRow {
        Pill(
            text = stringResource(R.string.collage_done),
            onClick = viewModel::finishCollage,
            look = PillLook.PRIMARY,
            enabled = collage.isFull,
        )
        Pill(stringResource(R.string.collage_change), { onPickPhoto(collage.selected) })
        for (paper in CollagePaper.entries) {
            Pill(
                text = stringResource(paper.label),
                onClick = { viewModel.changeCollage { it.copy(background = paper.color) } },
                active = collage.background == paper.color,
            )
        }
    }
}
