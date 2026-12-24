package hu.reelee81.reepdf.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.nio.ByteBuffer
import java.util.zip.CRC32

internal object WaitingFilesFormat {
    private val HEADER = byteArrayOf(0x52, 0x45, 0x45, 0x57, 1)

    fun encode(waiting: List<SharedFiles>): ByteArray {
        val content = ByteArrayOutputStream()
        val output = DataOutputStream(content)
        output.write(HEADER)
        output.writeInt(waiting.size)
        for ((addresses, single) in waiting) {
            output.writeInt(addresses.size)
            for (address in addresses) output.text(address)
            output.writeBoolean(single != null)
            if (single != null) output.text(single)
        }
        output.writeInt(checksum(content.toByteArray(), content.size()))
        return content.toByteArray()
    }

    fun decode(bytes: ByteArray): List<SharedFiles>? {
        val body = bytes.size - Int.SIZE_BYTES
        if (body < HEADER.size || HEADER.indices.any { bytes[it] != HEADER[it] }) return null
        if (checksum(bytes, body) != ByteBuffer.wrap(bytes, body, Int.SIZE_BYTES).int) return null
        return try {
            val input = DataInputStream(ByteArrayInputStream(bytes, HEADER.size, body - HEADER.size))
            val waiting = List(input.length()) {
                SharedFiles(List(input.length()) { input.text() }, if (input.readBoolean()) input.text() else null)
            }
            waiting.takeIf { input.available() == 0 }
        } catch (_: EOFException) {
            null
        }
    }

    private fun checksum(bytes: ByteArray, length: Int): Int = CRC32().apply { update(bytes, 0, length) }.value.toInt()

    private fun DataOutputStream.text(value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        writeInt(bytes.size)
        write(bytes)
    }

    private fun DataInputStream.text(): String {
        val bytes = ByteArray(length())
        readFully(bytes)
        return bytes.toString(Charsets.UTF_8)
    }

    private fun DataInputStream.length(): Int = readInt().also { if (it !in 0..available()) throw EOFException() }
}
