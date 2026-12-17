package com.alfred.camx.effects

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Một ảnh nằm trên GPU. Hàng đầu tiên là hàng trên cùng của ảnh. */
internal class Texture(val id: Int, val width: Int, val height: Int) {
    val aspectRatio: Float get() = width.toFloat() / height
}

/** Ảnh trên GPU mà vẽ lên được. */
internal class Layer(val texture: Texture, val framebuffer: Int) {
    val width: Int get() = texture.width
    val height: Int get() = texture.height
}

/** Hình chữ nhật 0..1 trong ảnh, để chỉ tính lại đúng chỗ có mặt. */
internal class Region(val left: Float, val top: Float, val right: Float, val bottom: Float)

/**
 * Mọi lệnh OpenGL của app. Chỉ dùng trên một luồng, sau khi [Egl] đã chọn ngữ cảnh.
 *
 * Vẽ vào [Layer] thì `uv` bằng 0 ở trên cùng. Vẽ ra màn hình hay ra bộ mã hóa video thì `uv` bằng 0 ở dưới cùng,
 * đúng theo quy ước của Android, và ma trận của nơi nhận sẽ lật lại.
 */
internal class Gl(private val context: Context) {
    private val programs = HashMap<String, Program>()
    private val corners = ByteBuffer.allocateDirect(6 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 3f, -1f, -1f, 3f)).rewind() }

    class Program(val id: Int) {
        private val locations = HashMap<String, Int>()

        fun at(name: String): Int = locations.getOrPut(name) { GLES30.glGetUniformLocation(id, name) }

        fun set(name: String, value: Float) = GLES30.glUniform1f(at(name), value)

        fun set(name: String, value: Int) = GLES30.glUniform1i(at(name), value)

        fun set(name: String, x: Float, y: Float) = GLES30.glUniform2f(at(name), x, y)

        /** @param rgb 0xRRGGBB. */
        fun set(name: String, rgb: Int, alpha: Float) =
            GLES30.glUniform4f(at(name), red(rgb), green(rgb), blue(rgb), alpha)

        fun set3(name: String, values: FloatArray) = GLES30.glUniform3fv(at(name), values.size / 3, values, 0)

        fun set4(name: String, values: FloatArray) = GLES30.glUniform4fv(at(name), values.size / 4, values, 0)

        fun matrix3(name: String, values: FloatArray) = GLES30.glUniformMatrix3fv(at(name), 1, false, values, 0)

        fun matrix4(name: String, values: FloatArray) = GLES30.glUniformMatrix4fv(at(name), 1, false, values, 0)
    }

    /**
     * Chạy một shader phủ kín nơi nhận.
     *
     * @param images tên biến trong shader và ảnh đưa vào.
     * @param region chỉ vẽ trong phần này, phần còn lại giữ nguyên.
     */
    fun draw(
        shader: String,
        target: Layer,
        vararg images: Pair<String, Texture>,
        region: Region? = null,
        samples: Int = 0,
        setup: Program.() -> Unit = {},
    ) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, target.framebuffer)
        if (region != null) {
            GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
            val left = (region.left * target.width).toInt().coerceIn(0, target.width)
            val top = (region.top * target.height).toInt().coerceIn(0, target.height)
            val right = (region.right * target.width).toInt().coerceIn(left, target.width)
            val bottom = (region.bottom * target.height).toInt().coerceIn(top, target.height)
            GLES30.glScissor(left, top, right - left, bottom - top)
        }
        run(program(shader, samples), target.width, target.height, images, setup)
        if (region != null) GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
    }

    /** Vẽ ra màn hình qua một shader khác, dùng cho các dấu hiệu ngắm chụp. */
    fun drawToWindow(shader: String, image: Texture, width: Int, height: Int, setup: Program.() -> Unit) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        run(program(shader, 0), width, height, arrayOf("image" to image), setup)
    }

    /** Vẽ ra màn hình hoặc bộ mã hóa video đang được [Egl] chọn. */
    fun drawToWindow(image: Texture, width: Int, height: Int, place: FloatArray) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        run(program("copy", 0), width, height, arrayOf("image" to image)) { matrix4("place", place) }
    }

    /** Vẽ thẳng khung hình của camera, không qua bước xử lý nào. */
    fun drawCamera(cameraTexture: Int, target: Layer?, width: Int, height: Int, place: FloatArray) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, target?.framebuffer ?: 0)
        val program = programs.getOrPut(CAMERA) { compile(CAMERA_SHADER, CAMERA) }
        GLES30.glUseProgram(program.id)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTexture)
        program.set("image", 0)
        program.matrix4("place", place)
        drawCorners(width, height)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)
    }

    private fun run(program: Program, width: Int, height: Int, images: Array<out Pair<String, Texture>>, setup: Program.() -> Unit) {
        GLES30.glUseProgram(program.id)
        images.forEachIndexed { unit, (name, texture) ->
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture.id)
            program.set(name, unit)
        }
        program.setup()
        drawCorners(width, height)
    }

    private fun drawCorners(width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, corners)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
    }

    private fun program(shader: String, samples: Int): Program = programs.getOrPut("$shader$samples") {
        val body = context.assets.open("shaders/$shader.frag").bufferedReader().use { it.readText() }
        compile(HEADER + body.replace("SAMPLES", samples.toString()).withoutComments(), shader)
    }

    /** Chú thích tiếng Việt có ký tự ngoài ASCII, vài trình điều khiển GPU không chịu. */
    private fun String.withoutComments() = lineSequence().joinToString("\n") { it.substringBefore("//") }

    private fun compile(fragment: String, name: String): Program {
        val id = GLES30.glCreateProgram()
        for ((type, source) in listOf(GLES30.GL_VERTEX_SHADER to VERTEX, GLES30.GL_FRAGMENT_SHADER to fragment)) {
            val shader = GLES30.glCreateShader(type)
            GLES30.glShaderSource(shader, source)
            GLES30.glCompileShader(shader)
            val status = IntArray(1)
            GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
            check(status[0] != 0) { "Shader $name: ${GLES30.glGetShaderInfoLog(shader)}" }
            GLES30.glAttachShader(id, shader)
            GLES30.glDeleteShader(shader)
        }
        GLES30.glBindAttribLocation(id, 0, "corner")
        GLES30.glLinkProgram(id)
        val status = IntArray(1)
        GLES30.glGetProgramiv(id, GLES30.GL_LINK_STATUS, status, 0)
        check(status[0] != 0) { "Program $name: ${GLES30.glGetProgramInfoLog(id)}" }
        return Program(id)
    }

    fun newLayer(width: Int, height: Int): Layer {
        val texture = newTexture(width, height, GLES30.GL_RGBA8, GLES30.GL_RGBA, null)
        val ids = IntArray(1)
        GLES30.glGenFramebuffers(1, ids, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, ids[0])
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texture.id, 0)
        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        check(status == GLES30.GL_FRAMEBUFFER_COMPLETE) { "Framebuffer $width x $height: $status" }
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        return Layer(texture, ids[0])
    }

    fun upload(bitmap: Bitmap): Texture {
        val texture = Texture(generate(GLES30.GL_TEXTURE_2D), bitmap.width, bitmap.height)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
        return texture
    }

    /** @param bytes mỗi điểm một byte. @param into ảnh cùng cỡ để ghi đè, khỏi phải xin bộ nhớ mới mỗi khung hình. */
    fun uploadMask(width: Int, height: Int, bytes: ByteBuffer, into: Texture? = null): Texture {
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        if (into != null && into.width == width && into.height == height) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, into.id)
            GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, width, height, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, bytes)
            return into
        }
        into?.let(::delete)
        return newTexture(width, height, GLES30.GL_R8, GLES30.GL_RED, bytes)
    }

    private fun newTexture(width: Int, height: Int, internal: Int, format: Int, pixels: ByteBuffer?): Texture {
        val id = generate(GLES30.GL_TEXTURE_2D)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, internal, width, height, 0, format, GLES30.GL_UNSIGNED_BYTE, pixels)
        return Texture(id, width, height)
    }

    fun newCameraTexture(): Int = generate(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)

    private fun generate(target: Int): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        GLES30.glBindTexture(target, ids[0])
        for (filter in listOf(GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_TEXTURE_MAG_FILTER)) {
            GLES30.glTexParameteri(target, filter, GLES30.GL_LINEAR)
        }
        for (wrap in listOf(GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_TEXTURE_WRAP_T)) {
            GLES30.glTexParameteri(target, wrap, GLES30.GL_CLAMP_TO_EDGE)
        }
        return ids[0]
    }

    fun read(from: Layer): Bitmap {
        val buffer = ByteBuffer.allocateDirect(from.width * from.height * 4).order(ByteOrder.nativeOrder())
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, from.framebuffer)
        GLES30.glPixelStorei(GLES30.GL_PACK_ALIGNMENT, 1)
        GLES30.glReadPixels(0, 0, from.width, from.height, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buffer)
        val error = GLES30.glGetError()
        check(error == GLES30.GL_NO_ERROR) { "Cannot read ${from.width} x ${from.height}: $error" }
        buffer.rewind()
        return Bitmap.createBitmap(from.width, from.height, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(buffer) }
    }

    fun maxSide(): Int = IntArray(1).also { GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, it, 0) }[0]

    fun delete(texture: Texture) = GLES30.glDeleteTextures(1, intArrayOf(texture.id), 0)

    fun delete(canvas: Layer) {
        GLES30.glDeleteFramebuffers(1, intArrayOf(canvas.framebuffer), 0)
        delete(canvas.texture)
    }

    companion object {
        val IDENTITY = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)

        private const val CAMERA = "camera"
        private const val VERTEX = "#version 300 es\nin vec2 corner; out vec2 uv;\n" +
            "void main() { uv = corner * 0.5 + 0.5; gl_Position = vec4(corner, 0.0, 1.0); }\n"
        private const val HEADER = "#version 300 es\nprecision highp float;\nprecision highp sampler2D;\n" +
            "in vec2 uv;\nout vec4 color;\n" +
            "float luma(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }\n"
        private const val CAMERA_SHADER = "#version 300 es\n#extension GL_OES_EGL_image_external_essl3 : require\n" +
            "precision highp float;\nin vec2 uv; out vec4 color; uniform samplerExternalOES image; uniform mat4 place;\n" +
            "void main() { color = vec4(texture(image, (place * vec4(uv, 0.0, 1.0)).xy).rgb, 1.0); }\n"
    }
}

internal fun red(rgb: Int) = (rgb shr 16 and 0xFF) / 255f
internal fun green(rgb: Int) = (rgb shr 8 and 0xFF) / 255f
internal fun blue(rgb: Int) = (rgb and 0xFF) / 255f
