package hu.reelee81.reepdf.core

class PdfTokens(private val bytes: ByteArray, private val end: Int = bytes.size, private val marked: Boolean = false) {
    sealed interface Token {
        val start: Int

        class Value(override val start: Int, val value: PdfObject) : Token

        class Operator(override val start: Int, val name: String) : Token

        class InlineImage(override val start: Int, val names: List<PdfName>) : Token
    }

    var position = 0
        private set
    var isInOperands = false
        private set
    private var depth = 0

    fun next(): Token? {
        skipSpace()
        if (position >= end) return null
        val start = position
        return when (val piece = piece()) {
            is Piece.Object -> Token.Value(start, piece.value)
            is Piece.Word -> if (piece.text == "BI") Token.InlineImage(start, inlineImage()) else Token.Operator(start, piece.text)
            Piece.ArrayEnd, Piece.DictionaryEnd -> Token.Value(start, PdfNull)
        }
    }

    fun nextOperator(names: MutableList<PdfName>? = null): String? {
        names?.clear()
        while (true) {
            if (names?.isEmpty() == true) skipPlain()
            skipSpace()
            if (position >= end) return null
            val start = position
            if (names != null && charAt(start) == '/') {
                position++
                names += PdfName(unescaped(regular()))
                continue
            }
            skipValue()
            if (isWord(start, 'B', 'I')) {
                names?.clear()
                for (name in inlineImage()) names?.add(name)
                isInOperands = true
                return "BI"
            }
            isInOperands = isValue(start)
            if (!isInOperands && names?.isEmpty() != true) return text(start, position)
        }
    }

    private fun skipPlain() {
        var at = position
        while (at < end) {
            val byte = bytes[at]
            if (isDelimiter(byte) || byte == IMAGE_START && (at == 0 || kindOf(bytes[at - 1]) != REGULAR)) break
            at++
        }
        position = at
    }

    private fun isWord(start: Int, first: Char, second: Char): Boolean = position - start == 2 && charAt(start) == first && charAt(start + 1) == second

    private fun isValue(start: Int): Boolean {
        when (charAt(start)) {
            '/', '(', '[', ']', '<' -> return true
            '>' -> return position - start == 2
            ')', '{', '}' -> return false
            in '0'..'9', '+', '-', '.' -> return !plainNumberAt(start).isNaN() || numberAt(start, text(start, position)) != null
        }
        return position - start in SHORTEST_VALUE..LONGEST_VALUE && text(start, position) in VALUES
    }

    private fun numberAt(start: Int, text: String): Double? {
        val plain = plainNumberAt(start)
        return if (!plain.isNaN()) plain else if (looksNumeric(text)) text.toDoubleOrNull() else null
    }

    private fun plainNumberAt(start: Int): Double {
        val sign = charAt(start)
        var digits = 0L
        var count = 0
        var decimals = -1
        for (at in (if (sign == '-' || sign == '+') start + 1 else start) until position) {
            val char = charAt(at)
            if (char == '.' && decimals < 0) {
                decimals = 0
                continue
            }
            if (char !in '0'..'9' || ++count >= POWERS_OF_TEN.size) return Double.NaN
            digits = digits * 10 + (char - '0')
            if (decimals >= 0) decimals++
        }
        if (count == 0) return Double.NaN
        val value = digits.toDouble() / POWERS_OF_TEN[maxOf(decimals, 0)]
        return if (sign == '-') -value else value
    }

    private fun skipValue() {
        when (charAt(position)) {
            '/' -> {
                position++
                skipRegular()
            }
            '(' -> skipLiteralString()
            '[' -> skipNested(']', 1)
            '<' -> if (charAt(position + 1) == '<') skipNested('>', 2) else skipHexString()
            '>' -> position += if (charAt(position + 1) == '>') 2 else 1
            ']', ')', '{', '}' -> position++
            else -> skipRegular()
        }
    }

    private fun skipNested(close: Char, size: Int) {
        if (depth == MAX_DEPTH) {
            position = end
            return
        }
        depth++
        position += size
        while (true) {
            skipSpace()
            if (position >= end) break
            val isClosing = charAt(position) == close && (size == 1 || charAt(position + 1) == close)
            skipValue()
            if (isClosing) break
        }
        depth--
    }

    private fun skipLiteralString() {
        var level = 0
        while (++position < end) {
            when (charAt(position)) {
                '\\' -> position++
                '(' -> level++
                ')' -> if (level-- == 0) {
                    position++
                    return
                }
            }
        }
        position = end
    }

    private fun skipHexString() {
        while (++position < end) {
            if (charAt(position) == '>') {
                position++
                return
            }
        }
    }

    private sealed interface Piece {
        class Object(val value: PdfObject) : Piece

        class Word(val text: String) : Piece

        data object ArrayEnd : Piece

