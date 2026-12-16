package com.alfred.camx.editor

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alfred.camx.LocalAppTheme
import com.alfred.camx.R
import com.alfred.camx.imaging.LensFilter
import com.alfred.camx.imaging.LookTweaks
import com.alfred.camx.imaging.PhotoProcessor
import kotlin.math.roundToInt

private enum class TuneSection(@get:StringRes val label: Int) {
    TONE(R.string.tune_tone),
    TINT(R.string.tune_tint),
    BANDS(R.string.tune_bands),
    LENS(R.string.tune_lens),
    TEXTURE(R.string.tune_texture),
}

/** Tám dải màu, cùng thứ tự với [LookTweaks.hueShift]. */
private enum class ColorBand(@get:StringRes val label: Int, val swatch: Color) {
    RED(R.string.band_red, Color(0xFFE0453C)),
    ORANGE(R.string.band_orange, Color(0xFFE8833A)),
    YELLOW(R.string.band_yellow, Color(0xFFE6C335)),
    GREEN(R.string.band_green, Color(0xFF4FA852)),
    CYAN(R.string.band_cyan, Color(0xFF2FA9A6)),
    BLUE(R.string.band_blue, Color(0xFF3E7FD6)),
    PURPLE(R.string.band_purple, Color(0xFF8A62CF)),
    PINK(R.string.band_pink, Color(0xFFD9609F)),
}

private val HUES = Brush.horizontalGradient(
    listOf(
        Color(0xFFE0567A),
        Color(0xFFD9782C),
        Color(0xFFA99A1E),
        Color(0xFF3FA55A),
        Color(0xFF21A3A8),
        Color(0xFF4B8FE0),
        Color(0xFF9A78D8),
        Color(0xFFE0567A),
    ),
)

/** Bảng chỉnh công thức của bộ lọc đang chọn, thay chỗ các bảng khác khi mở. */
@Composable
internal fun TunePanel(state: EditorState, viewModel: EditorViewModel) {
    val custom = state.customLook
    val base = custom?.base ?: state.edit.lookId?.let(BuiltInLook::find) ?: return
    val monochrome = base.group == LookGroup.MONOCHROME
    val sections = TuneSection.entries - if (monochrome) TuneSection.BANDS else TuneSection.LENS
    var chosen by rememberSaveable { mutableStateOf(TuneSection.TONE) }
    val section = chosen.takeIf { it in sections } ?: TuneSection.TONE
    var naming by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.look_customise_title, custom?.name ?: stringResource(base.label)),
                color = LocalAppTheme.current.onBody,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { viewModel.setTuning(false) }) {
                Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close), tint = LocalAppTheme.current.onBody)
            }
        }
        ChoicePills(sections, section, label = { stringResource(it.label) }, onSelect = { chosen = it })
        // Chiều cao của mục dài nhất, để ảnh không nhảy cỡ khi đổi mục.
        Column(Modifier.heightIn(min = 188.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val tuner = Tuner(state.edit.tweaks, viewModel)
            when (section) {
                TuneSection.TONE -> ToneSliders(tuner, monochrome)
                TuneSection.TINT -> TintSliders(tuner)
                TuneSection.BANDS -> BandSliders(tuner)
                TuneSection.LENS -> LensChoice(tuner)
                TuneSection.TEXTURE -> TextureSliders(tuner, base)
            }
        }
        ScrollingRow {
            Pill(stringResource(R.string.look_save), { naming = true }, look = PillLook.PRIMARY)
            if (custom != null) Pill(stringResource(R.string.look_delete), { viewModel.deleteLook(custom) })
        }
    }
    if (naming) {
        NameDialog(
            defaultName = stringResource(R.string.look_default_name, state.customLooks.size + 1),
            onSave = {
                naming = false
                viewModel.saveLook(it)
            },
            onDismiss = { naming = false },
        )
    }
}

/** Giá trị hiện tại và cách ghi lại, để các thanh trượt bên dưới gọn hơn. */
private class Tuner(val tweaks: LookTweaks, private val viewModel: EditorViewModel) {
    fun change(transform: (LookTweaks) -> LookTweaks) = viewModel.change { it.copy(tweaks = transform(it.tweaks)) }

    fun commit() = viewModel.commit()
}

@Composable
private fun TuneSlider(
    @StringRes label: Int,
    value: Float,
    tuner: Tuner,
    range: ClosedFloatingPointRange<Float> = -1f..1f,
    rest: Float = 0f,
    text: String = SliderText.signed(value),
    track: Brush? = null,
    change: LookTweaks.(Float) -> LookTweaks,
) {
    EditorSlider(
        label = stringResource(label),
        value = value,
        range = range,
        onChange = { next -> tuner.change { it.change(next) } },
        onDone = tuner::commit,
        rest = rest,
        text = text,
        track = track,
    )
}

@Composable
private fun ToneSliders(tuner: Tuner, monochrome: Boolean) {
    val tweaks = tuner.tweaks
    TuneSlider(R.string.adjust_contrast, tweaks.contrast, tuner) { copy(contrast = it) }
    TuneSlider(R.string.tune_midtones, tweaks.midtones, tuner) { copy(midtones = it) }
    TuneSlider(R.string.tune_fade, tweaks.fade, tuner, range = 0f..1f) { copy(fade = it) }
    if (!monochrome) TuneSlider(R.string.adjust_saturation, tweaks.saturation, tuner) { copy(saturation = it) }
}

