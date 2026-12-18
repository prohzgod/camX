package com.alfred.camx.effects

import android.content.Context
import android.graphics.Bitmap
import com.alfred.camx.analysis.FaceDetector
import com.alfred.camx.analysis.FaceMesh
import com.alfred.camx.analysis.PersonFinder
import com.alfred.camx.analysis.PoseLandmark
import com.alfred.camx.analysis.PersonMask
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

/** Những gì tìm thấy trong một ảnh đã chụp. Dùng lại được cho tới khi đổi ảnh, dù có đổi kiểu bao nhiêu lần. */
class PhotoPeople internal constructor(
    val mask: PersonMask?,
    internal val faces: List<FaceMaps>,
) {
    val hasPerson: Boolean get() = mask != null
    val hasFace: Boolean get() = faces.isNotEmpty()
}

/** Áp vào ảnh có những [people] này thì có khác ảnh gốc không. Ví dụ xóa phông mà không có ai thì không. */
fun Look.changes(people: PhotoPeople): Boolean =
    filter == Filter.MINIATURE || filter == Filter.PLANET ||
        (portrait.light != PortraitLight.NATURAL && !portrait.light.needsPerson) ||
        tone != Tone.NONE || (needsMask && people.hasPerson) || (needsFaces && people.hasFace)

/**
 * Làm đẹp và ghép ảnh đã chụp, dùng cùng các shader với lúc ngắm nên ảnh lưu giống những gì đã thấy.
 *
 * Mọi việc chạy lần lượt trên một luồng riêng. Ảnh gốc không bị sửa.
 */