        data object DictionaryEnd : Piece
    }

    private fun piece(): Piece = when (val char = charAt(position)) {
        '/' -> {
            position++
            Piece.Object(PdfName(unescaped(regular())))
        }
        '(' -> Piece.Object(literalString())
        '<' -> Piece.Object(if (charAt(position + 1) == '<') nested { dictionary() } else hexString())
        '>' -> if (charAt(position + 1) == '>') {
            position += 2
            Piece.DictionaryEnd
        } else {
            single(char)
        }
        '[' -> Piece.Object(nested { array() })
        ']' -> {
            position++
            Piece.ArrayEnd
        }
        '{', '}', ')' -> single(char)
        else -> if (marked && char.code == REFERENCE) reference() else wordOrNumber(char)
    }

    private fun single(char: Char): Piece {
        position++
        return Piece.Word(char.toString())
    }

    private fun wordOrNumber(char: Char): Piece {
        val start = position
        val text = regular()
        if (text.isEmpty()) return single(char)
        numberAt(start, text)?.let { return Piece.Object(PdfNumber(text, it)) }
        return when (text) {
            "true" -> Piece.Object(PdfBoolean.of(true))
            "false" -> Piece.Object(PdfBoolean.of(false))
            "null" -> Piece.Object(PdfNull)
            else -> Piece.Word(text)
        }
    }

    private fun reference(): Piece {
        position++
        val number = regular().toIntOrNull() ?: 0
        position += REFERENCE_END
        return Piece.Object(PdfIndirectReference(number))
    }

    private inline fun nested(read: () -> PdfObject): PdfObject {
        if (depth == MAX_DEPTH) {
            position = end
            return PdfNull
        }
        depth++
        return read().also { depth-- }
    }

    private fun dictionary(): PdfDictionary {
        position += 2
        val result = PdfDictionary()
        while (true) {
            skipSpace()
            if (position >= end) return result
            val key = piece()
            if (key === Piece.DictionaryEnd) return result
            skipSpace()
            if (position >= end) return result
            val value = piece()
            if (value === Piece.DictionaryEnd) return result
            val name = (key as? Piece.Object)?.value as? PdfName ?: continue
            result.put(name, (value as? Piece.Object)?.value ?: PdfNull)
        }
    }

    private fun array(): PdfArray {
        position++
        val result = PdfArray()
        while (true) {
            skipSpace()
            if (position >= end) return result
            val item = piece()
            if (item === Piece.ArrayEnd) return result
            result.add((item as? Piece.Object)?.value ?: PdfNull)
        }
    }

    private fun literalString(): PdfString {
        position++
        val content = Bytes()
        var depth = 0
        while (position < end) {
            when (val char = charAt(position++)) {
                '\\' -> if (position < end) escaped(content) else content.add(char.code)
                '(' -> {
                    depth++
                    content.add(char.code)
                }
                ')' -> {
                    if (depth == 0) return PdfString(content.toByteArray())
                    depth--
                    content.add(char.code)
                }
                else -> content.add(char.code)
            }
        }
        return PdfString(content.toByteArray())
    }

    private fun escaped(content: Bytes) {
        when (val char = charAt(position++)) {
            'n' -> content.add(LINE_FEED)
            'r' -> content.add(CARRIAGE_RETURN)
            't' -> content.add(TAB)
            'b' -> content.add(BACKSPACE)
            'f' -> content.add(FORM_FEED)
            in '0'..'7' -> {
                var code = char - '0'
                repeat(2) {
                    val digit = charAt(position)
                    if (digit in '0'..'7') {
                        code = code * 8 + (digit - '0')
                        position++
                    }
                }
                content.add(code)
            }
            '\r' -> if (charAt(position) == '\n') position++
            '\n' -> Unit
            else -> content.add(char.code)
        }
    }

    private fun hexString(): PdfString {
        position++
        val content = Bytes()
        var high = -1
        while (position < end) {
            val char = charAt(position++)
            if (char == '>') break
            val digit = char.digitToIntOrNull(16) ?: continue
            if (high < 0) {
                high = digit
            } else {
                content.add(high * 16 + digit)
                high = -1
            }
        }
        if (high >= 0) content.add(high * 16)
        return PdfString(content.toByteArray())
    }

    private fun regular(): String {
        val start = position
        skipRegular()
        return text(start, position)
    }

    private fun skipRegular() {
        while (position < end && !isSpace(bytes[position]) && !isDelimiter(bytes[position]) && !(marked && bytes[position] in MARKS)) position++
    }

    private fun text(from: Int, to: Int): String = CharArray(to - from) { charAt(from + it) }.concatToString()

