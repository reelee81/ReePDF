package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfArray
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfNumber
import hu.reelee81.reepdf.core.PdfObject
import hu.reelee81.reepdf.core.PdfTokens

internal object PdfContentRules {
    val PATH = setOf("m", "l", "c", "v", "y", "h", "re")
    val PAINT = setOf("S", "s", "f", "F", "f*", "B", "B*", "b", "b*")
    val GRAPHICS = mapOf(
        "w" to "w", "J" to "J", "j" to "j", "M" to "M", "d" to "d", "i" to "i",
        "g" to "fill", "rg" to "fill", "k" to "fill",
        "G" to "stroke", "RG" to "stroke", "K" to "stroke"
    )
    val STATE = setOf("q", "Q", "cm")
    val TEXT_BOUNDS = setOf("BT", "ET")
    private val CLIP = setOf("W", "W*")
    val WITHOUT_RESOURCES = STATE + PATH + PAINT + GRAPHICS.keys + CLIP + TEXT_BOUNDS + "n"
    private const val MAX_NAMES = 10_000
    private val OTHERS = setOf(
        "BDC", "BMC", "BX", "CS", "cs", "d0", "d1", "Do", "DP", "EMC", "EX", "gs", "MP", "ri", "SC", "sc", "SCN", "scn", "sh",
        "T*", "Tc", "Td", "TD", "Tf", "Tj", "TJ", "TL", "Tm", "Tr", "Ts", "Tw", "Tz", "'", "\""
    )

    fun isNumeric(operand: PdfObject): Boolean = operand is PdfNumber || operand is PdfArray && operand.all { it is PdfNumber }

    private fun categoryOf(operator: String): PdfName? = when (operator) {
        "Do" -> PdfFormKeys.X_OBJECT
        "gs" -> PdfFormKeys.GRAPHICS_STATE
        "Tf" -> PdfFormKeys.FONT
        "cs", "CS" -> PdfFormKeys.COLOR_SPACE
        "sh" -> PdfFormKeys.SHADING
        "scn", "SCN" -> PdfFormKeys.PATTERN
        "BDC", "DP" -> PdfFormKeys.PROPERTIES
        else -> null
    }

    private fun placeOf(category: PdfName): Int = if (category == PdfFormKeys.PROPERTIES) 1 else 0

    fun nameIn(operator: String, operands: List<PdfObject>): Pair<Int, PdfName>? {
        val category = categoryOf(operator) ?: return null
        return operands.indices.filter { operands[it] is PdfName }.getOrNull(placeOf(category))?.let { it to category }
    }

    fun names(content: PdfByteText): Map<PdfName, Int>? {
        val names = HashMap<PdfName, Int>()
        val operands = ArrayList<PdfName>()
        val tokens = PdfTokens(content.bytes, content.size)
        while (names.size <= MAX_NAMES) {
            val operator = tokens.nextOperator(operands) ?: return names
            val isImage = operator == "BI"
            val category = if (isImage) PdfFormKeys.COLOR_SPACE else categoryOf(operator) ?: continue
            for (name in if (isImage) operands else listOfNotNull(operands.getOrNull(placeOf(category)))) names.merge(name, PdfFormKeys.bitOf(category), Int::or)
        }
        return null
    }

    fun unclosedSaves(content: PdfByteText): Int? {
        var depth = 0
        val isBroken = isBroken(content) { operator ->
            if (operator == "q") depth++
            if (operator == "Q") depth--
            depth < 0
        }
        return depth.takeUnless { isBroken }
    }

    fun isValid(content: PdfByteText): Boolean {
        var compatibility = 0
        return !isBroken(content) { operator ->
            if (operator == "BX") compatibility++
            if (operator == "EX" && compatibility > 0) compatibility--
            compatibility == 0 && operator !in WITHOUT_RESOURCES && operator !in OTHERS
        }
    }

    private inline fun isBroken(content: PdfByteText, isWrong: (operator: String) -> Boolean): Boolean {
        val tokens = PdfTokens(content.bytes, content.size)
        var isInPath = false
        var isInText = false
        while (true) {
            val operator = tokens.nextOperator() ?: return tokens.isInOperands || isInPath || isInText
            if (operator != "BI" && isWrong(operator)) return true
            when (operator) {
                in PATH, in CLIP -> isInPath = true
                in PAINT, "n" -> isInPath = false
                "BT" -> isInText = true
                "ET" -> isInText = false
            }
        }
    }
}
