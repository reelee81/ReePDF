package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfTokens

internal object PdfContentRules {
    val PAINT = setOf("S", "s", "f", "F", "f*", "B", "B*", "b", "b*")
    private const val MAX_NAMES = 10_000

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

    fun placedParts(content: PdfByteText): Set<PdfName>? {
        val placed = LinkedHashSet<PdfName>()
        val names = ArrayList<PdfName>()
        val tokens = PdfTokens(content.bytes, content.size)
        while (true) {
            val operator = tokens.nextOperator(names) ?: return placed
            if (operator == "Do") placed += names.first() else return null
        }
    }

    fun renamed(content: PdfByteText, others: Map<PdfName, Map<PdfName, PdfName>>): PdfByteText {
        if (others.isEmpty()) return content
        val text = PdfByteText(content.size)
        val names = ArrayList<PdfName>()
        val tokens = PdfTokens(content.bytes, content.size)
        var copied = 0
        var from = 0
        while (true) {
            val category = categoryOf(tokens.nextOperator(names) ?: break)
            val other = others[category]?.get(names.firstOrNull())
            if (other != null) {
                val operands = PdfTokens(content.bytes.copyOfRange(from, tokens.position))
                val name = generateSequence(operands::next).first { (it as? PdfTokens.Token.Value)?.value is PdfName }
                text.add(content.bytes, copied, from + name.start - copied)
                text.add("$other".trimEnd())
                copied = from + operands.position
            }
            from = tokens.position
        }
        text.add(content.bytes, copied, content.size - copied)
        return text
    }
}
