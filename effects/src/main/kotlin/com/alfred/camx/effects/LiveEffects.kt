package com.alfred.camx.effects

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.opengl.EGLSurface
import android.opengl.Matrix as GlMatrix
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import androidx.camera.core.CameraEffect
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceProcessor
import androidx.camera.core.SurfaceRequest
import com.alfred.camx.analysis.FaceDetector
import com.alfred.camx.analysis.FaceMesh
import com.alfred.camx.analysis.MaskBytes
import com.alfred.camx.analysis.PersonFrame
import com.alfred.camx.analysis.PoseAnalyzer
import com.alfred.camx.analysis.PoseJoint
import com.alfred.camx.analysis.PoseLandmark
import com.alfred.camx.analysis.oriented
import com.alfred.camx.analysis.rotated
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Vẽ hiệu ứng lên từng khung hình của camera, giữa cảm biến và màn hình hoặc bộ mã hóa video.
 *
 * Model nhận đúng khung hình sẽ hiện ra, và khung hình được giữ lại một chút để chờ kết quả. Nhờ vậy phần tách nền và
 * son phấn dính đúng vào người, thay vì chạy theo sau.
 *
 * @param onFailure báo khi GPU không làm được, để mở lại camera mà không có hiệu ứng. Chạy trên luồng riêng.
 */
