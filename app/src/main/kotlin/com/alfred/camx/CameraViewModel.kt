package com.alfred.camx

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.location.Location
import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.camera.core.CameraEffect
import androidx.camera.core.ImageCapture
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.camera.core.SurfaceRequest
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewModelScope
import com.alfred.camx.analysis.AnalysisStatus
import com.alfred.camx.analysis.Histogram
import com.alfred.camx.analysis.PoseAnalyzer
import com.alfred.camx.analysis.PoseFrame
import com.alfred.camx.analysis.PoseLandmark
import com.alfred.camx.analysis.SceneFrame
import com.alfred.camx.analysis.rotated
import com.alfred.camx.camera.CameraSession
import com.alfred.camx.camera.CameraSetup
import com.alfred.camx.camera.Lens
import com.alfred.camx.camera.ManualControls
import com.alfred.camx.camera.ManualRange
import com.alfred.camx.camera.Metering
import com.alfred.camx.camera.OpenedCamera
import com.alfred.camx.camera.VideoQuality
import com.alfred.camx.camera.VideoSpec
import com.alfred.camx.camera.quarterTurn
import com.alfred.camx.effects.Cutout
import com.alfred.camx.effects.LiveEffects
import com.alfred.camx.effects.PhotoStudio
import com.alfred.camx.effects.VideoWriter
import com.alfred.camx.guidance.AutoShutter
import com.alfred.camx.guidance.Face
import com.alfred.camx.guidance.FaceFocus
import com.alfred.camx.guidance.GestureTrigger
import com.alfred.camx.guidance.Figure
import com.alfred.camx.guidance.Guidance
import com.alfred.camx.guidance.GuidanceEngine
import com.alfred.camx.guidance.ModelPose
import com.alfred.camx.guidance.Person
import com.alfred.camx.guidance.PoseCoach
import com.alfred.camx.guidance.PoseLibrary
import com.alfred.camx.guidance.PoseProgress
import com.alfred.camx.guidance.PoseSuggester
import com.alfred.camx.guidance.Posture
import com.alfred.camx.guidance.Scene
import com.alfred.camx.guidance.Vec
import com.alfred.camx.guidance.SeenFigure
import com.alfred.camx.guidance.TiltMeter
import com.alfred.camx.guidance.handRaised
import com.alfred.camx.guidance.posture
import com.alfred.camx.guidance.outline.BodyShape
import com.alfred.camx.guidance.outline.ShapeKeeper
import com.alfred.camx.guidance.outline.reach
import com.alfred.camx.guidance.scene.CompositionKind
import com.alfred.camx.guidance.scene.PersonInScene
import com.alfred.camx.guidance.scene.SceneCoach
import com.alfred.camx.guidance.scene.StageAdvice
import com.alfred.camx.guidance.scene.StageCoach
import com.alfred.camx.guidance.scene.StandingAt
import com.alfred.camx.guidance.scene.findCompositions
import com.alfred.camx.modes.BoothFlow
import com.alfred.camx.modes.BoothState
import com.alfred.camx.modes.BoothTrigger
import com.alfred.camx.modes.CameraPlan
import com.alfred.camx.modes.CaptureMode
import com.alfred.camx.modes.Creative
import com.alfred.camx.modes.CreativeShots
import com.alfred.camx.modes.DailyStore
import com.alfred.camx.modes.LookStore
import com.alfred.camx.modes.Looks
import com.alfred.camx.modes.ModeState
import com.alfred.camx.modes.NobodyFoundException
import com.alfred.camx.modes.RecordingState
import com.alfred.camx.modes.UnfinishedShot
import com.alfred.camx.modes.VideoAbilities
import com.alfred.camx.modes.VideoController
import com.alfred.camx.modes.VideoStyle
import com.alfred.camx.modes.liveSettings
import com.alfred.camx.modes.photoLook
import com.alfred.camx.modes.plan
import com.alfred.camx.pose.FavoritePoses
import com.alfred.camx.pose.PhotoFrame
import com.alfred.camx.remote.RemoteLink
import com.alfred.camx.remote.RemoteProtocol
import com.alfred.camx.remote.RemoteServer
import com.alfred.camx.remote.RemoteStatus
import com.alfred.camx.stamp.StampedCopy
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Điểm người dùng chọn để lấy nét, tọa độ 0..1 trên preview. */
data class FocusMark(val x: Float, val y: Float, val locked: Boolean)

data class CameraUiState(
    val settings: CameraSettings = CameraSettings(),
    val lens: Lens = Lens.BACK,
    val lenses: List<Lens> = emptyList(),
    val ready: Boolean = false,
    val capturing: Boolean = false,
    val hasFlash: Boolean = false,
    val zoomRange: ClosedFloatingPointRange<Float> = 1f..1f,
    val exposureRange: ClosedFloatingPointRange<Float> = 0f..0f,
    val timerSeconds: Int = 0,
    val autoShutter: Boolean = false,
    /** Số giây còn lại của hẹn giờ, 0 khi không đếm. */
    val countdown: Int = 0,
    /** Tăng mỗi khi cảm biến bắt đầu phơi sáng, để màn hình nháy một nhịp. */
    val shots: Int = 0,
    /** Hướng cầm máy theo chiều kim đồng hồ: 0, 90, 180 hoặc 270. */
    val quarterTurn: Int = 0,
    val lastPhoto: Uri? = null,
    val lastIsVideo: Boolean = false,
    val modes: ModeState = ModeState(),
    /** Đèn sáng liên tục, chỉ dùng lúc quay. */
    val torch: Boolean = false,
    val manual: ManualRange? = null,
    val stabilizes: Boolean = false,
    /** Số ảnh đang được xử lý sau khi chụp. */
    val processing: Int = 0,
    /** Đang cộng dồn ánh sáng, bấm chụp lần nữa để dừng. */
    val stacking: Boolean = false,
    /** Đang chụp một lượt photobooth, bấm nút chụp để dừng. */
    val boothRunning: Boolean = false,
    @get:StringRes val error: Int? = null,
) {
    val plan: CameraPlan get() = modes.plan(lens)
}

/** @param suggestions ba dáng đang gợi ý, rỗng khi không có người hoặc gợi ý dáng đang tắt. */
data class PoseChoice(val suggestions: List<ModelPose> = emptyList(), val picked: ModelPose? = null)

/**
 * Những giá trị đổi liên tục (zoom, độ sáng, độ nghiêng…) có StateFlow riêng thay vì nằm trong
 * [CameraUiState], để kéo thanh trượt chỉ dựng lại đúng thanh đó chứ không cả màn hình.
 */
