package hu.reelee81.reepdf.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.CRC32
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsFormatTest {
    private val everyKind = mapOf(
        "scale" to SettingsValue.Flag(true),
        "position" to SettingsValue.Number(-2147483647),
        "rows" to SettingsValue.Text("ő"),
        "fit" to SettingsValue.Flag(false)
    )

    private fun values(read: SettingsFileRead): Map<String, SettingsValue> = (read as SettingsFileRead.Values).values

    private fun assertDamaged(message: String, bytes: ByteArray) {
        assertEquals(message, SettingsFileRead.Damaged, SettingsFormat.decode(bytes))
        assertEquals(message, SettingsFileRead.Damaged, SettingsFormat.read(ByteArrayInputStream(bytes)))
    }

    private fun assertForeign(message: String, bytes: ByteArray) {
        assertEquals(message, SettingsFileRead.Foreign, SettingsFormat.decode(bytes))
        assertEquals(message, SettingsFileRead.Foreign, SettingsFormat.read(ByteArrayInputStream(bytes)))
    }

    private fun file(version: Int = 1, body: DataOutputStream.() -> Unit): ByteArray {
        val content = ByteArrayOutputStream()
        val output = DataOutputStream(content)
        output.writeInt(0x52454553)
        output.writeByte(version)
        output.body()
        output.writeInt(CRC32().apply { update(content.toByteArray()) }.value.toInt())
        return content.toByteArray()
    }

    private fun DataOutputStream.text(value: String) {
        writeInt(value.length)
        writeBytes(value)
    }

    private fun DataOutputStream.number(key: String, value: Int) {
        text(key)
        writeByte(1)
        writeInt(value)
    }

    @Test
    fun theFileKeepsItsByteLayoutWithItsKeysInOrder() {
        assertEquals(
            "5245455301" + "00000004" +
                "00000003666974" + "02" + "00" +
                "00000008706f736974696f6e" + "01" + "80000001" +
                "00000004726f7773" + "00" + "00000002c591" +
                "000000057363616c65" + "02" + "01" +
                "6b82ce5e",
            SettingsFormat.encode(everyKind).toHexString()
        )
    }

    @Test
    fun theSameContentGivesTheSameBytesInAnyOrder() {
        val reversed = everyKind.entries.reversed().associate { it.key to it.value }

        assertArrayEquals(SettingsFormat.encode(everyKind), SettingsFormat.encode(reversed))
    }

    @Test
    fun everyKindOfValueIsReadBackAndSoIsAnEmptyFile() {
        assertEquals(everyKind, values(SettingsFormat.decode(SettingsFormat.encode(everyKind))))
        assertTrue(values(SettingsFormat.decode(SettingsFormat.encode(emptyMap()))).isEmpty())
    }

    @Test
    fun randomValuesAreReadBackUnchanged() {
        val random = Random(20261222)
        val letters = ('a'..'z').toList() + listOf('ő', 'Ű', '€', '\n', '\t', '"', '<', '&', Char(0), Char(0x7F), Char(0xFFFD))
        val emoji = String(Character.toChars(0x1F600))
        fun text(longest: Int) = buildString {
            repeat(random.nextInt(longest + 1)) { if (random.nextInt(12) == 0) append(emoji) else append(letters.random(random)) }
        }
        repeat(300) {
            val chosen = List(random.nextInt(80)) {
                text(20) to when (random.nextInt(3)) {
                    0 -> SettingsValue.Text(text(400))
                    1 -> SettingsValue.Number(random.nextInt())
                    else -> SettingsValue.Flag(random.nextBoolean())
                }
            }.toMap()
            val bytes = SettingsFormat.encode(chosen)

            assertEquals(chosen, values(SettingsFormat.decode(bytes)))
            assertEquals(chosen, values(SettingsFormat.read(ByteArrayInputStream(bytes))))
        }
    }

    @Test
    fun aFileCutAnywhereIsDamaged() {
        val bytes = SettingsFormat.encode(everyKind)

        for (length in bytes.indices) assertDamaged("length $length", bytes.copyOf(length))
    }

    @Test
    fun aFileChangedAnywhereIsRefused() {
        val bytes = SettingsFormat.encode(everyKind)

        for (index in bytes.indices) {
            for (change in listOf(1, 0x80)) {
                val changed = bytes.copyOf().also { it[index] = (it[index].toInt() xor change).toByte() }
                if (index < 5) assertForeign("byte $index", changed) else assertDamaged("byte $index", changed)
            }
        }
    }

    @Test
    fun otherFilesAreForeign() {
        assertForeign("old settings", "<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>\n<preferences>".toByteArray())
        assertForeign("a document", "%PDF-1.7".toByteArray())
        assertForeign("one letter", "x".toByteArray())
        assertForeign("the file of the page arrays", byteArrayOf(0x52, 0x45, 0x45, 0x50))
        for (version in listOf(0, 2)) assertForeign("version $version", file(version) { writeInt(0) })
        assertDamaged("nothing", ByteArray(0))
    }

    @Test
    fun aFileWithTheRightChecksumButAWrongContentIsDamaged() {
        assertEquals(mapOf("a" to SettingsValue.Number(7)), values(SettingsFormat.decode(file { writeInt(1); number("a", 7) })))
        assertDamaged("no count", file { })
        assertDamaged("more values than counted", file { writeInt(1); number("a", 7); number("b", 8) })
        assertDamaged("fewer values than counted", file { writeInt(2); number("a", 7) })
        assertDamaged("a repeated key", file { writeInt(2); number("a", 7); number("a", 7) })
        assertDamaged("a negative count", file { writeInt(-1) })
        assertDamaged("too many values", file { writeInt(257); repeat(257) { number("key$it", it) } })
        assertDamaged("an unknown kind", file { writeInt(1); text("a"); writeByte(3); writeInt(7) })
        assertDamaged("a negative length", file { writeInt(1); writeInt(-1) })
        assertDamaged("a length past the end", file { writeInt(1); writeInt(1000); writeBytes("a") })
        assertDamaged("a length over the limit", file { writeInt(1); writeInt(Int.MAX_VALUE) })
    }

    @Test
    fun tooLongTextsAndTooManyValuesCannotBeWritten() {
        val longest = "x".repeat(512 * 1024)
        val most = (1..256).associate { "key$it" to SettingsValue.Number(it) }

        assertEquals(256, values(SettingsFormat.decode(SettingsFormat.encode(most))).size)
        assertThrows(IOException::class.java) { SettingsFormat.encode(most + ("one more" to SettingsValue.Number(0))) }
        assertThrows(IOException::class.java) { SettingsFormat.encode(mapOf("a" to SettingsValue.Text(longest + "x"))) }
        assertEquals(longest, (values(SettingsFormat.decode(SettingsFormat.encode(mapOf("a" to SettingsValue.Text(longest))))).getValue("a") as SettingsValue.Text).text)
        assertThrows(IOException::class.java) { SettingsFormat.encode((1..8).associate { "key$it" to SettingsValue.Text(longest) }) }
    }

    @Test
    fun aChosenFileMayArriveInAnyPieces() {
        val bytes = SettingsFormat.encode(everyKind)

        for (piece in 1..bytes.size) assertEquals("pieces of $piece", everyKind, values(SettingsFormat.read(Pieces(bytes, piece))))
    }

    @Test
    fun aChosenFileMayHoldExactlyOneMegabyte() {
        fun sized(second: Int) = SettingsFormat.encode(
            mapOf("a" to SettingsValue.Text("x".repeat(512 * 1024)), "b" to SettingsValue.Text("y".repeat(second)))
        )
        val exact = sized(524_255)
        val larger = sized(524_256)

        assertEquals(1024 * 1024, exact.size)
        assertEquals(2, values(SettingsFormat.read(ByteArrayInputStream(exact))).size)
        assertEquals(SettingsFileRead.TooLarge, SettingsFormat.read(ByteArrayInputStream(larger)))
        assertEquals(2, values(SettingsFormat.decode(larger)).size)
    }

    @Test
    fun aLargeForeignFileIsLeftAfterItsFirstBytes() {
        val stream = Pieces(ByteArray(3 * 1024 * 1024), 100_000)

        assertEquals(SettingsFileRead.Foreign, SettingsFormat.read(stream))
        assertTrue("read ${stream.at}", stream.at <= 8 * 1024)
    }

    private class Pieces(private val bytes: ByteArray, private val piece: Int) : InputStream() {
        var at = 0
            private set

        override fun read(): Int = if (at < bytes.size) bytes[at++].toInt() and 0xFF else -1

        override fun read(target: ByteArray, offset: Int, length: Int): Int {
            if (at == bytes.size) return -1
            val count = minOf(length, piece, bytes.size - at)
            bytes.copyInto(target, offset, at, at + count)
            at += count
            return count
        }
    }
}
