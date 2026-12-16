package com.alfred.camx

import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import android.util.Size
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

private const val THUMBNAIL_PIXELS = 256

/** Hàng dưới cùng: ảnh vừa chụp, nút chụp, đổi camera. */
@Composable
fun CaptureBar(
    state: CameraUiState,
    autoProgress: StateFlow<Float>,
    onShutter: () -> Unit,
    onSwitchLens: () -> Unit,
    onOpenPhoto: (Uri) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(56.dp).upright(state.quarterTurn)) {
            state.lastPhoto?.let { uri -> LastPhoto(uri = uri, onClick = { onOpenPhoto(uri) }) }
        }
        ShutterButton(state, autoProgress, onShutter)
        Box(Modifier.size(56.dp)) {
            if (state.lenses.size > 1) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(Palette.Chip)
                        .clickable(enabled = !state.capturing, role = Role.Button, onClick = onSwitchLens),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_switch_camera),
                        contentDescription = stringResource(R.string.switch_camera),
                        tint = Color.White,
                        modifier = Modifier.size(26.dp).upright(state.quarterTurn),
                    )
                }
            }
        }
    }
}

@Composable
private fun ShutterButton(state: CameraUiState, autoProgress: StateFlow<Float>, onClick: () -> Unit) {
    val enabled = state.ready && !state.capturing
    val label = stringResource(if (state.countdown > 0) R.string.cancel_timer else R.string.take_photo)
    Box(contentAlignment = Alignment.Center) {
        if (state.autoShutter) AutoShutterRing(autoProgress, Modifier.size(100.dp))
        Box(
            modifier = Modifier
                .size(84.dp)
                .alpha(if (enabled) 1f else 0.4f)
                .border(4.dp, Color.White, CircleShape)
                .padding(11.dp)
                .clip(CircleShape)
                .background(Color.White)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            if (state.countdown > 0) {
                Text(
                    text = state.countdown.toString(),
                    color = Color(0xFF111111),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.upright(state.quarterTurn),
                )
            }
        }
    }
}

/** Vòng tiến độ tự chụp. Chỉ đọc tiến độ lúc vẽ. */
@Composable
private fun AutoShutterRing(autoProgress: StateFlow<Float>, modifier: Modifier) {
    val progress by autoProgress.collectAsStateWithLifecycle()
    Canvas(modifier.padding(3.dp)) {
        drawCircle(Color(0xFF3A3A3A), style = Stroke(4.dp.toPx()), radius = size.minDimension / 2)
        drawArc(
            color = Palette.Good,
            startAngle = -90f,
            sweepAngle = 360 * progress,
            useCenter = false,
            style = Stroke(5.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}

@Composable
private fun LastPhoto(uri: Uri, onClick: () -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val thumbnail by produceState<Bitmap?>(initialValue = null, uri) {
        value = withContext(Dispatchers.IO) {
            try {
                resolver.loadThumbnail(uri, Size(THUMBNAIL_PIXELS, THUMBNAIL_PIXELS), null)
            } catch (e: IOException) {
                Log.w("CamX", "Cannot load thumbnail", e)
                null
            }
        }
    }
    thumbnail?.let { bitmap ->
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = stringResource(R.string.open_last_photo),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .border(2.dp, Color.White, RoundedCornerShape(14.dp))
                .clip(RoundedCornerShape(14.dp))
                .clickable(role = Role.Button, onClick = onClick),
        )
    }
}
