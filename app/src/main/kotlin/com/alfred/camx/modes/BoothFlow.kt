package com.alfred.camx.modes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.alfred.camx.PhotoFiles
import com.alfred.camx.VideoFiles
import com.alfred.camx.effects.LiveEffects
import com.alfred.camx.effects.PhotoStudio
import com.alfred.camx.effects.VideoWriter
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Một lượt chụp photobooth, từ tấm đầu tới lúc xem lại. */
data class BoothState(
    /** Đang chụp, nút chụp lúc này để dừng. */
    val running: Boolean = false,
    /** Tấm đang chụp, đếm từ 0. */
    val index: Int = 0,
    val total: Int = 0,
    val prompt: String? = null,
    val countdown: Int = 0,
    /** Có người chớp mắt nên đang chụp lại tấm đó. */
    val blinked: Boolean = false,
    /** Tờ ảnh để xem lại, có khi đã chụp xong mọi tấm. */
    val review: ImageBitmap? = null,
    val saving: Boolean = false,
)

/**
 * Điều khiển một lượt photobooth. Các việc dính tới camera và giao diện do nơi gọi đưa vào.
 *
 * @param capture chụp một tấm vào bộ nhớ, đã xoay đúng chiều.
 * @param waitForPose đợi người đứng đúng dáng gợi ý thứ i, hoặc hết giờ.
 * @param turn hướng cầm máy, để xoay đoạn ảnh động cho khớp với ảnh chụp.
 * @param mirrored khung ngắm đang lật như soi gương, tức camera trước.
 */
