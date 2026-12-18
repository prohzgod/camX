package com.alfred.camx

import android.content.Context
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alfred.camx.camera.Lens
import com.alfred.camx.editor.EditorActivity
import com.alfred.camx.guidance.GROUP_SIZE
import com.alfred.camx.modes.CaptureMode
import com.alfred.camx.modes.Creative
import com.alfred.camx.modes.HistogramView
import com.alfred.camx.modes.ModePanel
import com.alfred.camx.modes.ModeStrip
import com.alfred.camx.modes.ProcessingBadge
import com.alfred.camx.modes.RecordingBadge
import com.alfred.camx.modes.RecordingState
import com.alfred.camx.pose.LocalBodyShape
import com.alfred.camx.pose.PoseGallery
import com.alfred.camx.pose.PoseGuide
import com.alfred.camx.pose.PosePicker
import com.alfred.camx.pose.PoseToggle

private val TOP_BAR_HEIGHT = 52.dp
private val CAPTURE_BAR_HEIGHT = 92.dp
private val MODE_STRIP_HEIGHT = 34.dp

/** Ba hàng của bảng chế độ: thẻ, lựa chọn, thanh trượt. */
private val PANEL_HEIGHT = 126.dp
private val ZOOM_ROW_HEIGHT = 52.dp

/** Vừa đủ hai dòng chữ nhỏ. */
private val STRIP_MIN_HEIGHT = 44.dp

@Composable
fun CameraScreen(viewModel: CameraViewModel) {
    val shape by viewModel.bodyShape.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalBodyShape provides shape) {
        Box(Modifier.fillMaxSize()) {
            CameraContent(viewModel)
            ScreenFlash(viewModel, state)
        }
    }
}

@Composable
private fun CameraContent(viewModel: CameraViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var attempt by remember { mutableIntStateOf(0) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var galleryOpen by rememberSaveable { mutableStateOf(false) }

    val plan = state.plan
    LaunchedEffect(lifecycleOwner, plan, attempt) { viewModel.openCamera(lifecycleOwner, plan) }
    val recording by viewModel.recording.collectAsStateWithLifecycle()
    val boothState by viewModel.boothState.collectAsStateWithLifecycle()
    val boothReview = boothState.review != null
    DeviceSensors(viewModel)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(LocalAppTheme.current.body)
            .safeDrawingPadding(),
    ) {
        // Chia chỗ theo số đo cố định, để nút chụp không xê dịch khi câu gợi ý dài ngắn khác nhau.
        val room = maxHeight - TOP_BAR_HEIGHT - MODE_STRIP_HEIGHT - CAPTURE_BAR_HEIGHT
        val films = state.modes.films
        val plain = state.modes.mode == CaptureMode.PHOTO
        // Khung quay video cao hơn khung ảnh, nên bảng của nó nằm đè lên hình. Các chế độ khác có chỗ bên dưới.
        val panelBelow = !plain && !films
        val ratio = if (films) 9f / 16f else 3f / 4f
        val kept = when {
            films -> 0.dp
            panelBelow -> PANEL_HEIGHT
            else -> STRIP_MIN_HEIGHT
        }
        val frameHeight = minOf(maxWidth / ratio, room - kept)
        // Nút zoom nằm dưới khung hình để không che chân người. Màn hình ngắn thì đành để bên trong.
        val zoomBelow = plain && room - frameHeight >= STRIP_MIN_HEIGHT + ZOOM_ROW_HEIGHT
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            TopBar(state, viewModel, onOpenSettings = { settingsOpen = true }, Modifier.height(TOP_BAR_HEIGHT))
            Box(Modifier.height(frameHeight).aspectRatio(ratio), contentAlignment = Alignment.Center) {
                Viewfinder(
                    viewModel = viewModel,
                    state = state,
                    recording = recording,
                    zoomInside = !zoomBelow,
                    onBrowsePoses = { galleryOpen = true },
                    modifier = Modifier.fillMaxSize().clipToBounds().background(Color.Black),
                )
                state.error?.let { error ->
                    ErrorMessage(
                        text = stringResource(error),
                        onRetry = if (state.ready) null else ({ attempt++ }),
                    )
                }
            }
            if (zoomBelow) {
                Box(Modifier.fillMaxWidth().height(ZOOM_ROW_HEIGHT), contentAlignment = Alignment.BottomCenter) {
                    if (state.ready) {
                        ZoomButtons(viewModel, state.zoomRange, state.quarterTurn, onFrame = false)
                        PoseToggle(
                            enabled = state.settings.poses,
                            onFrame = false,
                            onChange = { on -> viewModel.updateSettings { it.copy(poses = on) } },
                            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 3.dp),
                        )
                    }
                }
            }
            when {
                panelBelow -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { ModePanel(viewModel, state) }
                films -> Spacer(Modifier.weight(1f))
                else -> GuidanceStrip(viewModel, state, Modifier.weight(1f))
            }
            Box(Modifier.height(MODE_STRIP_HEIGHT)) {
                if (recording == null) {
                    ModeStrip(
                        selected = state.modes.mode,
                        enabled = !state.stacking && !state.capturing && !boothReview,
                        onSelect = { mode -> viewModel.changeModes { it.copy(mode = mode) } },
                    )
                }
            }
            CaptureBar(
                state = state,
                recording = recording,
                burst = viewModel.burst,
                autoProgress = viewModel.autoProgress,
                poseChoice = viewModel.poseChoice,
                poseProgress = viewModel.poseProgress,
                onShutter = viewModel::onShutter,
                onSwitchLens = viewModel::switchLens,
                onPause = viewModel::toggleRecordingPause,
                onMute = viewModel::toggleRecordingMute,
                onOpenLast = { context.startActivity(openIntent(context, state)) },
                modifier = Modifier.height(CAPTURE_BAR_HEIGHT),
            )
        }
    }
    if (settingsOpen) QuickSettings(state, viewModel, onDismiss = { settingsOpen = false })
    if (galleryOpen) Poses(viewModel, state, onDismiss = { galleryOpen = false })
}

