package com.alfred.camx.remote

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface RemoteLink {
    data object Off : RemoteLink
    data object Waiting : RemoteLink
    data class Connected(val name: String) : RemoteLink
    data object Failed : RemoteLink
}

/**
 * Máy đang chụp: chờ một điện thoại khác nối vào, gửi khung hình và nhận lệnh. Chỉ một remote mỗi lúc.
 *
 * @param onCommand chạy trên luồng của Bluetooth.
 */
@SuppressLint("MissingPermission")
class RemoteServer(context: Context, private val onCommand: (type: Int) -> Unit) {
    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val _link = MutableStateFlow<RemoteLink>(RemoteLink.Off)
    val link: StateFlow<RemoteLink> = _link.asStateFlow()

    @Volatile
    private var server: BluetoothServerSocket? = null

    @Volatile
    private var client: BluetoothSocket? = null

    @Volatile
    private var output: DataOutputStream? = null
    private val nextFrame = AtomicReference<ByteArray?>()
    private val frameLock = Object()

    @Volatile
    private var lastFrameNanos = 0L

    @Volatile
    private var lastStatus: RemoteStatus? = null

    val connected: Boolean get() = output != null

    /** Phải có quyền Bluetooth trước. */
    fun start() {
        if (_link.value != RemoteLink.Off && _link.value != RemoteLink.Failed) return
        val adapter = adapter
        if (adapter == null || !adapter.isEnabled) {
            _link.value = RemoteLink.Failed
            return
        }
        _link.value = RemoteLink.Waiting
        thread(name = "remote-accept", isDaemon = true) { acceptLoop() }
    }

    private fun acceptLoop() {
        try {
            val listening = checkNotNull(adapter).listenUsingInsecureRfcommWithServiceRecord(RemoteProtocol.NAME, RemoteProtocol.SERVICE)
            server = listening
            while (_link.value != RemoteLink.Off) {
                val socket = listening.accept()
                serve(socket)
                if (_link.value != RemoteLink.Off) _link.value = RemoteLink.Waiting
            }
        } catch (e: IOException) {
            if (_link.value != RemoteLink.Off) {
                Log.w(TAG, "Remote stopped", e)
                _link.value = RemoteLink.Failed
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "No Bluetooth permission", e)
            _link.value = RemoteLink.Failed
        }
    }

    private fun serve(socket: BluetoothSocket) {
        client = socket
        val out = DataOutputStream(socket.outputStream.buffered())
        output = out
        _link.value = RemoteLink.Connected(socket.remoteDevice?.name ?: "?")
        lastStatus?.let { RemoteProtocol.write(out, RemoteProtocol.STATUS, it.encode()) }
        val sender = thread(name = "remote-send", isDaemon = true) { sendFrames(out) }
        try {
            val input = DataInputStream(socket.inputStream.buffered())
            while (true) {
                val (type, _) = RemoteProtocol.read(input)
                if (type == RemoteProtocol.SHUTTER || type == RemoteProtocol.TIMER) onCommand(type)
            }
        } catch (e: IOException) {
            Log.i(TAG, "Remote left", e)
        } finally {
            output = null
            synchronized(frameLock) { frameLock.notifyAll() }
            sender.interrupt()
            runCatching { socket.close() }
            client = null
        }
    }

    private fun sendFrames(out: DataOutputStream) {
        try {
            while (output === out) {
                val frame = synchronized(frameLock) {
                    while (nextFrame.get() == null && output === out) frameLock.wait()
                    nextFrame.getAndSet(null)
                } ?: continue
                RemoteProtocol.write(out, RemoteProtocol.FRAME, frame)
            }
        } catch (_: InterruptedException) {
        } catch (e: IOException) {
            Log.i(TAG, "Cannot send frame", e)
        }
    }

    /** Khung hình đã xoay thẳng. Chép ngay ra bản nhỏ, nên [frame] dùng lại được sau khi trả về. */
    fun offer(frame: Bitmap) {
        if (output == null) return
        val now = System.nanoTime()
        if (now - lastFrameNanos < FRAME_EVERY_NANOS) return
        lastFrameNanos = now
        val scale = FRAME_SIDE.toFloat() / maxOf(frame.width, frame.height)
        val small = Bitmap.createScaledBitmap(frame, (frame.width * scale).toInt(), (frame.height * scale).toInt(), true)
        val bytes = ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 60, it) }.toByteArray()
        small.recycle()
        synchronized(frameLock) {
            nextFrame.set(bytes)
            frameLock.notifyAll()
        }
    }

    fun send(status: RemoteStatus) {
        if (status == lastStatus) return
        lastStatus = status
        val out = output ?: return
        thread(isDaemon = true) { runCatching { RemoteProtocol.write(out, RemoteProtocol.STATUS, status.encode()) } }
    }

    fun stop() {
        _link.value = RemoteLink.Off
        runCatching { server?.close() }
        runCatching { client?.close() }
        server = null
        client = null
        output = null
        synchronized(frameLock) { frameLock.notifyAll() }
    }

    private companion object {
        const val TAG = "CamXRemote"
        const val FRAME_SIDE = 400
        const val FRAME_EVERY_NANOS = 125_000_000L
    }
}
