package com.alfred.camx.remote

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Máy làm remote: nối vào máy chụp, nhận khung hình, gửi lệnh. */
@SuppressLint("MissingPermission")
class RemoteClient {
    sealed interface Link {
        data object Idle : Link
        data class Connecting(val name: String) : Link
        data class Connected(val name: String) : Link
        data object Failed : Link
    }

    private val _link = MutableStateFlow<Link>(Link.Idle)
    val link: StateFlow<Link> = _link.asStateFlow()
    private val _frame = MutableStateFlow<Bitmap?>(null)
    val frame: StateFlow<Bitmap?> = _frame.asStateFlow()
    private val _status = MutableStateFlow(RemoteStatus())
    val status: StateFlow<RemoteStatus> = _status.asStateFlow()

    @Volatile
    private var socket: BluetoothSocket? = null

    @Volatile
    private var output: DataOutputStream? = null

    fun connect(device: BluetoothDevice) {
        disconnect()
        val name = device.name ?: device.address
        _link.value = Link.Connecting(name)
        thread(name = "remote-client", isDaemon = true) {
            try {
                val opened = device.createInsecureRfcommSocketToServiceRecord(RemoteProtocol.SERVICE)
                socket = opened
                opened.connect()
                output = DataOutputStream(opened.outputStream.buffered())
                _link.value = Link.Connected(name)
                val input = DataInputStream(opened.inputStream.buffered())
                while (true) {
                    val (type, payload) = RemoteProtocol.read(input)
                    when (type) {
                        RemoteProtocol.FRAME -> BitmapFactory.decodeByteArray(payload, 0, payload.size)?.let { _frame.value = it }
                        RemoteProtocol.STATUS -> _status.value = RemoteStatus.decode(payload)
                    }
                }
            } catch (e: IOException) {
                Log.i("CamXRemote", "Connection ended", e)
                if (_link.value !is Link.Idle) _link.value = Link.Failed
            } catch (e: SecurityException) {
                Log.w("CamXRemote", "No Bluetooth permission", e)
                _link.value = Link.Failed
            } finally {
                output = null
            }
        }
    }

    fun send(command: Int) {
        val out = output ?: return
        thread(isDaemon = true) { runCatching { RemoteProtocol.write(out, command) } }
    }

    fun disconnect() {
        _link.value = Link.Idle
        runCatching { socket?.close() }
        socket = null
        output = null
        _frame.value = null
    }
}