/** Ảnh thì mở ra chỉnh, video thì để app xem video của máy lo. */
private fun openIntent(context: Context, state: CameraUiState): Intent {
    if (!state.lastIsVideo) return Intent(context, EditorActivity::class.java).setData(state.lastPhoto)
    val view = Intent(Intent.ACTION_VIEW).setDataAndType(state.lastPhoto, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // Bảng chọn app của hệ thống luôn mở được, kể cả khi máy không có app nào xem được video.
    return Intent.createChooser(view, null)
}

@Composable
private fun Poses(viewModel: CameraViewModel, state: CameraUiState, onDismiss: () -> Unit) {
    val library by viewModel.poseLibrary.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val choice by viewModel.poseChoice.collectAsStateWithLifecycle()
    PoseGallery(
        library = library,
        favorites = favorites,
        pickedId = choice.picked?.id,
        mirrored = state.lens == Lens.FRONT,
        onPick = { pose ->
            viewModel.pickPose(pose)
            onDismiss()
        },
        onFavorite = viewModel::setFavorite,
        onDismiss = onDismiss,
    )
}

/** Khung hình và mọi lớp vẽ đè lên nó, từ dưới lên trên. */
@Composable
private fun Viewfinder(
    viewModel: CameraViewModel,
    state: CameraUiState,
    recording: RecordingState?,
    zoomInside: Boolean,
    onBrowsePoses: () -> Unit,
    modifier: Modifier,
) {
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
        GhostImage(viewModel, mirrored = state.lens == Lens.FRONT, Modifier.fillMaxSize())
        if (state.settings.grid) {
            ThirdsGrid(Modifier.fillMaxSize())
            LevelLine(viewModel.tilt, state.quarterTurn, Modifier.fillMaxSize())
        }
        Scenery(viewModel, Modifier.fillMaxSize())
        PickedPose(viewModel, state, Modifier.fillMaxSize())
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
            AnalysisPanel(viewModel.analysisStatus, viewModel.sceneMillis, Modifier.align(Alignment.TopStart))
        }
        if (state.modes.guides) {
            // Chế độ có bảng riêng chiếm mất dải chữ bên dưới, nên câu gợi ý vào trong khung.
            val inside = state.modes.mode != CaptureMode.PHOTO
            GuidanceInFrame(viewModel, state, always = inside, Modifier.fillMaxSize().padding(bottom = if (inside) 56.dp else 0.dp))
        }
        FrameBottom(viewModel, state, recording, zoomInside, Modifier.align(Alignment.BottomCenter))
        FrameTop(viewModel, state, recording, Modifier.align(Alignment.TopCenter).padding(top = 10.dp))
        if (state.modes.mode == CaptureMode.PRO && state.modes.pro.histogram) {
            HistogramView(
                viewModel.histogram,
                Modifier.align(if (state.settings.measurements) Alignment.CenterStart else Alignment.TopStart).padding(8.dp),
            )
        }
        SceneChoice(
            viewModel = viewModel,
            quarterTurn = state.quarterTurn,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 8.dp, end = 80.dp, bottom = if (zoomInside) 66.dp else 8.dp),
        )
        if (state.ready && state.modes.guides) PoseColumn(viewModel, state, showToggle = zoomInside, onBrowsePoses, Modifier.fillMaxSize())
        if (state.modes.mode == CaptureMode.BOOTH) BoothOverlay(viewModel, Modifier.fillMaxSize())
        ShutterBlink(state.shots, Modifier.fillMaxSize())
    }
}

