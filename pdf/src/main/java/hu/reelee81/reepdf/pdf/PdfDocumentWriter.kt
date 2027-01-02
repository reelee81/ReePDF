package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfString
import java.io.Closeable
import java.io.File
import java.security.SecureRandom
import java.util.zip.Deflater

internal class PdfDocumentWriter(
    file: File,
    private val packed: Boolean = false,
    password: ByteArray? = null,
    private val producer: String? = null
) : Closeable {
    private var cipher = password?.let(::PdfCipher)
    private val output = PdfFileOutput(file)
    private val compressor = Deflater(Deflater.BEST_SPEED)
    private val compressed = ByteArray(BLOCK_BYTES)
    private val encrypted = ByteArray(BLOCK_BYTES + 2 * PdfCipher.BLOCK_BYTES)
    private val places = ArrayList<LongArray>()
    private var numbers = 0

    private val members = PdfByteText(BLOCK_BYTES)
    private val memberNumbers = IntArray(MEMBERS)
    private val memberPlaces = IntArray(MEMBERS)
    private var memberCount = 0

    private val pages = PdfByteText()
    private val groups = PdfByteText()
    private var pageCount = 0
    private var group = 0
    private val root = newNumber()
    private val layers = IntArray(LAYER_NAMES.size)

    private var compresses = false
    private var encrypts = false
    private var isLengthKnown = false
    private var lengthField = 0L
    private var contentStart = 0L

    init {
        output.write("%PDF-${if (cipher == null) "1.7" else "2.0"}\n")
        output.write(BINARY_MARK)
    }

    fun newNumber(): Int {
        numbers++
        if (numbers shr PLACE_BITS >= places.size) places += LongArray(1 shl PLACE_BITS)
        return numbers
    }

    fun layer(isHidden: Boolean): Int {
        val kind = if (isHidden) HIDDEN else VISIBLE
        if (layers[kind] == 0) layers[kind] = newNumber().also { writeObject(it, textOf("<</Type/OCG/Name${PdfTexts.of(LAYER_NAMES[kind])}>>")) }
        return layers[kind]
    }

    fun writeObject(number: Int, text: PdfByteText) {
        if (packed) {
            if (memberCount == MEMBERS || memberCount > 0 && members.size + text.size > MEMBER_BYTES) writeMembers()
            memberNumbers[memberCount] = number
            memberPlaces[memberCount++] = members.size
            members.add(text.bytes, 0, text.size)
            members.add(SPACE)
        } else {
            begin(number)
            writeEncrypted(text)
            output.write(END_OBJECT)
        }
    }

    fun beginStream(number: Int, head: PdfByteText, compresses: Boolean, encrypts: Boolean, size: Int = UNKNOWN) {
        this.compresses = compresses
        this.encrypts = encrypts && cipher != null
        begin(number)
        writeEncrypted(head)
        if (compresses) output.write(DEFLATED)
        output.write(LENGTH)
        lengthField = output.position
        isLengthKnown = size != UNKNOWN && !compresses
        if (isLengthKnown) output.write(if (this.encrypts) PdfCipher.sizeOf(size) else size.toLong()) else output.write(LENGTH_FIELD)
        output.write(STREAM)
        contentStart = output.position
        if (this.encrypts) output.write(checkNotNull(cipher).start())
    }

    fun append(bytes: ByteArray, from: Int, count: Int) {
        if (!compresses) return encrypt(bytes, from, count)
        compressor.setInput(bytes, from, count)
        while (!compressor.needsInput()) encrypt(compressed, 0, compressor.deflate(compressed))
    }

    fun endStream() {
        if (compresses) {
            compressor.finish()
            while (!compressor.finished()) encrypt(compressed, 0, compressor.deflate(compressed))
            compressor.reset()
        }
        if (encrypts) output.write(encrypted, 0, checkNotNull(cipher).finish(encrypted))
        val length = output.position - contentStart
        output.write(END_STREAM)
        if (!isLengthKnown) output.overwrite(lengthField, length)
    }

    fun writePage(text: PdfByteText) {
        if (pageCount % GROUP_PAGES == 0) {
            writeGroup()
            group = newNumber()
            groups.add(group)
            groups.add(REFERENCE)
        }
        val number = newNumber()
        text.add("/Parent ")
        text.add(group)
        text.add(" 0 R>>")
        writeObject(number, text)
        pages.add(number)
        pages.add(REFERENCE)
        pageCount++
    }

    fun writeEmptyPage(width: Float, height: Float) {
        val content = newNumber()
        beginStream(content, textOf("<<"), compresses = false, encrypts = true, size = 0)
        endStream()
        val size = listOf(width, height).joinToString(" ") { it.toBigDecimal().toPlainString() }
        writePage(textOf("<</Type/Page/MediaBox[0 0 $size]/Resources<<>>/Contents $content 0 R"))
    }

    fun finish() {
        writeGroup()
        writeObject(root, textOf("<</Type/Pages/Count $pageCount/Kids[", groups))
        if (memberCount > 0) writeMembers()

        val catalog = writeDirect("<</Type/Catalog/Pages $root 0 R${layerList()}>>")
        val info = producer?.let {
            val now = PdfTexts.now()
            val maker = if (cipher == null) "/Producer${PdfTexts.of(it)}" else ""
            writeDirect("<<$maker/CreationDate$now/ModDate$now>>")
        }
        val protection = cipher?.dictionary
        cipher = null
        val encryption = protection?.let(::writeDirect)
        val id = PdfString(ByteArray(ID_BYTES).also(SecureRandom()::nextBytes))
        writePlaces(
            "/Root $catalog 0 R/ID[$id$id]" + (info?.let { "/Info $it 0 R" } ?: "") + (encryption?.let { "/Encrypt $it 0 R" } ?: "")
        )
        output.finish()
    }

    override fun close() {
        compressor.end()
        output.close()
    }

    private fun layerList(): String {
        val listed = layers.filter { it > 0 }.ifEmpty { return "" }.joinToString(" ") { "$it 0 R" }
        val off = if (layers[HIDDEN] > 0) "/OFF[${layers[HIDDEN]} 0 R]" else ""
        return "/OCProperties<</OCGs[$listed]/D<<$off>>>>"
    }

    private fun begin(number: Int) {
        place(number, output.position shl KIND_BITS or IN_FILE)
        output.write(number.toLong())
        output.write(OBJECT)
    }

    private fun place(number: Int, value: Long) {
        places[number shr PLACE_BITS][number and PLACE_MASK] = value
    }

    private fun encrypt(bytes: ByteArray, from: Int, count: Int) {
        if (!encrypts) return output.write(bytes, from, count)
        var start = from
        while (start < from + count) {
            val step = minOf(BLOCK_BYTES, from + count - start)
            output.write(encrypted, 0, checkNotNull(cipher).update(bytes, start, step, encrypted))
            start += step
        }
    }

    private fun writeEncrypted(text: PdfByteText) {
        val cipher = cipher ?: return output.write(text.bytes, 0, text.size)
        var start = 0
        var at = 0
        while (at < text.size) {
            if (text.bytes[at] != LESS) {
                at++
            } else if (text.bytes[at + 1] == LESS) {
                at += 2
            } else {
                output.write(text.bytes, start, at - start)
                val end = (at until text.size).first { text.bytes[it] == GREATER }
                output.write("${PdfString(cipher.encrypted(bytesOf(text.bytes, at + 1, end)))}")
                at = end + 1
                start = at
            }
        }
        output.write(text.bytes, start, text.size - start)
    }

    private fun bytesOf(hex: ByteArray, from: Int, to: Int): ByteArray =
        ByteArray((to - from) / 2) { ((digit(hex[from + it * 2]) shl 4) or digit(hex[from + it * 2 + 1])).toByte() }

    private fun digit(char: Byte): Int = Character.digit(char.toInt(), 16)

    private fun writeMembers() {
        val number = newNumber()
        val index = PdfByteText()
        for (member in 0 until memberCount) {
            place(memberNumbers[member], (number.toLong() shl MEMBER_BITS or member.toLong()) shl KIND_BITS or IN_STREAM)
            index.add(memberNumbers[member])
            index.add(SPACE)
            index.add(memberPlaces[member])
            index.add(SPACE)
        }
        beginStream(number, textOf("<</Type/ObjStm/N $memberCount/First ${index.size}"), compresses = true, encrypts = true)
        append(index.bytes, 0, index.size)
        append(members.bytes, 0, members.size)
        endStream()
        members.clear()
        memberCount = 0
    }

    private fun writeGroup() {
        if (pages.size == 0) return
        writeObject(group, textOf("<</Type/Pages/Parent $root 0 R/Count ${(pageCount - 1) % GROUP_PAGES + 1}/Kids[", pages))
        pages.clear()
    }

    private fun textOf(start: String, kids: PdfByteText? = null): PdfByteText = PdfByteText().apply {
        add(start)
        if (kids != null) {
            add(kids.bytes, 0, kids.size)
            add("]>>")
        }
    }

    private fun writeDirect(text: String): Int {
        val number = newNumber()
        begin(number)
        writeEncrypted(textOf(text))
        output.write(END_OBJECT)
        return number
    }

    private fun writePlaces(trailer: String) {
        val number = newNumber()
        val start = output.position
        beginStream(number, textOf("<</Type/XRef/W[1 $PLACE_BYTES 2]/Size ${numbers + 1}$trailer"), compresses = true, encrypts = false)
        val entry = ByteArray(PLACE_BYTES + 3)
        for (index in 0..numbers) {
            val place = places[index shr PLACE_BITS][index and PLACE_MASK]
            val kind = place and KIND_MASK
            val value = place shr KIND_BITS
            val first = if (kind == IN_STREAM) value shr MEMBER_BITS else value
            val second = when (kind) {
                IN_STREAM -> value and MEMBER_MASK
                IN_FILE -> 0L
                else -> FREE_GENERATION
            }
            entry[0] = kind.toByte()
            for (byte in 0 until PLACE_BYTES) entry[1 + byte] = (first shr 8 * (PLACE_BYTES - 1 - byte)).toByte()
            entry[PLACE_BYTES + 1] = (second shr 8).toByte()
            entry[PLACE_BYTES + 2] = second.toByte()
            append(entry, 0, entry.size)
        }
        endStream()
        output.write("startxref\n$start\n%%EOF\n")
    }

    private companion object {
        const val UNKNOWN = -1
        const val VISIBLE = 0
        const val HIDDEN = 1
        val LAYER_NAMES = arrayOf("Visible", "Hidden")
        const val GROUP_PAGES = 100
        const val MEMBERS = 200
        const val MEMBER_BYTES = 1024 * 1024
        const val BLOCK_BYTES = 64 * 1024
        const val ID_BYTES = 16

        const val PLACE_BITS = 16
        const val PLACE_MASK = (1 shl PLACE_BITS) - 1
        const val PLACE_BYTES = 5
        const val FREE_GENERATION = 65535L
        const val KIND_BITS = 2
        const val KIND_MASK = 3L
        const val IN_FILE = 1L
        const val IN_STREAM = 2L
        const val MEMBER_BITS = 8
        const val MEMBER_MASK = (1L shl MEMBER_BITS) - 1

        val BINARY_MARK = byteArrayOf('%'.code.toByte(), -30, -29, -49, -45, '\n'.code.toByte())
        const val SPACE = ' '.code.toByte()
        const val LESS = '<'.code.toByte()
        const val GREATER = '>'.code.toByte()
        val OBJECT = latin(" 0 obj\n")
        val END_OBJECT = latin("\nendobj\n")
        val REFERENCE = latin(" 0 R ")
        val DEFLATED = latin("/Filter/FlateDecode")
        val LENGTH = latin("/Length ")
        val LENGTH_FIELD = latin("            ")
        val STREAM = latin(">>\nstream\n")
        val END_STREAM = latin("\nendstream\nendobj\n")

        fun latin(text: String) = text.toByteArray(Charsets.ISO_8859_1)
    }
}
