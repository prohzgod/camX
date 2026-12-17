package com.alfred.camx.modes

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.alfred.camx.R
import com.alfred.camx.editor.EditorSlider
import com.alfred.camx.editor.SliderText
import com.alfred.camx.effects.Backdrop
import com.alfred.camx.effects.FaceShape
import com.alfred.camx.effects.Makeup
import com.alfred.camx.effects.MakeupStyle
import com.alfred.camx.effects.PortraitLight
import com.alfred.camx.effects.PortraitLook
import com.alfred.camx.effects.Skin
import com.alfred.camx.effects.Tint
import kotlin.math.pow

internal enum class PortraitTab(@get:StringRes val label: Int) {
    BACKDROP(R.string.portrait_backdrop),
    SKIN(R.string.portrait_skin),
    MAKEUP(R.string.portrait_makeup),
    LIGHT(R.string.portrait_light),
    SHAPE(R.string.portrait_shape),
}

private class SkinPart(@get:StringRes val label: Int, val read: (Skin) -> Float, val write: (Skin, Float) -> Skin)

private val SKIN_PARTS = listOf(
    SkinPart(R.string.skin_smooth, Skin::smooth) { skin, value -> skin.copy(smooth = value) },
    SkinPart(R.string.skin_bright, Skin::bright) { skin, value -> skin.copy(bright = value) },
    SkinPart(R.string.skin_even, Skin::even) { skin, value -> skin.copy(even = value) },
    SkinPart(R.string.skin_bags, Skin::bags) { skin, value -> skin.copy(bags = value) },
)

/** @param colors rỗng nếu phần này không chọn màu. */
private class MakeupPart(
    @get:StringRes val label: Int,
    val colors: List<Int>,
    val read: (Makeup) -> Tint,
    val write: (Makeup, Tint) -> Makeup,
)

private val MAKEUP_PARTS = listOf(
    MakeupPart(R.string.makeup_lips, Makeup.LIP_COLORS, Makeup::lips) { makeup, tint -> makeup.copy(lips = tint) },
    MakeupPart(R.string.makeup_blush, Makeup.BLUSH_COLORS, Makeup::blush) { makeup, tint -> makeup.copy(blush = tint) },
    MakeupPart(R.string.makeup_shadow, Makeup.SHADOW_COLORS, Makeup::shadow) { makeup, tint -> makeup.copy(shadow = tint) },
    MakeupPart(R.string.makeup_liner, emptyList(), { Tint(0, it.liner) }) { makeup, tint -> makeup.copy(liner = tint.amount) },
    MakeupPart(R.string.makeup_brows, emptyList(), { Tint(0, it.brows) }) { makeup, tint -> makeup.copy(brows = tint.amount) },
    MakeupPart(R.string.makeup_glow, emptyList(), { Tint(0, it.glow) }) { makeup, tint -> makeup.copy(glow = tint.amount) },
)

@get:StringRes
internal val MakeupStyle.label: Int
    get() = when (this) {
        MakeupStyle.NONE -> R.string.makeup_none
        MakeupStyle.NATURAL -> R.string.makeup_natural
        MakeupStyle.FRESH -> R.string.makeup_fresh
        MakeupStyle.PEACH -> R.string.makeup_peach
        MakeupStyle.CLASSIC -> R.string.makeup_classic
        MakeupStyle.SMOKY -> R.string.makeup_smoky
    }

@get:StringRes
private val Backdrop.label: Int
    get() = when (this) {
        Backdrop.NONE -> R.string.backdrop_none
        Backdrop.SOFT -> R.string.backdrop_soft
        Backdrop.DISC -> R.string.backdrop_disc
        Backdrop.SWIRL -> R.string.backdrop_swirl
        Backdrop.WALL -> R.string.backdrop_wall
    }

@get:StringRes
private val PortraitLight.label: Int
    get() = when (this) {
        PortraitLight.NATURAL -> R.string.light_natural
        PortraitLight.STAGE -> R.string.light_stage
        PortraitLight.RIM -> R.string.light_rim
        PortraitLight.SUNSET -> R.string.light_sunset
        PortraitLight.MONO -> R.string.light_mono
    }

/** Khẩu độ của một ống kính thật cho độ nhòe gần giống vậy, từ f/11 tới f/1,4. */
internal fun apertureOf(blur: Float): Float = 11f * (1.4f / 11f).pow(blur)

/**
 * Phông, da, trang điểm, ánh sáng và dáng mặt. Dùng chung cho chụp chân dung, quay video và màn hình chỉnh ảnh.
 *
 * @param onChange gọi liên tục khi đang kéo. @param onDone gọi một lần khi đã chọn xong.
 * @param leadingTab thẻ riêng của nơi gọi, đứng trước các thẻ ở đây, với nội dung là [leadingContent].
 */
