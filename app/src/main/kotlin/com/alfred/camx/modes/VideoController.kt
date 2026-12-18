package com.alfred.camx.modes

import android.location.Location
import android.net.Uri
import android.util.Log
import com.alfred.camx.camera.CameraSession
import com.alfred.camx.camera.RecordingEvent
import com.alfred.camx.camera.VideoRecording
import com.alfred.camx.effects.LiveEffects
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Video đang quay. */
data class RecordingState(
    /** Đã ghi thật, không còn đang chuẩn bị. */
    val started: Boolean = false,
    val paused: Boolean = false,
    /** Đã bấm dừng, đang ghi nốt file. */
    val stopping: Boolean = false,
    /** Null là video này không có tiếng. */
    val muted: Boolean? = null,
    val seconds: Int = 0,
    /** Quay nhanh không tạm dừng được, vì mốc giờ của khung hình sẽ sai. */
    val canPause: Boolean = true,
)

/** Quay, tạm dừng và dừng. Mọi hàm chỉ gọi trên main thread. */
class VideoController(
    private val session: CameraSession,
    private val onSaved: (Uri) -> Unit,
    private val onFailed: () -> Unit,
) {
    private val _state = MutableStateFlow<RecordingState?>(null)

    /** Null khi không quay. */
    val state: StateFlow<RecordingState?> = _state.asStateFlow()

    private var recording: VideoRecording? = null

    /**
     * @param effects đang vẽ lên video, null nếu không có.
     * @param withSound phải có quyền micro.
     * @param speedUp 1 là tốc độ thường.
     */
    fun start(location: Location?, withSound: Boolean, speedUp: Int, effects: LiveEffects?) {
        if (_state.value != null) return
        _state.value = RecordingState(muted = if (withSound) false else null, canPause = speedUp == 1)
        recording = session.record(location, muted = if (withSound) false else null) { event ->
            when (event) {
                RecordingEvent.Started -> {
                    effects?.onRecordingStarted(speedUp)
                    _state.update { it?.copy(started = true) }
                }
                is RecordingEvent.Progress -> _state.update { it?.copy(seconds = (event.durationNanos / 1_000_000_000).toInt()) }
                // Báo kết quả trước khi xóa trạng thái quay, để ai thấy đã quay xong là thấy luôn video vừa lưu.
                is RecordingEvent.Saved -> {
                    onSaved(event.video)
                    end(effects)
                }
                is RecordingEvent.Failed -> {
                    Log.e("CamX", "Recording failed", event.cause)
                    onFailed()
                    end(effects)
                }
            }
        }
    }

    private fun end(effects: LiveEffects?) {
        effects?.onRecordingStopped()
        recording = null
        _state.value = null
    }

    fun togglePause() {
        val current = _state.value?.takeIf { it.started && it.canPause && !it.stopping } ?: return
        if (current.paused) recording?.resume() else recording?.pause()
        _state.value = current.copy(paused = !current.paused)
    }

    fun toggleMute() {
        val current = _state.value ?: return
        val muted = current.muted ?: return
        recording?.mute(!muted)
        _state.value = current.copy(muted = !muted)
    }

    fun stop() {
        val current = _state.value?.takeIf { !it.stopping } ?: return
        _state.value = current.copy(stopping = true)
        recording?.stop()
    }
}
