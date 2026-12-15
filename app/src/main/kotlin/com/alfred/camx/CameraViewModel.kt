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
import kotlinx.coroutines.CancellationException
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
    val lastPhoto: Uri? = null,
    @get:StringRes val error: Int? = null,
)

class CameraViewModel(application: Application) : AndroidViewModel(application) {
    private val analyzer = PoseAnalyzer(application)
    private val session = CameraSession(application, analyzer.executor, analyzer)
    private var previewRotationDegrees = 0

    private val _state = MutableStateFlow(CameraUiState())
    val state: StateFlow<CameraUiState> = _state.asStateFlow()
    val surfaceRequest: StateFlow<SurfaceRequest?> = session.surfaceRequest
    val pose: StateFlow<PoseFrame?> = analyzer.pose
    val analysisStatus: StateFlow<AnalysisStatus> = analyzer.status

    suspend fun openCamera(owner: LifecycleOwner, requested: Lens) {
        _state.update { it.copy(ready = false, error = null) }
        try {
            val lenses = session.availableLenses()
            val lens = requested.takeIf { it in lenses } ?: lenses.firstOrNull()
            if (lens == null) {
                _state.update { it.copy(error = R.string.error_no_camera) }
                return
            }
            previewRotationDegrees = session.bind(owner, lens)
            applySkeletonSetting(_state.value.skeletonOn)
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

    fun toggleSkeleton() {
        val enabled = !_state.value.skeletonOn
        _state.update { it.copy(skeletonOn = enabled) }
        applySkeletonSetting(enabled)
    }

    private fun applySkeletonSetting(enabled: Boolean) {
        session.setAnalysisEnabled(enabled)
        analyzer.start(previewRotationDegrees)
    }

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

    fun onDeviceOrientation(degrees: Int) = session.setDeviceOrientation(degrees)

    fun onNoPhotoViewer() = _state.update { it.copy(error = R.string.error_no_viewer) }

    override fun onCleared() = analyzer.close()

    private companion object {
        const val TAG = "CamX"
    }
}
