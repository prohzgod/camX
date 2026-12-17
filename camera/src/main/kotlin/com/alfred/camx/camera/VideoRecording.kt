package com.alfred.camx.camera

import android.net.Uri
import androidx.camera.video.Recording

sealed interface RecordingEvent {
    /** Đã bắt đầu ghi thật sự. */
    data object Started : RecordingEvent

    /** @param durationNanos độ dài video tới lúc này, không tính lúc tạm dừng. */
    data class Progress(val durationNanos: Long) : RecordingEvent

    data class Saved(val video: Uri, val durationNanos: Long) : RecordingEvent

    /** @param video phần đã quay vẫn giữ được, nếu có. Ví dụ khi máy hết chỗ trống. */
    data class Failed(val video: Uri?, val cause: Throwable?) : RecordingEvent
}

/** Một video đang quay. Chỉ gọi trên main thread. */
class VideoRecording internal constructor(private val recording: Recording) {
    fun pause() = recording.pause()

    fun resume() = recording.resume()

    fun mute(muted: Boolean) = recording.mute(muted)

    /** Kết quả tới sau, qua [RecordingEvent.Saved]. */
    fun stop() = recording.stop()
}
