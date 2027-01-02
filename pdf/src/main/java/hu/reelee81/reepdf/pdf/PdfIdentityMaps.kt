package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfArray
import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfNumber
import hu.reelee81.reepdf.core.PdfObject
import hu.reelee81.reepdf.core.PdfString
import hu.reelee81.reepdf.core.PdfTokens

internal class PdfIdentityMaps private constructor(private val codes: List<Int>) {
    val encoding: PdfByteText get() = map(ENCODING_NAME, "Identity", "/CMapType 1 def /WMode 0 def", "cid") { _, glyph -> add(glyph) }

    val unicode: PdfByteText get() = map(UNICODE_NAME, "UCS", "/CMapType 2 def", "bf") { code, _ -> addCode(code) }

    private fun PdfByteText.addCode(code: Int) {
        add('<'.code.toByte())
        for (shift in 12 downTo 0 step 4) add(DIGITS[code shr shift and 15])
        add('>'.code.toByte())
    }

    private inline fun map(name: String, ordering: String, kind: String, lineKind: String, addTarget: PdfByteText.(code: Int, glyph: Int) -> Unit): PdfByteText {
        val text = PdfByteText()
        text.add("/CIDInit /ProcSet findresource begin\n12 dict begin begincmap\n")
        text.add("/CIDSystemInfo << /Registry (Adobe) /Ordering ($ordering) /Supplement 0 >> def\n")
        text.add("/CMapName /$name def $kind\n1 begincodespacerange <0000> <FFFF> endcodespacerange\n")
        for (from in codes.indices step BLOCK * 2) {
            val to = minOf(from + BLOCK * 2, codes.size)
            text.add("${(to - from) / 2} begin${lineKind}char\n")
            for (at in from until to step 2) {
                text.addCode(codes[at])
                text.add(' '.code.toByte())
                text.addTarget(codes[at], codes[at + 1])
                text.add('\n'.code.toByte())
            }
            text.add("end${lineKind}char\n")
        }
        text.add("endcmap CMapName currentdict /CMap defineresource pop end end\n")
        return text
    }

    private class Reading(private val map: PdfByteText) {
        private val operands = ArrayList<PdfObject>()
        private val codes = ArrayList<Int>()
        private var type = 0
        private var isVertical = false
        private var isWholeSpace = false

        fun codes(): List<Int>? {
            val tokens = PdfTokens(map.bytes, map.size)
            while (true) {
                when (val token = tokens.next() ?: break) {
                    is PdfTokens.Token.Value -> if (operands.size < CODES * 2) operands += token.value else return null
                    is PdfTokens.Token.Operator -> if (!isRead(token.name)) return null
                    is PdfTokens.Token.InlineImage -> return null
                }
            }
            val isWhole = operands.none { it is PdfString }
            return codes.takeIf { isWhole && type == 1 && !isVertical && isWholeSpace && it.size in 2..CODES * 2 }
        }

        private fun isRead(operator: String): Boolean {
            when (operator) {
                "def" -> {
                    val value = (operands.getOrNull(1) as? PdfNumber)?.intValue()
                    if (operands.firstOrNull() == TYPE) type = value ?: 0
                    if (operands.firstOrNull() == DIRECTION) isVertical = value != 0
                }
                "endcodespacerange" -> isWholeSpace = operands.map(::codeOf) == listOf(0, CODES - 1)
                "endbfchar" -> {
                    if (operands.size % 2 != 0) return false
                    for (operand in operands) codes += codeOf(operand) ?: return false
                }
                "begincidchar", "begincidrange", "beginbfrange" -> return false
            }
            operands.clear()
            return true
        }

        private fun codeOf(value: PdfObject): Int? {
            val bytes = (value as? PdfString)?.bytes?.takeIf { it.size == 2 } ?: return null
            return (bytes[0].toInt() and 255 shl 8) or (bytes[1].toInt() and 255)
        }
    }

    companion object {
        private const val ENCODING_NAME = "ReePDFIdentityEncoding"
        private const val UNICODE_NAME = "ReePDFIdentityUnicode"
        private const val BLOCK = 100
        private val DIGITS = "0123456789abcdef".toByteArray()
        private const val CODES = 65_536
        private const val MAX_BYTES = 4 * 1024 * 1024
        private val TYPE = PdfName("CMapType")
        private val DIRECTION = PdfName("WMode")
        private val SUBTYPE = PdfName("Subtype")
        private val DESCENDANTS = PdfName("DescendantFonts")
        private val SYSTEM = PdfName("CIDSystemInfo")
        private val ORDERING = PdfName("Ordering")
        val ENCODING = PdfName("Encoding")
        val UNICODE = PdfName("ToUnicode")
        val ENCODING_ENTRIES = entries(ENCODING_NAME, "Identity")
        val UNICODE_ENTRIES = entries(UNICODE_NAME, "UCS")

        fun of(font: PdfDictionary, objects: PdfSourceObjects): PdfIdentityMaps? {
            if (objects.name(font[SUBTYPE]) != "Type0" || objects.name(font[UNICODE]) != "Identity-H") return null
            val descendant = objects.value((objects.value(font[DESCENDANTS]) as? PdfArray)?.firstOrNull()) as? PdfDictionary
            val ordering = (objects.value(descendant?.get(SYSTEM)) as? PdfDictionary)?.get(ORDERING)
            if (objects.name(descendant?.get(SUBTYPE)) != "CIDFontType2" || (objects.value(ordering) as? PdfString)?.bytes?.decodeToString() != "Identity") return null
            val encoding = objects.stream(font[ENCODING]) ?: return null
            return objects.content(encoding.number, MAX_BYTES)?.let { Reading(it).codes() }?.let(::PdfIdentityMaps)
        }

        private fun entries(name: String, ordering: String): PdfDictionary {
            val system = PdfDictionary().apply {
                put(PdfName("Registry"), PdfString("Adobe".toByteArray()))
                put(ORDERING, PdfString(ordering.toByteArray()))
                put(PdfName("Supplement"), PdfNumber(0))
            }
            return PdfDictionary().apply {
                put(PdfName("Type"), PdfName("CMap"))
                put(PdfName("CMapName"), PdfName(name))
                put(SYSTEM, system)
            }
        }
    }
}
