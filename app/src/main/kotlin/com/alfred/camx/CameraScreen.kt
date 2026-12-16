package com.alfred.camx

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.util.Log
import android.util.Size
import android.view.OrientationEventListener
import androidx.camera.compose.CameraXViewfinder
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alfred.camx.camera.Lens
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun CameraScreen(viewModel: CameraViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val surfaceRequest by viewModel.surfaceRequest.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var attempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(lifecycleOwner, state.lens, attempt) {
        viewModel.openCamera(lifecycleOwner, state.lens)
    }
    LifecycleStartEffect(viewModel) {
        val listener = object : OrientationEventListener(context) {
            override fun onOrientationChanged(orientation: Int) = viewModel.onDeviceOrientation(orientation)
        }
        val sensors = context.getSystemService(SensorManager::class.java)
        val gravity = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) =
                viewModel.onGravity(event.values[0], event.values[1], event.values[2])

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        // Máy rẻ có thể thiếu cảm biến trọng lực; gia tốc kế cho cùng kết quả khi giữ máy yên.
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        listener.enable()
        if (sensor != null) sensors.registerListener(gravity, sensor, SensorManager.SENSOR_DELAY_UI)
        viewModel.startGuidance()
        onStopOrDispose {
            listener.disable()
            sensors.unregisterListener(gravity)
            viewModel.stopGuidance()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .safeDrawingPadding(),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            surfaceRequest?.let { request ->
                Box(Modifier.aspectRatio(3f / 4f)) {
                    CameraXViewfinder(surfaceRequest = request, modifier = Modifier.fillMaxSize())
                    if (state.skeletonOn) {
                        SkeletonOverlay(
                            pose = viewModel.pose,
                            mirrored = state.lens == Lens.FRONT,
                            onDrawn = viewModel::onPoseDrawn,
                            modifier = Modifier.fillMaxSize(),
                        )
                        AnalysisPanel(viewModel.analysisStatus, Modifier.align(Alignment.TopStart))
                    }
                    GuidanceBanner(
                        guidance = viewModel.guidance,
                        quarterTurn = state.quarterTurn,
                        modifier = Modifier.fillMaxSize(),
                    )
                    SkeletonToggle(
                        checked = state.skeletonOn,
                        onToggle = viewModel::toggleSkeleton,
                        modifier = Modifier.align(Alignment.TopEnd),
                    )
                }
            }
            state.error?.let { error ->
                ErrorMessage(
                    text = stringResource(error),
                    onRetry = if (state.ready) null else ({ attempt++ }),
                    modifier = Modifier.align(if (state.ready) Alignment.BottomCenter else Alignment.Center),
                )
            }
        }
        Controls(
            state = state,
            onTakePhoto = viewModel::takePhoto,
            onSwitchLens = viewModel::switchLens,
            onOpenPhoto = { uri ->
                val intent = Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "image/jpeg")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                try {
                    context.startActivity(intent)
                } catch (_: ActivityNotFoundException) {
                    viewModel.onNoPhotoViewer()
                }
            },
        )
    }
}

@Composable
private fun ErrorMessage(text: String, onRetry: (() -> Unit)?, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .padding(24.dp)
            .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = text,
            color = Color.White,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        if (onRetry != null) {
            TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        }
    }
}

@Composable
private fun Controls(
    state: CameraUiState,
    onTakePhoto: () -> Unit,
    onSwitchLens: () -> Unit,
    onOpenPhoto: (Uri) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(56.dp)) {
            state.lastPhoto?.let { uri -> LastPhoto(uri = uri, onClick = { onOpenPhoto(uri) }) }
        }
        ShutterButton(enabled = state.ready && !state.capturing, onClick = onTakePhoto)
        Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
            if (state.lenses.size > 1) {
                IconButton(onClick = onSwitchLens, enabled = !state.capturing) {
                    Icon(
                        painter = painterResource(R.drawable.ic_switch_camera),
                        contentDescription = stringResource(R.string.switch_camera),
                        tint = Color.White,
                    )
                }
            }
        }
    }
}

@Composable
private fun ShutterButton(enabled: Boolean, onClick: () -> Unit) {
    val label = stringResource(R.string.take_photo)
    Box(
        modifier = Modifier
            .size(76.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .border(4.dp, Color.White, CircleShape)
            .padding(8.dp)
            .clip(CircleShape)
            .background(Color.White)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
    )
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
                .clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClick = onClick),
        )
    }
}

private const val THUMBNAIL_PIXELS = 256
