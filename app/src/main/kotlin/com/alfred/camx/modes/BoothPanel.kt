package com.alfred.camx.modes

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.alfred.camx.CameraUiState
import com.alfred.camx.CameraViewModel
import com.alfred.camx.LocalAppTheme
import com.alfred.camx.R
import com.alfred.camx.camera.Lens
import com.alfred.camx.effects.Prop
import com.alfred.camx.effects.Tone

private enum class BoothTab(@get:StringRes val label: Int) {
    FRAME(R.string.booth_tab_frame),
    PAPER(R.string.booth_tab_paper),
    BACKDROP(R.string.booth_tab_backdrop),
    PROPS(R.string.booth_tab_props),
    TONE(R.string.booth_tab_tone),
    MOTION(R.string.booth_tab_motion),
}

private val SECONDS = listOf(2, 3, 5)

/** Chữ dưới chân tờ ảnh, ngắn thôi cho vừa một dòng. */
private const val MAX_CAPTION = 40

@get:StringRes
internal val Prop.label: Int
    get() = when (this) {
        Prop.NONE -> R.string.prop_none
        Prop.ROUND_GLASSES -> R.string.prop_round_glasses
        Prop.HEART_GLASSES -> R.string.prop_heart_glasses
        Prop.PARTY_HAT -> R.string.prop_party_hat
        Prop.BUNNY_EARS -> R.string.prop_bunny_ears
        Prop.MUSTACHE -> R.string.prop_mustache
        Prop.CROWN -> R.string.prop_crown
        Prop.CHEEKS -> R.string.prop_cheeks
    }

@get:StringRes
internal val Tone.label: Int
    get() = when (this) {
        Tone.NONE -> R.string.tone_none
        Tone.MONO -> R.string.tone_mono
        Tone.FILM -> R.string.tone_film
    }

/** Bảng của chế độ photobooth. Đang chụp thì khóa lại, để mọi tấm trong một lượt giống nhau. */
@Composable
internal fun BoothPanel(viewModel: CameraViewModel, state: CameraUiState, modifier: Modifier) {
    var tab by rememberSaveable { mutableStateOf(BoothTab.FRAME) }
    val options = state.modes.booth
    val enabled = !state.capturing
    fun change(transform: (BoothOptions) -> BoothOptions) = viewModel.changeModes { it.copy(booth = transform(it.booth)) }
    // Màn hình thấp thì bảng cao hơn chỗ trống, nên cho cuộn dọc.
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        PanelRow {
            for (entry in BoothTab.entries) PanelTab(stringResource(entry.label), tab == entry) { tab = entry }
        }
        when (tab) {
            BoothTab.FRAME -> {
                PanelRow {
                    for (layout in BoothLayout.entries) {
                        PanelChip(stringResource(layout.label), options.layout == layout, { change { it.copy(layout = layout) } }, enabled)
                    }
                }
                PanelRow {
                    for (people in BoothPeople.entries) {
                        PanelChip(stringResource(people.label), options.people == people, { change { it.copy(people = people) } }, enabled)
                    }
                    for (trigger in BoothTrigger.entries) {
                        PanelChip(stringResource(trigger.label), options.trigger == trigger, { change { it.copy(trigger = trigger) } }, enabled)
                    }
                }
                PanelRow {
                    for (seconds in SECONDS) {
                        PanelChip(
                            text = stringResource(R.string.booth_seconds, seconds),
                            selected = options.seconds == seconds,
                            onClick = { change { it.copy(seconds = seconds) } },
                            enabled = enabled && options.trigger == BoothTrigger.TIMER,
                        )
                    }
                    if (state.lens == Lens.FRONT) {
                        PanelSwitch(stringResource(R.string.booth_screen_flash), options.screenFlash, enabled) { on ->
                            change { it.copy(screenFlash = on) }
                        }
                    }
                }
            }
            BoothTab.PAPER -> {
                PanelRow { Swatches(BoothOptions.PAPERS, options.paper) { color -> change { it.copy(paper = color) } } }
                PanelRow {
                    PanelSwitch(stringResource(R.string.booth_date), options.date, enabled) { on -> change { it.copy(date = on) } }
                    if (options.layout.isStrip) {
                        PanelSwitch(stringResource(R.string.booth_two_on_sheet), options.twoOnSheet, enabled) { on ->
                            change { it.copy(twoOnSheet = on) }
                        }
                    }
                }
                CaptionField(options.caption, enabled) { text -> change { it.copy(caption = text) } }
            }
            BoothTab.BACKDROP -> {
                PanelRow {
                    for (backdrop in BoothBackdrop.entries) {
                        PanelChip(stringResource(backdrop.label), options.backdrop == backdrop, { change { it.copy(backdrop = backdrop) } }, enabled)
                    }
                }
                if (options.backdrop != BoothBackdrop.NONE && options.backdrop != BoothBackdrop.BLUR) {
                    PanelRow { Swatches(BoothOptions.WALL_COLORS, options.wall) { color -> change { it.copy(wall = color) } } }
                }
            }
            BoothTab.PROPS -> PanelRow {
                for (prop in Prop.entries) {
                    PanelChip(stringResource(prop.label), options.prop == prop, { change { it.copy(prop = prop) } }, enabled)
                }
            }
            BoothTab.TONE -> PanelRow {
                for (tone in Tone.entries) {
                    PanelChip(stringResource(tone.label), options.tone == tone, { change { it.copy(tone = tone) } }, enabled)
                }
            }
            BoothTab.MOTION -> PanelRow {
                for (animation in BoothAnimation.entries) {
                    PanelChip(stringResource(animation.label), options.animation == animation, { change { it.copy(animation = animation) } }, enabled)
                }
            }
        }
    }
}

@Composable
private fun CaptionField(text: String, enabled: Boolean, onChange: (String) -> Unit) {
    val theme = LocalAppTheme.current
    OutlinedTextField(
        value = text,
        onValueChange = { onChange(it.replace('\n', ' ').take(MAX_CAPTION)) },
        enabled = enabled,
        singleLine = true,
        placeholder = { Text(stringResource(R.string.booth_caption_hint)) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = theme.onBody,
            unfocusedTextColor = theme.onBody,
            focusedBorderColor = theme.accent,
            unfocusedBorderColor = theme.onBody.copy(alpha = 0.4f),
            cursorColor = theme.accent,
            focusedPlaceholderColor = theme.onBody.copy(alpha = 0.5f),
            unfocusedPlaceholderColor = theme.onBody.copy(alpha = 0.5f),
        ),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    )
}
