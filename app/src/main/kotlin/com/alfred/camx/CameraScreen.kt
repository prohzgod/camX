package com.alfred.camx

import android.content.ActivityNotFoundException
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.OrientationEventListener
import androidx.camera.compose.CameraXViewfinder
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alfred.camx.camera.Lens

@Composable
fun CameraScreen(viewModel: CameraViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var attempt by remember { mutableIntStateOf(0) }
    var settingsOpen by remember { mutableStateOf(false) }

    LaunchedEffect(lifecycleOwner, state.lens, attempt) {
        viewModel.openCamera(lifecycleOwner, state.lens)
    }
    DeviceSensors(viewModel)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LocalAppTheme.current.body)
            .safeDrawingPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TopBar(state, viewModel, onOpenSettings = { settingsOpen = true })
        Box(Modifier.weight(1f, fill = false), contentAlignment = Alignment.Center) {
            Viewfinder(viewModel, state, Modifier.aspectRatio(3f / 4f).clipToBounds().background(Color.Black))
            state.error?.let { error ->
                ErrorMessage(
                    text = stringResource(error),
                    onRetry = if (state.ready) null else ({ attempt++ }),
                )
            }
        }
        GuidanceStrip(viewModel, state)
        CaptureBar(
            state = state,
            autoProgress = viewModel.autoProgress,
            onShutter = viewModel::onShutter,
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
    if (settingsOpen) QuickSettings(state, viewModel, onDismiss = { settingsOpen = false })
}

/** Khung hình và mọi lớp vẽ đè lên nó, từ dưới lên trên. */
@Composable
private fun Viewfinder(viewModel: CameraViewModel, state: CameraUiState, modifier: Modifier) {
    val surfaceRequest by viewModel.surfaceRequest.collectAsStateWithLifecycle()
    Box(modifier) {
        surfaceRequest?.let { request ->
            // Cử chỉ do ViewfinderGestures xử lý, để zoom và lấy nét đi qua cùng một nơi.
            CameraXViewfinder(
                surfaceRequest = request,
                modifier = Modifier.fillMaxSize(),
                isTapToFocusEnabled = false,
                isPinchToZoomEnabled = false,
            )
        }
        if (state.settings.grid) {
            ThirdsGrid(Modifier.fillMaxSize())
            LevelLine(viewModel.tilt, state.quarterTurn, Modifier.fillMaxSize())
        }
        if (state.settings.measurements) {
            SkeletonOverlay(
                pose = viewModel.pose,
                mirrored = state.lens == Lens.FRONT,
                onDrawn = viewModel::onPoseDrawn,
                modifier = Modifier.fillMaxSize(),
            )
        }
        ViewfinderGestures(viewModel, Modifier.fillMaxSize())
        FocusControls(viewModel, state.exposureRange, state.quarterTurn, Modifier.fillMaxSize())
        if (state.settings.measurements) {
            AnalysisPanel(viewModel.analysisStatus, Modifier.align(Alignment.TopStart))
        }
        GuidanceInFrame(viewModel, state, Modifier.fillMaxSize())
        if (state.ready) {
            ZoomButtons(
                viewModel = viewModel,
                range = state.zoomRange,
                quarterTurn = state.quarterTurn,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp),
            )
        }
        ShutterBlink(state.shots, Modifier.fillMaxSize())
    }
}

/** Khung hình tối đi một nhịp lúc cảm biến phơi sáng, để biết ảnh đã được chụp. */
@Composable
private fun ShutterBlink(shots: Int, modifier: Modifier) {
    val darkness = remember { Animatable(0f) }
    LaunchedEffect(shots) {
        if (shots == 0) return@LaunchedEffect
        darkness.snapTo(0.8f)
        darkness.animateTo(0f, tween(durationMillis = 180))
    }
    Box(modifier.drawBehind { if (darkness.value > 0f) drawRect(Color.Black, alpha = darkness.value) })
}

/** Theo dõi hướng cầm máy và trọng lực khi màn hình đang hiện. */
@Composable
private fun DeviceSensors(viewModel: CameraViewModel) {
    val context = LocalContext.current
    LifecycleStartEffect(viewModel) {
        val orientation = object : OrientationEventListener(context) {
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

        orientation.enable()
        if (sensor != null) sensors.registerListener(gravity, sensor, SensorManager.SENSOR_DELAY_UI)
        viewModel.onScreenStarted()
        onStopOrDispose {
            orientation.disable()
            sensors.unregisterListener(gravity)
            viewModel.onScreenStopped()
        }
    }
}

@Composable
private fun ErrorMessage(text: String, onRetry: (() -> Unit)?) {
    Column(
        modifier = Modifier
            .padding(24.dp)
            .background(FrameColors.Scrim, RoundedCornerShape(12.dp))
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
            TextButton(onClick = onRetry) {
                Text(stringResource(R.string.retry), color = LocalAppTheme.current.frameAccent)
            }
        }
    }
}
