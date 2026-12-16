package com.alfred.camx

import android.app.Application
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
import com.alfred.camx.camera.CameraSession
import com.alfred.camx.camera.Lens
import com.alfred.camx.camera.quarterTurn
import com.alfred.camx.guidance.Guidance
import com.alfred.camx.guidance.GuidanceEngine
import com.alfred.camx.guidance.Person
import com.alfred.camx.guidance.Scene
import com.alfred.camx.guidance.TiltMeter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CameraUiState(
    val lens: Lens = Lens.BACK,
    val lenses: List<Lens> = emptyList(),
    val ready: Boolean = false,
    val capturing: Boolean = false,
    val skeletonOn: Boolean = true,
    /** Hướng cầm máy theo chiều kim đồng hồ: 0, 90, 180 hoặc 270. */
    val quarterTurn: Int = 0,
    val lastPhoto: Uri? = null,
    @get:StringRes val error: Int? = null,
)

class CameraViewModel(application: Application) : AndroidViewModel(application) {
    private val analyzer = PoseAnalyzer(application)
    private val session = CameraSession(application, analyzer.executor, analyzer)
    private val tiltMeter = TiltMeter()
    private var guidanceJob: Job? = null

    private val _state = MutableStateFlow(CameraUiState())
    val state: StateFlow<CameraUiState> = _state.asStateFlow()
    val surfaceRequest: StateFlow<SurfaceRequest?> = session.surfaceRequest
    val pose: StateFlow<PoseFrame?> = analyzer.pose
    val analysisStatus: StateFlow<AnalysisStatus> = analyzer.status

    private val _guidance = MutableStateFlow<Guidance>(Guidance.None)
    val guidance: StateFlow<Guidance> = _guidance.asStateFlow()

    suspend fun openCamera(owner: LifecycleOwner, requested: Lens) {
        _state.update { it.copy(ready = false, error = null) }
        try {
            val lenses = session.availableLenses()
            val lens = requested.takeIf { it in lenses } ?: lenses.firstOrNull()
            if (lens == null) {
                _state.update { it.copy(error = R.string.error_no_camera) }
                return
            }
            analyzer.start(previewRotationDegrees = session.bind(owner, lens))
            _state.update { it.copy(lens = lens, lenses = lenses, ready = true) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Cannot open camera", e)
            _state.update { it.copy(error = R.string.error_camera) }
        }
    }

    fun switchLens() {
        _state.update { current ->
            current.copy(lens = current.lenses.firstOrNull { it != current.lens } ?: current.lens)
        }
    }

    /** Ẩn hoặc hiện khung xương và bảng số đo. Gợi ý bố cục vẫn chạy. */
    fun toggleSkeleton() = _state.update { it.copy(skeletonOn = !it.skeletonOn) }

    /** Gọi khi màn hình camera hiện ra, đi cùng [stopGuidance]. */
    fun startGuidance() {
        guidanceJob?.cancel()
        guidanceJob = viewModelScope.launch {
            val engine = GuidanceEngine()
            while (true) {
                val now = System.nanoTime()
                _guidance.value = engine.update(currentScene(now), now)
                delay(GUIDANCE_INTERVAL_MILLIS)
            }
        }
    }

    fun stopGuidance() {
        guidanceJob?.cancel()
        _guidance.value = Guidance.None
    }

    private fun currentScene(nowNanos: Long): Scene {
        // Camera vừa dừng hoặc model bị kẹt thì khung xương cuối không còn đúng nữa.
        val frame = analyzer.pose.value?.takeIf { nowNanos - it.capturedAtNanos < STALE_AFTER_NANOS }
        return Scene(
            person = frame?.let { Person.from(it.landmarks, it.aspectRatio) },
            tiltDegrees = tiltMeter.degrees,
            brightness = frame?.brightness,
            frontCamera = _state.value.lens == Lens.FRONT,
        )
    }

    fun onGravity(x: Float, y: Float, z: Float) = tiltMeter.add(x, y, z)

    fun onPoseDrawn(frame: PoseFrame) = analyzer.onDrawn(frame)

    fun takePhoto() {
        if (!_state.value.ready || _state.value.capturing) return
        _state.update { it.copy(capturing = true, error = null) }
        viewModelScope.launch {
            try {
                val uri = session.capture()
                _state.update { it.copy(lastPhoto = uri) }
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

    fun onDeviceOrientation(degrees: Int) {
        val turn = quarterTurn(degrees) ?: return
        session.setQuarterTurn(turn)
        _state.update { it.copy(quarterTurn = turn) }
    }

    fun onNoPhotoViewer() = _state.update { it.copy(error = R.string.error_no_viewer) }

    override fun onCleared() = analyzer.close()

    private companion object {
        const val TAG = "CamX"
        const val GUIDANCE_INTERVAL_MILLIS = 100L
        const val STALE_AFTER_NANOS = 1_000_000_000L
    }
}