class LiveEffects(
    private val context: Context,
    private val analyzer: PoseAnalyzer,
    private val onFailure: (RuntimeException) -> Unit,
) : AutoCloseable {
    private val thread = HandlerThread("camx-effects").apply { start() }
    private val handler = Handler(thread.looper)

    /** Mọi thứ của OpenGL chỉ được chạm tới từ đây. */
    private val executor = Executor { if (!handler.post(it)) Log.i(TAG, "Closed, ignoring a late call") }
    private val faceExecutor = Executors.newSingleThreadExecutor { Thread(it, "face-analysis") }
    private val faceBusy = AtomicBoolean()

    @Volatile
    var settings = LiveSettings()

    /** Góc cầm máy, để đưa cho model ảnh có người đứng thẳng. */
    @Volatile
    var quarterTurn = 0

    @Volatile
    private var lastMirrored = false

    // Từ đây trở xuống chỉ dùng trên [thread].
    private var egl: Egl? = null
    private lateinit var gl: Gl
    private lateinit var renderer: LookRenderer
    private var cameraTexture = 0
    private var input: SurfaceTexture? = null
    private val windows = LinkedHashMap<SurfaceOutput, EGLSurface>()
    private val cameraMatrix = FloatArray(16)
    private val frames = ArrayDeque<StoredFrame>()
    private val spareFrames = ArrayList<Layer>()
    private val cameraMan = CameraMan()
    private var timeLapse: TimeLapse? = null
    private var uploadedMask: Texture? = null
    private var uploadedMaskNanos = -1L
    private var standing = Standing.NOBODY
    private val faceLayers = HashMap<FaceMaps, FaceLayers>()
    private val cutouts = HashMap<Cutout, Pair<Texture, Texture>>()
    private var stacking: Stacking? = null
    private var stacked = 0
    private val grabs = ArrayList<Grab>()
    private var failed = false
    private var recording = false

    private class StoredFrame(val layer: Layer, val nanos: Long)
    private class FoundPerson(val nanos: Long, val mask: MaskBytes?, val standing: Standing, val subject: Subject?)
    private class FoundFaces(val nanos: Long, val faces: List<FaceMaps>, val foundAt: Long = System.nanoTime())
    private class Grab(val decorated: Boolean, val longSide: Int, val take: (Bitmap) -> Unit)

    /** Vài kết quả gần nhất, mới nhất ở cuối. */
    @Volatile
    private var people: List<FoundPerson> = emptyList()

    @Volatile
    private var faces: List<FoundFaces> = emptyList()

    private var faceDetector: FaceDetector? = null
    private var faceFailed = false

    private val processor = object : SurfaceProcessor {
        override fun onInputSurface(request: SurfaceRequest) = guarded { open(request) }
        override fun onOutputSurface(output: SurfaceOutput) = guarded { open(output) }
    }

    /** @param targets xem [CameraEffect]. */
    fun effectFor(targets: Int): CameraEffect = object : CameraEffect(
        targets, executor, processor, { error -> onFailure(RuntimeException(error)) },
    ) {}

    init {
        analyzer.onPerson = ::onPerson
    }

    /** Gọi khi video bắt đầu ghi thật, vì mốc giờ và mốc cỡ người tính từ đây. @param speedUp 1 là tốc độ thường. */
    fun onRecordingStarted(speedUp: Int) = executor.execute {
        recording = true
        cameraMan.restart()
        timeLapse = if (speedUp > 1) TimeLapse(speedUp) else null
    }

    fun onRecordingStopped() {
        handler.post {
            recording = false
            timeLapse = null
        }
    }

    /** Bắt đầu cộng dồn. Màn hình hiện ảnh đang lớn dần lên. */
    fun startStacking(mode: Stacking) = executor.execute {
        stacking = mode
        stacked = 0
    }

    /** Dừng cộng dồn và lấy ảnh, null nếu chưa có khung nào. */
    suspend fun finishStacking(): Bitmap? = suspendCancellableCoroutine { continuation ->
        val posted = handler.post {
            val done = stacking != null && stacked > 0
            stacking = null
            val photo = if (done && egl != null) runCatching { gl.read(stackLayer(stacked)) }.getOrNull() else null
            if (continuation.isActive) continuation.resume(photo)
        }
        if (!posted) continuation.resume(null)
    }

    /**
     * Khung hình kế tiếp.
     *
     * @param decorated có cả hiệu ứng, đúng như trên màn hình. Không thì là ảnh thẳng từ camera.
     * @param longSide thu nhỏ còn chừng này điểm ảnh ở cạnh dài, 0 là giữ nguyên.
     */
    suspend fun grabFrame(decorated: Boolean = false, longSide: Int = 0): Bitmap? = suspendCancellableCoroutine { continuation ->
        val posted = handler.post {
            if (egl == null || windows.isEmpty()) {
                if (continuation.isActive) continuation.resume(null)
            } else {
                grabs += Grab(decorated, longSide) { if (continuation.isActive) continuation.resume(it) }
            }
        }
        if (!posted) continuation.resume(null)
    }

    /** Mọi người trong khung đều mở mắt. Null khi không thấy mặt nào gần đây, hoặc chưa bật [LiveSettings.watchEyes]. */
    fun eyesOpen(): Boolean? {
        val newest = faces.lastOrNull()?.takeIf { System.nanoTime() - it.foundAt < STALE_NANOS } ?: return null
        if (newest.faces.isEmpty()) return null
        return newest.faces.all { it.mesh.blink < OPEN_EYES }
    }

    /** Số khuôn mặt thấy gần đây nhất. */
    fun faceCount(): Int = faces.lastOrNull()?.takeIf { System.nanoTime() - it.foundAt < STALE_NANOS }?.faces?.size ?: 0

    private fun read(texture: Texture, longSide: Int): Bitmap {
        val scale = if (longSide <= 0) 1f else minOf(1f, longSide.toFloat() / maxOf(texture.width, texture.height))
        val out = renderer.layer("grab", (texture.width * scale).roundToInt(), (texture.height * scale).roundToInt())
        gl.draw("copy", out, "image" to texture) { matrix4("place", Gl.IDENTITY) }
        return gl.read(out)
    }

    private fun guarded(work: () -> Unit) {
        if (failed) return
        try {
            work()
        } catch (e: RuntimeException) {
            Log.e(TAG, "Effects stopped", e)
            failed = true
            onFailure(e)
        }
    }

    private fun ensureGl() {
        if (egl != null) return
        egl = Egl()
        gl = Gl(context)
        renderer = LookRenderer(gl, LIVE_SAMPLES)
        cameraTexture = gl.newCameraTexture()
    }

    private fun open(request: SurfaceRequest) {
        ensureGl()
        val size = request.resolution
        val texture = SurfaceTexture(cameraTexture).apply { setDefaultBufferSize(size.width, size.height) }
        val surface = Surface(texture)
        input = texture
        texture.setOnFrameAvailableListener({ if (it === input) guarded { onFrame(it) } }, handler)
        request.provideSurface(surface, executor) {
            texture.setOnFrameAvailableListener(null)
            if (input === texture) input = null
            surface.release()
            texture.release()
            forget()
        }
    }

    private fun open(output: SurfaceOutput) {
        ensureGl()
        val surface = output.getSurface(executor) {
            windows.remove(output)?.let { window ->
                egl?.rest()
                egl?.release(window)
            }
            output.close()
        }
        windows[output] = checkNotNull(egl).windowFor(surface)
    }

    /** Bỏ mọi thứ thuộc về camera vừa đóng. */
    private fun forget() {
        frames.forEach { spareFrames += it.layer }
        frames.clear()
        people = emptyList()
        faces = emptyList()
        uploadedMaskNanos = -1
        stacking = null
    }

    private fun onFrame(texture: SurfaceTexture) {
        val egl = egl ?: return
        egl.rest()
        texture.updateTexImage()
        if (windows.isEmpty()) return
        texture.getTransformMatrix(cameraMatrix)
        val nanos = texture.timestamp
        val shownAt = timeLapse?.let { it.place(nanos) ?: return } ?: nanos
        val settings = settings
        val main = windows.keys.first()
        val toCamera = FloatArray(16).also { main.updateTransformMatrix(it, cameraMatrix) }

        val scale = minOf(1f, settings.maxShortSide.toFloat() / minOf(main.size.width, main.size.height))
        val width = (main.size.width * scale).roundToInt() and 1.inv()
        val height = (main.size.height * scale).roundToInt() and 1.inv()
        val layer = takeLayer(width, height)
        gl.drawCamera(cameraTexture, layer, width, height, toCamera * FLIP)
        frames.addLast(StoredFrame(layer, nanos))
        analyze(layer.texture, nanos, isMirrored(main), settings)

        val waits = settings.needsPerson || settings.look.needsFaces
        while (frames.size > (if (waits) WAITING_FRAMES else 0) + 1) spareFrames += frames.removeFirst().layer
        val shown = frames.first()
        val image = decorate(shown, settings)
        for (grab in grabs) grab.take(read(if (grab.decorated) image else layer.texture, grab.longSide))
        grabs.clear()
        val person = personAt(shown.nanos)?.subject
        val crop = cameraMan.frame(settings.framing, person, shown.nanos, recording)
        // Giờ của khung hình phải theo đúng khung được hiện, nếu không tiếng và hình lệch nhau.
        val presentation = if (timeLapse != null) shownAt else shown.nanos
        present(image, crop, toCamera, presentation, settings)
    }

    private fun present(image: Texture, crop: Crop, toCamera: FloatArray, nanos: Long, settings: LiveSettings) {
        val egl = checkNotNull(egl)
        val fromCamera = FloatArray(16)
        GlMatrix.invertM(fromCamera, 0, toCamera, 0)
        val place = FloatArray(16)
        for ((output, window) in windows.entries.toList()) {
            if (!egl.drawOn(window)) continue
            // Từ điểm trên nơi nhận về camera, rồi từ camera về khung đã xử lý. Nơi nhận có thể cắt hoặc lật khác nhau.
            output.updateTransformMatrix(place, cameraMatrix)
            val onImage = cropMatrix(crop) * (FLIP * (fromCamera * place))
            val size = output.size
            val aids = (settings.focusPeaking || settings.zebra) && output.targets == CameraEffect.PREVIEW
            if (aids) {
                gl.drawToWindow("aids", image, size.width, size.height) {
                    matrix4("place", onImage)
                    set("size", image.width.toFloat(), image.height.toFloat())
                    set("peaking", if (settings.focusPeaking) 1f else 0f)
                    set("zebra", if (settings.zebra) 1f else 0f)
                    set("time", nanos % 10_000_000_000L / 1e9f)
                }
            } else {
                gl.drawToWindow(image, size.width, size.height, onImage)
            }
            if (!egl.show(window, nanos)) Log.w(TAG, "Frame lost")
        }
        egl.rest()
    }

    private fun decorate(shown: StoredFrame, settings: LiveSettings): Texture {
        val frame = shown.layer.texture
        stacking?.let { return stack(frame, it) }
        settings.silhouette?.let { silhouette ->
            val (photo, mask) = upload(silhouette)
            val out = renderer.layer("double", frame.width, frame.height)
            gl.draw("double", out, "image" to frame, "person" to photo, "mask" to mask) { matrix4("place", Gl.IDENTITY) }
            return out.texture
        }
        if (settings.ghosts.isNotEmpty()) return drawGhosts(frame, settings.ghosts)
        if (settings.look.isOff) return frame

        val person = personAt(shown.nanos)
        val mask = person?.mask
        if (mask != null && person.nanos != uploadedMaskNanos) {
            uploadedMask = gl.uploadMask(mask.width, mask.height, mask.bytes, uploadedMask)
            uploadedMaskNanos = person.nanos
            standing = person.standing
        }
        val placed = if (settings.look.needsFaces) facesAt(shown.nanos) else emptyList()
        return renderer.render(
            frame, uploadedMask.takeIf { mask != null }, standing, placed, settings.look, steady = 0.25f,
        )
    }

    private fun drawGhosts(frame: Texture, ghosts: List<Cutout>): Texture {
        var image = frame
        ghosts.forEachIndexed { index, ghost ->
            val (photo, mask) = upload(ghost)
            val out = renderer.layer("ghost${index % 2}", frame.width, frame.height)
            gl.draw("paste", out, "image" to image, "person" to photo, "mask" to mask) {
                matrix4("place", Gl.IDENTITY)
                set("amount", 0.55f)
            }
            image = out.texture
        }
        return image
    }

    private fun upload(cutout: Cutout): Pair<Texture, Texture> {
        val known = cutouts[cutout]
        if (known != null) return known
        // Chỉ giữ những người đang được hiện.
        val wanted = settings.ghosts + listOfNotNull(settings.silhouette)
        cutouts.keys.filter { it !in wanted }.forEach { old ->
            cutouts.remove(old)?.let { (photo, mask) -> gl.delete(photo); gl.delete(mask) }
        }
        val bytes = cutout.mask.toBytes(0, mirrored = false)
        return (gl.upload(cutout.photo) to gl.uploadMask(bytes.width, bytes.height, bytes.bytes)).also { cutouts[cutout] = it }
    }

    private fun stackLayer(count: Int): Layer {
        val size = frames.lastOrNull()?.layer ?: spareFrames.first()
        return renderer.layer("stack${count % 2}", size.width, size.height)
    }

    private fun stack(frame: Texture, mode: Stacking): Texture {
        val before = stackLayer(stacked)
        val out = stackLayer(stacked + 1)
        stacked++
        val brightest = mode == Stacking.LIGHT_TRAILS && stacked > 1
        gl.draw("stack", out, "image" to frame, "before" to before.texture) {
            // Sau vài chục khung thì lấy trung bình trượt, vì mỗi kênh chỉ có 8 bit.
            set("share", 1f / minOf(stacked, 24))
            set("brightest", if (brightest) 1f else 0f)
        }
        return out.texture
    }

    private fun takeLayer(width: Int, height: Int): Layer {
        val fit = spareFrames.indexOfFirst { it.width == width && it.height == height }
        if (fit >= 0) return spareFrames.removeAt(fit)
        spareFrames.forEach(gl::delete)
        spareFrames.clear()
        return gl.newLayer(width, height)
    }

    // Phân tích

    private fun analyze(frame: Texture, nanos: Long, mirrored: Boolean, settings: LiveSettings) {
        val wantsPerson = (settings.needsPerson || settings.analyzes) && analyzer.wantsFrame(nanos)
        val wantsFace = (settings.look.needsFaces || settings.watchEyes) && !faceFailed && !faceBusy.get()
        if (!wantsPerson && !wantsFace) return
        val scale = ANALYSIS_LONG_SIDE / maxOf(frame.width, frame.height)
        val width = (frame.width * scale).roundToInt()
        val height = (frame.height * scale).roundToInt()
        val small = renderer.layer("small", width, height)
        gl.draw("copy", small, "image" to frame) { matrix4("place", if (mirrored) MIRROR else Gl.IDENTITY) }
        val bitmap = gl.read(small)
        val turn = quarterTurn
        lastMirrored = mirrored
        if (wantsPerson) analyzer.offer(bitmap, turn, nanos)
        if (wantsFace) {
            faceBusy.set(true)
            faceExecutor.execute {
                findFaces(bitmap, turn, mirrored, nanos)
                faceBusy.set(false)
            }
        }
    }

    private fun onPerson(frame: PersonFrame) {
        val mirrored = lastMirrored
        val mask = frame.mask?.toBytes(frame.photoToPreviewDegrees, mirrored)
        val landmarks = frame.landmarks.map { mark ->
            mark.rotated(frame.photoToPreviewDegrees).let { if (mirrored) it.copy(x = 1 - it.x) else it }
        }
        val found = FoundPerson(
            frame.sensorNanos, mask, mask?.let(::standingIn) ?: Standing.NOBODY, subjectIn(landmarks, mask),
        )
        people = (people + found).takeLast(4)
    }

    /** Chạy trên [faceExecutor]. */
    private fun findFaces(bitmap: Bitmap, turn: Int, mirrored: Boolean, nanos: Long) {
        try {
            val detector = faceDetector ?: FaceDetector(context, live = true, maxFaces = 2).also { faceDetector = it }
            val aspect = bitmap.width.toFloat() / bitmap.height
            val previous = faces.lastOrNull()?.faces.orEmpty()
            val found = detector.detect(bitmap, turn, nanos / 1_000_000).map { mesh ->
                val face = mesh.oriented(0, mirrored)
                val fresh = skinTone(bitmap, mesh)
                val before = nearest(face, previous.map { it.mesh })?.let { mesh -> previous.first { it.mesh === mesh }.tone }
                // Màu da đo từng khung hình hơi nhấp nháy, nên đổi từ từ.
                val tone = if (before == null) fresh else FloatArray(3) { before[it] * 0.85f + fresh[it] * 0.15f }
                val maps = drawFaceMaps(face, aspect, tone, longSide = 320)
                maps.withProps(drawProps(face, aspect, settings.look.prop, longSide = 384))
            }
            faces = (faces + FoundFaces(nanos, found)).takeLast(4)
        } catch (e: RuntimeException) {
            // Không tìm được mặt thì vẫn quay chụp bình thường, chỉ là không trang điểm.
            Log.e(TAG, "Cannot find faces", e)
            faceFailed = true
            faces = emptyList()
        }
    }

    private fun personAt(nanos: Long): FoundPerson? =
        people.minByOrNull { abs(it.nanos - nanos) }?.takeIf { abs(it.nanos - nanos) < STALE_NANOS }

    /** Vị trí các khuôn mặt lúc [nanos], nội suy giữa hai lần nhận diện. */
    private fun facesAt(nanos: Long): List<PlacedFace> {
        val known = faces
        val newest = known.lastOrNull() ?: return emptyList()
        if (nanos - newest.nanos > STALE_NANOS) return emptyList()
        val after = known.firstOrNull { it.nanos >= nanos } ?: newest
        val before = known.lastOrNull { it.nanos <= nanos }
        faceLayers.keys.filter { it !in after.faces }.forEach { faceLayers.remove(it)?.release() }
        return after.faces.map { maps ->
            val layers = faceLayers.getOrPut(maps) { FaceLayers(gl, maps) }
            val old = before?.takeIf { it !== after }?.let { nearest(maps.mesh, it.faces.map(FaceMaps::mesh)) }
            val now = if (old == null) {
                maps.mesh
            } else {
                between(old, maps.mesh, ((nanos - before.nanos).toFloat() / (after.nanos - before.nanos)).coerceIn(0f, 1f))
            }
            PlacedFace(now, layers)
        }
    }

    override fun close() {
        analyzer.onPerson = null
        faceExecutor.execute { runCatching { faceDetector?.close() } }
        faceExecutor.shutdown()
        handler.post {
            egl?.let { egl ->
                egl.rest()
                windows.forEach { (output, window) -> egl.release(window); output.close() }
                windows.clear()
                // Đóng ngữ cảnh là trả lại mọi ảnh và shader cùng một lúc.
                egl.close()
            }
            egl = null
        }
        thread.quitSafely()
    }

    private companion object {
        const val TAG = "CamXEffects"
        const val LIVE_SAMPLES = 40
        const val ANALYSIS_LONG_SIDE = 480f

        /** Khung hình giữ lại để chờ model, khoảng 70 ms ở 30 khung mỗi giây. */
        const val WAITING_FRAMES = 2
        const val STALE_NANOS = 600_000_000L

        /** Dưới mức này là mắt đang mở. */
        const val OPEN_EYES = 0.45f

        val FLIP = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f)
        val MIRROR = floatArrayOf(-1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 0f, 0f, 1f)
    }
}