class CameraViewModel(application: Application) : AndroidViewModel(application) {
    private val settingsStore = CameraSettingsStore(application)
    private val analyzer = PoseAnalyzer(application)
    private val session = CameraSession(application, analyzer.executor, analyzer)
    private val location = LocationSource(application)
    private val stampedCopy = StampedCopy(application)
    private val lookStore = LookStore(application)
    private val studio = PhotoStudio(application)
    private val shots = CreativeShots(application, studio)
    private val videoFiles = VideoFiles(application)
    private val videoWriter = VideoWriter(application)
    private val dailyStore = DailyStore(application)
    private val gestureTrigger = GestureTrigger()
    private val remote = RemoteServer(application) { command -> viewModelScope.launch { onRemote(command) } }
    val remoteLink: StateFlow<RemoteLink> = remote.link

    /** Màn hình trắng sáng thay đèn khi chụp bằng camera trước. */
    private val _screenFlash = MutableStateFlow(false)
    val screenFlash: StateFlow<Boolean> = _screenFlash.asStateFlow()
    private val screenFlashControl = object : ImageCapture.ScreenFlash {
        override fun apply(expirationTimeMillis: Long, listener: ImageCapture.ScreenFlashListener) {
            _screenFlash.value = true
            // Đợi màn hình kịp sáng hẳn rồi mới chụp.
            viewModelScope.launch {
                delay(SCREEN_FLASH_MILLIS)
                listener.onCompleted()
            }
        }

        override fun clear() {
            _screenFlash.value = false
        }
    }

    private val booth = BoothFlow(
        context = application,
        studio = studio,
        effects = { effects },
        capture = { captureBitmap(BOOTH_SIDE, flash = _state.value.modes.booth.screenFlash) },
        waitForPose = { waitForBoothPose(it) },
        turn = { _state.value.quarterTurn },
        mirrored = { _state.value.lens == Lens.FRONT },
    )
    val boothState: StateFlow<BoothState> = booth.state
    private var boothJob: Job? = null

    /** Ảnh hiện mờ trên khung ngắm: ảnh mẫu để chụp giống, hoặc ảnh hôm trước. */
    private val _ghost = MutableStateFlow<ImageBitmap?>(null)
    val ghost: StateFlow<ImageBitmap?> = _ghost.asStateFlow()
    private var ghostJob: Job? = null

    /** Độ đậm của ảnh mờ. */
    private val _ghostAlpha = MutableStateFlow(GHOST_ALPHA)
    val ghostAlpha: StateFlow<Float> = _ghostAlpha.asStateFlow()

    fun setGhostAlpha(alpha: Float) {
        _ghostAlpha.value = alpha.coerceIn(0.1f, 0.9f)
    }

    private val _dailyCount = MutableStateFlow(dailyStore.load().size)
    val dailyCount: StateFlow<Int> = _dailyCount.asStateFlow()

    /** Chỉ tạo khi có chế độ cần tới, để chụp ảnh thường không tốn gì thêm. */
    private var effects: LiveEffects? = null
    private val video = VideoController(
        session = session,
        onSaved = { uri -> _state.update { it.copy(lastPhoto = uri, lastIsVideo = true) } },
        onFailed = { _state.update { it.copy(error = R.string.error_video) } },
    )
    val recording: StateFlow<RecordingState?> = video.state
    val metering: StateFlow<Metering?> = session.metering
    val histogram: StateFlow<Histogram?> = analyzer.histogram
    private val tiltMeter = TiltMeter()
    private val faceFocus = FaceFocus()

    private val favoriteStore = FavoritePoses(application)

    /** Null cho tới khi đọc xong thư viện dáng. */
    private var suggester: PoseSuggester? = null
    private val coach = PoseCoach()
    private val sceneCoach = SceneCoach()
    private val stageCoach = StageCoach()
    private val shapeKeeper = ShapeKeeper()
    private var guidanceJob: Job? = null
    private var sceneJob: Job? = null
    private var countdownJob: Job? = null
    private var focusTimeoutJob: Job? = null
    private var locationJob: Job? = null

    /** Lần cuối thấy người trong khung. */
    private var personSeenNanos = 0L
    private var standing: StandingAt? = null

    /** Vị trí gần nhất, lấy sẵn để lúc bấm chụp không phải chờ. */
    private var lastLocation: Location? = null

    /** Đóng dấu từng ảnh một: hai ảnh lớn cùng lúc dễ làm cạn bộ nhớ. */
    private val stampDispatcher = Dispatchers.Default.limitedParallelism(1)

    /** Mặt trong khung hình gần nhất, theo tọa độ preview. */
    private var face: Face? = null

    private val _state = MutableStateFlow(
        CameraUiState(
            settings = settingsStore.load(),
            modes = ModeState(
                lightBeauty = lookStore.lightBeauty,
                video = lookStore.loadVideo(),
                videoLook = !lookStore.loadLooks().video.isOff,
            ),
        ),
    )
    val state: StateFlow<CameraUiState> = _state.asStateFlow()
    val surfaceRequest: StateFlow<SurfaceRequest?> = session.surfaceRequest
    val pose: StateFlow<PoseFrame?> = analyzer.pose
    val analysisStatus: StateFlow<AnalysisStatus> = analyzer.status

    private val _looks = MutableStateFlow(lookStore.loadLooks())
    val looks: StateFlow<Looks> = _looks.asStateFlow()

    private val _manual = MutableStateFlow(ManualControls())
    val manual: StateFlow<ManualControls> = _manual.asStateFlow()

    /** Các ảnh của tấm ghép đang chụp dở. */
    private val _unfinished = MutableStateFlow(UnfinishedShot())
    val unfinished: StateFlow<UnfinishedShot> = _unfinished.asStateFlow()

    /** Tiến độ lấy loạt khung hình cho bóng chuyển động, 0 khi không lấy. */
    private val _burst = MutableStateFlow(0f)
    val burst: StateFlow<Float> = _burst.asStateFlow()

    /** Camera mà [ModeState.abilities] thuộc về. */
    private var abilitiesLens: Lens? = null

    private val _guidance = MutableStateFlow<Guidance>(Guidance.None)
    val guidance: StateFlow<Guidance> = _guidance.asStateFlow()

    private val _focus = MutableStateFlow<FocusMark?>(null)
    val focus: StateFlow<FocusMark?> = _focus.asStateFlow()

    private val _exposure = MutableStateFlow(0f)
    val exposure: StateFlow<Float> = _exposure.asStateFlow()

    private val _zoom = MutableStateFlow(1f)
    val zoom: StateFlow<Float> = _zoom.asStateFlow()

    private val _tilt = MutableStateFlow<Float?>(null)
    val tilt: StateFlow<Float?> = _tilt.asStateFlow()

