package com.alfred.camx.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.alfred.camx.LocalAppTheme
import com.alfred.camx.R
import com.alfred.camx.imaging.CropRect
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** Lề quanh ảnh khi cắt, để ngón tay nắm được các góc sát mép màn hình. */
private val CROP_MARGIN = 26.dp

/** Vùng lớn nhất tỉ lệ [aspect] nằm giữa [stage]. */
private fun fit(stage: Size, aspect: Float, margin: Float = 0f): Rect {
    val room = Size((stage.width - 2 * margin).coerceAtLeast(1f), (stage.height - 2 * margin).coerceAtLeast(1f))
    val width = min(room.width, room.height * aspect)
    val height = width / aspect
    return Rect(Offset((stage.width - width) / 2, (stage.height - height) / 2), Size(width, height))
}

private val ImageBitmap.aspect: Float get() = width.toFloat() / height

@Composable
internal fun PhotoStage(preview: Preview, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.photo_preview)
    Canvas(modifier.semantics { contentDescription = label }) {
        val bounds = fit(size, preview.image.aspect, if (preview.wholeFrame) CROP_MARGIN.toPx() else 0f)
        drawImage(
            image = preview.image,
            dstOffset = IntOffset(bounds.left.roundToInt(), bounds.top.roundToInt()),
            dstSize = IntSize(bounds.width.roundToInt(), bounds.height.roundToInt()),
            filterQuality = FilterQuality.Medium,
        )
    }
}

/**
 * Khung cắt đè lên ảnh chưa cắt. Kéo góc hoặc cạnh để đổi cỡ, kéo bên trong để dời.
 *
 * @param lockedRatio xem [CropRatio.within]. Null là tự do.
 */
@Composable
internal fun CropOverlay(
    image: ImageBitmap,
    crop: CropRect,
    lockedRatio: () -> Float?,
    onChange: (CropRect) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentCrop by rememberUpdatedState(crop)
    val currentOnChange by rememberUpdatedState(onChange)
    val currentOnDone by rememberUpdatedState(onDone)
    val label = stringResource(R.string.crop_area)
    val accent = LocalAppTheme.current.frameAccent
    val aspect = image.aspect
    Canvas(
        modifier
            .semantics { contentDescription = label }
            .pointerInput(aspect) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val bounds = fit(Size(size.width.toFloat(), size.height.toFloat()), aspect, CROP_MARGIN.toPx())
                    val start = currentCrop
                    val area = start.on(bounds)
                    val handle = handleAt(down.position, area)
                    if (handle == null && !area.contains(down.position)) return@awaitEachGesture
                    down.consume()
                    // Tính theo quãng kéo từ đầu, để kéo quá mép rồi quay lại vẫn khớp ngón tay.
                    drag(down.id) { change ->
                        change.consume()
                        val dx = (change.position.x - down.position.x) / bounds.width
                        val dy = (change.position.y - down.position.y) / bounds.height
                        currentOnChange(
                            if (handle == null) start.moved(dx, dy) else start.resized(handle, dx, dy, lockedRatio()),
                        )
                    }
                    currentOnDone()
                }
            },
    ) {
        drawCrop(crop.on(fit(size, aspect, CROP_MARGIN.toPx())), accent)
    }
}

private fun CropRect.on(bounds: Rect): Rect = Rect(
    Offset(bounds.left + x * bounds.width, bounds.top + y * bounds.height),
    Size(width * bounds.width, height * bounds.height),
)

private fun CropHandle.on(area: Rect) = Offset(area.left + x * area.width, area.top + y * area.height)

/** Góc được ưu tiên hơn cạnh khi khung nhỏ và hai vùng chạm chồng lên nhau. */
private fun Density.handleAt(position: Offset, area: Rect): CropHandle? =
    CropHandle.entries.firstOrNull { handle ->
        val distance = handle.on(area) - position
        abs(distance.x) < 24.dp.toPx() && abs(distance.y) < 24.dp.toPx()
    }

private fun DrawScope.drawCrop(area: Rect, accent: Color) {
    val shade = Color.Black.copy(alpha = 0.6f)
    drawRect(shade, Offset.Zero, Size(size.width, area.top))
    drawRect(shade, Offset(0f, area.bottom), Size(size.width, size.height - area.bottom))
    drawRect(shade, Offset(0f, area.top), Size(area.left, area.height))
    drawRect(shade, Offset(area.right, area.top), Size(size.width - area.right, area.height))
    val line = Color.White.copy(alpha = 0.5f)
    for (third in 1..2) {
        val x = area.left + area.width * third / 3
        val y = area.top + area.height * third / 3
        drawLine(line, Offset(x, area.top), Offset(x, area.bottom), 1.dp.toPx())
        drawLine(line, Offset(area.left, y), Offset(area.right, y), 1.dp.toPx())
    }
    drawRect(Color.White, area.topLeft, area.size, style = Stroke(1.5.dp.toPx()))
    for (handle in CropHandle.entries) {
        val at = handle.on(area)
        val bar = when {
            handle.x == 0.5f -> Size(22.dp.toPx(), 6.dp.toPx())
            handle.y == 0.5f -> Size(6.dp.toPx(), 22.dp.toPx())
            else -> Size(16.dp.toPx(), 16.dp.toPx())
        }
        drawRoundRect(accent, at - Offset(bar.width / 2, bar.height / 2), bar, CornerRadius(8.dp.toPx()))
    }
}

/** @param onPickPhoto chạm vào ô trống. */
@Composable
internal fun CollageStage(
    collage: Collage,
    onChange: ((Collage) -> Collage) -> Unit,
    onPickPhoto: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val current by rememberUpdatedState(collage)
    val currentOnPickPhoto by rememberUpdatedState(onPickPhoto)
    val label = stringResource(R.string.collage_view)
    val accent = LocalAppTheme.current.frameAccent
    Canvas(
        modifier
            .semantics { contentDescription = label }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val stage = Size(size.width.toFloat(), size.height.toFloat())
                    val bounds = fit(stage, current.layout.aspect)
                    val local = down.position - bounds.topLeft
                    val index = current.cellBounds(bounds.width).indexOfFirst { it.contains(local.x, local.y) }
                    if (index < 0) return@awaitEachGesture
                    down.consume()
                    onChange { it.copy(selected = index) }
                    var last = down.position
                    val lifted = drag(down.id) { change ->
                        change.consume()
                        val moved = change.position - last
                        last = change.position
                        onChange { it.panned(index, moved.x, moved.y, bounds.width) }
                    }
                    val stayed = (last - down.position).getDistance() < viewConfiguration.touchSlop
                    if (lifted && stayed && current.cells[index].image == null) currentOnPickPhoto(index)
                }
            },
    ) {
        val bounds = fit(size, collage.layout.aspect)
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val saved = native.save()
            native.translate(bounds.left, bounds.top)
            collage.draw(native, bounds.width)
            native.restoreToCount(saved)
        }
        collage.cellBounds(bounds.width).forEachIndexed { index, cell ->
            val area = Rect(cell.left, cell.top, cell.right, cell.bottom).translate(bounds.topLeft)
            if (collage.cells[index].image == null) {
                val arm = 12.dp.toPx()
                val stroke = 2.5.dp.toPx()
                drawLine(Color.White, area.center - Offset(arm, 0f), area.center + Offset(arm, 0f), stroke)
                drawLine(Color.White, area.center - Offset(0f, arm), area.center + Offset(0f, arm), stroke)
            }
            if (index == collage.selected) drawRect(accent, area.topLeft, area.size, style = Stroke(2.5.dp.toPx()))
        }
    }
}