private operator fun FloatArray.times(other: FloatArray): FloatArray =
    FloatArray(16).also { GlMatrix.multiplyMM(it, 0, this, 0, other, 0) }

private fun cropMatrix(crop: Crop): FloatArray {
    val s = 1 / crop.zoom
    return floatArrayOf(s, 0f, 0f, 0f, 0f, s, 0f, 0f, 0f, 0f, 1f, 0f, crop.x - s / 2, crop.y - s / 2, 0f, 1f)
}

/** Nơi nhận có bị lật như soi gương so với cảm biến không. */
private fun isMirrored(output: SurfaceOutput): Boolean {
    val m = FloatArray(9).also { output.sensorToBufferTransform.getValues(it) }
    return m[Matrix.MSCALE_X] * m[Matrix.MSCALE_Y] - m[Matrix.MSKEW_X] * m[Matrix.MSKEW_Y] < 0
}

/** Cỡ người đo từ vai tới hông, vì tay và chân cử động liên tục. */
internal fun subjectIn(landmarks: List<PoseLandmark>, mask: MaskBytes?): Subject? {
    if (landmarks.isEmpty()) return null
    fun middle(a: Int, b: Int) = (landmarks[a].x + landmarks[b].x) / 2 to (landmarks[a].y + landmarks[b].y) / 2
    val (shoulderX, shoulderY) = middle(PoseJoint.LEFT_SHOULDER, PoseJoint.RIGHT_SHOULDER)
    val (hipX, hipY) = middle(PoseJoint.LEFT_HIP, PoseJoint.RIGHT_HIP)
    val aspect = if (mask == null) 0.5625f else mask.width.toFloat() / mask.height
    return Subject((shoulderX + hipX) / 2, (shoulderY + hipY) / 2, hypot((shoulderX - hipX) * aspect, shoulderY - hipY))
}