/** Nút zoom, và bảng của chế độ quay khi nó phải nằm trong khung hình. */
@Composable
private fun FrameBottom(
    viewModel: CameraViewModel,
    state: CameraUiState,
    recording: RecordingState?,
    zoomInside: Boolean,
    modifier: Modifier,
) {
    var panelOpen by rememberSaveable { mutableStateOf(true) }
    val theme = LocalAppTheme.current
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (zoomInside && state.ready) {
            Box(Modifier.fillMaxWidth().padding(bottom = 10.dp), contentAlignment = Alignment.BottomCenter) {
                ZoomButtons(viewModel, state.zoomRange, state.quarterTurn, onFrame = true)
                if (state.modes.films && recording == null) {
                    val label = stringResource(if (panelOpen) R.string.hide_options else R.string.show_options)
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 10.dp)
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(FrameColors.Scrim)
                            .clickable(role = Role.Button) { panelOpen = !panelOpen },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(R.drawable.ic_tune), contentDescription = label, tint = if (panelOpen) theme.frameAccent else Color.White)
                    }
                }
            }
        }
        if (state.modes.films && recording == null && panelOpen) {
            ModePanel(viewModel, state, Modifier.fillMaxWidth().background(theme.body.copy(alpha = 0.84f)).padding(vertical = 8.dp))
        }
    }
}

@Composable
private fun FrameTop(viewModel: CameraViewModel, state: CameraUiState, recording: RecordingState?, modifier: Modifier) {
    val burst by viewModel.burst.collectAsStateWithLifecycle()
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (recording != null) RecordingBadge(recording)
        if (state.processing > 0) ProcessingBadge()
        val hint = when {
            state.stacking -> R.string.stacking_hint
            burst > 0f && state.modes.mode == CaptureMode.CREATIVE && state.modes.creative == Creative.TRAIL -> R.string.trail_hint
            burst > 0f -> R.string.burst_hint
            else -> null
        }
        if (hint != null) {
            Text(
                text = stringResource(hint),
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.background(FrameColors.Scrim, CircleShape).padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

/** Bố cục của cảnh, và rung nhẹ một cái khi đã ngắm đúng hoặc người mẫu đã đứng đúng chỗ. */
@Composable
private fun Scenery(viewModel: CameraViewModel, modifier: Modifier) {
    val scene by viewModel.scene.collectAsStateWithLifecycle()
    val stage by viewModel.stage.collectAsStateWithLifecycle()
    val aligned = stage?.ready ?: (scene?.advice?.aligned == true)
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(aligned) { if (aligned) haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
    scene?.let { SceneOverlay(it, stage, modifier) }
}

@Composable
private fun SceneChoice(viewModel: CameraViewModel, quarterTurn: Int, modifier: Modifier) {
    val scene by viewModel.scene.collectAsStateWithLifecycle()
    scene?.let { SceneKinds(it.advice, quarterTurn, viewModel::chooseComposition, modifier) }
}

/** Viền của dáng đã chọn, và rung nhẹ một cái khi người mẫu vừa khớp dáng. */
@Composable
private fun PickedPose(viewModel: CameraViewModel, state: CameraUiState, modifier: Modifier) {
    val choice by viewModel.poseChoice.collectAsStateWithLifecycle()
    val picked = choice.picked ?: return
    val progress by viewModel.poseProgress.collectAsStateWithLifecycle()
    val matched = progress?.matched == true
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(matched) { if (matched) haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
    val shape = LocalBodyShape.current ?: return
    PoseGuide(
        goal = picked,
        shape = shape,
        pose = viewModel.pose,
        progress = viewModel.poseProgress,
        stage = viewModel.stage,
        photo = viewModel.photo,
        mirrored = state.lens == Lens.FRONT,
        modifier = modifier,
    )
}

/** Gợi ý dáng ở góc trên bên phải, chỗ ít khi che người. Khung thấp thì bớt một dáng cho vừa. */
@Composable
private fun PoseColumn(
    viewModel: CameraViewModel,
    state: CameraUiState,
    showToggle: Boolean,
    onBrowse: () -> Unit,
    modifier: Modifier,
) {
    BoxWithConstraints(modifier) {
        val count = if (maxHeight < 400.dp) GROUP_SIZE - 1 else GROUP_SIZE
        Column(
            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (showToggle) {
                PoseToggle(
                    enabled = state.settings.poses,
                    onFrame = true,
                    onChange = { on -> viewModel.updateSettings { it.copy(poses = on) } },
                )
            }
            if (state.settings.poses) {
                val choice by viewModel.poseChoice.collectAsStateWithLifecycle()
                val favorites by viewModel.favorites.collectAsStateWithLifecycle()
                PosePicker(
                    choice = choice,
                    count = count,
                    mirrored = state.lens == Lens.FRONT,
                    quarterTurn = state.quarterTurn,
                    favorite = choice.picked?.id in favorites,
                    onPick = viewModel::pickPose,
                    onFavorite = viewModel::setFavorite,
                    onMore = viewModel::nextPoses,
                    onBrowse = onBrowse,
                )
            }
        }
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