    private fun unescaped(name: String): String {
        if ('#' !in name) return name
        val result = StringBuilder()
        var index = 0
        while (index < name.length) {
            val code = if (name[index] == '#') name.drop(index + 1).take(2).takeIf { it.length == 2 }?.toIntOrNull(16) else null
            result.append(code?.toChar() ?: name[index])
            index += if (code == null) 1 else 3
        }
        return result.toString()
    }

    private fun inlineImage(): List<PdfName> {
        val names = ArrayList<PdfName>()
        val first = position
        while (true) {
            skipSpace()
            if (position >= end) return names
            val start = position
            if (charAt(start) == '/') {
                position++
                names += PdfName(unescaped(regular()))
            } else {
                skipValue()
            }
            if (isWord(start, 'I', 'D')) break
        }
        if (position < end) position++
        skipImageData(isText = TEXT_FILTERS.any { it in text(first, position) })
        return names
    }

    private fun skipImageData(isText: Boolean) {
        val first = position
        while (position + 1 < end) {
            if (charAt(position) == 'E' && charAt(position + 1) == 'I' && isContentAt(position + 2) && (isText && isTextEndedBefore(position, first) || isApart(position, first, isText))) {
                position += 2
                return
            }
            position++
        }
        position = end
    }

    private fun isApart(at: Int, first: Int, isText: Boolean): Boolean =
        (at == first || isSpace(bytes[at - 1])) && (!isText || at + 2 == end || isSpace(bytes[at + 2]))

    private fun isTextEndedBefore(at: Int, first: Int): Boolean {
        var last = at - 1
        while (last > first && isSpace(bytes[last])) last--
        return last >= first && (charAt(last) == '~' || last > first && charAt(last) == '>' && charAt(last - 1) == '~')
    }

    private fun isContentAt(start: Int): Boolean {
        if (start >= end) return true
        val isApart = isSpace(bytes[start]) || isDelimiter(bytes[start])
        return isApart && (start until minOf(start + CHECKED_BYTES, end)).all { at ->
            charAt(at) in ' '..'~' || isSpace(bytes[at]) && !(bytes[at] == NOTHING && at + 1 < end && bytes[at + 1] == NOTHING)
        }
    }

    private fun skipSpace() {
        while (position < end) {
            val byte = bytes[position]
            if (isSpace(byte) || marked && byte.toInt() == KEY) {
                position++
            } else if (charAt(position) == '%') {
                while (position < end && charAt(position) != '\n' && charAt(position) != '\r') position++
            } else {
                return
            }
        }
    }

    private fun charAt(index: Int): Char = if (index < end) (bytes[index].toInt() and 0xFF).toChar() else '\u0000'

    private fun looksNumeric(text: String) = text.all { it in '0'..'9' || it == '.' || it == '-' || it == '+' }

    private class Bytes {
        private var content = ByteArray(32)
        private var size = 0

        fun add(value: Int) {
            if (size == content.size) content = content.copyOf(size * 2)
            content[size++] = value.toByte()
        }

        fun toByteArray(): ByteArray = content.copyOf(size)
    }

    companion object {
        const val REFERENCE = 1
        const val KEY = 2
        private val MARKS: IntRange = REFERENCE..KEY
        private const val REFERENCE_END = 4
        private const val IMAGE_START = 'B'.code.toByte()
        private const val CHECKED_BYTES = 5
        private val POWERS_OF_TEN = DoubleArray(16).also { powers -> powers.indices.fold(1.0) { power, index -> power.also { powers[index] = it } * 10 } }
        private const val NOTHING: Byte = 0
        private const val REGULAR: Byte = 0
        private const val SPACE: Byte = 1
        private const val DELIMITER: Byte = 2
        private val KINDS = ByteArray(256).also { kinds ->
            for (space in intArrayOf(0, TAB, LINE_FEED, FORM_FEED, CARRIAGE_RETURN, ' '.code)) kinds[space] = SPACE
            for (delimiter in "()<>[]{}/%") kinds[delimiter.code] = DELIMITER
        }
        private val VALUES = setOf("true", "false", "null")
        private const val SHORTEST_VALUE = 4
        private const val LONGEST_VALUE = 5
        private val TEXT_FILTERS = listOf("/A85", "/ASCII85Decode")
        private const val MAX_DEPTH = 256
        private const val BACKSPACE = 8
        private const val TAB = 9
        private const val LINE_FEED = 10
        private const val FORM_FEED = 12
        private const val CARRIAGE_RETURN = 13

        fun objectOf(text: ByteArray, size: Int = text.size): PdfObject =
            (PdfTokens(text, size, marked = true).next() as? Token.Value)?.value ?: PdfNull

        private fun kindOf(byte: Byte) = KINDS[byte.toInt() and 0xFF]

        private fun isSpace(byte: Byte) = kindOf(byte) == SPACE

        internal fun isDelimiter(byte: Byte) = kindOf(byte) == DELIMITER
    }
}
