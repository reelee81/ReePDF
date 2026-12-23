package hu.reelee81.reepdf.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.min

object SettingsFormat {
    const val MAX_BYTES = 4 * 1024 * 1024
    private const val MAX_CHOSEN_BYTES = 1024 * 1024
    private const val MAX_TEXT = 512 * 1024
    private const val MAX_VALUES = 256
    private const val TEXT = 0
    private const val NUMBER = 1
    private const val FLAG = 2
    private const val BUFFER = 8 * 1024
    private val HEADER = byteArrayOf(0x52, 0x45, 0x45, 0x53, 1)

    fun encode(values: Map<String, SettingsValue>): ByteArray {
        if (values.size > MAX_VALUES) throw IOException("The settings have too many values")
        val content = ByteArrayOutputStream()
        val output = DataOutputStream(content)
        output.write(HEADER)
        output.writeInt(values.size)
        for ((key, value) in values.entries.sortedBy { it.key }) {
            output.text(key)
            when (value) {
                is SettingsValue.Text -> {
                    output.writeByte(TEXT)
                    output.text(value.text)
                }
                is SettingsValue.Number -> {
                    output.writeByte(NUMBER)
                    output.writeInt(value.number)
                }
                is SettingsValue.Flag -> {
                    output.writeByte(FLAG)
                    output.writeBoolean(value.flag)
                }
            }
        }
        val body = content.toByteArray()
        output.writeInt(checksum(body, body.size))
        if (content.size() > MAX_BYTES) throw IOException("The settings are too large")
        return content.toByteArray()
    }

    fun decode(bytes: ByteArray): SettingsFileRead {
        if (!startsAsOurs(bytes)) return SettingsFileRead.Foreign
        return values(bytes)?.let(SettingsFileRead::Values) ?: SettingsFileRead.Damaged
    }

    fun read(input: InputStream): SettingsFileRead {
        val content = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER)
        var checked = false
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return decode(content.toByteArray())
            content.write(buffer, 0, read)
            if (!checked && content.size() >= HEADER.size) {
                if (!startsAsOurs(content.toByteArray())) return SettingsFileRead.Foreign
                checked = true
            }
            if (content.size() > MAX_CHOSEN_BYTES) return SettingsFileRead.TooLarge
        }
    }

    private fun startsAsOurs(bytes: ByteArray): Boolean =
        (0 until min(bytes.size, HEADER.size)).all { bytes[it] == HEADER[it] }

    private fun values(bytes: ByteArray): Map<String, SettingsValue>? {
        val body = bytes.size - Int.SIZE_BYTES
        if (body < HEADER.size) return null
        if (checksum(bytes, body) != ByteBuffer.wrap(bytes, body, Int.SIZE_BYTES).int) return null
        return try {
            val input = DataInputStream(ByteArrayInputStream(bytes, HEADER.size, body - HEADER.size))
            val count = input.readInt()
            if (count !in 0..MAX_VALUES) return null
            val values = LinkedHashMap<String, SettingsValue>()
            repeat(count) {
                val key = input.text() ?: return null
                val value = when (input.readUnsignedByte()) {
                    TEXT -> SettingsValue.Text(input.text() ?: return null)
                    NUMBER -> SettingsValue.Number(input.readInt())
                    FLAG -> SettingsValue.Flag(input.readBoolean())
                    else -> return null
                }
                if (values.put(key, value) != null) return null
            }
            values.takeIf { input.available() == 0 }
        } catch (_: EOFException) {
            null
        }
    }

    private fun checksum(bytes: ByteArray, length: Int): Int = CRC32().apply { update(bytes, 0, length) }.value.toInt()

    private fun DataOutputStream.text(value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_TEXT) throw IOException("A text of the settings is too long")
        writeInt(bytes.size)
        write(bytes)
    }

    private fun DataInputStream.text(): String? {
        val length = readInt()
        if (length !in 0..MAX_TEXT) return null
        val bytes = ByteArray(length)
        readFully(bytes)
        return bytes.toString(Charsets.UTF_8)
    }
}
