package com.alfred.camx.camera

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.camera.core.AspectRatio
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** Giữ preview và chụp ảnh trên cùng một pipeline CameraX, cùng tỉ lệ 4:3. */
class CameraSession(context: Context) {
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
    suspend fun bind(owner: LifecycleOwner, lens: Lens) {
        val provider = ProcessCameraProvider.awaitInstance(context)
        withContext(Dispatchers.Main.immediate) {
            provider.unbindAll()
            provider.bindToLifecycle(owner, lens.selector, preview, imageCapture)
        }
    }

    /** Cập nhật góc cầm máy, lấy từ `OrientationEventListener`. */
    fun setDeviceOrientation(degrees: Int) {
        surfaceRotation(degrees)?.let { imageCapture.targetRotation = it }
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
