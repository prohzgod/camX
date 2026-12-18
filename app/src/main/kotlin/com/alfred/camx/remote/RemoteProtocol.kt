package com.alfred.camx.remote

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.UUID

/**
 * Hai điện thoại nói chuyện qua Bluetooth bằng các gói nhỏ: một byte loại, bốn byte độ dài, rồi nội dung.
 * Máy chụp gửi khung hình JPEG và trạng thái, máy kia gửi lệnh.
 */
object RemoteProtocol {
    val SERVICE: UUID = UUID.fromString("6f1d7c3a-5a2e-4d8b-9c41-0b6c2a7e8f15")
    const val NAME = "CamX"

    const val FRAME = 1
    const val STATUS = 2
    const val SHUTTER = 10
    const val TIMER = 11

    private const val MAX_SIZE = 2_000_000

    fun write(output: DataOutputStream, type: Int, payload: ByteArray = ByteArray(0)) {
        synchronized(output) {
            output.writeByte(type)
            output.writeInt(payload.size)
            output.write(payload)
            output.flush()
        }
    }

    fun read(input: DataInputStream): Pair<Int, ByteArray> {
        val type = input.readUnsignedByte()
        val size = input.readInt()
        if (size !in 0..MAX_SIZE) throw IOException("Bad packet size $size")
        return type to ByteArray(size).also(input::readFully)
    }
}

/** Những gì người cầm remote cần biết về máy chụp. */
data class RemoteStatus(val countdown: Int = 0, val busy: Boolean = false, val recording: Boolean = false, val films: Boolean = false) {
    fun encode(): ByteArray = "$countdown;${flag(busy)};${flag(recording)};${flag(films)}".toByteArray()

    companion object {
        fun decode(bytes: ByteArray): RemoteStatus {
            val parts = String(bytes).split(';')
            return RemoteStatus(parts.getOrNull(0)?.toIntOrNull() ?: 0, parts.getOrNull(1) == "1", parts.getOrNull(2) == "1", parts.getOrNull(3) == "1")
        }

        private fun flag(value: Boolean) = if (value) "1" else "0"
    }
}
