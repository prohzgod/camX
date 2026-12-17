package com.alfred.camx.effects

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.view.Surface

/** Ngữ cảnh OpenGL ES 3 của một luồng. Tạo, dùng và đóng trên cùng luồng đó. */
internal class Egl : AutoCloseable {
    private val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val config: EGLConfig
    private val context: EGLContext

    /** Bề mặt một điểm ảnh, để có ngữ cảnh ngay cả khi chưa có màn hình nào. */
    private val idle: EGLSurface

    init {
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "eglInitialize: ${EGL14.eglGetError()}" }
        config = choose(recordable = true) ?: choose(recordable = false) ?: error("No EGL config")
        val attributes = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, attributes, 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext: ${EGL14.eglGetError()}" }
        idle = EGL14.eglCreatePbufferSurface(
            display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0,
        )
        rest()
    }

    private fun choose(recordable: Boolean): EGLConfig? {
        val attributes = mutableListOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
        )
        // Bộ mã hóa video trên vài máy chỉ nhận bề mặt có cờ này.
        if (recordable) attributes += listOf(EGLExt.EGL_RECORDABLE_ANDROID, 1)
        attributes += EGL14.EGL_NONE
        val found = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val ok = EGL14.eglChooseConfig(display, attributes.toIntArray(), 0, found, 0, 1, count, 0)
        return found[0].takeIf { ok && count[0] > 0 }
    }

    fun windowFor(surface: Surface): EGLSurface {
        val window = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
        check(window != null && window != EGL14.EGL_NO_SURFACE) { "eglCreateWindowSurface: ${EGL14.eglGetError()}" }
        return window
    }

    fun drawOn(window: EGLSurface): Boolean = EGL14.eglMakeCurrent(display, window, window, context)

    /** Không vẽ lên màn hình nào, nhưng vẫn dùng được GPU. */
    fun rest() {
        check(EGL14.eglMakeCurrent(display, idle, idle, context)) { "eglMakeCurrent: ${EGL14.eglGetError()}" }
    }

    /** @param timestampNanos giờ của khung hình, bộ mã hóa video dựa vào đó để đặt khung đúng chỗ. */
    fun show(window: EGLSurface, timestampNanos: Long): Boolean {
        EGLExt.eglPresentationTimeANDROID(display, window, timestampNanos)
        return EGL14.eglSwapBuffers(display, window)
    }

    fun release(window: EGLSurface) {
        EGL14.eglDestroySurface(display, window)
    }

    override fun close() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, idle)
        EGL14.eglDestroyContext(display, context)
        EGL14.eglReleaseThread()
    }
}