    /** Tiến độ tự chụp, 0..1. */
    private val _autoProgress = MutableStateFlow(0f)
    val autoProgress: StateFlow<Float> = _autoProgress.asStateFlow()

    private val _poseChoice = MutableStateFlow(PoseChoice())
    val poseChoice: StateFlow<PoseChoice> = _poseChoice.asStateFlow()

    /** Bố cục của cảnh. Null khi đang dùng camera trước, hoặc cảnh không có bố cục nào rõ. */
    private val _scene = MutableStateFlow<SceneView?>(null)
    val scene: StateFlow<SceneView?> = _scene.asStateFlow()

    /** Chỗ người mẫu nên đứng. Null khi không có người và cũng chưa chọn dáng, hoặc cảnh không có bố cục nào. */
    private val _stage = MutableStateFlow<StageAdvice?>(null)
    val stage: StateFlow<StageAdvice?> = _stage.asStateFlow()

    /** Vóc dáng của người trong khung, để mọi viền dáng đều là của chính họ. */
    private val _bodyShape = MutableStateFlow<BodyShape?>(null)
    val bodyShape: StateFlow<BodyShape?> = _bodyShape.asStateFlow()

    private val _photo = MutableStateFlow(PhotoFrame())
    val photo: StateFlow<PhotoFrame> = _photo.asStateFlow()

    /** Lần tìm bố cục gần nhất mất bao lâu, để xem trong bảng số đo. */
    private val _sceneMillis = MutableStateFlow<Float?>(null)
    val sceneMillis: StateFlow<Float?> = _sceneMillis.asStateFlow()

    private val _poseLibrary = MutableStateFlow<List<ModelPose>>(emptyList())
    val poseLibrary: StateFlow<List<ModelPose>> = _poseLibrary.asStateFlow()

    /** Id của các dáng yêu thích. */
    private val _favorites = MutableStateFlow<Set<String>>(emptySet())
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    /** Người mẫu đã giống dáng đang chọn tới đâu. Null khi chưa chọn dáng hoặc không thấy đủ người. */
    private val _poseProgress = MutableStateFlow<PoseProgress?>(null)
    val poseProgress: StateFlow<PoseProgress?> = _poseProgress.asStateFlow()

    init {
        viewModelScope.launch {
            val library = withContext(Dispatchers.IO) {
                application.assets.open(PoseLibrary.ASSET).bufferedReader().useLines { PoseLibrary.parse(it) }
            }
            _poseLibrary.value = library
            _favorites.value = favoriteStore.load(library)
            suggester = PoseSuggester(library).also { it.favorites = _favorites.value }
        }
        viewModelScope.launch {
            val generic = withContext(Dispatchers.Default) { BodyShape.generic }
            _bodyShape.compareAndSet(null, generic)
        }
    }

    /**
     * Mở camera theo [plan]. Nếu hỏi máy xong mới biết phải mở cách khác thì chỉ đổi trạng thái rồi thôi, màn hình sẽ
     * gọi lại với [CameraUiState.plan] mới.
     */
    suspend fun openCamera(owner: LifecycleOwner, plan: CameraPlan) {
        _state.update { it.copy(ready = false, error = null) }
        resetControls()
        try {
            val lenses = session.availableLenses()
            val lens = plan.lens.takeIf { it in lenses } ?: lenses.firstOrNull()
            if (lens == null) {
                _state.update { it.copy(error = R.string.error_no_camera) }
                return
            }
            _state.update { it.copy(lens = lens, lenses = lenses) }
            if (plan.video != null && abilitiesLens != lens) {
                val (normal, slow) = session.videoChoices(lens)
                val dual = runCatching { session.canFilmBothSides() }.getOrDefault(false)
                abilitiesLens = lens
                _state.update { it.copy(modes = it.modes.copy(abilities = VideoAbilities(normal, slow, dual))) }
            }
            if (_state.value.plan != plan) return
            val camera = bind(owner, plan) ?: return
            // Khung hình đi qua hiệu ứng thì đã thẳng chiều với màn hình sẵn.
            analyzer.start(if (plan.effects) 0 else camera.previewRotationDegrees)
            session.setFlash(_state.value.settings.flash)
            _state.update {
                it.copy(
                    modes = if (plan.night) it.modes.copy(nightNative = camera.night) else it.modes,
                    ready = true,
                    hasFlash = camera.hasFlash,
                    zoomRange = camera.zoomRange,
                    exposureRange = camera.exposureRange,
                    manual = camera.manual,
                    stabilizes = camera.stabilizes,
                    torch = false,
                )
            }
            if (_state.value.modes.mode == CaptureMode.PRO && !_manual.value.isAuto) session.setManual(_manual.value)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Cannot open camera", e)
            _state.update { it.copy(error = R.string.error_camera) }
        }
    }

    /** Máy khai báo quay được nhưng ghép với thứ khác thì có khi không, nên thử dần từ cách nặng tới cách nhẹ. */
    private suspend fun bind(owner: LifecycleOwner, plan: CameraPlan): OpenedCamera? {
        val video = plan.video
        val attempts = if (video == null) {
            listOf(plan, plan.copy(raw = false, largePreview = false), plan.copy(raw = false, largePreview = false, night = false))
        } else {
            listOf(
                plan,
                plan.copy(dual = false),
                plan.copy(dual = false, video = video.copy(stabilized = false)),
                plan.copy(dual = false, video = VideoSpec(minOf(video.quality, VideoQuality.FHD))),
                plan.copy(dual = false, video = VideoSpec(VideoQuality.HD)),
            )
        }.distinct()
        var failure: RuntimeException? = null
        for (attempt in attempts) {
            val targets = if (attempt.video == null) CameraEffect.PREVIEW else CameraEffect.PREVIEW or CameraEffect.VIDEO_CAPTURE
            val effect = if (attempt.effects) liveEffects().effectFor(targets) else null
            try {
                return session.bind(owner, attempt.lens, CameraSetup(attempt.video, effect, attempt.raw, attempt.largePreview, attempt.night, attempt.dual))
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Camera refused $attempt", e)
                failure = e
            }
        }
        if (!plan.effects) throw checkNotNull(failure)
        onEffectsBroken()
        return null
    }

    private fun liveEffects(): LiveEffects = effects ?: LiveEffects(getApplication(), analyzer) { error ->
        Log.e(TAG, "Live effects failed", error)
        viewModelScope.launch { onEffectsBroken() }
    }.also {
        effects = it
        it.quarterTurn = _state.value.quarterTurn
        applyLooks()
    }

