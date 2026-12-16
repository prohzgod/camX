package com.alfred.camx.editor

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.alfred.camx.LocationSource
import com.alfred.camx.R
import com.alfred.camx.stamp.DateStyle
import com.alfred.camx.stamp.ShotInfo
import com.alfred.camx.stamp.Stamp
import com.alfred.camx.stamp.StampAlign
import com.alfred.camx.stamp.StampField
import com.alfred.camx.stamp.StampPaper
import com.alfred.camx.stamp.StampStyle
import com.alfred.camx.stamp.parseAngle
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val MAX_TEXT_LENGTH = 60

@Composable
internal fun StampPanel(state: EditorState, viewModel: EditorViewModel) {
    val stamp = state.edit.stamp
    var editing by rememberSaveable { mutableStateOf(false) }
    ChoicePills(
        options = StampStyle.entries,
        selected = stamp.style,
        label = { stringResource(it.label) },
        onSelect = { style -> viewModel.edit { it.copy(stamp = it.stamp.copy(style = style)) } },
    )
    if (stamp.style == StampStyle.NONE) {
        Hint(stringResource(R.string.stamp_hint))
        return
    }
    val filmDate = stamp.style == StampStyle.FILM_DATE
    val fields = if (filmDate) listOf(StampField.DATE, StampField.TIME) else StampField.entries
    ScrollingRow {
        for (field in fields) {
            val on = field in stamp.fields
            Pill(
                text = stringResource(field.label),
                onClick = {
                    viewModel.toggleField(field)
                    // Bật một mục còn trống thì mở luôn chỗ nhập, nếu không sẽ tưởng nút bị hỏng.
                    if (!on && !state.edit.info.has(field)) editing = true
                },
                active = on,
            )
        }
    }
    ScrollingRow {
        Pill(stringResource(R.string.stamp_edit), { editing = true }, look = PillLook.PRIMARY)
        when (stamp.style) {
            StampStyle.OVERLAY -> for (align in StampAlign.entries) {
                val select = { viewModel.edit { it.copy(stamp = it.stamp.copy(align = align)) } }
                Pill(stringResource(align.label), select, active = stamp.align == align)
            }
            StampStyle.STRIP, StampStyle.FRAME, StampStyle.INSTANT -> for (paper in StampPaper.entries) {
                val select = { viewModel.edit { it.copy(stamp = it.stamp.copy(paper = paper)) } }
                Pill(stringResource(paper.label), select, active = stamp.paper == paper)
            }
            StampStyle.FILM_DATE, StampStyle.NONE -> Unit
        }
    }
    val hint = when {
        filmDate -> R.string.stamp_film_hint
        stamp.showsLocation -> R.string.stamp_location_warning
        else -> R.string.stamp_info_hint
    }
    Hint(stringResource(hint))
    if (editing) {
        StampSheet(state, viewModel) {
            editing = false
            viewModel.commit()
        }
    }
}