class BoothFlow(
    context: Context,
    private val studio: PhotoStudio,
    private val effects: () -> LiveEffects?,
    private val capture: suspend () -> Bitmap,
    private val waitForPose: suspend (Int) -> Unit,
    private val turn: () -> Int,
    private val mirrored: () -> Boolean,
) {
    private val context = context.applicationContext
    private val sheet = BoothSheet(context)
    private val files = PhotoFiles(context)
    private val _state = MutableStateFlow(BoothState())
    val state: StateFlow<BoothState> = _state.asStateFlow()

    private var options = BoothOptions()
    private var shots: Array<BoothShot?> = emptyArray()
    private var prompts: List<String> = emptyList()

    /** Chụp mọi tấm từ đầu. */
    suspend fun start(options: BoothOptions) {
        this.options = options
        shots = arrayOfNulls(options.layout.shots)
        prompts = pickPrompts(context.resources.getStringArray(options.people.prompts).toList(), shots.size, System.nanoTime())
        shoot(shots.indices.toList())
    }

    /** Chụp lại riêng tấm thứ [index] rồi xem lại. */
    suspend fun retake(index: Int) {
        if (index !in shots.indices) return
        shoot(listOf(index))
    }

    private suspend fun shoot(indices: List<Int>) {
        _state.value = BoothState(running = true, total = shots.size)
        try {
            for (index in indices) shots[index] = shootOne(index)
        } finally {
            _state.update { it.copy(running = false, countdown = 0, prompt = null, blinked = false) }
        }
        _state.update { it.copy(review = preview()) }
    }

    private suspend fun shootOne(index: Int): BoothShot {
        var attempt = 0
        while (true) {
            _state.update { it.copy(index = index, prompt = prompts.getOrNull(index), countdown = 0) }
            val clip = ArrayList<Bitmap>()
            val photo = coroutineScope {
                val recorder = launch { record(clip) }
                if (options.trigger == BoothTrigger.POSE && attempt == 0) {
                    waitForPose(index)
                } else {
                    countdown(if (attempt == 0) options.seconds else RETAKE_SECONDS)
                }
                waitForOpenEyes()
                val taken = capture()
                recorder.cancel()
                taken
            }
            val faces = runCatching { studio.faces(photo) }.getOrDefault(emptyList())
            if (faces.any { it.blink >= CLOSED_EYES } && attempt < MAX_RETAKES) {
                attempt++
                _state.update { it.copy(blinked = true) }
                continue
            }
            _state.update { it.copy(blinked = false) }
            val look = options.look()
            val styled = if (look.isOff) {
                photo
            } else {
                studio.render(photo, studio.look(photo, withFaces = look.needsFaces), look)
            }
            val faceY = faces.takeIf { it.isNotEmpty() }?.map { face -> (0 until face.size).sumOf { face.y(it).toDouble() }.toFloat() / face.size }?.average()?.toFloat()
            return BoothShot(styled, clip.map(::orient), faceY)
        }
    }

    private suspend fun countdown(seconds: Int) {
        for (left in seconds downTo 1) {
            _state.update { it.copy(countdown = left) }
            delay(1000)
        }
        _state.update { it.copy(countdown = 0) }
    }

    /** Đợi tối đa chút xíu cho mọi người mở mắt. Không thấy mặt thì chụp luôn. */
    private suspend fun waitForOpenEyes() {
        val until = System.nanoTime() + EYES_WAIT_NANOS
        while (effects()?.eyesOpen() == false && System.nanoTime() < until) delay(60)
    }

    /** Giữ khoảng một giây cuối trước lúc bấm, đúng như trên màn hình. */
    private suspend fun record(clip: MutableList<Bitmap>) {
        if (options.animation != BoothAnimation.BOOMERANG) return
        val live = effects() ?: return
        while (currentCoroutineContext().isActive) {
            val frame = live.grabFrame(decorated = true, longSide = CLIP_SIDE) ?: return
            synchronized(clip) {
                clip += frame
                if (clip.size > CLIP_FRAMES) clip.removeAt(0)
            }
            delay(CLIP_EVERY_MILLIS)
        }
    }

    /** Khung ngắm lật gương và theo chiều màn hình, còn ảnh chụp thì không. */
    private fun orient(frame: Bitmap): Bitmap {
        val degrees = turn()
        if (!mirrored() && degrees == 0) return frame
        val matrix = Matrix().apply {
            if (mirrored()) postScale(-1f, 1f)
            postRotate(degrees.toFloat())
        }
        return Bitmap.createBitmap(frame, 0, 0, frame.width, frame.height, matrix, true)
    }

    private suspend fun preview(): ImageBitmap = withContext(Dispatchers.Default) {
        sheet.draw(options, PREVIEW_SCALE, if (options.date) LocalDate.now() else null) { index ->
            shots.getOrNull(index)?.let { it.photo to it.faceY }
        }.asImageBitmap()
    }

    /** Ô ảnh ở điểm [x], [y] trên tờ xem lại (0..1), hoặc null. */
    fun cellAt(x: Float, y: Float): Int? {
        val plan = planSheet(options.layout)
        val copies = if (options.twoOnSheet && options.layout.isStrip) 2 else 1
        val px = (x * copies % 1f) * plan.width
        val py = y * plan.height
        return plan.cells.indexOfFirst { it.contains(px, py) }.takeIf { it >= 0 }
    }

    /**
     * Lưu tờ ảnh, và ảnh động nếu có. Lưu xong thì lượt chụp kết thúc.
     *
     * @return tờ ảnh.
     */
    suspend fun save(videos: VideoFiles, writer: VideoWriter): Uri {
        _state.update { it.copy(saving = true) }
        try {
            val date = if (options.date) LocalDate.now() else null
            val photos = shots.map { checkNotNull(it) { "Not every shot is taken" } }
            val page = withContext(Dispatchers.Default) { sheet.draw(options, 1f, date) { photos[it].photo to photos[it].faceY } }
            val saved = withContext(Dispatchers.IO) { files.save(page, null) }
            page.recycle()
            when (options.animation) {
                BoothAnimation.NONE -> Unit
                BoothAnimation.FLIP -> videos.save { output -> flip(writer, output, photos) }
                BoothAnimation.BOOMERANG -> videos.save { output -> boomerang(writer, output, photos, date) }
            }
            _state.value = BoothState()
            return saved
        } finally {
            _state.update { it.copy(saving = false) }
        }
    }

    fun discard() {
        shots = emptyArray()
        _state.value = BoothState()
    }

    /** Từng tấm hiện cả khung, lần lượt, ba vòng. */
    private suspend fun flip(writer: VideoWriter, output: java.io.FileDescriptor, photos: List<BoothShot>) {
        val width = 720
        val height = 960
        val cell = Cell(0f, 0f, width.toFloat(), height.toFloat())
        val frames = photos.map { shot ->
            val crop = cropFor(shot.photo.width, shot.photo.height, cell, shot.faceY)
            val source = Bitmap.createBitmap(
                shot.photo, (crop.left * shot.photo.width).toInt(), (crop.top * shot.photo.height).toInt(),
                (crop.width * shot.photo.width).toInt().coerceAtLeast(1), (crop.height * shot.photo.height).toInt().coerceAtLeast(1),
            )
            Bitmap.createScaledBitmap(source, width, height, true)
        }
        val hold = FLIP_FPS * 6 / 10
        writer.write(output, width, height, FLIP_FPS, frames.size * hold * LOOPS) { frames[it / hold % frames.size] }
    }

    /** Cả tờ ảnh, mỗi ô chạy tới rồi chạy lui đoạn ngắn của nó. */
    private suspend fun boomerang(writer: VideoWriter, output: java.io.FileDescriptor, photos: List<BoothShot>, date: LocalDate?) {
        val plan = planSheet(options.layout)
        val scale = VIDEO_SIDE / maxOf(plan.width, plan.height).toFloat()
        val width = (plan.width * scale / 16).toInt() * 16
        val height = (plan.height * scale / 16).toInt() * 16
        val single = options.copy(twoOnSheet = false)
        val loops = photos.map { shot -> if (shot.clip.size < 3) listOf(shot.photo) else shot.clip + shot.clip.drop(1).dropLast(1).reversed() }
        val length = loops.maxOf { it.size }
        var last: Bitmap? = null
        writer.write(output, width, height, CLIP_FPS, length * LOOPS) { frame ->
            last?.recycle()
            // Dải dọc được vẽ gấp đôi bên trong [BoothSheet.draw], nên chia lại.
            val page = sheet.draw(single, if (single.layout.isStrip) scale / 2f else scale, date) { index ->
                val loop = loops[index]
                loop[frame % loop.size] to photos[index].faceY
            }
            Bitmap.createScaledBitmap(page, width, height, true).also {
                if (it !== page) page.recycle()
                last = it
            }
        }
    }

    private companion object {
        const val PREVIEW_SCALE = 0.5f
        const val CLOSED_EYES = 0.5f
        const val MAX_RETAKES = 2
        const val RETAKE_SECONDS = 2
        const val EYES_WAIT_NANOS = 1_500_000_000L
        const val CLIP_SIDE = 480
        const val CLIP_FRAMES = 10
        const val CLIP_EVERY_MILLIS = 40L
        const val CLIP_FPS = 12
        const val FLIP_FPS = 10
        const val LOOPS = 3
        const val VIDEO_SIDE = 1280
    }
}