    private fun onEffectsBroken() {
        effects?.close()
        effects = null
        _state.update { it.copy(modes = it.modes.copy(effectsBroken = true), error = R.string.error_effects) }
    }

    private fun applyLooks() {
        val modes = _state.value.modes
        val waiting = _unfinished.value.cutouts
        effects?.settings = modes.liveSettings(
            looks = _looks.value,
            ghosts = if (modes.creative == Creative.CLONE) waiting else emptyList(),
            silhouette = if (modes.creative == Creative.DOUBLE) waiting.firstOrNull() else null,
        )
        analyzer.histogramWanted = modes.mode == CaptureMode.PRO && modes.pro.histogram
    }

    /** Đang quay hoặc đang chụp dở thì không đổi được gì phải mở lại camera. */
    private val busy: Boolean
        get() = video.state.value != null || boothBusy || _state.value.let { it.stacking || it.capturing || it.countdown > 0 }

    /** Đang chụp hoặc đang xem lại một lượt photobooth. */
    private val boothBusy: Boolean
        get() = booth.state.value.let { it.running || it.review != null }

    fun changeModes(change: (ModeState) -> ModeState) {
        if (busy) return
        val before = _state.value.modes
        val modes = change(before)
        if (modes == before) return
        if (modes.mode != before.mode || modes.creative != before.creative) {
            _unfinished.value = UnfinishedShot()
            _autoProgress.value = 0f
            if (!modes.guides || before.creative == Creative.COPY) pickPose(null)
            ghostJob?.cancel()
            _ghost.value = null
            if (modes.mode == CaptureMode.CREATIVE && modes.creative == Creative.DAILY) showDailyGhost()
        }
        _state.update { it.copy(modes = modes, error = null) }
        if (modes.lightBeauty != before.lightBeauty) lookStore.lightBeauty = modes.lightBeauty
        if (modes.video != before.video) lookStore.save(modes.video)
        applyLooks()
    }

    /** Gọi liên tục khi đang kéo thanh trượt. Gọi [saveLooks] khi thả tay. */
    fun changeLooks(change: (Looks) -> Looks) {
        val looks = change(_looks.value)
        val videoLook = !looks.video.isOff
        // Bật hay tắt hẳn hiệu ứng thì phải mở lại camera, mà đang quay thì không được.
        if (videoLook != _state.value.modes.videoLook && busy) return
        _looks.value = looks
        if (videoLook != _state.value.modes.videoLook) {
            _state.update { it.copy(modes = it.modes.copy(videoLook = videoLook)) }
        }
        applyLooks()
    }

    fun saveLooks() = lookStore.save(_looks.value)

    fun setManual(controls: ManualControls) {
        _manual.value = controls
        session.setManual(controls)
    }

    fun setTorch(on: Boolean) {
        session.setTorch(on)
        _state.update { it.copy(torch = on) }
    }

    /** CameraX đưa zoom, lấy nét và độ sáng về mặc định mỗi khi đóng camera, nên giao diện cũng vậy. */
    private fun resetControls() {
        focusTimeoutJob?.cancel()
        cancelCountdown()
        faceFocus.reset()
        face = null
        _focus.value = null
        _exposure.value = 0f
        _zoom.value = 1f
        _state.update { it.copy(torch = false) }
    }

    fun switchLens() {
        if (busy) return
        _unfinished.value = UnfinishedShot()
        applyLooks()
        _state.update { current ->
            current.copy(lens = current.lenses.firstOrNull { it != current.lens } ?: current.lens)
        }
    }

    fun updateSettings(change: (CameraSettings) -> CameraSettings) {
        val before = _state.value.settings
        val settings = change(before)
        _state.update { it.copy(settings = settings) }
        settingsStore.save(settings)
        session.setFlash(settings.flash)
        if (!settings.autoFace && _focus.value == null) {
            faceFocus.reset()
            session.releaseFocus()
        }
        if (!settings.poses) _poseChoice.value = PoseChoice()
        if (settings.saveLocation != before.saveLocation) followLocation()
        if (settings.remote != before.remote) {
            if (settings.remote) remote.start() else remote.stop()
            analyzer.onUpright = if (settings.remote) remote::offer else null
        }
        val watching = settings.gesture || settings.remote
        if (watching != _state.value.modes.watchesPeople) {
            _state.update { it.copy(modes = it.modes.copy(watchesPeople = watching)) }
            applyLooks()
        }
    }

    fun setTimer(seconds: Int) {
        cancelCountdown()
        _state.update { it.copy(timerSeconds = seconds) }
    }

    fun setAutoShutter(enabled: Boolean) {
        _autoProgress.value = 0f
        _state.update { it.copy(autoShutter = enabled) }
    }

    fun zoomTo(ratio: Float) {
        val allowed = ratio.coerceIn(_state.value.zoomRange)
        _zoom.value = allowed
        session.setZoom(allowed)
    }

    fun focusAt(x: Float, y: Float, locked: Boolean) {
        if (!_state.value.ready) return
        faceFocus.reset()
        _focus.value = FocusMark(x, y, locked)
        setExposure(0f)
        session.focusAt(x, y)
    }

    fun clearFocus() {
        focusTimeoutJob?.cancel()
        _focus.value = null
        applyExposure(0f)
        session.releaseFocus()
    }

    fun setExposure(ev: Float) {
        applyExposure(ev)
        scheduleFocusTimeout()
    }

    /** Chỉnh sáng ở chế độ chuyên nghiệp: giữ nguyên tới khi đổi lại, không tự mất sau vài giây. */
    fun holdExposure(ev: Float) = applyExposure(ev)

    private fun applyExposure(ev: Float) {
        val allowed = ev.coerceIn(_state.value.exposureRange)
        _exposure.value = allowed
        session.setExposure(allowed)
    }

    /** Điểm lấy nét tự mất sau vài giây, trừ khi người dùng khóa nó hoặc đã chỉnh sáng theo ý mình. */
    private fun scheduleFocusTimeout() {
        focusTimeoutJob?.cancel()
        focusTimeoutJob = viewModelScope.launch {
            delay(FOCUS_TIMEOUT_MILLIS)
            if (_focus.value?.locked == false && _exposure.value == 0f) clearFocus()
        }
    }

    /** Sửa ngược sáng: đo sáng vào mặt rồi tăng thêm một nấc, vì chỉ đo thôi thường chưa đủ. */
    fun brightenFace() {
        val target = face ?: return
        faceFocus.reset()
        focusTimeoutJob?.cancel()
        _focus.value = FocusMark(target.x, target.y, locked = false)
        session.focusAt(target.x, target.y)
        applyExposure(_exposure.value + BRIGHTEN_EV)
    }

