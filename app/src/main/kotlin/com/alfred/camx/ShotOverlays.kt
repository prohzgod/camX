package com.alfred.camx

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alfred.camx.camera.Lens
import com.alfred.camx.editor.Pill
import com.alfred.camx.editor.PillLook
import com.alfred.camx.modes.BoothState

/** Ảnh mẫu hoặc ảnh hôm trước, hiện mờ để canh theo. Camera trước thì lật như khung ngắm. */
@Composable
fun GhostImage(viewModel: CameraViewModel, mirrored: Boolean, modifier: Modifier) {
    val ghost by viewModel.ghost.collectAsStateWithLifecycle()
    val alpha by viewModel.ghostAlpha.collectAsStateWithLifecycle()
    val image = ghost ?: return
    Image(
        bitmap = image,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .alpha(alpha)
            .graphicsLayer { if (mirrored) scaleX = -1f },
    )
}

/** Câu nhắc dáng, đếm ngược và số tấm khi đang chụp photobooth. Chụp xong thì hiện tờ ảnh để xem lại. */
@Composable
fun BoothOverlay(viewModel: CameraViewModel, modifier: Modifier) {
    val booth by viewModel.boothState.collectAsStateWithLifecycle()
    when {
        booth.review != null -> BoothReview(viewModel, booth, modifier)
        booth.running -> BoothProgress(booth, modifier)
    }
}

@Composable
private fun BoothProgress(booth: BoothState, modifier: Modifier) {
    Box(modifier) {
        Text(
            text = stringResource(R.string.booth_shot_of, booth.index + 1, booth.total),
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
                .background(FrameColors.Scrim, CircleShape)
                .padding(horizontal = 14.dp, vertical = 6.dp),
        )
        if (booth.countdown > 0) {
            Text(
                text = booth.countdown.toString(),
                color = Color.White,
                fontSize = 120.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.Center),
            )
        }
        val line = if (booth.blinked) stringResource(R.string.booth_blinked) else booth.prompt
        if (line != null) {
            Text(
                text = line,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 24.dp, end = 24.dp, bottom = 72.dp)
                    .background(FrameColors.Scrim, RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun BoothReview(viewModel: CameraViewModel, booth: BoothState, modifier: Modifier) {
    val sheet = booth.review ?: return
    val theme = LocalAppTheme.current
    Column(
        modifier.background(theme.body.copy(alpha = 0.94f)).padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Image(
                bitmap = sheet,
                contentDescription = stringResource(R.string.booth_review),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .aspectRatio(sheet.width.toFloat() / sheet.height)
                    .pointerInput(sheet, booth.saving) {
                        if (booth.saving) return@pointerInput
                        detectTapGestures { tap ->
                            val cell = viewModel.boothCellAt(tap.x / size.width, tap.y / size.height)
                            if (cell != null) viewModel.retakeBooth(cell)
                        }
                    },
            )
        }
        Text(
            text = stringResource(if (booth.saving) R.string.booth_saving else R.string.booth_tap_to_retake),
            color = theme.onBody.copy(alpha = 0.8f),
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Pill(stringResource(R.string.booth_discard), viewModel::discardBooth, enabled = !booth.saving)
            Pill(stringResource(R.string.booth_save), viewModel::saveBooth, look = PillLook.PRIMARY, enabled = !booth.saving)
        }
    }
}

/**
 * Màn hình trắng sáng nhất làm đèn cho camera trước. Lúc chụp photobooth thì giữ sáng suốt cả lượt, để mỗi lần nháy
 * không phải đợi màn hình kịp sáng lên.
 */
@Composable
fun ScreenFlash(viewModel: CameraViewModel, state: CameraUiState) {
    val flash by viewModel.screenFlash.collectAsStateWithLifecycle()
    val booth by viewModel.boothState.collectAsStateWithLifecycle()
    val bright = flash || (booth.running && state.lens == Lens.FRONT && state.modes.booth.screenFlash)
    val activity = LocalActivity.current
    DisposableEffect(bright, activity) {
        val window = activity?.window
        if (!bright || window == null) return@DisposableEffect onDispose {}
        val before = window.attributes.screenBrightness
        window.attributes = window.attributes.apply { screenBrightness = 1f }
        onDispose { window.attributes = window.attributes.apply { screenBrightness = before } }
    }
    if (flash) Box(Modifier.fillMaxSize().background(Color.White))
}
