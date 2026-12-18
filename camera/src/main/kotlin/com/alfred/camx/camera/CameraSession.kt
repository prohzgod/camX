package com.alfred.camx.camera

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.location.Location
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.util.Range
import android.util.Size
import androidx.camera.camera2.interop.applyCamera2InteropAsync
import androidx.camera.camera2.interop.cameraCharacteristics
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraEffect
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.CompositionSettings
import androidx.camera.core.ConcurrentCamera
import androidx.camera.core.DynamicRange
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.MirrorMode
import androidx.camera.core.Preview
import androidx.camera.core.SessionConfig
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.UseCaseGroup
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.HighSpeedVideoSessionConfig
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.Executors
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
 * Giữ preview, phân tích, chụp ảnh và quay video trên cùng một pipeline CameraX. Ảnh tỉ lệ 4:3, video 16:9.
 *
 * @param analyzer nhận khung hình RGBA cỡ 640 × 480 trên [analyzerExecutor], và phải đóng từng khung.
 */
class CameraSession(
    context: Context,
    private val analyzerExecutor: Executor,
    private val analyzer: ImageAnalysis.Analyzer,
) {
    private val context = context.applicationContext
    private val meteringExecutor = Executor { it.run() }
    private val captureExecutor = Executors.newSingleThreadExecutor { Thread(it, "capture-decode") }

    private val _surfaceRequest = MutableStateFlow<SurfaceRequest?>(null)

    /** Nơi màn hình lấy khung preview để vẽ. Null khi camera chưa sẵn sàng. */
    val surfaceRequest: StateFlow<SurfaceRequest?> = _surfaceRequest.asStateFlow()

    private val _metering = MutableStateFlow<Metering?>(null)

    /** ISO và tốc độ máy đang dùng, cập nhật vài lần mỗi giây. */
    val metering: StateFlow<Metering?> = _metering.asStateFlow()

    /** Camera đang mở và các phần của nó, chỉ chạm tới trên main thread. */
    private var camera: Camera? = null
    private var preview: Preview? = null
    private var imageCapture: ImageCapture? = null
    private var imageAnalysis: ImageAnalysis? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var manualRange: ManualRange? = null
    private var frontFacing = false
    private var rotation = surfaceRotation(0)
    private var flash = FlashMode.OFF
    private var lastMeteringNanos = 0L

    private val meteringReader = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
            val now = System.nanoTime()
            if (now - lastMeteringNanos < METERING_EVERY_NANOS) return
            lastMeteringNanos = now
            val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: return
            val time = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: return
            _metering.value = Metering(iso, time)
        }
    }

    private fun newPreview(setup: CameraSetup): Preview {
        val ratio = if (setup.video == null) AspectRatio.RATIO_4_3 else AspectRatio.RATIO_16_9
        val selector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy(ratio, AspectRatioStrategy.FALLBACK_RULE_AUTO))
        if (setup.largePreview) {
            selector.setResolutionStrategy(
                ResolutionStrategy(Size(1920, 1440), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER),
            )
        }
        return Preview.Builder()
            .setResolutionSelector(selector.build())
            .build()
            .apply { setSurfaceProvider { request -> _surfaceRequest.value = request } }
    }

    private fun newImageCapture(setup: CameraSetup): ImageCapture = ImageCapture.Builder()
        .setCaptureMode(if (setup.night) ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY else ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
        .setResolutionSelector(
            ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO))
                .build(),
        )
        .setOutputFormat(if (setup.raw) ImageCapture.OUTPUT_FORMAT_RAW_JPEG else ImageCapture.OUTPUT_FORMAT_JPEG)
        .setTargetRotation(rotation)
        .build()
        .apply { flashMode = flash.value }

    private fun newImageAnalysis(): ImageAnalysis = ImageAnalysis.Builder()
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
        .setTargetRotation(rotation)
        .build()
        .apply { setAnalyzer(analyzerExecutor, analyzer) }

    private fun newVideoCapture(info: CameraInfo, spec: VideoSpec): VideoCapture<Recorder> {
        val recorder = Recorder.Builder()
            .setQualitySelector(QualitySelector.from(spec.quality.quality, FallbackStrategy.lowerQualityOrHigherThan(spec.quality.quality)))
        val known = Recorder.getVideoCapabilities(info).getSupportedQualities(DynamicRange.SDR)
        // Hãng máy hay quên khai báo 2K, dù bộ mã hóa làm được.
        if (!spec.slowMotion && spec.quality.quality !in known) {
            recorder.setVideoCapabilitiesSource(Recorder.VIDEO_CAPABILITIES_SOURCE_CODEC_CAPABILITIES)
        }
        return VideoCapture.Builder(recorder.build())
            // Video quay bằng camera trước giống hệt những gì thấy lúc quay.
            .setMirrorMode(MirrorMode.MIRROR_MODE_ON_FRONT_ONLY)
            .setVideoStabilizationEnabled(spec.stabilized && !spec.slowMotion)
            .setTargetRotation(rotation)
            .build()
    }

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
     * @throws IllegalArgumentException máy không chạy được [setup] này.
     */
    suspend fun bind(owner: LifecycleOwner, lens: Lens, setup: CameraSetup = CameraSetup()): OpenedCamera {
        val provider = ProcessCameraProvider.awaitInstance(context)
        return withContext(Dispatchers.Main.immediate) {
            provider.unbindAll()
            val info = provider.getCameraInfo(lens.selector)
            val preview = newPreview(setup)
            val video = setup.video
            imageCapture = null
            imageAnalysis = null
            videoCapture = null
            val nightSelector = if (setup.night && video == null) nightSelector(provider, lens) else null
            val opened = if (nightSelector != null) {
                val capture = newImageCapture(setup).also { imageCapture = it }
                provider.bindToLifecycle(owner, nightSelector, SessionConfig.Builder(preview, capture).build())
            } else if (video != null && setup.dual) {
                val capture = newVideoCapture(info, video).also { videoCapture = it }
                bindDual(provider, owner, lens, preview, capture)
            } else if (video == null) {
                val capture = newImageCapture(setup).also { imageCapture = it }
                val config = if (setup.effect == null) {
                    SessionConfig.Builder(preview, newImageAnalysis().also { imageAnalysis = it }, capture)
                } else {
                    SessionConfig.Builder(preview, capture).addEffect(setup.effect)
                }
                provider.bindToLifecycle(owner, lens.selector, config.build())
            } else {
                val capture = newVideoCapture(info, video).also { videoCapture = it }
                provider.bindToLifecycle(owner, lens.selector, videoConfig(info, preview, capture, video, setup.effect))
            }
            this@CameraSession.preview = preview
            camera = opened
            frontFacing = lens == Lens.FRONT
            describe(opened.cameraInfo, setup).copy(night = nightSelector != null)
                .also { if (video == null && nightSelector == null) setManual(ManualControls()) }
        }
    }

    private var extensions: ExtensionsManager? = null

    /** Null nếu hãng máy không làm chế độ đêm cho [lens]. */
    private suspend fun nightSelector(provider: ProcessCameraProvider, lens: Lens): CameraSelector? {
        val manager = extensions ?: try {
            ExtensionsManager.getInstanceAsync(context, provider).await().also { extensions = it }
        } catch (e: Exception) {
            Log.w(TAG, "No camera extensions", e)
            return null
        }
        if (!manager.isExtensionAvailable(lens.selector, ExtensionMode.NIGHT)) return null
        return manager.getExtensionEnabledCameraSelector(lens.selector, ExtensionMode.NIGHT)
    }

    /** Máy có chế độ đêm riêng cho [lens]. */
    suspend fun hasNightMode(lens: Lens): Boolean {
        val provider = ProcessCameraProvider.awaitInstance(context)
        return withContext(Dispatchers.Main.immediate) { nightSelector(provider, lens) != null }
    }

    /** Máy mở được camera trước và sau cùng lúc. */
    suspend fun canFilmBothSides(): Boolean {
        val provider = ProcessCameraProvider.awaitInstance(context)
        return withContext(Dispatchers.Main.immediate) { bothSides(provider) != null }
    }

    private fun bothSides(provider: ProcessCameraProvider): Pair<CameraSelector, CameraSelector>? {
        val pair = provider.availableConcurrentCameraInfos.firstOrNull { infos ->
            infos.any { it.lensFacing == CameraSelector.LENS_FACING_BACK } &&
                infos.any { it.lensFacing == CameraSelector.LENS_FACING_FRONT }
        } ?: return null
        return pair.first { it.lensFacing == CameraSelector.LENS_FACING_BACK }.cameraSelector to
            pair.first { it.lensFacing == CameraSelector.LENS_FACING_FRONT }.cameraSelector
    }

    /** [lens] chiếm cả khung, camera kia nằm trong ô nhỏ ở góc trên bên phải. */
    private fun bindDual(
        provider: ProcessCameraProvider,
        owner: LifecycleOwner,
        lens: Lens,
        preview: Preview,
        capture: VideoCapture<Recorder>,
    ): Camera {
        val (back, front) = bothSides(provider) ?: throw IllegalArgumentException("No concurrent cameras")
        val (main, inset) = if (lens == Lens.FRONT) front to back else back to front
        val group = UseCaseGroup.Builder().addUseCase(preview).addUseCase(capture).build()
        val full = CompositionSettings.Builder().setAlpha(1f).setOffset(0f, 0f).setScale(1f, 1f).build()
        val corner = CompositionSettings.Builder()
            .setAlpha(1f)
            .setOffset(2 / 3f - 0.1f, -2 / 3f + 0.1f)
            .setScale(1 / 3f, 1 / 3f)
            .setRoundedCornerRatio(0.12f)
            .setBorderWidthRatio(0.01f)
            .setBorderColor(android.graphics.Color.WHITE)
            .build()
        val cameras = provider.bindToLifecycle(
            listOf(
                ConcurrentCamera.SingleCameraConfig(main, group, full, owner),
                ConcurrentCamera.SingleCameraConfig(inset, group, corner, owner),
            ),
        )
        return cameras.cameras.first()
    }

    /**
     * Chụp và giữ ảnh trong bộ nhớ, không lưu file. Dùng cho những chế độ chụp nhiều tấm rồi ghép.
     *
     * @param maxSide thu nhỏ cho cạnh dài không quá chừng này, để nhiều tấm vẫn đủ bộ nhớ.
     * @param screenFlash làm sáng màn hình thay đèn, chỉ dùng với camera trước.
     * @return ảnh đã xoay đúng chiều, chưa lật gương.
     */
    suspend fun captureBitmap(maxSide: Int, screenFlash: ImageCapture.ScreenFlash?, onStarted: () -> Unit): Bitmap {
        val imageCapture = checkNotNull(imageCapture) { "Camera is not open for photos" }
        val useScreen = screenFlash != null && frontFacing
        if (useScreen) {
            imageCapture.screenFlash = screenFlash
            imageCapture.flashMode = ImageCapture.FLASH_MODE_SCREEN
        }
        try {
            return suspendCancellableCoroutine { continuation ->
                imageCapture.takePicture(
                    captureExecutor,
                    object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureStarted() = onStarted()

                        override fun onCaptureSuccess(image: ImageProxy) {
                            val result = runCatching { image.use { decode(it, maxSide) } }
                            if (continuation.isActive) {
                                result.fold(continuation::resume) { continuation.resumeWithException(it) }
                            }
                        }

                        override fun onError(exception: ImageCaptureException) {
                            if (continuation.isActive) continuation.resumeWithException(exception)
                        }
                    },
                )
            }
        } finally {
            if (useScreen) {
                withContext(Dispatchers.Main.immediate) {
                    imageCapture.flashMode = flash.value
                    imageCapture.screenFlash = null
                }
            }
        }
    }

    private fun decode(image: ImageProxy, maxSide: Int): Bitmap {
        val buffer = image.planes[0].buffer
        val bytes = ByteArray(buffer.remaining()).also { buffer.get(it) }
        var sample = 1
        while (maxOf(image.width, image.height) / (sample * 2) >= maxSide) sample *= 2
        val decoded = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })) {
            "Cannot decode the photo"
        }
        val scale = minOf(1f, maxSide.toFloat() / maxOf(decoded.width, decoded.height))
        val turn = image.imageInfo.rotationDegrees
        if (turn == 0 && scale == 1f) return decoded
        val matrix = Matrix().apply {
            postScale(scale, scale)
            postRotate(turn.toFloat())
        }
        return Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also {
            if (it !== decoded) decoded.recycle()
        }
    }

    private fun videoConfig(
        info: CameraInfo,
        preview: Preview,
        capture: VideoCapture<Recorder>,
        spec: VideoSpec,
        effect: CameraEffect?,
    ): SessionConfig {
        if (spec.slowMotion) {
            val config = HighSpeedVideoSessionConfig(capture, preview)
            val range = bestRange(spec.fps, info.getSupportedFrameRateRanges(config))
                ?: throw IllegalArgumentException("No ${spec.fps} fps at ${spec.quality}")
            return HighSpeedVideoSessionConfig(capture, preview, range, true)
        }
        val builder = SessionConfig.Builder(preview, capture)
        effect?.let(builder::addEffect)
        bestRange(spec.fps, info.getSupportedFrameRateRanges(builder.build()))?.let(builder::setFrameRateRange)
        return builder.build()
    }

    /** Những cách quay mà [lens] làm được, hỏi thẳng camera của máy. Danh sách thứ hai là quay chậm. */
    suspend fun videoChoices(lens: Lens): Pair<List<VideoChoice>, List<VideoChoice>> {
        val provider = ProcessCameraProvider.awaitInstance(context)
        return withContext(Dispatchers.Main.immediate) {
            val info = provider.getCameraInfo(lens.selector)
            val normal = (
                Recorder.getVideoCapabilities(info).getSupportedQualities(DynamicRange.SDR) +
                    Recorder.getVideoCapabilities(info, Recorder.VIDEO_CAPABILITIES_SOURCE_CODEC_CAPABILITIES)
                        .getSupportedQualities(DynamicRange.SDR)
                ).toSet()
            val fast = Recorder.getHighSpeedVideoCapabilities(info)?.getSupportedQualities(DynamicRange.SDR).orEmpty().toSet()
            choices(normal, listOf(24, 30, 60)) { quality ->
                val spec = VideoSpec(quality)
                info.getSupportedFrameRateRanges(SessionConfig.Builder(newPreview(CameraSetup(spec)), newVideoCapture(info, spec)).build())
            }.map { choice ->
                // Không đặt gì thì camera vẫn chạy quanh 30 khung mỗi giây, nên lựa chọn này luôn có.
                choice.copy(fps = (choice.fps + 30).distinct().sorted())
            } to choices(fast, listOf(120, 240)) { quality ->
                val spec = VideoSpec(quality, 120, slowMotion = true)
                info.getSupportedFrameRateRanges(
                    HighSpeedVideoSessionConfig(newVideoCapture(info, spec), newPreview(CameraSetup(spec))),
                )
            }.filter { it.fps.isNotEmpty() }
        }
    }

    private fun choices(
        supported: Set<Quality>,
        speeds: List<Int>,
        ranges: (VideoQuality) -> Set<Range<Int>>,
    ): List<VideoChoice> = VideoQuality.entries.filter { it.quality in supported }.map { quality ->
        val known = try {
            ranges(quality)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Cannot ask frame rates for $quality", e)
            emptySet()
        }
        VideoChoice(quality, speeds.filter { bestRange(it, known) != null })
    }

    private fun describe(info: CameraInfo, setup: CameraSetup): OpenedCamera {
        val zoom = info.zoomState.value
        val exposure = info.exposureState
        val step = exposure.exposureCompensationStep.toFloat()
        val range = exposure.exposureCompensationRange
        val manual = manualRange(info).also { manualRange = it }
        return OpenedCamera(
            previewRotationDegrees = info.sensorRotationDegrees,
            zoomRange = (zoom?.minZoomRatio ?: 1f)..(zoom?.maxZoomRatio ?: 1f),
            exposureRange = if (exposure.isExposureCompensationSupported) range.lower * step..range.upper * step else 0f..0f,
            hasFlash = info.hasFlashUnit(),
            manual = manual,
            stabilizes = setup.video != null && Recorder.getVideoCapabilities(info).isStabilizationSupported,
        )
    }

    private fun manualRange(info: CameraInfo): ManualRange {
        val camera = info.cameraCharacteristics
        val abilities = camera.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
        val sensor = CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in abilities
        val balances = camera.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES) ?: IntArray(0)
        val focusModes = camera.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: IntArray(0)
        val nearest = camera.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
        return ManualRange(
            iso = camera.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)?.takeIf { sensor }?.let { it.lower..it.upper },
            exposureNanos = camera.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)?.takeIf { sensor }
                ?.let { it.lower..it.upper },
            nearestDiopters = nearest.takeIf { it > 0f && CaptureRequest.CONTROL_AF_MODE_OFF in focusModes },
            whiteBalances = WhiteBalance.entries.filter { it == WhiteBalance.AUTO || it.mode in balances },
            raw = ImageCapture.OUTPUT_FORMAT_RAW_JPEG in ImageCapture.getImageCaptureCapabilities(info).supportedOutputFormats,
        )
    }

    /** Đặt ISO, tốc độ, lấy nét và cân bằng trắng bằng tay. Phần nào null thì trả lại cho máy. */
    fun setManual(controls: ManualControls) {
        val camera = camera ?: return
        val exposure = manualRange?.let { completeExposure(controls, _metering.value ?: Metering(200, 16_666_667), it) }
        camera.cameraControl.applyCamera2InteropAsync {
            clearAllCaptureRequestOptions()
            setRepeatingCaptureCallback(meteringExecutor, meteringReader)
            if (exposure != null) {
                setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, exposure.iso)
                setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, exposure.exposureNanos)
            }
            controls.focusDiopters?.let {
                setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, it)
            }
            if (controls.whiteBalance != WhiteBalance.AUTO) {
                setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, controls.whiteBalance.mode)
            }
        }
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
        val point = SurfaceOrientedMeteringPointFactory(1f, 1f, imageAnalysis ?: preview ?: return).createPoint(x, y)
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
        flash = mode
        imageCapture?.flashMode = mode.value
    }

    /** Cập nhật hướng cầm máy, xem [quarterTurn]. */
    fun setQuarterTurn(degrees: Int) {
        rotation = surfaceRotation(degrees)
        imageCapture?.targetRotation = rotation
        // Chỉ có tác dụng với video quay sau đó, video đang quay giữ nguyên chiều.
        videoCapture?.targetRotation = rotation
        // Model nhận diện tốt nhất khi người trong ảnh đứng thẳng, kể cả lúc cầm máy ngang.
        imageAnalysis?.targetRotation = rotation
    }

    /** Đèn sáng liên tục, dùng lúc quay video. */
    fun setTorch(on: Boolean) {
        camera?.takeIf { it.cameraInfo.hasFlashUnit() }?.cameraControl?.enableTorch(on)
    }

    /**
     * Chụp và lưu ảnh JPEG vào Pictures/CamX, thêm một file DNG cùng tên nếu đã mở camera với [CameraSetup.raw].
     *
     * @param location ghi vào EXIF của ảnh, null là không ghi.
     * @param onStarted chạy trên main thread lúc cảm biến bắt đầu phơi sáng, để báo đã chụp.
     * @return ảnh JPEG.
     */
    suspend fun capture(location: Location?, onStarted: () -> Unit): Uri {
        val imageCapture = checkNotNull(imageCapture) { "Camera is not open for photos" }
        val name = newName()
        val both = imageCapture.outputFormat == ImageCapture.OUTPUT_FORMAT_RAW_JPEG
        return suspendCancellableCoroutine { continuation ->
            val callback = object : ImageCapture.OnImageSavedCallback {
                override fun onCaptureStarted() = onStarted()

                override fun onImageSaved(results: ImageCapture.OutputFileResults) {
                    // Chụp kèm DNG thì hàm này chạy hai lần, mỗi file một lần.
                    if (both && results.imageFormat != ImageFormat.JPEG) return
                    if (!continuation.isActive) return
                    val uri = results.savedUri
                    if (uri != null) {
                        continuation.resume(uri)
                    } else {
                        continuation.resumeWithException(IllegalStateException("Photo saved without a URI"))
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    if (continuation.isActive) continuation.resumeWithException(exception)
                }
            }
            val jpeg = photoFile(name, "image/jpeg", location)
            val executor = ContextCompat.getMainExecutor(context)
            if (both) {
                imageCapture.takePicture(photoFile(name, "image/x-adobe-dng", location), jpeg, executor, callback)
            } else {
                imageCapture.takePicture(jpeg, executor, callback)
            }
        }
    }

    private fun photoFile(name: String, type: String, location: Location?): ImageCapture.OutputFileOptions {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, type)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/CamX")
        }
        return ImageCapture.OutputFileOptions.Builder(
            context.contentResolver,
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            values,
        ).setMetadata(ImageCapture.Metadata().also { it.location = location }).build()
    }

    /**
     * Bắt đầu quay vào Movies/CamX.
     *
     * @param muted null là không thu tiếng, khi đó không cần quyền micro. Ngược lại nơi gọi phải có quyền rồi.
     * @param onEvent chạy trên main thread.
     */
    @SuppressLint("MissingPermission")
    fun record(location: Location?, muted: Boolean?, onEvent: (RecordingEvent) -> Unit): VideoRecording {
        val recorder = checkNotNull(videoCapture) { "Camera is not open for video" }.output
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, newName())
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/CamX")
        }
        val options = MediaStoreOutputOptions.Builder(context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(values)
            .setLocation(location)
            .build()
        var pending = recorder.prepareRecording(context, options)
        if (muted != null) pending = pending.withAudioEnabled(muted)
        return VideoRecording(
            pending.start(ContextCompat.getMainExecutor(context)) { event ->
                val duration = event.recordingStats.recordedDurationNanos
                when (event) {
                    is VideoRecordEvent.Start -> onEvent(RecordingEvent.Started)
                    is VideoRecordEvent.Status -> onEvent(RecordingEvent.Progress(duration))
                    is VideoRecordEvent.Finalize -> {
                        val video = event.outputResults.outputUri.takeIf { it != Uri.EMPTY }
                        // Camera bị đóng giữa chừng hoặc hết chỗ thì phần đã quay vẫn xem được.
                        val usable = !event.hasError() || event.error in STILL_PLAYABLE
                        onEvent(
                            if (usable && video != null) {
                                RecordingEvent.Saved(video, duration)
                            } else {
                                RecordingEvent.Failed(video, event.cause)
                            },
                        )
                    }
                }
            },
        )
    }

    private fun newName() = "CamX_" + LocalDateTime.now().format(FILE_NAME_FORMAT)

    private companion object {
        const val TAG = "CamXCamera"
        const val METERING_EVERY_NANOS = 250_000_000L
        val FILE_NAME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS", Locale.ROOT)
        val STILL_PLAYABLE = setOf(
            VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE,
            VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE,
            VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED,
            VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED,
        )
    }
}
