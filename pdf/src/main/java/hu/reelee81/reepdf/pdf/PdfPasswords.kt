package hu.reelee81.reepdf.pdf

import java.text.Normalizer

object PdfPasswords {
    fun outputAccepted(password: String): Boolean = prepared(password, stored = true) == password

    fun outputBytes(password: String): ByteArray = password.toByteArray(Charsets.UTF_8)

    fun inputCandidates(typed: String): List<ByteArray> = listOfNotNull(
        typed.toByteArray(Charsets.UTF_8),
        pdfDocEncoded(typed),
        prepared(typed, stored = false)?.toByteArray(Charsets.UTF_8)
    ).filter { it.isNotEmpty() || typed.isEmpty() }.distinctBy(ByteArray::asList)

    internal fun prepared(text: String, stored: Boolean): String? {
        val mapped = StringBuilder()
        for (point in text.codePoints().toArray()) {
            when (point) {
                in NON_ASCII_SPACES -> mapped.append(' ')
                !in MAPPED_TO_NOTHING -> mapped.appendCodePoint(point)
            }
        }
        val normalized = Normalizer.normalize(mapped, Normalizer.Form.NFKC)
        val points = normalized.codePoints().toArray()
        if (points.any(::isProhibited)) return null
        if (stored && !points.all(Character::isDefined)) return null
        val rightToLeft = points.map(::isRightToLeft)
        if (rightToLeft.any { it } && (points.any(::isLeftToRight) || !rightToLeft.first() || !rightToLeft.last())) return null
        return normalized
    }

    internal fun pdfDocEncoded(text: String): ByteArray = text.codePoints().toArray().asList().mapNotNull(PDF_DOC_BYTES::get).toByteArray()

    private fun isProhibited(point: Int): Boolean = PROHIBITED.any { point in it }

    private fun isRightToLeft(point: Int): Boolean {
        val direction = Character.getDirectionality(point)
        return direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT || direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
    }

    private fun isLeftToRight(point: Int): Boolean = Character.getDirectionality(point) == Character.DIRECTIONALITY_LEFT_TO_RIGHT

    private fun pdfDocUnicode(byte: Int): Int = when (byte) {
        in 0x18..0x1F -> PDF_DOC_ACCENTS[byte - 0x18]
        in 0x80..0xA0 -> PDF_DOC_SYMBOLS[byte - 0x80]
        0x7F, 0xAD -> 0
        else -> byte
    }

    internal class CodePoints(vararg ranges: IntRange) {
        private val ranges = ranges.toList()

        operator fun contains(point: Int): Boolean = ranges.any { point in it }
    }

    internal val RFC_3454_TABLES = mapOf(
        "B.1" to CodePoints(
            0x00AD..0x00AD, 0x034F..0x034F, 0x1806..0x1806, 0x180B..0x180D, 0x200B..0x200D, 0x2060..0x2060, 0xFE00..0xFE0F,
            0xFEFF..0xFEFF
        ),
        "C.1.2" to CodePoints(0x00A0..0x00A0, 0x1680..0x1680, 0x2000..0x200B, 0x202F..0x202F, 0x205F..0x205F, 0x3000..0x3000),
        "C.2.1" to CodePoints(0x0000..0x001F, 0x007F..0x007F),
        "C.2.2" to CodePoints(
            0x0080..0x009F, 0x06DD..0x06DD, 0x070F..0x070F, 0x180E..0x180E, 0x200C..0x200D, 0x2028..0x2029, 0x2060..0x2063,
            0x206A..0x206F, 0xFEFF..0xFEFF, 0xFFF9..0xFFFC, 0x1D173..0x1D17A
        ),
        "C.3" to CodePoints(0xE000..0xF8FF, 0xF0000..0xFFFFD, 0x100000..0x10FFFD),
        "C.4" to CodePoints(
            0xFDD0..0xFDEF, 0xFFFE..0xFFFF, 0x1FFFE..0x1FFFF, 0x2FFFE..0x2FFFF, 0x3FFFE..0x3FFFF, 0x4FFFE..0x4FFFF,
            0x5FFFE..0x5FFFF, 0x6FFFE..0x6FFFF, 0x7FFFE..0x7FFFF, 0x8FFFE..0x8FFFF, 0x9FFFE..0x9FFFF, 0xAFFFE..0xAFFFF,
            0xBFFFE..0xBFFFF, 0xCFFFE..0xCFFFF, 0xDFFFE..0xDFFFF, 0xEFFFE..0xEFFFF, 0xFFFFE..0xFFFFF, 0x10FFFE..0x10FFFF
        ),
        "C.5" to CodePoints(0xD800..0xDFFF),
        "C.6" to CodePoints(0xFFF9..0xFFFD),
        "C.7" to CodePoints(0x2FF0..0x2FFB),
        "C.8" to CodePoints(0x0340..0x0341, 0x200E..0x200F, 0x202A..0x202E, 0x206A..0x206F),
        "C.9" to CodePoints(0xE0001..0xE0001, 0xE0020..0xE007F)
    )

    private val MAPPED_TO_NOTHING = RFC_3454_TABLES.getValue("B.1")
    private val NON_ASCII_SPACES = RFC_3454_TABLES.getValue("C.1.2")
    private val PROHIBITED = RFC_3454_TABLES.filterKeys { it.startsWith("C.") }.values

    private val PDF_DOC_ACCENTS = intArrayOf(0x02D8, 0x02C7, 0x02C6, 0x02D9, 0x02DD, 0x02DB, 0x02DA, 0x02DC)
    private val PDF_DOC_SYMBOLS = intArrayOf(
        0x2022, 0x2020, 0x2021, 0x2026, 0x2014, 0x2013, 0x0192, 0x2044,
        0x2039, 0x203A, 0x2212, 0x2030, 0x201E, 0x201C, 0x201D, 0x2018,
        0x2019, 0x201A, 0x2122, 0xFB01, 0xFB02, 0x0141, 0x0152, 0x0160,
        0x0178, 0x017D, 0x0131, 0x0142, 0x0153, 0x0161, 0x017E, 0x0000,
        0x20AC
    )
    private val PDF_DOC_BYTES = (0..255).associateBy(::pdfDocUnicode, Int::toByte) - 0
}