@Composable
private fun TintSliders(tuner: Tuner) {
    val tweaks = tuner.tweaks
    val defaults = LookTweaks()
    TuneSlider(R.string.tune_shadow_tint, tweaks.shadowTint, tuner, range = 0f..1f) { copy(shadowTint = it) }
    HueSlider(R.string.tune_shadow_hue, tweaks.shadowHue, defaults.shadowHue, tuner) { copy(shadowHue = it) }
    TuneSlider(R.string.tune_highlight_tint, tweaks.highlightTint, tuner, range = 0f..1f) { copy(highlightTint = it) }
    HueSlider(R.string.tune_highlight_hue, tweaks.highlightHue, defaults.highlightHue, tuner) { copy(highlightHue = it) }
}

@Composable
private fun HueSlider(@StringRes label: Int, value: Float, rest: Float, tuner: Tuner, change: LookTweaks.(Float) -> LookTweaks) {
    TuneSlider(
        label = label,
        value = value,
        tuner = tuner,
        range = 0f..360f,
        rest = rest,
        text = stringResource(R.string.degrees, value.roundToInt()),
        track = HUES,
        change = change,
    )
}

@Composable
private fun BandSliders(tuner: Tuner) {
    var band by rememberSaveable { mutableStateOf(ColorBand.ORANGE) }
    val theme = LocalAppTheme.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp).selectableGroup(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        for (option in ColorBand.entries) {
            val label = stringResource(option.label)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .selectable(option == band, role = Role.RadioButton) { band = option }
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(34.dp)
                        .border(2.dp, if (option == band) theme.onBody else Color.Transparent, CircleShape)
                        .padding(4.dp)
                        .background(option.swatch, CircleShape),
                )
            }
        }
    }
    val tweaks = tuner.tweaks
    val index = band.ordinal
    TuneSlider(R.string.tune_hue, tweaks.hueShift[index], tuner) { copy(hueShift = hueShift.replaced(index, it)) }
    TuneSlider(R.string.adjust_saturation, tweaks.hueSaturation[index], tuner) {
        copy(hueSaturation = hueSaturation.replaced(index, it))
    }
    TuneSlider(R.string.tune_lightness, tweaks.hueLightness[index], tuner) {
        copy(hueLightness = hueLightness.replaced(index, it))
    }
}

private fun List<Float>.replaced(index: Int, value: Float): List<Float> =
    mapIndexed { at, old -> if (at == index) value else old }

@Composable
private fun LensChoice(tuner: Tuner) {
    val lens = tuner.tweaks.lensFilter
    ChoicePills(
        options = LensFilter.entries,
        selected = lens,
        label = { stringResource(it.label) },
        onSelect = { choice ->
            tuner.change { it.copy(lensFilter = choice) }
            tuner.commit()
        },
    )
    Hint(stringResource(lens.note))
}

@get:StringRes
private val LensFilter.label: Int
    get() = when (this) {
        LensFilter.NONE -> R.string.lens_none
        LensFilter.YELLOW -> R.string.lens_yellow
        LensFilter.ORANGE -> R.string.lens_orange
        LensFilter.RED -> R.string.lens_red
        LensFilter.GREEN -> R.string.lens_green
    }

@get:StringRes
private val LensFilter.note: Int
    get() = when (this) {
        LensFilter.NONE -> R.string.lens_none_note
        LensFilter.YELLOW -> R.string.lens_yellow_note
        LensFilter.ORANGE -> R.string.lens_orange_note
        LensFilter.RED -> R.string.lens_red_note
        LensFilter.GREEN -> R.string.lens_green_note
    }

@Composable
private fun TextureSliders(tuner: Tuner, base: BuiltInLook) {
    val tweaks = tuner.tweaks
    // Chưa chỉnh thì hiện đúng lượng hạt có sẵn trong bộ lọc.
    val original = remember(base) { PhotoProcessor.lookTexture(base.id) }
    val grain = tweaks.grain ?: original.grain
    val grainSize = tweaks.grainSize ?: original.grainSize
    val halation = tweaks.halation ?: original.halation
    TuneSlider(R.string.tune_grain, grain, tuner, 0f..1f, original.grain, SliderText.percent(grain)) { copy(grain = it) }
    TuneSlider(
        label = R.string.tune_grain_size,
        value = grainSize,
        tuner = tuner,
        range = 0.6f..2.5f,
        rest = original.grainSize,
        text = stringResource(R.string.one_decimal, grainSize),
    ) { copy(grainSize = it) }
    TuneSlider(R.string.tune_halation, halation, tuner, 0f..1f, original.halation, SliderText.percent(halation)) {
        copy(halation = it)
    }
}

@Composable
private fun NameDialog(defaultName: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    fun save() = onSave(name.trim().ifEmpty { defaultName })
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.look_save)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(EditorViewModel.MAX_NAME_LENGTH) },
                label = { Text(stringResource(R.string.look_name)) },
                placeholder = { Text(defaultName) },
                singleLine = true,
                keyboardActions = KeyboardActions(onDone = { save() }),
            )
        },
        confirmButton = { TextButton({ save() }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.close)) } },
    )
}