    /** Null là bỏ chọn. */
    fun pickPose(pose: ModelPose?) {
        _poseProgress.value = null
        _poseChoice.update { it.copy(picked = pose) }
    }

    fun chooseComposition(kind: CompositionKind) = sceneCoach.choose(kind)

    private fun wantsCompositions(state: CameraUiState) = state.settings.scenes && state.lens == Lens.BACK && state.modes.guides

    /** Bật tắt việc lấy ảnh thu nhỏ, và bỏ bố cục cũ khi không còn ai cần tới nó. */
    private fun watchScene(state: CameraUiState) {
        val running = state.ready && analysisStatus.value !is AnalysisStatus.Overheated
        analyzer.sceneWanted = running && (wantsCompositions(state) || (state.settings.poses && state.modes.guides))
        if (running && wantsCompositions(state)) return
        sceneCoach.reset()
        _scene.value = null
        _sceneMillis.value = null
    }

    private suspend fun followScene() = analyzer.scene.filterNotNull().collectLatest { frame ->
        val person = frame.landmarks.takeIf { it.isNotEmpty() }?.let { Person.from(it, frame.image.aspectRatio) }
        val seen = person?.figure()
        _photo.value = PhotoFrame(frame.photoToPreviewDegrees, frame.image.aspectRatio)
        if (analyzer.sceneWanted && wantsCompositions(_state.value)) readScene(frame, person, seen)
        if (_state.value.settings.poses) traceBody(frame, seen)
    }

    private suspend fun readScene(frame: SceneFrame, person: Person?, seen: SeenFigure?) {
        // Chụp cận thì người đã là cả bức ảnh, không còn cảnh nào để sắp xếp.
        if (person != null && person.shoulderWidth > CLOSE_UP_WIDTH) {
            sceneCoach.reset()
            _scene.value = null
            return
        }
        val started = System.nanoTime()
        val aspect = frame.image.aspectRatio
        val mask = frame.mask
        val inScene = if (person == null || mask == null) null else {
            // Không thấy hông thì chưa có khung xương, lấy tạm chỗ cao gần đầu.
            val head = seen?.let { it.origin + it.figure.skull * it.torso }?.let { Vec(it.x / aspect, it.y) }
            PersonInScene(mask, head ?: Vec(person.centerX, 0.3f))
        }
        val found = withContext(Dispatchers.Default) { findCompositions(frame.image, inScene) }
        if (!analyzer.sceneWanted || !wantsCompositions(_state.value)) return
        _sceneMillis.value = (System.nanoTime() - started) / 1e6f
        _scene.value = sceneCoach.update(found, System.nanoTime(), aspect)?.let { SceneView(it, frame.photoToPreviewDegrees, aspect) }
    }

    private suspend fun traceBody(frame: SceneFrame, seen: SeenFigure?) {
        val mask = frame.mask
        val traced = if (seen == null || mask == null || shapeKeeper.isSatisfied(System.nanoTime())) null else {
            withContext(Dispatchers.Default) { BodyShape.trace(seen, mask, frame.image.aspectRatio) }
        }
        _bodyShape.value = shapeKeeper.update(traced, personSeen = seen != null, System.nanoTime())
    }

    /** Người mẫu nên đứng ở đâu. Không có ai và cũng chưa chọn dáng thì để máy chỉ cách ngắm cảnh. */
    private fun stagePerson(person: Person?, seen: SeenFigure?, aspectRatio: Float, now: Long) {
        if (person != null) {
            personSeenNanos = now
            standing = if (seen == null) StandingAt(person.centerX, person.centerX) else {
                StandingAt(
                    head = (seen.origin.x + seen.figure.skull.x * seen.torso) / aspectRatio,
                    hips = seen.origin.x / aspectRatio,
                    headY = seen.origin.y + seen.figure.skull.y * seen.torso,
                    // Không thấy chân thì coi như chân đã chạm mép dưới.
                    feetY = if (seen.figure.seesLegs) {
                        seen.origin.y + maxOf(seen.figure.left.ankle.y, seen.figure.right.ankle.y) * seen.torso
                    } else {
                        1f
                    },
                )
            }
        } else if (now - personSeenNanos > ALONE_AFTER_NANOS) {
            standing = null
        }
        val composition = _scene.value?.advice?.composition
        val picked = _poseChoice.value.picked
        if (composition == null || (standing == null && picked == null)) {
            stageCoach.reset()
            _stage.value = null
            return
        }
        val shape = _bodyShape.value
        val room = if (picked == null || shape == null) 0f..0f else {
            val scale = (seen?.torso ?: DEFAULT_TORSO) / aspectRatio
            shape.fit(picked.figure).reach().let { it.start * scale..it.endInclusive * scale }
        }
        _stage.value = stageCoach.update(composition, standing, room, aspectRatio)
    }

    fun setFavorite(id: String, favorite: Boolean) {
        favoriteStore.set(id, favorite)
        _favorites.update { if (favorite) it + id else it - id }
        suggester?.favorites = _favorites.value
    }

    fun nextPoses() {
        suggester?.next()
    }

    /** Cập nhật gợi ý và câu nhắc dáng theo người đang đứng trong khung. */
    private fun followPose(figure: Figure?, now: Long) {
        if (!_state.value.settings.poses || !_state.value.modes.guides) return
        val suggestions = suggester?.update(figure, now).orEmpty()
        _poseChoice.update { it.copy(suggestions = suggestions) }
        _poseProgress.value = _poseChoice.value.picked?.let { coach.update(figure, it, now) }
    }

    /** Nút chụp: chụp hoặc quay ngay, bắt đầu hẹn giờ, hoặc dừng thứ đang chạy. */
    fun onShutter() {
        val current = _state.value
        when {
            video.state.value != null -> video.stop()
            booth.state.value.running -> stopBooth()
            booth.state.value.review != null -> Unit
            current.stacking -> finishStacking()
            !current.ready || current.capturing -> Unit
            current.countdown > 0 -> cancelCountdown()
            current.timerSeconds > 0 -> startCountdown(current.timerSeconds)
            else -> fire()
        }
    }

    private fun fire() {
        val modes = _state.value.modes
        when {
            modes.films -> startRecording()
            modes.mode == CaptureMode.BOOTH -> startBooth()
            modes.mode == CaptureMode.PHOTO && modes.night && modes.nightNative != true -> takeNightBurst()
            modes.mode != CaptureMode.CREATIVE -> takePhoto()
            modes.creative == Creative.CLONE -> takeClone()
            modes.creative == Creative.DOUBLE -> takeDouble()
            modes.creative == Creative.LIGHT -> startStacking()
            modes.creative == Creative.TRAIL -> takeTrail()
            modes.creative == Creative.CLEAN_PLATE -> takeBurst(CLEAN_SHOTS, CLEAN_GAP_MILLIS) { shots.cleanPlate(it) }
            modes.creative == Creative.GROUP -> takeBurst(GROUP_SHOTS, GROUP_GAP_MILLIS) { shots.bestTake(it) }
            modes.creative == Creative.DAILY -> takeDaily()
            else -> takePhoto()
        }
    }

