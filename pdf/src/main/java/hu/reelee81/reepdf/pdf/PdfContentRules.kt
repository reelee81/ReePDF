package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfTokens

internal object PdfContentRules {
    fun placedParts(content: PdfByteText): Set<PdfName>? {
        val placed = LinkedHashSet<PdfName>()
        val names = ArrayList<PdfName>()
        val tokens = PdfTokens(content.bytes, content.size)
        while (true) {
            val operator = tokens.nextOperator(names) ?: return placed
            if (operator == PLACING) placed += names.first() else return null
        }
    }

    fun withOtherParts(content: PdfByteText, others: Map<PdfName, PdfName>): PdfByteText {
        val text = PdfByteText(content.size)
        val names = ArrayList<PdfName>()
        val tokens = PdfTokens(content.bytes, content.size)
        var copied = 0
        var from = 0
        while (true) {
            val operator = tokens.nextOperator(names) ?: break
            val other = if (operator == PLACING) others[names.firstOrNull()] else null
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

    private const val PLACING = "Do"
}
