package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfNumber
import hu.reelee81.reepdf.core.PdfTokens

internal class PdfHiddenContent private constructor(
    private val content: PdfByteText,
    private val hidden: Set<PdfName>,
    private val isDrawnFont: (PdfName) -> Boolean
) {
    private class Piece(val from: Int, val to: Int, val instead: String?, val mode: Int = 0) {
        var isPlaced = false
    }

    private class State(val mode: Int, val fontFrom: Int, val fontTo: Int)

    private val pieces = ArrayList<Piece>()
    private val withoutPlace = ArrayList<Piece>()
    private val marks = ArrayList<Boolean>()
    private val saved = ArrayList<State>()
    private var state = State(mode = 0, fontFrom = 0, fontTo = 0)
    private var hiddenMarks = 0
    private var isPainting = false

    private fun read() {
        val tokens = PdfTokens(content.bytes, content.size)
        var from = 0
        while (true) {
            val operator = tokens.nextOperator() ?: return
            read(operator, from, tokens.position)
            from = tokens.position
        }
    }

    private fun read(operator: String, from: Int, to: Int) {
        when (operator) {
            "BDC" -> mark(isHiding(from, to), from, to)
            "BMC" -> mark(isHiding = false, from, to)
            "EMC" -> if (marks.removeLastOrNull() == true) {
                hiddenMarks--
                pieces += Piece(from, to, "")
            }
            "q" -> saved += state
            "Q" -> saved.removeLastOrNull()?.let { state = it }
            "Tr" -> state = State(numbersIn(from, to).firstOrNull()?.intValue() ?: 0, state.fontFrom, state.fontTo)
            "Tf" -> state = State(state.mode, from, to)
            "BT", "Td", "TD", "Tm", "T*" -> withoutPlace.clear()
            in SHOWING -> show(operator, from, to)
            "Do", "sh", "BI" -> if (hiddenMarks > 0) hide(Piece(from, to, ""))
            in PdfContentRules.PAINT -> if (hiddenMarks > 0) hide(Piece(from, to, "n"))
        }
    }

    private fun mark(isHiding: Boolean, from: Int, to: Int) {
        marks += isHiding
        if (!isHiding) return
        hiddenMarks++
        pieces += Piece(from, to, "")
    }

    private fun hide(piece: Piece) {
        pieces += piece
        isPainting = true
    }

    private fun isHiding(from: Int, to: Int): Boolean {
        val names = namesIn(from, to)
        return names.firstOrNull() == OPTIONAL && names.getOrNull(1) in hidden
    }

    private fun show(operator: String, from: Int, to: Int) {
        if (operator in MOVING) withoutPlace.clear()
        if (hiddenMarks == 0 || state.mode in CLIPPING..CLIPPING_ONLY && namesIn(state.fontFrom, state.fontTo).none(isDrawnFont)) {
            withoutPlace.forEach { it.isPlaced = true }
            withoutPlace.clear()
            if (hiddenMarks > 0 && state.mode != CLIPPING_ONLY) hide(Piece(from, to, instead = null, state.mode).also { it.isPlaced = true })
        } else {
            val piece = Piece(from, to, if (operator in MOVING) spacing(operator, from, to) + "T*" else "", state.mode)
            hide(piece)
            withoutPlace += piece
        }
    }

    private fun spacing(operator: String, from: Int, to: Int): String {
        if (operator != SPACING) return ""
        val (words, letters) = numbersIn(from, to).let { listOf(it.getOrNull(0), it.getOrNull(1)) }
        return "${words ?: 0} Tw ${letters ?: 0} Tc "
    }

    private fun namesIn(from: Int, to: Int): List<PdfName> = ArrayList<PdfName>().also { PdfTokens(content.bytes.copyOfRange(from, to)).nextOperator(it) }

    private fun numbersIn(from: Int, to: Int): List<PdfNumber> {
        val tokens = PdfTokens(content.bytes.copyOfRange(from, to))
        return generateSequence(tokens::next).mapNotNull { (it as? PdfTokens.Token.Value)?.value as? PdfNumber }.toList()
    }

    private fun visible(): PdfByteText? {
        if (!isPainting) return null
        val text = PdfByteText(content.size + ROOM)
        var at = 0
        for (piece in pieces) {
            text.add(content.bytes, at, piece.from - at)
            if (piece.isPlaced) {
                text.add(if (piece.instead == null) "\n$CLIPPING_ONLY Tr" else "\n$INVISIBLE Tr")
                text.add(content.bytes, piece.from, piece.to - piece.from)
                text.add("\n${piece.mode} Tr")
            } else if (piece.instead?.isNotEmpty() == true) {
                text.add("\n${piece.instead}")
            }
            at = piece.to
        }
        text.add(content.bytes, at, content.size - at)
        return text
    }

    companion object {
        private const val INVISIBLE = 3
        private const val CLIPPING = 4
        private const val CLIPPING_ONLY = 7
        private const val ROOM = 64
        private const val SPACING = "\""
        private val MOVING = setOf("'", SPACING)
        private val SHOWING = MOVING + setOf("Tj", "TJ")
        private val OPTIONAL = PdfName("OC")

        fun without(hidden: Set<PdfName>, content: PdfByteText, isDrawnFont: (PdfName) -> Boolean): PdfByteText? =
            PdfHiddenContent(content, hidden, isDrawnFont).apply { read() }.visible()
    }
}