class PhotoStudio(context: Context) : AutoCloseable {
    private val context = context.applicationContext
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "photo-studio") }
    private val dispatcher = executor.asCoroutineDispatcher()

    private var egl: Egl? = null
    private var openedGl: Gl? = null
    private var personFinder: PersonFinder? = null
    private var faceDetector: FaceDetector? = null

    private val gl: Gl
        get() = openedGl ?: run {
            egl = Egl()
            Gl(context).also { openedGl = it }
        }

    /** Tìm người và mặt. @param withFaces bỏ qua khi không cần tới mặt, cho nhanh. */
    suspend fun look(photo: Bitmap, withFaces: Boolean = true): PhotoPeople = work { find(photo, withFaces) }

    /** Vẽ [look] lên ảnh. Trả về chính [photo] nếu không có gì để làm. */
    suspend fun render(photo: Bitmap, people: PhotoPeople, look: Look): Bitmap = work {
        if (look.isOff) return@work photo
        paint(photo.shrunk(gl.maxSide()), people, look)
    }

    private fun paint(photo: Bitmap, people: PhotoPeople, look: Look): Bitmap =
        session(STILL_SAMPLES) { renderer ->
            val frame = texture(photo)
            val bytes = people.mask?.toBytes(0, mirrored = false)
            val mask = bytes?.let { gl.uploadMask(it.width, it.height, it.bytes).also(::own) }
            val aspect = photo.width.toFloat() / photo.height
            val faces = people.faces.map { maps ->
                val dressed = maps.withProps(drawProps(maps.mesh, aspect, look.prop, longSide = 768))
                PlacedFace(maps.mesh, FaceLayers(gl, dressed))
            }
            try {
                val image = renderer.render(frame, mask, bytes?.let(::standingIn) ?: Standing.NOBODY, faces, look)
                read(image, renderer)
            } finally {
                faces.forEach { it.layers.release() }
            }
        }

    /**
     * Ghép những người ở các ảnh sau vào ảnh đầu tiên. Nền lệch nhau vì rung tay thì tự chỉnh lại.
     *
     * @param photos đọc từng ảnh một, vì nhiều ảnh lớn cùng lúc sẽ hết bộ nhớ.
     */
    suspend fun clones(photos: List<() -> Bitmap>): Bitmap = work {
        val first = photos.first()()
        val background = grayOf(first, find(first, withFaces = false).mask)
        session(0) { renderer ->
            var image = texture(first)
            photos.drop(1).forEachIndexed { index, open ->
                val photo = open()
                val mask = find(photo, withFaces = false).mask ?: return@forEachIndexed
                val shift = findShift(background, grayOf(photo, mask))
                image = paste(renderer, image, photo, mask, 1f, shift, "clone${index % 2}")
            }
            read(image, renderer)
        }
    }

    /** Các khung chụp liên tiếp thành bóng mờ theo sau, khung cuối cùng rõ nét. */
    suspend fun trail(frames: List<Bitmap>): Bitmap = work {
        val last = frames.last()
        val lastMask = find(last, withFaces = false).mask ?: return@work last
        val background = grayOf(last, lastMask)
        session(0) { renderer ->
            var image = texture(last)
            var step = 0
            frames.dropLast(1).forEachIndexed { index, frame ->
                val mask = find(frame, withFaces = false).mask ?: return@forEachIndexed
                val amount = 0.15f + 0.5f * (index + 1) / frames.size
                image = paste(renderer, image, frame, mask, amount, findShift(background, grayOf(frame, mask)), "trail${step++ % 2}")
            }
            read(paste(renderer, image, last, lastMask, 1f, Shift(0f, 0f), "trail${step % 2}"), renderer)
        }
    }

    /** Cảnh [scene] hiện ra bên trong bóng người của [person]. */
    suspend fun doubleExposure(person: Bitmap, mask: PersonMask, scene: Bitmap): Bitmap = work {
        session(0) { renderer ->
            val image = texture(scene)
            val bytes = mask.toBytes(0, mirrored = false)
            val maskTexture = gl.uploadMask(bytes.width, bytes.height, bytes.bytes).also(::own)
            val personTexture = texture(person)
            val edge = matte(renderer, personTexture, maskTexture)
            val out = renderer.layer("double", image.width, image.height)
            gl.draw("double", out, "image" to image, "person" to personTexture, "mask" to edge) { matrix4("place", Gl.IDENTITY) }
            gl.read(out)
        }
    }

    /** @param amount 0 là không thấy người được dán, 1 là rõ hoàn toàn. */
    private fun paste(
        renderer: LookRenderer, image: Texture, photo: Bitmap, mask: PersonMask, amount: Float, shift: Shift, name: String,
    ): Texture {
        val bytes = mask.toBytes(0, mirrored = false)
        val coarse = gl.uploadMask(bytes.width, bytes.height, bytes.bytes)
        val person = gl.upload(photo.readable())
        val edge = matte(renderer, person, coarse)
        val out = renderer.layer(name, image.width, image.height)
        val place = Gl.IDENTITY.copyOf().apply { this[12] = shift.x; this[13] = shift.y }
        gl.draw("paste", out, "image" to image, "person" to person, "mask" to edge) {
            matrix4("place", place)
            set("amount", amount)
        }
        gl.delete(coarse)
        gl.delete(person)
        return out.texture
    }

    private fun matte(renderer: LookRenderer, photo: Texture, mask: Texture): Texture {
        val out = renderer.layer("edge", photo.width / 2, photo.height / 2)
        gl.draw("matte", out, "image" to photo, "mask" to mask, "before" to mask) {
            set("cell", 1.3f / mask.width, 1.3f / mask.height)
            set("keep", 0f)
        }
        return out.texture
    }

    private fun find(photo: Bitmap, withFaces: Boolean): PhotoPeople {
        val finder = personFinder ?: PersonFinder(context).also { personFinder = it }
        val mask = finder.find(photo.shrunk(640)).mask
        if (!withFaces) return PhotoPeople(mask, emptyList())
        val detector = faceDetector()
        // Mặt ở xa rất nhỏ, nên cần ảnh lớn hơn lúc tìm người.
        val small = photo.shrunk(1280)
        val aspect = small.width.toFloat() / small.height
        val faces = detector.detect(small).map { drawFaceMaps(it, aspect, skinTone(small, it), longSide = 640) }
        return PhotoPeople(mask, faces)
    }

    /** Khớp xương của người to nhất trong ảnh, null nếu không có ai. Ảnh phải để người đứng thẳng. */
    suspend fun pose(photo: Bitmap): List<PoseLandmark>? = work {
        val finder = personFinder ?: PersonFinder(context).also { personFinder = it }
        finder.find(photo.shrunk(640)).landmarks.firstOrNull()
    }

    /** Các khuôn mặt, kèm mắt nhắm hay mở. Tọa độ 0..1 theo [photo]. */
    suspend fun faces(photo: Bitmap): List<FaceMesh> = work { faceDetector().detect(photo.shrunk(1280)) }

    private fun faceDetector(): FaceDetector =
        faceDetector ?: FaceDetector(context, live = false, maxFaces = 6).also { faceDetector = it }

    /**
     * Ảnh nhóm không ai nhắm mắt: lấy tấm ít người nhắm nhất làm nền, rồi lấy mặt đang mở mắt của từng người ở các
     * tấm khác dán vào. Các tấm phải chụp liền nhau, cùng cỡ.
     */
    suspend fun bestTake(frames: List<Bitmap>): Bitmap = work {
        val found = frames.map { faceDetector().detect(it.shrunk(1280)) }
        val base = found.indices.minBy { i -> found[i].count { it.blink >= CLOSED } * 10 + found[i].sumOf { it.blink.toDouble() } }
        val photo = frames[base]
        val aspect = photo.width.toFloat() / photo.height
        session(0) { renderer ->
            var image = texture(photo)
            var step = 0
            for (face in found[base].filter { it.blink >= OPEN }) {
                val (index, other) = found.indices.filter { it != base }
                    .mapNotNull { i -> nearest(face, found[i])?.let { i to it } }
                    .filter { it.second.blink < OPEN }
                    .minByOrNull { it.second.blink } ?: continue
                val source = texture(frames[index])
                val mask = gl.upload(faceMask(other, frames[index].width / 4, frames[index].height / 4)).also(::own)
                val move = fit(face, other, aspect)
                val place = floatArrayOf(
                    move.a, move.b * aspect, 0f, 0f,
                    -move.b / aspect, move.a, 0f, 0f,
                    0f, 0f, 1f, 0f,
                    move.c / aspect, move.d, 0f, 1f,
                )
                val out = renderer.layer("best${step++ % 2}", photo.width, photo.height)
                gl.draw("paste", out, "image" to image, "person" to source, "mask" to mask) {
                    matrix4("place", place)
                    set("amount", 1f)
                }
                image = out.texture
            }
            read(image, renderer)
        }
    }

    /** Giữ các ảnh trên GPU của một lần làm việc, để trả lại hết kể cả khi giữa chừng bị lỗi. */
    private inner class Session {
        val owned = ArrayList<Texture>()

        fun own(texture: Texture) {
            owned += texture
        }

        fun texture(bitmap: Bitmap): Texture = gl.upload(bitmap.readable()).also(::own)

        fun read(image: Texture, renderer: LookRenderer): Bitmap {
            val out = renderer.layer("out", image.width, image.height)
            gl.draw("copy", out, "image" to image) { matrix4("place", Gl.IDENTITY) }
            return gl.read(out)
        }
    }

    private fun <T> session(samples: Int, work: Session.(LookRenderer) -> T): T {
        val session = Session()
        val renderer = LookRenderer(gl, samples)
        try {
            return session.work(renderer)
        } finally {
            session.owned.forEach(gl::delete)
            renderer.release()
        }
    }

    private suspend fun <T> work(block: () -> T): T = withContext(dispatcher) {
        try {
            block()
        } catch (e: OutOfMemoryError) {
            throw IllegalStateException("Photo is too large for this phone", e)
        }
    }

    override fun close() {
        executor.execute {
            runCatching { personFinder?.close() }
            runCatching { faceDetector?.close() }
            runCatching { egl?.close() }
        }
        executor.shutdown()
    }

    private companion object {
        const val STILL_SAMPLES = 110

        /** Mắt nhắm hẳn. */
        const val CLOSED = 0.5f

        /** Mắt mở đủ để dán vào. */
        const val OPEN = 0.35f
    }
}

private fun Bitmap.shrunk(longSide: Int): Bitmap {
    val scale = longSide.toFloat() / maxOf(width, height)
    val source = readable()
    if (scale >= 1f) return source
    return Bitmap.createScaledBitmap(source, (width * scale).toInt(), (height * scale).toInt(), true).readable()
}

/** MediaPipe và OpenGL chỉ đọc được ảnh thường, 8 bit mỗi kênh. */
private fun Bitmap.readable(): Bitmap =
    if (config == Bitmap.Config.ARGB_8888) this else copy(Bitmap.Config.ARGB_8888, false)