    private fun takeNightBurst() = takeBurst(NIGHT_SHOTS, 0L) { shots.night(it) }

    /** Chụp liền nhiều tấm vào bộ nhớ rồi gộp lại thành một. Nút chụp khóa tới khi lưu xong, để không cạn bộ nhớ. */
    private fun takeBurst(count: Int, gapMillis: Long, merge: suspend (List<Bitmap>) -> Uri) = shoot {
        var frames: List<Bitmap> = emptyList()
        try {
            frames = shots.burst(count, gapMillis, capture = { captureBitmap(BURST_SIDE) }) { _burst.value = it }
            _burst.value = 0f
            _state.update { it.copy(processing = it.processing + 1) }
            try {
                finish(merge(frames))
            } finally {
                _state.update { it.copy(processing = it.processing - 1) }
            }
        } finally {
            _burst.value = 0f
            frames.forEach(Bitmap::recycle)
        }
    }

    private suspend fun captureBitmap(maxSide: Int, flash: Boolean = false): Bitmap = session.captureBitmap(
        maxSide = maxSide,
        screenFlash = screenFlashControl.takeIf { flash },
        onStarted = { _state.update { it.copy(shots = it.shots + 1) } },
    )

    private fun startBooth() {
        val options = _state.value.modes.booth
        runBooth { booth.start(options) }
    }

    /** Ô ảnh ở điểm [x], [y] trên tờ đang xem lại, 0..1. */
    fun boothCellAt(x: Float, y: Float): Int? = booth.cellAt(x, y)

    /** Chụp lại một ô khi đang xem lại. */
    fun retakeBooth(index: Int) {
        if (booth.state.value.review == null) return
        runBooth { booth.retake(index) }
    }

    private fun runBooth(work: suspend () -> Unit) {
        if (!_state.value.ready || boothJob?.isActive == true || booth.state.value.saving) return
        _state.update { it.copy(capturing = true, boothRunning = true, error = null) }
        boothJob = viewModelScope.launch {
            try {
                guarded(R.string.error_capture, work)
            } finally {
                if (_state.value.modes.booth.trigger == BoothTrigger.POSE) pickPose(null)
                _state.update { it.copy(capturing = false, boothRunning = false) }
            }
        }
    }

    /** Bấm nút chụp giữa chừng: bỏ cả lượt. */
    private fun stopBooth() {
        boothJob?.cancel()
        booth.discard()
    }

    fun discardBooth() {
        if (booth.state.value.saving) return
        stopBooth()
    }

    fun saveBooth() {
        if (booth.state.value.saving || booth.state.value.review == null) return
        process { finish(booth.save(videoFiles, videoWriter)) }
    }

    /** Đợi người đứng đúng dáng gợi ý rồi giữ yên một chút. Đợi lâu quá thì chụp luôn. */
    private suspend fun waitForBoothPose(index: Int) {
        val suggestions = _poseChoice.value.suggestions
        val pose = suggestions.getOrNull(index % maxOf(1, suggestions.size))
        pickPose(pose)
        val until = System.nanoTime() + POSE_WAIT_NANOS
        var heldSince = 0L
        while (System.nanoTime() < until) {
            val now = System.nanoTime()
            val ready = if (pose != null) _poseProgress.value?.matched == true else _guidance.value == Guidance.Good
            if (!ready) {
                heldSince = 0L
            } else if (heldSince == 0L) {
                heldSince = now
            } else if (now - heldSince > POSE_HOLD_NANOS) {
                return
            }
            delay(GUIDANCE_INTERVAL_MILLIS)
        }
    }

    /** Chọn ảnh mẫu cho kiểu chụp giống ảnh này: ảnh hiện mờ, dáng của người trong ảnh thành dáng để làm theo. */
    fun setReference(photo: Uri) {
        ghostJob?.cancel()
        ghostJob = viewModelScope.launch {
            guarded(R.string.error_reference) {
                val (image, landmarks) = shots.reference(photo)
                _ghost.value = image.asImageBitmap()
                val figure = landmarks?.let { Person.from(it, image.width.toFloat() / image.height) }?.figure()?.figure
                if (figure == null) {
                    pickPose(null)
                    _state.update { it.copy(error = R.string.copy_no_person) }
                } else {
                    pickPose(ModelPose(REFERENCE_ID, figure.posture() ?: Posture.STANDING, 100, figure, emptySet()))
                }
            }
        }
    }

    fun clearReference() {
        ghostJob?.cancel()
        _ghost.value = null
        pickPose(null)
    }

    private fun showDailyGhost() {
        ghostJob?.cancel()
        ghostJob = viewModelScope.launch {
            val last = dailyStore.load().lastOrNull()
            _ghost.value = last?.let { runCatching { shots.thumbnail(it).asImageBitmap() }.getOrNull() }
        }
    }

    private fun takeDaily() = shoot {
        val photo = capture()
        finish(photo)
        _dailyCount.value = dailyStore.add(photo).size
        showDailyGhost()
    }

    fun makeDailyVideo() {
        if (_dailyCount.value < 2) return
        process {
            val (video, usable) = shots.dailyVideo(dailyStore.load(), videoFiles, videoWriter)
            dailyStore.keep(usable)
            _dailyCount.value = usable.size
            _state.update { it.copy(lastPhoto = video, lastIsVideo = true) }
        }
    }

    fun clearDaily() {
        dailyStore.clear()
        _dailyCount.value = 0
        ghostJob?.cancel()
        _ghost.value = null
    }

    /** Giơ tay: bắt đầu như bấm hẹn giờ, để kịp hạ tay xuống. */
    private fun onGesture() {
        val current = _state.value
        if (!current.ready || busy) return
        when {
            current.modes.mode == CaptureMode.BOOTH -> fire()
            else -> startCountdown(maxOf(current.timerSeconds, GESTURE_SECONDS))
        }
    }

    private fun onRemote(command: Int) {
        val current = _state.value
        when (command) {
            RemoteProtocol.SHUTTER -> onShutter()
            RemoteProtocol.TIMER -> if (current.ready && !busy) startCountdown(maxOf(current.timerSeconds, GESTURE_SECONDS))
        }
    }

