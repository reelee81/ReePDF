package hu.reelee81.reepdf.core

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.CRC32
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsFileTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val file by lazy { File(temp.root, "files/settings.reepdf") }
    private val temporary by lazy { File(temp.root, "files/settings.reepdf.tmp") }
    private val settings by lazy { SettingsFile(file) }
    private val first = mapOf("rows" to SettingsValue.Text("2"))
    private val second = mapOf("rows" to SettingsValue.Text("3"), "fit" to SettingsValue.Flag(true))

    private fun names(): List<String> = file.parentFile!!.list()!!.sorted()

    @Test
    fun theSettingsAreWrittenIntoANewFolderAndReadBack() {
        settings.write(first)

        assertEquals(first, settings.read())
        assertEquals(listOf("settings.reepdf"), names())
    }

    @Test
    fun writingAgainReplacesEverythingAndLeavesNoTemporaryFile() {
        settings.write(second)
        settings.write(first)

        assertEquals(first, settings.read())
        assertEquals(listOf("settings.reepdf"), names())
    }

    @Test
    fun aMissingDamagedOrForeignFileIsNotRead() {
        assertNull(settings.read())
        settings.write(second)
        val bytes = file.readBytes()

        file.writeBytes(bytes.copyOf(bytes.size - 1))
        assertNull(settings.read())
        file.writeBytes(bytes + 0)
        assertNull(settings.read())
        file.writeText("<preferences>")
        assertNull(settings.read())
        file.writeBytes(bytes)
        assertEquals(second, settings.read())
    }

    @Test
    fun aFileOverTheLimitIsNotReadEvenIfItIsWhole() {
        fun whole(last: Int): ByteArray {
            val content = ByteArrayOutputStream()
            val output = DataOutputStream(content)
            output.writeInt(0x52454553)
            output.writeByte(1)
            output.writeInt(9)
            for (key in 1..9) {
                val length = if (key < 9) 512 * 1024 - 64 else last
                output.writeInt(1)
                output.writeBytes("$key")
                output.writeByte(0)
                output.writeInt(length)
                output.write(ByteArray(length))
            }
            output.writeInt(CRC32().apply { update(content.toByteArray()) }.value.toInt())
            return content.toByteArray()
        }
        val exact = whole(409)
        assertEquals(4 * 1024 * 1024, exact.size)
        file.parentFile!!.mkdirs()

        file.writeBytes(exact)
        assertEquals(9, settings.read()?.size)
        file.writeBytes(whole(410))
        assertNull(settings.read())
    }

    @Test
    fun aFileLeftHalfWrittenIsIgnoredAndReplacedByTheNextWrite() {
        settings.write(first)
        temporary.writeBytes(SettingsFormat.encode(second).copyOf(20))

        assertEquals(first, settings.read())
        settings.write(second)

        assertEquals(second, settings.read())
        assertEquals(listOf("settings.reepdf"), names())
    }

    @Test
    fun aWriteThatCannotStartLeavesTheOldFile() {
        settings.write(first)
        File(temporary, "blocked").mkdirs()

        assertThrows(IOException::class.java) { settings.write(second) }

        assertEquals(first, settings.read())
    }

    @Test
    fun aWriteThatCannotReplaceTheFileLeavesNoTemporaryOne() {
        File(file, "blocked").mkdirs()

        assertThrows(IOException::class.java) { settings.write(first) }

        assertNull(settings.read())
        assertEquals(listOf("settings.reepdf"), names())
    }

    @Test
    fun aFolderThatCannotBeMadeIsReported() {
        temp.root.resolve("files").writeText("not a folder")

        assertThrows(IOException::class.java) { settings.write(first) }

        assertNull(settings.read())
    }

    @Test
    fun settingsThatCannotBeWrittenLeaveTheOldFile() {
        settings.write(first)

        assertThrows(IOException::class.java) { settings.write((1..257).associate { "key$it" to SettingsValue.Number(it) }) }

        assertEquals(first, settings.read())
        assertEquals(listOf("settings.reepdf"), names())
    }
}
