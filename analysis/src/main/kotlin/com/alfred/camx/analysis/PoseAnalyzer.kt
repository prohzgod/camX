package com.alfred.camx.analysis

import android.content.Context
import android.graphics.Bitmap
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface AnalysisStatus {
    data object Starting : AnalysisStatus
    data class Running(val onGpu: Boolean, val thermalStatus: Int, val performance: Performance) : AnalysisStatus

    /** Máy quá nóng nên tạm dừng phân tích. */
    data object Overheated : AnalysisStatus
    data object Failed : AnalysisStatus
}

/**
 * Nhận khung hình từ CameraX và phát ra khung xương.
 *
 * Mỗi lúc chỉ có một khung hình trong model. Khung tới khi model đang bận bị bỏ, để kết quả luôn
 * thuộc về hình ảnh mới nhất thay vì xếp hàng và trễ dần.
 */
class PoseAnalyzer(context: Context) : ImageAnalysis.Analyzer, AutoCloseable {
    private val context = context.applicationContext
    private val gpuHealth = GpuHealth(this.context)
    private val powerManager = this.context.getSystemService(PowerManager::class.java)
    private val pacer = FramePacer()
    private val tracker = PerformanceTracker()
    private val closeUp = CloseUpMask(this.context)

    /** Luồng duy nhất được chạm vào [detector], [buffer], [upright] và [lastTimestampMillis]. */
    val executor: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "pose-analysis") }

    private val _pose = MutableStateFlow<PoseFrame?>(null)

    /** Khung xương mới nhất, null khi không thấy người. */
    val pose: StateFlow<PoseFrame?> = _pose.asStateFlow()

    private val _scene = MutableStateFlow<SceneFrame?>(null)

    /** Khoảng ba khung mỗi giây, để tìm bố cục của cảnh và vẽ viền người. Chỉ có khi [sceneWanted]. */
    val scene: StateFlow<SceneFrame?> = _scene.asStateFlow()

    /** Tắt đi khi không ai dùng tới [scene], cho nhẹ. */
    @Volatile
    var sceneWanted = false

    private val _histogram = MutableStateFlow<Histogram?>(null)

    /** Biểu đồ sáng tối của khung hình, vài lần mỗi giây. Chỉ có khi [histogramWanted]. */
    val histogram: StateFlow<Histogram?> = _histogram.asStateFlow()

    /**
     * Nhận khung hình đã xoay cho người đứng thẳng, ngay trên luồng phân tích. Ảnh này dùng lại cho khung sau, nên
     * phải chép ra trước khi trả về.
     */
    @Volatile
    var onUpright: ((Bitmap) -> Unit)? = null

    @Volatile
    var histogramWanted = false
        set(value) {
            field = value
            if (!value) _histogram.value = null
        }

    /**
     * Nhận người trong từng khung hình đưa qua [offer], kèm mặt nạ. Chạy trên luồng của MediaPipe.
     * Landmarks rỗng và mask null nếu không có ai.
     */
    @Volatile
    var onPerson: ((PersonFrame) -> Unit)? = null

    private val _status = MutableStateFlow<AnalysisStatus>(AnalysisStatus.Starting)
    val status: StateFlow<AnalysisStatus> = _status.asStateFlow()

    private val pending = AtomicReference<PendingFrame?>(null)
    private var detector: PoseDetector? = null
    private var buffer: Bitmap? = null
    private val upright = UprightBitmap()
    private var lastTimestampMillis = 0L
    private var lastSceneNanos = 0L
    private var lastHistogramNanos = 0L

    @Volatile
    private var lastOfferedNanos = 0L

    @Volatile
    private var onGpu = false

    @Volatile
    private var previewRotationDegrees = 0

    @Volatile
    private var thermalStatus = powerManager.currentThermalStatus

    @Volatile
    private var lastPublishedNanos = 0L

    private val thermalListener = PowerManager.OnThermalStatusChangedListener { thermalStatus = it }

    init {
        powerManager.addThermalStatusListener(executor, thermalListener)
    }

    /**
     * Xóa khung xương và số đo cũ. Gọi mỗi khi mở camera.
     *
     * @param previewRotationDegrees góc xoay từ ảnh của cảm biến sang preview.
     */
    fun start(previewRotationDegrees: Int) {
        this.previewRotationDegrees = previewRotationDegrees
        pending.set(null)
        tracker.reset()
        lastPublishedNanos = 0
        lastOfferedNanos = 0
        _pose.value = null
        _scene.value = null
        _status.value = AnalysisStatus.Starting
    }

    /** Giao diện gọi khi vẽ [frame] lần đầu, để đo độ trễ mà người dùng thật sự thấy. */
    fun onDrawn(frame: PoseFrame) {
        val now = System.nanoTime()
        tracker.recordDrawn(now - frame.detectedAtNanos, now - frame.capturedAtNanos)
    }

    override fun analyze(image: ImageProxy) {
        image.use(::analyzeFrame)
    }

    /** Khung hình lúc này có được nhận không, hỏi trước để khỏi đọc ảnh từ GPU một cách vô ích. */
    fun wantsFrame(sensorNanos: Long): Boolean {
        val fps = analysisFps(thermalStatus) * 2
        return fps > 0 && !isBusy() && sensorNanos - lastOfferedNanos >= 1_000_000_000L / fps - 10_000_000L
    }

    /**
     * Phân tích một khung hình lấy từ GPU thay vì từ CameraX, rồi báo kết quả qua [pose], [scene] và [onPerson].
     *
     * @param bitmap cùng chiều với preview, không lật gương. Không được sửa nữa sau khi gọi.
     * @param uprightDegrees góc xoay thuận chiều kim đồng hồ để người trong ảnh đứng thẳng.
     */
    fun offer(bitmap: Bitmap, uprightDegrees: Int, sensorNanos: Long) {
        lastOfferedNanos = sensorNanos
        if (executor.isShutdown) return
        executor.execute {
            val arrivedAt = System.nanoTime()
            when {
                analysisFps(thermalStatus) == 0 -> rest()
                isBusy() -> Unit
                detector == null -> openDetector()
                else -> submit(bitmap, uprightDegrees, -uprightDegrees, sensorNanos, arrivedAt, wantsMask = true)
            }
        }
    }

    private fun rest() {
        _pose.value = null
        _status.value = AnalysisStatus.Overheated
        onPerson?.invoke(PersonFrame(0, emptyList(), null, 0))
    }

    private fun analyzeFrame(frame: ImageProxy) {
        val arrivedAt = System.nanoTime()
        val fps = analysisFps(thermalStatus)
        if (fps == 0) {
            rest()
            return
        }
        val sensorNanos = frame.imageInfo.timestamp
        if (isBusy() || !pacer.accept(sensorNanos, fps)) return
        if (detector == null) {
            // Mở model mất tới vài giây, lúc xong thì khung hình này đã cũ.
            openDetector()
            return
        }

        val rotation = frame.imageInfo.rotationDegrees
        submit(frame.copyToBuffer(), rotation, previewRotationDegrees - rotation, sensorNanos, arrivedAt, wantsMask = false)
    }

    private fun submit(
        source: Bitmap,
        uprightDegrees: Int,
        toPreviewDegrees: Int,
        sensorNanos: Long,
        arrivedAt: Long,
        wantsMask: Boolean,
    ) {
        val detector = detector ?: return
        val bitmap = upright.rotate(source, uprightDegrees)
        val brightness = BrightnessMap.from(bitmap)
        onUpright?.invoke(bitmap)
        if (histogramWanted && arrivedAt - lastHistogramNanos >= HISTOGRAM_EVERY_NANOS) {
            lastHistogramNanos = arrivedAt
            _histogram.value = Histogram.from(bitmap)
        }
        val photoToPreviewDegrees = toPreviewDegrees.mod(360)
        val scene = if (sceneWanted && arrivedAt - lastSceneNanos >= SCENE_EVERY_NANOS) {
            lastSceneNanos = arrivedAt
            SceneImage.from(bitmap)
        } else {
            null
        }
        lastTimestampMillis = maxOf(SystemClock.uptimeMillis(), lastTimestampMillis + 1)
        val now = System.nanoTime()
        pending.set(
            PendingFrame(
                timestampMillis = lastTimestampMillis,
                capturedAtNanos = captureTimeNanos(sensorNanos, now, SystemClock.elapsedRealtimeNanos()),
                arrivedAtNanos = arrivedAt,
                sentAtNanos = now,
                photoToPreviewDegrees = photoToPreviewDegrees,
                aspectRatio = bitmap.width.toFloat() / bitmap.height,
                brightness = brightness,
                scene = scene,
                sensorNanos = sensorNanos,
                wantsMask = wantsMask,
                // Ảnh xoay nằm trong vùng nhớ dùng chung cho khung sau, nên chỉ giữ được ảnh đã thẳng sẵn.
                image = bitmap.takeIf { wantsMask && it === source },
            ),
        )
        try {
            detector.detect(bitmap, lastTimestampMillis)
        } catch (e: RuntimeException) {
            onDetectorError(e)
        }
    }

    private fun isBusy(): Boolean {
        val current = pending.get() ?: return false
        // Phòng khi MediaPipe bỏ khung hình mà không báo, nếu không phân tích sẽ đứng mãi.
        return System.nanoTime() - current.sentAtNanos < STUCK_AFTER_NANOS
    }

    private fun onResult(timestampMillis: Long, landmarks: List<PoseLandmark>, readMask: () -> PersonMask?) {
        val now = System.nanoTime()
        val frame = pending.get()
        // Kết quả của camera cũ hoặc của khung đã bị coi là kẹt.
        if (frame == null || frame.timestampMillis != timestampMillis || !pending.compareAndSet(frame, null)) return

        tracker.recordResult(
            nowNanos = now,
            cameraNanos = frame.arrivedAtNanos - frame.capturedAtNanos,
            prepareNanos = frame.sentAtNanos - frame.arrivedAtNanos,
            modelNanos = now - frame.sentAtNanos,
        )
        _pose.value = if (landmarks.isEmpty()) {
            null
        } else {
            PoseFrame(
                landmarks = landmarks,
                photoToPreviewDegrees = frame.photoToPreviewDegrees,
                aspectRatio = frame.aspectRatio,
                brightness = frame.brightness,
                capturedAtNanos = frame.capturedAtNanos,
                detectedAtNanos = now,
            )
        }
        val mask = if (landmarks.isNotEmpty() && (frame.scene != null || frame.wantsMask)) readMask() else null
        if (frame.wantsMask) {
            val exact = if (mask != null && frame.image != null) refine(frame.image, mask) else mask
            onPerson?.invoke(PersonFrame(frame.sensorNanos, landmarks, exact, frame.photoToPreviewDegrees))
        }
        if (frame.scene != null) {
            _scene.value = SceneFrame(frame.scene, frame.photoToPreviewDegrees, landmarks, mask)
        }
        if (now - lastPublishedNanos >= PUBLISH_EVERY_NANOS) {
            if (onGpu && lastPublishedNanos == 0L) gpuHealth.onSuccess()
            lastPublishedNanos = now
            val status = AnalysisStatus.Running(onGpu, thermalStatus, tracker.snapshot(now))
            _status.value = status
            Log.i(TAG, status.toString())
        }
    }

    private fun refine(image: Bitmap, mask: PersonMask): PersonMask = try {
        closeUp.refine(image, mask)
    } catch (e: RuntimeException) {
        Log.w(TAG, "Cannot refine the close-up mask", e)
        mask
    }

    /** Thử GPU trước, hỏng thì dùng CPU. */
    private fun openDetector() {
        if (_status.value == AnalysisStatus.Failed) return
        if (gpuHealth.usable) {
            gpuHealth.onAttempt()
            try {
                createDetector(useGpu = true)
                return
            } catch (e: RuntimeException) {
                Log.w(TAG, "GPU unavailable, using CPU", e)
                gpuHealth.onFailure()
            }
        }
        try {
            createDetector(useGpu = false)
        } catch (e: RuntimeException) {
            Log.e(TAG, "Cannot open pose model", e)
            _status.value = AnalysisStatus.Failed
        }
    }

    private fun createDetector(useGpu: Boolean) {
        var created: PoseDetector? = null
        created = PoseDetector(context, useGpu, ::onResult) { error ->
            // Lỗi có thể tới muộn, sau khi model hỏng đã được thay bằng model mới.
            if (!executor.isShutdown) executor.execute { if (detector === created) onDetectorError(error) }
        }
        detector = created
        onGpu = useGpu
    }

    /** Chạy trên [executor]. Đóng model hỏng; khung hình sau sẽ mở lại, trên CPU nếu lỗi do GPU. */
    private fun onDetectorError(error: RuntimeException) {
        Log.e(TAG, "Pose detection failed, onGpu=$onGpu", error)
        if (onGpu) {
            gpuHealth.onFailure()
        } else {
            _status.value = AnalysisStatus.Failed
        }
        closeDetector()
        pending.set(null)
        _pose.value = null
    }

    private fun closeDetector() {
        try {
            detector?.close()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Cannot close pose model cleanly", e)
        }
        detector = null
    }

    private fun ImageProxy.copyToBuffer(): Bitmap {
        val plane = planes[0]
        // Một số máy chèn thêm byte ở cuối mỗi hàng, lúc đó phải để CameraX chép từng hàng.
        if (plane.rowStride != width * plane.pixelStride) return toBitmap()
        val target = buffer?.takeIf { it.width == width && it.height == height }
            ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { buffer = it }
        plane.buffer.rewind()
        target.copyPixelsFromBuffer(plane.buffer)
        return target
    }

    override fun close() {
        powerManager.removeThermalStatusListener(thermalListener)
        executor.execute {
            closeDetector()
            closeUp.close()
        }
        executor.shutdown()
    }

    private class PendingFrame(
        val timestampMillis: Long,
        val capturedAtNanos: Long,
        val arrivedAtNanos: Long,
        val sentAtNanos: Long,
        val photoToPreviewDegrees: Int,
        val aspectRatio: Float,
        val brightness: BrightnessMap,
        val scene: SceneImage?,
        val sensorNanos: Long,
        val wantsMask: Boolean,
        val image: Bitmap?,
    )

    private companion object {
        const val TAG = "CamXPose"

        /** Cảnh không cử động, nên khoảng ba lần mỗi giây là đủ theo kịp tay người xoay máy. */
        const val SCENE_EVERY_NANOS = 300_000_000L
        const val HISTOGRAM_EVERY_NANOS = 150_000_000L
        const val STUCK_AFTER_NANOS = 2_000_000_000L
        const val PUBLISH_EVERY_NANOS = 2_000_000_000L
    }
}
