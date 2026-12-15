package com.alfred.camx.camera

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Size
import androidx.camera.core.AspectRatio
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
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
    private val analyzerExecutor: Executor,
    private val analyzer: ImageAnalysis.Analyzer,
) {
    private val context = context.applicationContext

    private val _surfaceRequest = MutableStateFlow<SurfaceRequest?>(null)

    /** Nơi màn hình lấy khung preview để vẽ. Null khi camera chưa sẵn sàng. */
    val surfaceRequest: StateFlow<SurfaceRequest?> = _surfaceRequest.asStateFlow()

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

    suspend fun availableLenses(): List<Lens> {
        val provider = ProcessCameraProvider.awaitInstance(context)
        return Lens.entries.filter { provider.hasCamera(it.selector) }
    }

    /**
     * Mở [lens] và tự đóng, mở lại theo vòng đời của [owner].
     *
     * CameraX chỉ cho bind trên main thread, nhưng `awaitInstance` có thể trả về ở luồng khác
     * tùy dispatcher của nơi gọi, nên phải chuyển luồng ngay tại đây.
     *
     * @return góc xoay theo chiều kim đồng hồ từ ảnh của cảm biến sang preview, khi giao diện khóa dọc.
     */
    suspend fun bind(owner: LifecycleOwner, lens: Lens): Int {
        val provider = ProcessCameraProvider.awaitInstance(context)
        return withContext(Dispatchers.Main.immediate) {
            provider.unbindAll()
            val camera = provider.bindToLifecycle(owner, lens.selector, preview, imageAnalysis, imageCapture)
            camera.cameraInfo.sensorRotationDegrees
        }
    }

    /** Khi tắt, camera ngừng gửi khung hình phân tích nên không tốn thêm pin. */
    fun setAnalysisEnabled(enabled: Boolean) {
        if (enabled) imageAnalysis.setAnalyzer(analyzerExecutor, analyzer) else imageAnalysis.clearAnalyzer()
    }

    /** Cập nhật góc cầm máy, lấy từ `OrientationEventListener`. */
    fun setDeviceOrientation(degrees: Int) {
        val rotation = surfaceRotation(degrees) ?: return
        imageCapture.targetRotation = rotation
        // Model nhận diện tốt nhất khi người trong ảnh đứng thẳng, kể cả lúc cầm máy ngang.
        imageAnalysis.targetRotation = rotation
    }

    /** Chụp và lưu ảnh JPEG vào Pictures/CamX. */
    suspend fun capture(): Uri {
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
        ).build()

        return suspendCancellableCoroutine { continuation ->
            imageCapture.takePicture(
                options,
                ContextCompat.getMainExecutor(context),
                object : ImageCapture.OnImageSavedCallback {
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
