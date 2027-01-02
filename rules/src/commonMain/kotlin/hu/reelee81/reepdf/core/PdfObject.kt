package hu.reelee81.reepdf.core

sealed class PdfObject {
    abstract fun appendTo(text: StringBuilder)

    open fun withReferences(target: (PdfIndirectReference) -> PdfObject): PdfObject = this

    override fun toString(): String = StringBuilder().also { appendTo(it) }.toString()
}

data object PdfNull : PdfObject() {
    override fun appendTo(text: StringBuilder) {
        text.append("null")
    }

    override fun toString(): String = super.toString()
}

class PdfBoolean private constructor(val value: Boolean) : PdfObject() {
    override fun appendTo(text: StringBuilder) {
        text.append(value)
    }

    companion object {
        private val TRUE = PdfBoolean(true)
        private val FALSE = PdfBoolean(false)

        fun of(value: Boolean): PdfBoolean = if (value) TRUE else FALSE
    }
}

class PdfNumber internal constructor(private val written: String, private val value: Double) : PdfObject() {
    constructor(value: Int) : this(value.toString(), value.toDouble())

    fun intValue(): Int = value.toInt()

    fun doubleValue(): Double = value

    override fun appendTo(text: StringBuilder) {
        text.append(written)
    }
}

class PdfName(val value: String) : PdfObject() {
    override fun appendTo(text: StringBuilder) {
        text.append('/')
        for (char in value) {
            if (char in '!'..'~' && char != '#' && !PdfTokens.isDelimiter(char.code.toByte())) {
                text.append(char)
            } else {
                text.append('#').appendHex(char.code)
            }
        }
        text.append(' ')
    }

    override fun equals(other: Any?): Boolean = other is PdfName && other.value == value

    override fun hashCode(): Int = value.hashCode()
}

class PdfString(val bytes: ByteArray) : PdfObject() {
    override fun appendTo(text: StringBuilder) {
        text.append('<')
        for (byte in bytes) text.appendHex(byte.toInt())
        text.append('>')
    }
}

class PdfIndirectReference(val objNumber: Int) : PdfObject() {
    override fun appendTo(text: StringBuilder) {
        text.append(objNumber).append(" 0 R")
    }

    override fun withReferences(target: (PdfIndirectReference) -> PdfObject): PdfObject = target(this)

    override fun equals(other: Any?): Boolean = other is PdfIndirectReference && other.objNumber == objNumber

    override fun hashCode(): Int = objNumber
}

class PdfArray(items: List<PdfObject> = emptyList()) : PdfObject(), Iterable<PdfObject> {
    private val items = ArrayList(items)

    val size: Int get() = items.size

    operator fun get(index: Int): PdfObject = items[index]

    fun add(item: PdfObject) {
        items += item
    }

    override fun iterator(): Iterator<PdfObject> = items.iterator()

    override fun withReferences(target: (PdfIndirectReference) -> PdfObject): PdfObject = PdfArray(items.map { it.withReferences(target) })

    override fun appendTo(text: StringBuilder) {
        text.append('[')
        items.forEachIndexed { index, item ->
            if (index > 0) text.append(' ')
            item.appendTo(text)
        }
        text.append(']')
    }
}

class PdfDictionary : PdfObject() {
    private val entries = LinkedHashMap<PdfName, PdfObject>()

    val keys: Set<PdfName> get() = entries.keys

    operator fun get(key: PdfName): PdfObject? = entries[key]

    fun put(key: PdfName, value: PdfObject) {
        entries[key] = value
    }

    fun copy(leftOut: Set<PdfName> = emptySet()): PdfDictionary =
        PdfDictionary().also { copy -> for ((key, value) in entries) if (key !in leftOut) copy.put(key, value) }

    override fun withReferences(target: (PdfIndirectReference) -> PdfObject): PdfObject =
        PdfDictionary().also { copy -> for ((key, value) in entries) copy.put(key, value.withReferences(target)) }

    override fun appendTo(text: StringBuilder) {
        text.append("<<")
        for ((key, value) in entries) {
            key.appendTo(text)
            value.appendTo(text)
        }
        text.append(">>")
    }
}

private fun StringBuilder.appendHex(value: Int): StringBuilder = append(hexDigit(value shr 4 and 15)).append(hexDigit(value and 15))

private fun hexDigit(value: Int): Char = if (value < 10) '0' + value else 'A' + (value - 10)
