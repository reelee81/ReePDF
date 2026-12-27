package hu.reelee81.reepdf.pdf

import com.itextpdf.io.font.PdfEncodings
import com.itextpdf.io.source.PdfTokenizer
import com.itextpdf.io.source.RandomAccessFileOrArray
import com.itextpdf.io.source.RandomAccessSourceFactory
import com.itextpdf.kernel.geom.Rectangle
import com.itextpdf.kernel.pdf.PdfArray
import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfNull
import com.itextpdf.kernel.pdf.PdfNumber
import com.itextpdf.kernel.pdf.PdfObject
import com.itextpdf.kernel.pdf.PdfResources
import com.itextpdf.kernel.pdf.PdfStream
import com.itextpdf.kernel.pdf.PdfString
import com.itextpdf.kernel.pdf.canvas.parser.util.PdfCanvasParser
import java.text.Normalizer
import kotlin.math.min

internal data class PdfFieldLook(
    val kind: Kind,
    val style: TextStyle,
    val text: String = "",
    val rows: List<String> = emptyList(),
    val topRow: Int = 0,
    val isOn: Boolean = false,
    val wraps: Boolean = false,
    val cells: Int = 0,
    val alignment: Int = 0,
    val rotation: Int = 0,
    val frame: Frame = Frame()
) {
    enum class Kind(val isMark: Boolean = false) { TEXT, LIST, CHECK_BOX(isMark = true), RADIO_BUTTON(isMark = true), PUSH_BUTTON }

    class TextStyle(val fontName: String, val size: Float, val color: String) {
        val isAutomatic: Boolean get() = size == 0f
    }

    class Frame(val background: PdfArray? = null, val border: PdfArray? = null, val width: Float = 1f) {
        val isVisible: Boolean get() = background != null || border != null
    }

    val isText: Boolean get() = kind == Kind.TEXT || kind == Kind.LIST
    val letters: String get() = if (kind == Kind.LIST) rows.joinToString("\n") else text
    val showsSomething: Boolean get() = frame.isVisible || isOn || letters.isNotBlank()

    fun widget(rect: Rectangle, scratch: PdfDocument, size: Float): PdfDictionary = PdfDictionary().apply {
        put(PdfName.Type, PdfName.Annot)
        put(PdfName.Subtype, PdfName.Widget)
        put(PdfName.F, PdfNumber(PRINTED))
        put(PdfName.Rect, PdfArray(if (kind.isMark) squareIn(rect) else rect))
        put(PdfName.DA, PdfString("/${style.fontName} ${plain(size)} Tf ${style.color}"))
        put(PdfName.Q, PdfNumber(alignment))
        put(PdfName.MK, characteristics(scratch))
        put(PdfName.BS, PdfDictionary().apply { put(PdfName.W, PdfNumber(frame.width.toDouble())) })
        when (kind) {
            Kind.TEXT -> {
                put(PdfName.FT, PdfName.Tx)
                put(PdfName.V, unicode(" ".repeat(emptyCellsBefore()) + text))
                put(PdfName.Ff, PdfNumber((if (wraps) WRAPPED else 0) or (if (cells > 0) COMB else 0)))
                if (cells > 0) put(PdfName.MaxLen, PdfNumber(cells))
            }
            Kind.LIST -> {
                put(PdfName.FT, PdfName.Ch)
                put(PdfName.Opt, PdfArray(rows.map(::unicode)))
                put(PdfName.TI, PdfNumber(topRow))
            }
            Kind.CHECK_BOX, Kind.RADIO_BUTTON -> {
                put(PdfName.FT, PdfName.Btn)
                put(PdfName.Ff, PdfNumber(if (kind == Kind.RADIO_BUTTON) RADIO else 0))
                put(PdfName.AS, if (isOn) onState else offState)
            }
            Kind.PUSH_BUTTON -> {
                put(PdfName.FT, PdfName.Btn)
                put(PdfName.Ff, PdfNumber(PUSH_BUTTON))
            }
        }
    }

    private fun emptyCellsBefore(): Int = when (alignment) {
        CENTERED -> (cells - text.length) / 2
        RIGHT -> cells - text.length
        else -> 0
    }.coerceAtLeast(0)

    private fun characteristics(scratch: PdfDocument) = PdfDictionary().apply {
        frame.background?.let { put(PdfName.BG, it.copyTo(scratch)) }
        frame.border?.let { put(PdfName.BC, it.copyTo(scratch)) }
        if (rotation != 0) put(PdfName.R, PdfNumber(rotation))
        if (kind == Kind.PUSH_BUTTON && text.isNotEmpty()) put(PdfName.CA, unicode(text))
    }

    private class Option(val value: String, val label: String)

    companion object {
        const val CENTERED = 1
        private const val RIGHT = 2
        private val offState = PdfName("Off")
        private val onState = PdfName("Yes")
        private const val PRINTED = 4
        private const val WRAPPED = 1 shl 12
        private const val PASSWORD = 1 shl 13
        private const val RADIO = 1 shl 15
        private const val PUSH_BUTTON = 1 shl 16
        private const val COMBO = 1 shl 17
        private const val COMB = 1 shl 24
        private const val MOST_CELLS = 500
        private const val DEFAULT_SIZE = 12f
        private const val LARGEST_SIZE = 1000f
        private const val BLACK = "0 g"
        private const val SHORT_NAME = 4
        private val plainFont = "Helvetica".take(SHORT_NAME)
        private val symbolFont = "Symbol".take(SHORT_NAME)
        private val symbolFonts = mapOf("Dingbats" to "ZaDb", "ZaDb" to "ZaDb", symbolFont to symbolFont)
        private val lineEnds = Regex("\r\n|\r|\n")
        private val markedLetters = Regex("\\P{M}\\p{M}+")
        private val colorOperands = mapOf("g" to 1, "rg" to 3, "k" to 4)

        fun of(field: PdfDictionary, form: PdfDictionary?): PdfFieldLook? {
            val type = inherited(field, PdfName.FT)
            val flags = flagsOf(field)
            val kind = kindOf(type, flags) ?: return null
            val style = field.getAsDictionary(PdfName.MK)
            val options = if (type == PdfName.Ch) optionsOf(field) else emptyList()
            val value = valueOf(field)
            val caption = oneLine(textOf(style?.get(PdfName.CA)))
            val wraps = type == PdfName.Tx && flags and WRAPPED != 0
            val hasCells = type == PdfName.Tx && flags and COMB != 0 && flags and (WRAPPED or PASSWORD) == 0
            return PdfFieldLook(
                kind = kind,
                style = styleOf(field, form),
                text = when {
                    kind == Kind.PUSH_BUTTON -> caption
                    kind != Kind.TEXT || value == null -> ""
                    type == PdfName.Tx && flags and PASSWORD != 0 -> "*".repeat(value.length)
                    wraps -> composed(value)
                    else -> oneLine(options.firstOrNull { it.value == value }?.label ?: value)
                },
                rows = if (kind == Kind.LIST) options.map { oneLine(it.label) } else emptyList(),
                topRow = integer(inherited(field, PdfName.TI))?.takeIf { it in options.indices } ?: 0,
                isOn = kind.isMark && stateOf(field, picturesOf(field) as? PdfDictionary) != offState,
                wraps = wraps,
                cells = integer(inherited(field, PdfName.MaxLen))?.takeIf { hasCells && it in 1..MOST_CELLS } ?: 0,
                alignment = integer(inherited(field, PdfName.Q) ?: form?.get(PdfName.Q))?.takeIf { it in 0..2 } ?: 0,
                rotation = integer(style?.get(PdfName.R))?.takeIf { it % 90 == 0 }?.mod(360) ?: 0,
                frame = frameOf(field, style)
            )
        }

        fun picturesOf(annotation: PdfDictionary): PdfObject? = annotation.getAsDictionary(PdfName.AP)?.get(PdfName.N)

        fun stateOf(annotation: PdfDictionary, pictures: PdfDictionary?): PdfName {
            fun isState(name: PdfName) = name.value.isNotEmpty() || pictures?.containsKey(name) == true
            annotation.getAsName(PdfName.AS)?.takeIf(::isState)?.let { return it }
            val value = (inherited(annotation, PdfName.V) as? PdfName)?.takeIf(::isState)
            val kind = kindOf(inherited(annotation, PdfName.FT), flagsOf(annotation))
            val hasOnPicture = pictures?.keySet().orEmpty().any { it != offState }
            if (value != null && (pictures?.containsKey(value) == true || kind == Kind.CHECK_BOX && !hasOnPicture)) return value
            val isToggle = kind == Kind.CHECK_BOX || kind == Kind.RADIO_BUTTON
            return if (!isToggle && pictures?.size() == 1) pictures.keySet().first() else offState
        }

        private fun kindOf(type: PdfObject?, flags: Int): Kind? = when (type) {
            PdfName.Tx -> Kind.TEXT
            PdfName.Ch -> if (flags and COMBO != 0) Kind.TEXT else Kind.LIST
            PdfName.Btn -> when {
                flags and PUSH_BUTTON != 0 -> Kind.PUSH_BUTTON
                flags and RADIO != 0 -> Kind.RADIO_BUTTON
                else -> Kind.CHECK_BOX
            }
            else -> null
        }

        private fun flagsOf(field: PdfDictionary): Int = integer(inherited(field, PdfName.Ff)) ?: 0

        private fun integer(value: PdfObject?): Int? = (value as? PdfNumber)?.intValue()

        private fun valueOf(field: PdfDictionary): String? =
            inherited(field, PdfName.V)?.let { value -> if (value is PdfArray) value.firstOrNull()?.let(::textOf) else textOf(value) }

        private fun optionsOf(field: PdfDictionary): List<Option> = (inherited(field, PdfName.Opt) as? PdfArray)?.map { option ->
            if (option is PdfArray) Option(textOf(option.firstOrNull()), textOf(option.take(2).lastOrNull())) else textOf(option).let { Option(it, it) }
        }.orEmpty()

        private fun frameOf(field: PdfDictionary, style: PdfDictionary?): Frame {
            fun color(key: PdfName) = style?.getAsArray(key)?.takeIf { it.size() in setOf(1, 3, 4) && areNumbers(it) }
            val corners = field.getAsArray(PdfName.Border)?.takeIf { it.size() >= 3 }
            val width = listOf(field.getAsDictionary(PdfName.BS)?.get(PdfName.W), corners?.get(2)).firstOrNull(::isNumber) as? PdfNumber
            return Frame(color(PdfName.BG), color(PdfName.BC), width?.floatValue()?.coerceAtLeast(0f) ?: 1f)
        }

        private fun squareIn(rect: Rectangle): Rectangle {
            val side = min(rect.width, rect.height)
            return Rectangle(rect.x + (rect.width - side) / 2, rect.y + (rect.height - side) / 2, side, side)
        }

        private fun areNumbers(array: PdfArray): Boolean = array.all(::isNumber)

        private fun isNumber(value: PdfObject?): Boolean = value is PdfNumber && value.floatValue().isFinite()

        private fun styleOf(field: PdfDictionary, form: PdfDictionary?): TextStyle {
            var name: PdfName? = null
            var size: PdfNumber? = null
            var color = BLACK
            val described = inherited(field, PdfName.DA) as? PdfString ?: form?.getAsString(PdfName.DA)
            runCatching {
                forEachOperator(PdfEncodings.convertToBytes(described?.value.orEmpty(), null), null) { operator, operands ->
                    val numbers = operands.dropLast(1).takeLast(colorOperands[operator] ?: 0)
                    if (operator == "Tf") {
                        name = operands.getOrNull(operands.size - 3) as? PdfName
                        size = operands.getOrNull(operands.size - 2) as? PdfNumber
                    } else if (numbers.size == colorOperands[operator] && numbers.all(::isNumber)) {
                        color = "${numbers.joinToString(" ") { plain((it as PdfNumber).floatValue()) }} $operator"
                    }
                }
            }
            val font = name?.let { runCatching { form?.getAsDictionary(PdfName.DR)?.getAsDictionary(PdfName.Font)?.getAsDictionary(it) }.getOrNull() }
            val fontName = font?.getAsName(PdfName.BaseFont)?.value ?: name?.value.orEmpty()
            val shownSize = size?.floatValue()?.takeIf { it in 0f..LARGEST_SIZE } ?: DEFAULT_SIZE
            return TextStyle(symbolFonts.entries.firstOrNull { it.key in fontName }?.value ?: plainFont, shownSize, color)
        }

        private fun plain(number: Float): String = number.toBigDecimal().toPlainString()

        private fun textOf(value: PdfObject?): String = when (value) {
            is PdfString -> value.toUnicodeString()
            is PdfName -> value.value
            is PdfStream -> runCatching { PdfString(value.bytes).toUnicodeString() }.getOrDefault("")
            else -> ""
        }

        private fun oneLine(text: String): String = composed(text.replace(lineEnds, " "))

        private fun composed(text: String): String = text.replace(markedLetters) { Normalizer.normalize(it.value, Normalizer.Form.NFC) }

        private fun unicode(text: String) = PdfString(text, PdfEncodings.UNICODE_BIG)

        private fun inherited(annotation: PdfDictionary, key: PdfName): PdfObject? {
            var current: PdfDictionary? = annotation
            val visited = HashSet<PdfDictionary>()
            while (current != null && visited.add(current)) {
                current.given(key)?.let { return it }
                current = current.getAsDictionary(PdfName.Parent)
            }
            return null
        }
    }
}

internal fun PdfDictionary.given(key: PdfName): PdfObject? = get(key)?.takeUnless { it is PdfNull }

internal inline fun forEachOperator(content: ByteArray, resources: PdfDictionary?, action: (String, List<PdfObject>) -> Unit) {
    PdfTokenizer(RandomAccessFileOrArray(RandomAccessSourceFactory().createSource(content))).use { tokenizer ->
        val parser = PdfCanvasParser(tokenizer, PdfResources(resources ?: PdfDictionary()))
        val operands = ArrayList<PdfObject>()
        while (parser.parse(operands).isNotEmpty()) action(operands.last().toString(), operands)
    }
}