    private fun startRecording() {
        val state = _state.value
        val modes = state.modes
        val ordinary = modes.mode == CaptureMode.CREATIVE || modes.video.style == VideoStyle.NORMAL
        _state.update { it.copy(error = null) }
        video.start(
            location = lastLocation,
            withSound = ordinary && modes.video.sound && soundAllowed(),
            speedUp = if (modes.mode == CaptureMode.VIDEO && modes.video.style == VideoStyle.LAPSE && state.plan.effects) modes.video.speedUp else 1,
            effects = effects.takeIf { state.plan.effects },
        )
    }

    fun soundAllowed(): Boolean = ContextCompat.checkSelfPermission(
        getApplication(), Manifest.permission.RECORD_AUDIO,
    ) == PackageManager.PERMISSION_GRANTED

    fun toggleRecordingPause() = video.togglePause()

    fun toggleRecordingMute() = video.toggleMute()

    private fun startCountdown(seconds: Int) {
        countdownJob = viewModelScope.launch {
            for (left in seconds downTo 1) {
                _state.update { it.copy(countdown = left) }
                delay(1000)
            }
            _state.update { it.copy(countdown = 0) }
            fire()
        }
    }

    private fun cancelCountdown() {
        countdownJob?.cancel()
        _state.update { it.copy(countdown = 0) }
    }

    private fun takePhoto() = shoot {
        val photo = capture()
        val mode = _state.value.modes.mode
        val look = _state.value.modes.photoLook(_looks.value)
        if (look.isOff) return@shoot finish(photo)
        process {
            val edited = shots.applyLook(photo, look)
            finish(edited ?: photo)
            // Làm đẹp nhẹ thì bật suốt cả khi chụp cảnh, nên không có mặt cũng là chuyện thường.
            if (edited == null && mode != CaptureMode.PHOTO) _state.update { it.copy(error = R.string.portrait_kept) }
        }
    }

    /** Chụp thêm một lần cho ảnh phân thân. Người vừa chụp hiện mờ trên màn hình để lần sau đứng chỗ khác. */
    private fun takeClone() = shoot {
        val cutout = cutOut()
        val photo = capture()
        _unfinished.update { UnfinishedShot(it.photos + photo, it.cutouts + listOfNotNull(cutout)) }
        applyLooks()
        if (_unfinished.value.photos.size == MAX_CLONES) finishClones()
    }

    fun finishClones() {
        val photos = _unfinished.value.photos
        if (photos.size < 2) return
        discardUnfinished()
        process { finish(shots.joinClones(photos)) }
    }

    fun discardUnfinished() {
        _unfinished.value = UnfinishedShot()
        applyLooks()
    }

    private fun takeDouble() = shoot {
        val person = _unfinished.value.photos.firstOrNull()
        if (person == null) {
            val cutout = cutOut()
            _unfinished.value = UnfinishedShot(listOf(capture()), listOfNotNull(cutout))
            applyLooks()
        } else {
            val scene = capture()
            discardUnfinished()
            process { finish(shots.doubleExposure(person, scene)) }
        }
    }

    /** Null khi máy không chạy được hiệu ứng lúc ngắm. Khi đó vẫn ghép được, chỉ là không thấy trước. */
    private suspend fun cutOut(): Cutout? = effects?.let { shots.cutOut(it, _state.value.quarterTurn) }

    private fun takeTrail() = shoot {
        val effects = effects ?: throw IllegalStateException("Live effects are needed for trails")
        try {
            val trail = shots.trail(effects, _state.value.quarterTurn) { _burst.value = it }
            finish(trail)
        } finally {
            _burst.value = 0f
        }
    }

    private fun startStacking() {
        val effects = effects ?: return _state.update { it.copy(error = R.string.error_effects) }
        effects.startStacking(_state.value.modes.stacking)
        _state.update { it.copy(stacking = true, error = null, shots = it.shots + 1) }
    }

    private fun finishStacking() {
        val effects = effects ?: return
        _state.update { it.copy(stacking = false) }
        shoot { finish(shots.finishStacking(effects, _state.value.quarterTurn)) }
    }

    private suspend fun capture(): Uri = session.capture(
        location = lastLocation,
        onStarted = { _state.update { it.copy(shots = it.shots + 1) } },
    )

    /** Ảnh cuối cùng của một lần bấm máy. */
    private fun finish(photo: Uri) {
        _state.update { it.copy(lastPhoto = photo, lastIsVideo = false) }
        if (_state.value.settings.stampOnCapture) saveStampedCopy(photo)
    }

    /** Một lần bấm máy. Nút chụp khóa lại cho tới khi [work] xong. */
    private fun shoot(work: suspend () -> Unit) {
        if (!_state.value.ready || _state.value.capturing) return
        _state.update { it.copy(capturing = true, error = null) }
        viewModelScope.launch {
            guarded(R.string.error_capture, work)
            _state.update { it.copy(capturing = false) }
        }
    }

    /** Phần xử lý chậm sau khi chụp. Không khóa nút chụp, nên chụp tiếp được ngay. */
    private fun process(work: suspend () -> Unit) {
        _state.update { it.copy(processing = it.processing + 1) }
        viewModelScope.launch {
            guarded(R.string.error_process, work)
            _state.update { it.copy(processing = it.processing - 1) }
        }
    }

    private suspend fun guarded(@StringRes message: Int, work: suspend () -> Unit) {
        try {
            work()
        } catch (e: CancellationException) {
            throw e
        } catch (e: NobodyFoundException) {
            Log.i(TAG, "Nobody in the picture", e)
            _state.update { it.copy(error = R.string.error_nobody) }
        } catch (e: Exception) {
            Log.e(TAG, "Cannot save photo", e)
            _state.update { it.copy(error = message) }
        } catch (e: OutOfMemoryError) {
            Log.e(TAG, "Not enough memory for the photo", e)
            _state.update { it.copy(error = message) }
        }
    }

    private fun saveStampedCopy(photo: Uri) {
        viewModelScope.launch {
            try {
                withContext(stampDispatcher) { stampedCopy.save(photo) }
            } catch (e: IOException) {
                Log.e(TAG, "Cannot save the stamped copy", e)
                _state.update { it.copy(error = R.string.error_stamp) }
            } catch (e: OutOfMemoryError) {
                Log.e(TAG, "Not enough memory to stamp the photo", e)
                _state.update { it.copy(error = R.string.error_stamp) }
            }
        }
    }

    /** Cập nhật vị trí trong lúc màn hình đang mở, chỉ khi người dùng đã bật lưu vị trí. */
    private fun followLocation() {
        locationJob?.cancel()
        lastLocation = null
        if (!_state.value.settings.saveLocation) return
        locationJob = viewModelScope.launch {
            while (true) {
                location.current()?.let { lastLocation = it }
                delay(LOCATION_INTERVAL_MILLIS)
            }
        }
    }

