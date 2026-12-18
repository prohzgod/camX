package com.alfred.camx

import com.alfred.camx.remote.RemoteProtocol
import com.alfred.camx.remote.RemoteStatus
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class RemoteProtocolTest {
    @Test
    fun `goi tin di qua nguyen ven va dung thu tu`() {
        val bytes = ByteArrayOutputStream()
        val output = DataOutputStream(bytes)
        RemoteProtocol.write(output, RemoteProtocol.FRAME, byteArrayOf(1, 2, 3))
        RemoteProtocol.write(output, RemoteProtocol.SHUTTER)
        val status = RemoteStatus(countdown = 3, busy = true, recording = false, films = true)
        RemoteProtocol.write(output, RemoteProtocol.STATUS, status.encode())
        val input = DataInputStream(ByteArrayInputStream(bytes.toByteArray()))
        val (type, payload) = RemoteProtocol.read(input)
        assertEquals(RemoteProtocol.FRAME, type)
        assertArrayEquals(byteArrayOf(1, 2, 3), payload)
        assertEquals(RemoteProtocol.SHUTTER, RemoteProtocol.read(input).first)
        assertEquals(status, RemoteStatus.decode(RemoteProtocol.read(input).second))
    }

    @Test(expected = IOException::class)
    fun `goi tin hong thi bao loi chu khong xin bo nho vo han`() {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply {
            writeByte(1)
            writeInt(Int.MAX_VALUE)
        }
        RemoteProtocol.read(DataInputStream(ByteArrayInputStream(bytes.toByteArray())))
    }
}
