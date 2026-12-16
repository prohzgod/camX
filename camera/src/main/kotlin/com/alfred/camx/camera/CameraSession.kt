package com.alfred.camx.camera

import android.content.ContentValues
import android.content.Context
import android.location.Location
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Size
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Giữ preview, phân tích và chụp ảnh trên cùng một pipeline CameraX, cùng tỉ lệ 4:3.
 *
 * @param analyzer nhận khung hình RGBA cỡ 640 × 480 trên [analyzerExecutor], và phải đóng từng khung.
 */
class CameraSession(
    context: Context,
    analyzerExecutor: Executor,
    analyzer: ImageAnalysis.Analyzer,
) {
    private val context = context.applicationContext

    private val _surfaceRequest = MutableStateFlow<SurfaceRequest?>(null)

    /** Nơi màn hình lấy khung preview để vẽ. Null khi camera chưa sẵn sàng. */
    val surfaceRequest: StateFlow<SurfaceRequest?> = _surfaceRequest.asStateFlow()

    /** Camera đang mở, chỉ chạm tới trên main thread. */
    private var camera: Camera? = null
    private var frontFacing = false

    private val resolutionSelector = ResolutionSelector.Builder()
        .setAspectRatioStrategy(AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO))
        .build()

    private val preview = Preview.Builder()
        .setResolutionSelector(resolutionSelector)
        .build()
        .apply { setSurfaceProvider { request -> _surfaceRequest.value = request } }

    private val imageCapture = ImageCapture.Builder()
        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
        .setResolutionSelector(resolutionSelector)
        .build()

    private val imageAnalysis = ImageAnalysis.Builder()
        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        .setResolutionSelector(
            ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                .setResolutionStrategy(
                    ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
                )
                .build(),
        )
        .build()
        .apply { setAnalyzer(analyzerExecutor, analyzer) }

    suspend fun availableLenses(): List<Lens> {
        val provider = ProcessCameraProvider.awaitInstance(context)
        return Lens.entries.filter { provider.hasCamera(it.selector) }
    }

    /**
     * Mở [lens] và tự đóng, mở lại theo vòng đời của [owner].
     *
     * CameraX chỉ cho bind trên main thread, nhưng `awaitInstance` có thể trả về ở luồng khác
     * tùy dispatcher của nơi gọi, nên phải chuyển luồng ngay tại đây.
     */
    suspend fun bind(owner: LifecycleOwner, lens: Lens): OpenedCamera {
        val provider = ProcessCameraProvider.awaitInstance(context)
        return withContext(Dispatchers.Main.immediate) {
            provider.unbindAll()
            val opened = provider.bindToLifecycle(owner, lens.selector, preview, imageAnalysis, imageCapture)
            camera = opened
            frontFacing = lens == Lens.FRONT
            describe(opened.cameraInfo)
        }
    }

    private fun describe(info: CameraInfo): OpenedCamera {
        val zoom = info.zoomState.value
        val exposure = info.exposureState
        val step = exposure.exposureCompensationStep.toFloat()
        val range = exposure.exposureCompensationRange
        return OpenedCamera(
            previewRotationDegrees = info.sensorRotationDegrees,
            zoomRange = (zoom?.minZoomRatio ?: 1f)..(zoom?.maxZoomRatio ?: 1f),
            exposureRange = if (exposure.isExposureCompensationSupported) range.lower * step..range.upper * step else 0f..0f,
            hasFlash = info.hasFlashUnit(),
        )
    }

    /**
     * Lấy nét, đo sáng và cân bằng trắng tại một điểm trên preview, tọa độ 0..1.
     *
     * Giữ nguyên cho tới khi gọi lại hoặc gọi [releaseFocus]. Phần cứng camera làm hết, nên không tốn
     * thêm CPU. Máy không hỗ trợ thì bỏ qua.
     */
    fun focusAt(previewX: Float, previewY: Float) {
        val camera = camera ?: return
        val (x, y) = previewToSensor(previewX, previewY, camera.cameraInfo.sensorRotationDegrees, frontFacing)
        val point = SurfaceOrientedMeteringPointFactory(1f, 1f, imageAnalysis).createPoint(x, y)
        val action = FocusMeteringAction.Builder(point).disableAutoCancel().build()
        if (camera.cameraInfo.isFocusMeteringSupported(action)) camera.cameraControl.startFocusAndMetering(action)
    }

    /** Trả camera về lấy nét và đo sáng tự động trên cả khung hình. */
    fun releaseFocus() {
        camera?.cameraControl?.cancelFocusAndMetering()
    }

    /** Chỉnh sáng theo EV, làm tròn về nấc gần nhất mà máy có. */
    fun setExposure(ev: Float) {
        val camera = camera ?: return
        val state = camera.cameraInfo.exposureState
        if (!state.isExposureCompensationSupported) return
        val index = (ev / state.exposureCompensationStep.toFloat()).roundToInt()
        camera.cameraControl.setExposureCompensationIndex(state.exposureCompensationRange.clamp(index))
    }

    /** [ratio] phải nằm trong [OpenedCamera.zoomRange]. */
    fun setZoom(ratio: Float) {
        camera?.cameraControl?.setZoomRatio(ratio)
    }

    fun setFlash(mode: FlashMode) {
        imageCapture.flashMode = mode.value
    }

    /** Cập nhật hướng cầm máy, xem [quarterTurn]. */
    fun setQuarterTurn(degrees: Int) {
        val rotation = surfaceRotation(degrees)
        imageCapture.targetRotation = rotation
        // Model nhận diện tốt nhất khi người trong ảnh đứng thẳng, kể cả lúc cầm máy ngang.
        imageAnalysis.targetRotation = rotation
    }

    /**
     * Chụp và lưu ảnh JPEG vào Pictures/CamX.
     *
     * @param location ghi vào EXIF của ảnh, null là không ghi.
     * @param onStarted chạy trên main thread lúc cảm biến bắt đầu phơi sáng, để báo đã chụp.
     */
    suspend fun capture(location: Location?, onStarted: () -> Unit): Uri {
        val name = "CamX_" + LocalDateTime.now().format(FILE_NAME_FORMAT)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/CamX")
        }
        val options = ImageCapture.OutputFileOptions.Builder(
            context.contentResolver,
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            values,
        ).setMetadata(ImageCapture.Metadata().also { it.location = location }).build()

        return suspendCancellableCoroutine { continuation ->
            imageCapture.takePicture(
                options,
                ContextCompat.getMainExecutor(context),
                object : ImageCapture.OnImageSavedCallback {
                    override fun onCaptureStarted() = onStarted()

                    override fun onImageSaved(results: ImageCapture.OutputFileResults) {
                        val uri = results.savedUri
                        if (uri != null) {
                            continuation.resume(uri)
                        } else {
                            continuation.resumeWithException(IllegalStateException("Photo saved without a URI"))
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        continuation.resumeWithException(exception)
                    }
                },
            )
        }
    }

    private companion object {
        val FILE_NAME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS", Locale.ROOT)
    }
}
