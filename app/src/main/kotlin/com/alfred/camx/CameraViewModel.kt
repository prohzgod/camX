package com.alfred.camx

import android.app.Application
import android.location.Location
import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.camera.core.SurfaceRequest
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewModelScope
import com.alfred.camx.analysis.AnalysisStatus
import com.alfred.camx.analysis.PoseAnalyzer
import com.alfred.camx.analysis.PoseFrame
import com.alfred.camx.analysis.PoseLandmark
import com.alfred.camx.analysis.rotated
import com.alfred.camx.camera.CameraSession
import com.alfred.camx.camera.Lens
import com.alfred.camx.camera.quarterTurn
import com.alfred.camx.guidance.AutoShutter
import com.alfred.camx.guidance.Face
import com.alfred.camx.guidance.FaceFocus
import com.alfred.camx.guidance.Figure
import com.alfred.camx.guidance.Guidance
import com.alfred.camx.guidance.GuidanceEngine
import com.alfred.camx.guidance.ModelPose
import com.alfred.camx.guidance.Person
import com.alfred.camx.guidance.PoseCoach
import com.alfred.camx.guidance.PoseLibrary
import com.alfred.camx.guidance.PoseProgress
import com.alfred.camx.guidance.PoseSuggester
import com.alfred.camx.guidance.Scene
import com.alfred.camx.guidance.TiltMeter
import com.alfred.camx.guidance.scene.CompositionKind
import com.alfred.camx.guidance.scene.SceneCoach
import com.alfred.camx.guidance.scene.findCompositions
import com.alfred.camx.pose.FavoritePoses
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
    @get:StringRes val error: Int? = null,
)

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
    private val tiltMeter = TiltMeter()
    private val faceFocus = FaceFocus()

    private val favoriteStore = FavoritePoses(application)

    /** Null cho tới khi đọc xong thư viện dáng. */
    private var suggester: PoseSuggester? = null
    private val coach = PoseCoach()
    private val sceneCoach = SceneCoach()
    private var guidanceJob: Job? = null
    private var sceneJob: Job? = null
    private var countdownJob: Job? = null
    private var focusTimeoutJob: Job? = null
    private var locationJob: Job? = null

    /** Lần cuối thấy người trong khung. */
    private var personSeenNanos = 0L

    /** Vị trí gần nhất, lấy sẵn để lúc bấm chụp không phải chờ. */
    private var lastLocation: Location? = null

    /** Đóng dấu từng ảnh một: hai ảnh lớn cùng lúc dễ làm cạn bộ nhớ. */
    private val stampDispatcher = Dispatchers.Default.limitedParallelism(1)

    /** Mặt trong khung hình gần nhất, theo tọa độ preview. */
    private var face: Face? = null

    private val _state = MutableStateFlow(CameraUiState(settings = settingsStore.load()))
    val state: StateFlow<CameraUiState> = _state.asStateFlow()
    val surfaceRequest: StateFlow<SurfaceRequest?> = session.surfaceRequest
    val pose: StateFlow<PoseFrame?> = analyzer.pose
    val analysisStatus: StateFlow<AnalysisStatus> = analyzer.status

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

    /** Gợi ý cho cảnh không có người. Null khi có người, đang dùng camera trước, hoặc cảnh không có bố cục nào rõ. */
    private val _scene = MutableStateFlow<SceneView?>(null)
    val scene: StateFlow<SceneView?> = _scene.asStateFlow()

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
    }

    suspend fun openCamera(owner: LifecycleOwner, requested: Lens) {
        _state.update { it.copy(ready = false, error = null) }
        resetControls()
        try {
            val lenses = session.availableLenses()
            val lens = requested.takeIf { it in lenses } ?: lenses.firstOrNull()
            if (lens == null) {
                _state.update { it.copy(error = R.string.error_no_camera) }
                return
            }
            val camera = session.bind(owner, lens)
            analyzer.start(camera.previewRotationDegrees)
            session.setFlash(_state.value.settings.flash)
            _state.update {
                it.copy(
                    lens = lens,
                    lenses = lenses,
                    ready = true,
                    hasFlash = camera.hasFlash,
                    zoomRange = camera.zoomRange,
                    exposureRange = camera.exposureRange,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Cannot open camera", e)
            _state.update { it.copy(error = R.string.error_camera) }
        }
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
    }

    fun switchLens() {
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

    /** Có người, hoặc đã chọn dáng và đang chờ người mẫu, thì không nói chuyện phong cảnh. */
    private fun wantsScene(person: Person?, now: Long): Boolean {
        if (person != null) personSeenNanos = now
        val state = _state.value
        return state.ready &&
            state.settings.scenes &&
            state.lens == Lens.BACK &&
            analysisStatus.value !is AnalysisStatus.Overheated &&
            _poseChoice.value.picked == null &&
            now - personSeenNanos > ALONE_AFTER_NANOS
    }

    private fun watchScene(wanted: Boolean) {
        if (wanted == analyzer.sceneWanted) return
        analyzer.sceneWanted = wanted
        if (!wanted) {
            sceneCoach.reset()
            _scene.value = null
            _sceneMillis.value = null
        }
    }

    private suspend fun followScene() = analyzer.scene.filterNotNull().collectLatest { frame ->
        val started = System.nanoTime()
        val found = withContext(Dispatchers.Default) { findCompositions(frame.image) }
        _sceneMillis.value = (System.nanoTime() - started) / 1e6f
        // Trong lúc tìm, có thể đã có người bước vào khung.
        if (!analyzer.sceneWanted) return@collectLatest
        _scene.value = sceneCoach.update(found, System.nanoTime())
            ?.let { SceneView(it, frame.photoToPreviewDegrees, frame.image.aspectRatio) }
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
        if (!_state.value.settings.poses) return
        val suggestions = suggester?.update(figure, now).orEmpty()
        _poseChoice.update { it.copy(suggestions = suggestions) }
        _poseProgress.value = _poseChoice.value.picked?.let { coach.update(figure, it, now) }
    }

    /** Nút chụp: chụp ngay, bắt đầu hẹn giờ, hoặc dừng hẹn giờ đang chạy. */
    fun onShutter() {
        val current = _state.value
        when {
            !current.ready || current.capturing -> Unit
            current.countdown > 0 -> cancelCountdown()
            current.timerSeconds > 0 -> startCountdown(current.timerSeconds)
            else -> takePhoto()
        }
    }

    private fun startCountdown(seconds: Int) {
        countdownJob = viewModelScope.launch {
            for (left in seconds downTo 1) {
                _state.update { it.copy(countdown = left) }
                delay(1000)
            }
            _state.update { it.copy(countdown = 0) }
            takePhoto()
        }
    }

    private fun cancelCountdown() {
        countdownJob?.cancel()
        _state.update { it.copy(countdown = 0) }
    }

    private fun takePhoto() {
        if (!_state.value.ready || _state.value.capturing) return
        _state.update { it.copy(capturing = true, error = null) }
        viewModelScope.launch {
            try {
                val uri = session.capture(
                    location = lastLocation,
                    onStarted = { _state.update { it.copy(shots = it.shots + 1) } },
                )
                _state.update { it.copy(lastPhoto = uri) }
                if (_state.value.settings.stampOnCapture) saveStampedCopy(uri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Cannot save photo", e)
                _state.update { it.copy(error = R.string.error_capture) }
            } finally {
                _state.update { it.copy(capturing = false) }
            }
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
                    Scene(person, tiltMeter.degrees, frame?.brightness, frontCamera = state.lens == Lens.FRONT),
                    now,
                )
                followPose(person?.figure()?.figure, now)
                watchScene(wantsScene(person, now))
                face = person?.head?.let { faceOnPreview(it, frame, mirrored = state.lens == Lens.FRONT) }
                if (state.ready) followFace(now)
                if (state.ready && state.autoShutter && !state.capturing && state.countdown == 0) {
                    // Đã chọn dáng thì phải đúng cả dáng mới tự chụp.
                    val posed = _poseChoice.value.picked == null || _poseProgress.value?.matched == true
                    val framed = _guidance.value == Guidance.Good ||
                        (_guidance.value == Guidance.None && _scene.value?.advice?.aligned == true)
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
        watchScene(wanted = false)
        _guidance.value = Guidance.None
        _autoProgress.value = 0f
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
        _state.update { it.copy(quarterTurn = turn) }
    }

    override fun onCleared() = analyzer.close()

    private companion object {
        const val TAG = "CamX"
        const val GUIDANCE_INTERVAL_MILLIS = 100L
        const val STALE_AFTER_NANOS = 1_000_000_000L

        /** Người mẫu bị che một chút thì chưa vội chuyển sang gợi ý cảnh. */
        const val ALONE_AFTER_NANOS = 1_200_000_000L
        const val LOCATION_INTERVAL_MILLIS = 60_000L
        const val FOCUS_TIMEOUT_MILLIS = 5_000L
        const val BRIGHTEN_EV = 1f
    }
}
