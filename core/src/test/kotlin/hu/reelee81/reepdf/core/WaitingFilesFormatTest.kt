package hu.reelee81.reepdf.core

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.zip.CRC32
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WaitingFilesFormatTest {
    private val opened = SharedFiles(listOf("a", "b"), "a")
    private val several = SharedFiles(listOf("content://ő/1"), null)

    private fun file(version: Int = 1, body: DataOutputStream.() -> Unit): ByteArray {
        val content = ByteArrayOutputStream()
        val output = DataOutputStream(content)
        output.writeInt(0x52454557)
        output.writeByte(version)
        output.body()
        output.writeInt(CRC32().apply { update(content.toByteArray()) }.value.toInt())
        return content.toByteArray()
    }

    private fun assertRefused(message: String, bytes: ByteArray) = assertNull(message, WaitingFilesFormat.decode(bytes))

    @Test
    fun theFileKeepsItsByteLayout() {
        val expected = file {
            writeInt(2)
            writeInt(2)
            writeInt(1)
            writeBytes("a")
            writeInt(1)
            writeBytes("b")
            writeByte(1)
            writeInt(1)
            writeBytes("a")
            writeInt(1)
            writeInt(14)
            write("content://ő/1".toByteArray())
            writeByte(0)
        }

        assertEquals(expected.toHexString(), WaitingFilesFormat.encode(listOf(opened, several)).toHexString())
    }

    @Test
    fun everyShareIsReadBackInItsOrder() {
        for (waiting in listOf(emptyList(), listOf(opened), listOf(several, opened, several), listOf(SharedFiles(emptyList(), null)))) {
            assertEquals(waiting, WaitingFilesFormat.decode(WaitingFilesFormat.encode(waiting)))
        }
    }

    @Test
    fun aFileCutOrChangedAnywhereIsRefused() {
        val bytes = WaitingFilesFormat.encode(listOf(opened, several))

        for (length in bytes.indices) assertRefused("length $length", bytes.copyOf(length))
        for (index in bytes.indices) {
            assertRefused("byte $index", bytes.copyOf().also { it[index] = (it[index].toInt() xor 1).toByte() })
        }
        assertRefused("one byte more", bytes + 0)
    }

    @Test
    fun aWrongContentWithTheRightChecksumIsRefused() {
        assertEquals(listOf(SharedFiles(listOf("a"), null)), WaitingFilesFormat.decode(file { writeInt(1); writeInt(1); writeInt(1); writeBytes("a"); writeByte(0) }))
        for (version in listOf(0, 2)) assertRefused("version $version", file(version) { writeInt(0) })
        assertRefused("no count", file { })
        assertRefused("fewer shares than counted", file { writeInt(1) })
        assertRefused("more than counted", file { writeInt(0); writeByte(0) })
        assertRefused("a negative count", file { writeInt(-1) })
        assertRefused("a count past the end", file { writeInt(Int.MAX_VALUE) })
        assertRefused("a negative length", file { writeInt(1); writeInt(1); writeInt(-1); writeByte(0) })
        assertRefused("a length past the end", file { writeInt(1); writeInt(1); writeInt(Int.MAX_VALUE); writeByte(0) })
    }
}