@Composable
internal fun PortraitPanel(
    look: PortraitLook,
    onChange: (PortraitLook) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    leadingTab: String? = null,
    leadingContent: @Composable () -> Unit = {},
) {
    var tab by rememberSaveable { mutableStateOf(if (leadingTab == null) PortraitTab.BACKDROP else null) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        PanelRow {
            if (leadingTab != null) PanelTab(leadingTab, tab == null) { tab = null }
            for (item in PortraitTab.entries) PanelTab(stringResource(item.label), tab == item) { tab = item }
        }
        fun choose(next: PortraitLook) {
            onChange(next)
            onDone()
        }
        when (tab) {
            null -> leadingContent()
            PortraitTab.BACKDROP -> BackdropTab(look, onChange, onDone, ::choose)
            PortraitTab.SKIN -> SkinTab(look, onChange, onDone)
            PortraitTab.MAKEUP -> MakeupTab(look, onChange, onDone, ::choose)
            PortraitTab.LIGHT -> LightTab(look, onChange, onDone, ::choose)
            PortraitTab.SHAPE -> ShapeTab(look, onChange, onDone)
        }
    }
}

@Composable
private fun BackdropTab(look: PortraitLook, onChange: (PortraitLook) -> Unit, onDone: () -> Unit, choose: (PortraitLook) -> Unit) {
    PanelRow {
        for (item in Backdrop.entries) {
            PanelChip(stringResource(item.label), look.backdrop == item, { choose(look.copy(backdrop = item)) })
        }
    }
    when (look.backdrop) {
        Backdrop.NONE -> Unit
        Backdrop.WALL -> PanelRow(Modifier.padding(top = 4.dp)) {
            Swatches(PortraitLook.WALLS, look.wall) { choose(look.copy(wall = it)) }
        }
        else -> Amount(
            label = stringResource(R.string.portrait_aperture),
            value = look.blur,
            text = stringResource(R.string.f_number, apertureOf(look.blur)),
            onChange = { onChange(look.copy(blur = it)) },
            onDone = onDone,
        )
    }
}

@Composable
private fun SkinTab(look: PortraitLook, onChange: (PortraitLook) -> Unit, onDone: () -> Unit) {
    var chosen by rememberSaveable { mutableStateOf(0) }
    val part = SKIN_PARTS[chosen]
    PanelRow {
        SKIN_PARTS.forEachIndexed { index, item -> PanelChip(stringResource(item.label), index == chosen, { chosen = index }) }
    }
    Amount(stringResource(part.label), part.read(look.skin), { onChange(look.copy(skin = part.write(look.skin, it))) }, onDone)
}

@Composable
private fun MakeupTab(look: PortraitLook, onChange: (PortraitLook) -> Unit, onDone: () -> Unit, choose: (PortraitLook) -> Unit) {
    // -1 là chọn cả kiểu có sẵn.
    var chosen by rememberSaveable { mutableStateOf(-1) }
    PanelRow {
        PanelChip(stringResource(R.string.makeup_styles), chosen == -1, { chosen = -1 })
        MAKEUP_PARTS.forEachIndexed { index, item -> PanelChip(stringResource(item.label), index == chosen, { chosen = index }) }
    }
    if (chosen == -1) {
        PanelRow(Modifier.padding(top = 4.dp)) {
            for (style in MakeupStyle.entries) {
                PanelChip(stringResource(style.label), look.makeup == style.makeup, { choose(look.copy(makeup = style.makeup)) })
            }
        }
        return
    }
    val part = MAKEUP_PARTS[chosen]
    val tint = part.read(look.makeup)
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (part.colors.isNotEmpty()) {
            PanelRow(Modifier.width(176.dp)) {
                Swatches(part.colors, tint.color) { color ->
                    // Chọn màu khi đang để 0 thì chắc là muốn thấy màu đó.
                    val amount = if (tint.amount == 0f) 0.6f else tint.amount
                    choose(look.copy(makeup = part.write(look.makeup, Tint(color, amount))))
                }
            }
        }
        Amount(
            label = if (part.colors.isEmpty()) stringResource(part.label) else "",
            value = tint.amount,
            onChange = { onChange(look.copy(makeup = part.write(look.makeup, tint.copy(amount = it)))) },
            onDone = onDone,
            name = stringResource(part.label),
        )
    }
}

@Composable
private fun LightTab(look: PortraitLook, onChange: (PortraitLook) -> Unit, onDone: () -> Unit, choose: (PortraitLook) -> Unit) {
    PanelRow {
        for (item in PortraitLight.entries) {
            PanelChip(stringResource(item.label), look.light == item, { choose(look.copy(light = item)) })
        }
    }
    if (look.light != PortraitLight.NATURAL) {
        Amount(stringResource(R.string.portrait_strength), look.lightAmount, { onChange(look.copy(lightAmount = it)) }, onDone)
    }
}

@Composable
private fun ShapeTab(look: PortraitLook, onChange: (PortraitLook) -> Unit, onDone: () -> Unit) {
    fun change(shape: FaceShape) = onChange(look.copy(shape = shape))
    Amount(stringResource(R.string.shape_slim), look.shape.slim, { change(look.shape.copy(slim = it)) }, onDone)
    Amount(stringResource(R.string.shape_eyes), look.shape.eyes, { change(look.shape.copy(eyes = it)) }, onDone)
}

/** @param name tên cho trình đọc màn hình, khi [label] để trống vì chật chỗ. */
@Composable
private fun Amount(
    label: String,
    value: Float,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
    text: String = SliderText.percent(value),
    name: String = label,
) {
    EditorSlider(
        label = label,
        value = value,
        range = 0f..1f,
        onChange = onChange,
        onDone = onDone,
        text = text,
        labelWidth = if (label.isEmpty()) 0.dp else 76.dp,
        name = name,
    )
}