    /** Gọi khi màn hình camera hiện ra, đi cùng [onScreenStopped]. */
    fun onScreenStarted() {
        followLocation()
        sceneJob?.cancel()
        sceneJob = viewModelScope.launch { followScene() }
        guidanceJob?.cancel()
        guidanceJob = viewModelScope.launch {
            val engine = GuidanceEngine()
            val autoShutter = AutoShutter()
            while (true) {
                val now = System.nanoTime()
                // Camera vừa dừng hoặc model bị kẹt thì khung xương cuối không còn đúng nữa.
                val frame = analyzer.pose.value?.takeIf { now - it.capturedAtNanos < STALE_AFTER_NANOS }
                val person = frame?.let { Person.from(it.landmarks, it.aspectRatio) }
                val state = _state.value
                _guidance.value = engine.update(
                    Scene(
                        person = person,
                        tiltDegrees = tiltMeter.degrees,
                        brightness = frame?.brightness,
                        frontCamera = state.lens == Lens.FRONT,
                        staged = _stage.value != null,
                    ),
                    now,
                )
                val seen = person?.figure()
                followPose(seen?.figure, now)
                watchScene(state)
                stagePerson(person, seen, frame?.aspectRatio ?: _photo.value.aspectRatio, now)
                face = person?.head?.let { faceOnPreview(it, frame, mirrored = state.lens == Lens.FRONT) }
                if (state.ready && _manual.value.focusDiopters == null) followFace(now)
                if (state.settings.gesture && gestureTrigger.update(person?.handRaised() == true, now)) onGesture()
                if (state.settings.remote) {
                    val boothNow = booth.state.value
                    remote.send(
                        RemoteStatus(
                            countdown = maxOf(state.countdown, boothNow.countdown),
                            busy = state.capturing,
                            recording = video.state.value != null,
                            films = state.modes.films,
                        ),
                    )
                }
                if (state.ready && state.modes.guides && state.autoShutter && !state.capturing && state.countdown == 0) {
                    // Đã chọn dáng thì phải đúng cả dáng mới tự chụp.
                    val posed = _poseChoice.value.picked == null || _poseProgress.value?.matched == true
                    val stage = _stage.value
                    val framed = when {
                        stage != null -> _guidance.value == Guidance.Good && stage.ready
                        person != null -> _guidance.value == Guidance.Good
                        else -> _guidance.value == Guidance.None && _scene.value?.advice?.aligned == true
                    }
                    val progress = autoShutter.update(framed && posed, now)
                    _autoProgress.value = if (progress < 1f) progress else 0f
                    if (progress == 1f) takePhoto()
                }
                delay(GUIDANCE_INTERVAL_MILLIS)
            }
        }
    }

    fun onScreenStopped() {
        locationJob?.cancel()
        guidanceJob?.cancel()
        sceneJob?.cancel()
        analyzer.sceneWanted = false
        sceneCoach.reset()
        stageCoach.reset()
        _scene.value = null
        _sceneMillis.value = null
        _stage.value = null
        _guidance.value = Guidance.None
        _autoProgress.value = 0f
        // Camera đóng theo màn hình, nên dừng ngay để video kịp ghi xong.
        video.stop()
        _state.update { it.copy(stacking = false) }
        // Camera đóng nên không chụp tiếp được. Ảnh đang xem lại thì vẫn giữ.
        if (booth.state.value.running) stopBooth()
        resetControls()
    }

    private fun followFace(now: Long) {
        if (!_state.value.settings.autoFace || _focus.value != null) return
        when (val action = faceFocus.update(face, now)) {
            is FaceFocus.Action.Focus -> session.focusAt(action.face.x, action.face.y)
            FaceFocus.Action.Release -> session.releaseFocus()
            null -> Unit
        }
    }

    private fun faceOnPreview(head: Person.Head, frame: PoseFrame, mirrored: Boolean): Face {
        val center = PoseLandmark(head.centerX, head.centerY, 1f).rotated(frame.photoToPreviewDegrees)
        return Face(
            x = (if (mirrored) 1 - center.x else center.x).coerceIn(0f, 1f),
            y = center.y.coerceIn(0f, 1f),
            size = head.height,
        )
    }

    fun onPoseDrawn(frame: PoseFrame) = analyzer.onDrawn(frame)

    fun onGravity(x: Float, y: Float, z: Float) {
        tiltMeter.add(x, y, z)
        // Cảm biến luôn rung nhẹ. Làm tròn để màn hình không vẽ lại khi mắt không thấy khác.
        _tilt.value = tiltMeter.degrees?.let { (it * 5).roundToInt() / 5f }
    }

    fun onDeviceOrientation(degrees: Int) {
        val turn = quarterTurn(degrees) ?: return
        session.setQuarterTurn(turn)
        effects?.quarterTurn = turn
        _state.update { it.copy(quarterTurn = turn) }
    }

    override fun onCleared() {
        remote.stop()
        analyzer.onUpright = null
        effects?.close()
        studio.close()
        analyzer.close()
    }

    private companion object {
        const val TAG = "CamX"
        const val GUIDANCE_INTERVAL_MILLIS = 100L
        const val STALE_AFTER_NANOS = 1_000_000_000L

        /** Người mẫu bị che một chút thì chưa vội chuyển sang gợi ý cảnh. */
        const val ALONE_AFTER_NANOS = 1_200_000_000L

        /** Vai rộng hơn chừng này phần chiều ngang ảnh là chụp cận. */
        const val CLOSE_UP_WIDTH = 0.38f

        /** Cỡ người khi chưa thấy ai, giống viền dáng chờ sẵn trong khung. */
        const val DEFAULT_TORSO = 0.2f
        const val LOCATION_INTERVAL_MILLIS = 60_000L
        const val FOCUS_TIMEOUT_MILLIS = 5_000L
        const val BRIGHTEN_EV = 1f
        const val MAX_CLONES = 5
        const val SCREEN_FLASH_MILLIS = 250L
        const val BOOTH_SIDE = 2400
        const val BURST_SIDE = 2400
        const val NIGHT_SHOTS = 6
        const val CLEAN_SHOTS = 6
        const val CLEAN_GAP_MILLIS = 400L
        const val GROUP_SHOTS = 5
        const val GROUP_GAP_MILLIS = 250L
        const val POSE_WAIT_NANOS = 12_000_000_000L
        const val POSE_HOLD_NANOS = 700_000_000L
        const val GESTURE_SECONDS = 3
        const val REFERENCE_ID = "reference"
        const val GHOST_ALPHA = 0.4f
    }
}