/** Nội dung của dấu. Mỗi thay đổi hiện ngay trên ảnh, đóng lại mới ghi thành một bước hoàn tác. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StampSheet(state: EditorState, viewModel: EditorViewModel, onDismiss: () -> Unit) {
    val stamp = state.edit.stamp
    val info = state.edit.info
    val filmDate = stamp.style == StampStyle.FILM_DATE
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.stamp_details), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                Pill(stringResource(R.string.done), onDismiss, look = PillLook.PRIMARY)
            }
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!filmDate) {
                    WordsField(StampField.TEXT, info.text, R.string.stamp_text_hint, viewModel) { copy(text = it) }
                    WordsField(StampField.PLACE, info.place, R.string.stamp_place_hint, viewModel) { copy(place = it) }
                }
                MomentButtons(info, stamp, viewModel)
                if (!filmDate) CoordinateFields(info, state.message, viewModel)
            }
            if (!filmDate) {
                ChoicePills(
                    options = DateStyle.entries,
                    selected = stamp.dateStyle,
                    label = { it.format(info.date ?: LocalDate.now()) },
                    onSelect = { style -> viewModel.changeStamp { it.copy(dateStyle = style) } },
                )
            }
            EditorSlider(
                label = stringResource(R.string.stamp_size),
                value = stamp.size,
                range = Stamp.SIZES,
                onChange = { size -> viewModel.changeStamp { it.copy(size = size) } },
                onDone = {},
                rest = 1f,
                text = SliderText.percent(stamp.size),
            )
            if (filmDate || stamp.style == StampStyle.OVERLAY) {
                EditorSlider(
                    label = stringResource(R.string.stamp_opacity),
                    value = stamp.opacity,
                    range = Stamp.OPACITIES,
                    onChange = { opacity -> viewModel.changeStamp { it.copy(opacity = opacity) } },
                    onDone = {},
                    rest = 1f,
                    fillFrom = Stamp.OPACITIES.start,
                    text = SliderText.percent(stamp.opacity),
                )
            }
        }
    }
}

/** Gõ chữ vào thì mục đó tự bật. */
@Composable
private fun WordsField(
    field: StampField,
    value: String,
    hint: Int,
    viewModel: EditorViewModel,
    change: ShotInfo.(String) -> ShotInfo,
) {
    // Giữ chữ đang gõ ở đây: đi vòng qua StateFlow sẽ làm bộ gõ tiếng Việt nhảy con trỏ.
    var text by remember { mutableStateOf(value) }
    OutlinedTextField(
        value = text,
        onValueChange = { typed ->
            text = typed.take(MAX_TEXT_LENGTH)
            viewModel.changeInfo { it.change(text) }
            if (text.isNotBlank()) viewModel.changeStamp { it.copy(fields = it.fields + field) }
        },
        label = { Text(stringResource(field.label)) },
        placeholder = { Text(stringResource(hint)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun MomentButtons(info: ShotInfo, stamp: Stamp, viewModel: EditorViewModel) {
    val context = LocalContext.current
    val date = info.date
    val time = info.time
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(
            onClick = {
                val shown = date ?: LocalDate.now()
                DatePickerDialog(
                    context,
                    { _, year, month, day ->
                        viewModel.changeInfo { it.copy(date = LocalDate.of(year, month + 1, day)) }
                        viewModel.changeStamp { it.copy(fields = it.fields + StampField.DATE) }
                    },
                    shown.year,
                    shown.monthValue - 1,
                    shown.dayOfMonth,
                ).show()
            },
            modifier = Modifier.weight(1f),
        ) {
            Text(date?.let(stamp.dateStyle::format) ?: stringResource(StampField.DATE.label))
        }
        OutlinedButton(
            onClick = {
                val shown = time ?: LocalTime.now()
                TimePickerDialog(
                    context,
                    { _, hour, minute ->
                        viewModel.changeInfo { it.copy(time = LocalTime.of(hour, minute)) }
                        viewModel.changeStamp { it.copy(fields = it.fields + StampField.TIME) }
                    },
                    shown.hour,
                    shown.minute,
                    true,
                ).show()
            },
            modifier = Modifier.weight(1f),
        ) {
            Text(time?.format(CLOCK) ?: stringResource(StampField.TIME.label))
        }
    }
}

private val CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

@Composable
private fun CoordinateFields(info: ShotInfo, message: EditorMessage?, viewModel: EditorViewModel) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(RequestMultiplePermissions()) { results ->
        if (true in results.values) viewModel.useCurrentLocation() else viewModel.onLocationDenied()
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        AngleField(R.string.stamp_latitude, info.latitude, limit = 90.0, Modifier.weight(1f)) { angle ->
            viewModel.changeInfo { it.copy(latitude = angle) }
        }
        AngleField(R.string.stamp_longitude, info.longitude, limit = 180.0, Modifier.weight(1f)) { angle ->
            viewModel.changeInfo { it.copy(longitude = angle) }
        }
    }
    OutlinedButton(
        onClick = {
            if (LocationSource(context).isAllowed()) {
                viewModel.useCurrentLocation()
            } else {
                launcher.launch(LocationSource.PERMISSIONS)
            }
        },
    ) {
        Text(stringResource(R.string.stamp_use_location))
    }
    // Bảng này che mất thông báo trên ảnh, nên lỗi định vị hiện lại ở đây.
    if (message != null) Text(messageText(message), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun AngleField(label: Int, value: Double?, limit: Double, modifier: Modifier, onChange: (Double?) -> Unit) {
    var text by remember { mutableStateOf(value?.let(::formatAngleInput).orEmpty()) }
    // Vị trí vừa lấy từ máy thì điền vào ô, còn số người dùng đang gõ thì để yên.
    LaunchedEffect(value) {
        if (value != null && parseAngle(text, limit) != value) text = formatAngleInput(value)
    }
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            onChange(parseAngle(it, limit))
        },
        label = { Text(stringResource(label)) },
        isError = text.isNotBlank() && parseAngle(text, limit) == null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
        modifier = modifier,
    )
}

private fun formatAngleInput(value: Double): String = String.format(Locale.ROOT, "%.5f", value)
