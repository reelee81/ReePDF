package hu.reelee81.reepdf.core

class PdfTokens(private val bytes: ByteArray, private val end: Int = bytes.size, private val marked: Boolean = false) {
    sealed interface Token {
        val start: Int

        class Value(override val start: Int, val value: PdfObject) : Token

        class Operator(override val start: Int, val name: String) : Token

        class InlineImage(override val start: Int) : Token
    }

    var position = 0
        private set

    fun next(): Token? {
        skipSpace()
        if (position >= end) return null
        val start = position
        return when (val piece = piece()) {
            is Piece.Object -> Token.Value(start, piece.value)
            is Piece.Word -> if (piece.text == "BI") {
                skipInlineImage()
                Token.InlineImage(start)
            } else {
                Token.Operator(start, piece.text)
            }
            Piece.ArrayEnd, Piece.DictionaryEnd -> Token.Value(start, PdfNull)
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
        '<' -> Piece.Object(if (charAt(position + 1) == '<') dictionary() else hexString())
        '>' -> if (charAt(position + 1) == '>') {
            position += 2
            Piece.DictionaryEnd
        } else {
            single(char)
        }
        '[' -> Piece.Object(array())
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
        val text = regular()
        if (text.isEmpty()) return single(char)
        if (looksNumeric(text)) text.toDoubleOrNull()?.let { return Piece.Object(PdfNumber(text, it)) }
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
        while (position < end && !isSpace(bytes[position]) && !isDelimiter(bytes[position])) position++
        return CharArray(position - start) { charAt(start + it) }.concatToString()
    }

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

    private fun skipInlineImage() {
        while (true) {
            skipSpace()
            if (position >= end) return
            if ((piece() as? Piece.Word)?.text == "ID") break
        }
        if (position < end) position++
        while (position + 1 < end) {
            if (charAt(position) == 'E' && charAt(position + 1) == 'I' && (position == 0 || isSpace(bytes[position - 1])) &&
                (position + 2 >= end || isSpace(bytes[position + 2]) || isDelimiter(bytes[position + 2]))
            ) {
                position += 2
                return
            }
            position++
        }
        position = end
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
        private const val REFERENCE_END = 4
        private const val BACKSPACE = 8
        private const val TAB = 9
        private const val LINE_FEED = 10
        private const val FORM_FEED = 12
        private const val CARRIAGE_RETURN = 13

        fun objectOf(text: ByteArray, size: Int = text.size): PdfObject =
            (PdfTokens(text, size, marked = true).next() as? Token.Value)?.value ?: PdfNull

        private fun isSpace(byte: Byte) = when (byte.toInt()) {
            0, 9, 10, 12, 13, 32 -> true
            else -> false
        }

        internal fun isDelimiter(byte: Byte) = when (byte.toInt().toChar()) {
            '(', ')', '<', '>', '[', ']', '{', '}', '/', '%' -> true
            else -> false
        }
    }
}
