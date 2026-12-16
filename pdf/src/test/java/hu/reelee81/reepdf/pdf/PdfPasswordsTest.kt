package hu.reelee81.reepdf.pdf

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfPasswordsTest {
    @Test
    fun theTablesAreThoseOfRfc3454() {
        assertEquals(GOLDEN_TABLES.keys, PdfPasswords.RFC_3454_TABLES.keys)
        for ((name, table) in PdfPasswords.RFC_3454_TABLES) {
            assertEquals(name, GOLDEN_TABLES.getValue(name), ranges(table))
        }
    }

    @Test
    fun theExamplesOfRfc4013ArePreparedAsItSays() {
        for (stored in listOf(false, true)) {
            assertPrepared("IX", "I\u00ADX", stored)
            assertPrepared("user", "user", stored)
            assertPrepared("USER", "USER", stored)
            assertPrepared("a", "\u00AA", stored)
            assertPrepared("IX", "\u2168", stored)
            assertPrepared(null, "\u0007", stored)
            assertPrepared(null, "\u06271", stored)
        }
    }

    @Test
    fun aSpaceThatIsAlsoMappedToNothingBecomesASpace() {
        assertPrepared("a b", "a\u200Bb", stored = false)
    }

    @Test
    fun rightToLeftTextFollowsTheBidirectionalRule() {
        for (text in listOf("\u05D0\u05D1", "\u05D01\u05D1", "\u0627\u0628")) {
            assertPrepared(text, text, stored = true)
        }
        for (text in listOf("\u05D0a\u05D1", "1\u05D0", "\u05D01", "a\u05D0", "a\u200E")) {
            assertPrepared(null, text, stored = true)
        }
    }

    @Test
    fun onlyAStoredPasswordRefusesUnassignedCodePoints() {
        assertPrepared(null, "a\u0378", stored = true)
        assertPrepared("a\u0378", "a\u0378", stored = false)
        assertPrepared("\uD83D\uDE00", "\uD83D\uDE00", stored = true)
    }

    @Test
    fun theOutputCheckAcceptsOnlyWhatPreparationLeavesUnchanged() {
        val accepted = listOf("Pw 1", "ő ű", "\uD83D\uDE00", " ", "\u20AC")
        val refused = listOf(
            "a\u00A0b", "a\u00ADb", "a\u200Db", "a\u0301", "\uFB01", "\uFF21", "\u00B2", "\u2026", "\u00B5",
            "\u00B4", "a\u0007", "\uE000", "\u05D0a"
        )

        assertEquals(accepted, accepted.filter(PdfPasswords::outputAccepted))
        assertEquals(emptyList<String>(), refused.filter(PdfPasswords::outputAccepted))
    }

    @Test
    fun theOutputBytesAreUtf8() {
        val password = "ő ű \uD83D\uDE00"

        assertArrayEquals(password.toByteArray(Charsets.UTF_8), PdfPasswords.outputBytes(password))
    }

    @Test
    fun pdfDocEncodingIsTheTableOfMuPdf() {
        val bytes = MUPDF_PDF_DOC_ENCODING.withIndex().filter { it.value != 0 }.associate { it.value to it.index.toByte() }
        assertEquals(252, bytes.size)

        val wrong = (0..0x10FFFF).filter { point ->
            PdfPasswords.pdfDocEncoded(String(Character.toChars(point))).toList() != listOfNotNull(bytes[point])
        }

        assertEquals(emptyList<Int>(), wrong)
    }

    @Test
    fun pdfDocEncodingDropsWhatItLacks() {
        val text = "Café ő ű \uD83D\uDE00 \u20AC"
        val expected = byteArrayOf(0x43, 0x61, 0x66, 0xE9.toByte(), 0x20, 0x20, 0x20, 0x20, 0xA0.toByte())

        assertArrayEquals(expected, PdfPasswords.pdfDocEncoded(text))
    }

    @Test
    fun theCandidatesComeInOrderAndOnlyOnce() {
        assertCandidates("Secret 1", utf8("Secret 1"))
        assertCandidates("Café", utf8("Café"), latin("Café"))
        assertCandidates("Café\u00A01", utf8("Café\u00A01"), latin("Café1"), utf8("Café 1"))
        assertCandidates("\uFB01le", utf8("\uFB01le"), byteArrayOf(0x93.toByte(), 0x6C, 0x65), utf8("file"))
        assertCandidates("a\u0007", utf8("a\u0007"))
    }

    @Test
    fun onlyAnEmptyTypedPasswordIsTriedAsTheEmptyPassword() {
        assertCandidates("\uD83D\uDE00", utf8("\uD83D\uDE00"))
        assertCandidates("\u00AD", utf8("\u00AD"))
        assertCandidates("", ByteArray(0))
    }

    private fun assertPrepared(expected: String?, text: String, stored: Boolean) {
        assertEquals(text, expected, PdfPasswords.prepared(text, stored))
    }

    private fun assertCandidates(typed: String, vararg expected: ByteArray) {
        assertEquals(typed, expected.map { it.toList() }, PdfPasswords.inputCandidates(typed).map { it.toList() })
    }

    private fun utf8(text: String): ByteArray = text.toByteArray(Charsets.UTF_8)

    private fun latin(text: String): ByteArray = text.toByteArray(Charsets.ISO_8859_1)

    private fun ranges(table: PdfPasswords.CodePoints): List<IntRange> {
        val ranges = mutableListOf<IntRange>()
        var start = -1
        for (point in 0..0x110000) {
            val inside = point <= 0x10FFFF && point in table
            if (inside && start < 0) start = point
            if (!inside && start >= 0) {
                ranges += start until point
                start = -1
            }
        }
        return ranges
    }

    private companion object {
        val GOLDEN_TABLES = mapOf(
            "B.1" to listOf(
                0x00AD..0x00AD, 0x034F..0x034F, 0x1806..0x1806, 0x180B..0x180D, 0x200B..0x200D, 0x2060..0x2060, 0xFE00..0xFE0F,
                0xFEFF..0xFEFF
            ),
            "C.1.2" to listOf(0x00A0..0x00A0, 0x1680..0x1680, 0x2000..0x200B, 0x202F..0x202F, 0x205F..0x205F, 0x3000..0x3000),
            "C.2.1" to listOf(0x0000..0x001F, 0x007F..0x007F),
            "C.2.2" to listOf(
                0x0080..0x009F, 0x06DD..0x06DD, 0x070F..0x070F, 0x180E..0x180E, 0x200C..0x200D, 0x2028..0x2029, 0x2060..0x2063,
                0x206A..0x206F, 0xFEFF..0xFEFF, 0xFFF9..0xFFFC, 0x1D173..0x1D17A
            ),
            "C.3" to listOf(0xE000..0xF8FF, 0xF0000..0xFFFFD, 0x100000..0x10FFFD),
            "C.4" to listOf(
                0xFDD0..0xFDEF, 0xFFFE..0xFFFF, 0x1FFFE..0x1FFFF, 0x2FFFE..0x2FFFF, 0x3FFFE..0x3FFFF, 0x4FFFE..0x4FFFF,
                0x5FFFE..0x5FFFF, 0x6FFFE..0x6FFFF, 0x7FFFE..0x7FFFF, 0x8FFFE..0x8FFFF, 0x9FFFE..0x9FFFF, 0xAFFFE..0xAFFFF,
                0xBFFFE..0xBFFFF, 0xCFFFE..0xCFFFF, 0xDFFFE..0xDFFFF, 0xEFFFE..0xEFFFF, 0xFFFFE..0xFFFFF, 0x10FFFE..0x10FFFF
            ),
            "C.5" to listOf(0xD800..0xDFFF),
            "C.6" to listOf(0xFFF9..0xFFFD),
            "C.7" to listOf(0x2FF0..0x2FFB),
            "C.8" to listOf(0x0340..0x0341, 0x200E..0x200F, 0x202A..0x202E, 0x206A..0x206F),
            "C.9" to listOf(0xE0001..0xE0001, 0xE0020..0xE007F)
        )

        val MUPDF_PDF_DOC_ENCODING = intArrayOf(
            0x0000, 0x0001, 0x0002, 0x0003, 0x0004, 0x0005, 0x0006, 0x0007,
            0x0008, 0x0009, 0x000A, 0x000B, 0x000C, 0x000D, 0x000E, 0x000F,
            0x0010, 0x0011, 0x0012, 0x0013, 0x0014, 0x0015, 0x0016, 0x0017,
            0x02D8, 0x02C7, 0x02C6, 0x02D9, 0x02DD, 0x02DB, 0x02DA, 0x02DC,
            0x0020, 0x0021, 0x0022, 0x0023, 0x0024, 0x0025, 0x0026, 0x0027,
            0x0028, 0x0029, 0x002A, 0x002B, 0x002C, 0x002D, 0x002E, 0x002F,
            0x0030, 0x0031, 0x0032, 0x0033, 0x0034, 0x0035, 0x0036, 0x0037,
            0x0038, 0x0039, 0x003A, 0x003B, 0x003C, 0x003D, 0x003E, 0x003F,
            0x0040, 0x0041, 0x0042, 0x0043, 0x0044, 0x0045, 0x0046, 0x0047,
            0x0048, 0x0049, 0x004A, 0x004B, 0x004C, 0x004D, 0x004E, 0x004F,
            0x0050, 0x0051, 0x0052, 0x0053, 0x0054, 0x0055, 0x0056, 0x0057,
            0x0058, 0x0059, 0x005A, 0x005B, 0x005C, 0x005D, 0x005E, 0x005F,
            0x0060, 0x0061, 0x0062, 0x0063, 0x0064, 0x0065, 0x0066, 0x0067,
            0x0068, 0x0069, 0x006A, 0x006B, 0x006C, 0x006D, 0x006E, 0x006F,
            0x0070, 0x0071, 0x0072, 0x0073, 0x0074, 0x0075, 0x0076, 0x0077,
            0x0078, 0x0079, 0x007A, 0x007B, 0x007C, 0x007D, 0x007E, 0x0000,
            0x2022, 0x2020, 0x2021, 0x2026, 0x2014, 0x2013, 0x0192, 0x2044,
            0x2039, 0x203A, 0x2212, 0x2030, 0x201E, 0x201C, 0x201D, 0x2018,
            0x2019, 0x201A, 0x2122, 0xFB01, 0xFB02, 0x0141, 0x0152, 0x0160,
            0x0178, 0x017D, 0x0131, 0x0142, 0x0153, 0x0161, 0x017E, 0x0000,
            0x20AC, 0x00A1, 0x00A2, 0x00A3, 0x00A4, 0x00A5, 0x00A6, 0x00A7,
            0x00A8, 0x00A9, 0x00AA, 0x00AB, 0x00AC, 0x0000, 0x00AE, 0x00AF,
            0x00B0, 0x00B1, 0x00B2, 0x00B3, 0x00B4, 0x00B5, 0x00B6, 0x00B7,
            0x00B8, 0x00B9, 0x00BA, 0x00BB, 0x00BC, 0x00BD, 0x00BE, 0x00BF,
            0x00C0, 0x00C1, 0x00C2, 0x00C3, 0x00C4, 0x00C5, 0x00C6, 0x00C7,
            0x00C8, 0x00C9, 0x00CA, 0x00CB, 0x00CC, 0x00CD, 0x00CE, 0x00CF,
            0x00D0, 0x00D1, 0x00D2, 0x00D3, 0x00D4, 0x00D5, 0x00D6, 0x00D7,
            0x00D8, 0x00D9, 0x00DA, 0x00DB, 0x00DC, 0x00DD, 0x00DE, 0x00DF,
            0x00E0, 0x00E1, 0x00E2, 0x00E3, 0x00E4, 0x00E5, 0x00E6, 0x00E7,
            0x00E8, 0x00E9, 0x00EA, 0x00EB, 0x00EC, 0x00ED, 0x00EE, 0x00EF,
            0x00F0, 0x00F1, 0x00F2, 0x00F3, 0x00F4, 0x00F5, 0x00F6, 0x00F7,
            0x00F8, 0x00F9, 0x00FA, 0x00FB, 0x00FC, 0x00FD, 0x00FE, 0x00FF
        )
    }
}
