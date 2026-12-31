package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfArray
import hu.reelee81.reepdf.core.PdfBoolean
import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfIndirectReference
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfNumber
import hu.reelee81.reepdf.core.PdfObject
import java.util.BitSet

internal class PdfSourceForm(val number: Int, private val objects: PdfSourceObjects, private var read: PdfDictionary? = null) {
    val dictionary: PdfDictionary get() = read ?: (objects.stream(PdfIndirectReference(number))?.read ?: PdfDictionary()).also { read = it }
}

internal class PdfSourceObjects(private val source: PdfObjectSource) {
    private class Entry(val number: Int, val value: PdfObject, val isStream: Boolean, val size: Int)

    private class Content(val number: Int, val text: PdfByteText, val isWhole: Boolean)

    private val loaded = PdfObjectSource.Loaded()
    private val recent = PdfRecentValues(MAX_KEPT_BYTES, MAX_COUNTED_BYTES, MAX_NEEDED_BYTES, Entry::size)
    private val forms = BitSet()
    private val others = BitSet()
    private var latest: Content? = null
    private var passing = PdfByteText()

    fun value(of: PdfObject?): PdfObject? = if (of is PdfIndirectReference) entry(of)?.value else of

    fun dictionary(of: PdfObject?): PdfDictionary? =
        (if (of is PdfIndirectReference) entry(of)?.takeUnless { it.isStream }?.value else of) as? PdfDictionary

    fun name(of: PdfObject?): String? = (value(of) as? PdfName)?.value

    fun isTrue(of: PdfObject?): Boolean = (value(of) as? PdfBoolean)?.value == true

    fun number(of: PdfObject?): PdfNumber? = value(of) as? PdfNumber

    fun numbers(of: PdfObject?, count: Int): List<PdfNumber>? {
        val array = (value(of) as? PdfArray)?.takeIf { it.size == count } ?: return null
        return array.mapNotNull { number(it) }.takeIf { it.size == count }
    }

    fun form(of: PdfObject?): PdfSourceForm? {
        val number = (of as? PdfIndirectReference)?.objNumber ?: return null
        if (others[number]) return null
        if (forms[number]) return PdfSourceForm(number, this)
        val form = stream(of)?.takeIf { name(it.dictionary[SUBTYPE]) == FORM }
        if (form == null) others.set(number) else if (form.number == number) forms.set(number)
        return form
    }

    fun stream(of: PdfObject?): PdfSourceForm? {
        val entry = (of as? PdfIndirectReference)?.let(::entry)?.takeIf { it.isStream } ?: return null
        return (entry.value as? PdfDictionary)?.let { PdfSourceForm(entry.number, this, it) }
    }

    fun streams(of: PdfObject?): List<Int> {
        val entry = (of as? PdfIndirectReference)?.let(::entry)
        if (entry?.isStream == true) return listOf(entry.number)
        val array = (if (of is PdfIndirectReference) entry?.value else of) as? PdfArray ?: return emptyList()
        return array.mapNotNull { (it as? PdfIndirectReference)?.objNumber }
    }

    fun privateData(dictionary: PdfDictionary): PdfDictionary? =
        dictionary(dictionary[PIECE_INFO])?.let { dictionary(it[APP]) }?.let { dictionary(it[PRIVATE]) }

    fun content(number: Int, limit: Int): PdfByteText? =
        contentIn(PdfByteText(), number, limit)?.also { if (it === passing) passing = PdfByteText() }

    fun contentInPassing(number: Int, limit: Int): PdfByteText? =
        contentIn(passing, number, limit).also { if (passing.bytes.size > MAX_PASSING_BYTES) passing = PdfByteText() }

    private fun contentIn(text: PdfByteText, number: Int, limit: Int): PdfByteText? {
        latest?.takeIf { it.number == number && (it.isWhole || it.text.size > limit) }?.let { known -> return known.text.takeIf { it.size <= limit } }
        latest = null
        val isWhole = PdfPageContent(source, listOf(number)).readInto(text, limit)
        latest = Content(number, text, isWhole).takeIf { text.size <= MAX_LATEST_BYTES }
        return text.takeIf { isWhole }
    }

    private fun entry(reference: PdfIndirectReference): Entry? {
        var number = reference.objNumber
        repeat(MAX_REFERENCES) {
            val entry = recent.of(number) { load(number) }
            number = (entry.value as? PdfIndirectReference ?: return entry).objNumber
        }
        return null
    }

    private fun load(number: Int): Entry {
        source.loadObject(number, loaded)
        return Entry(number, loaded.toObject(), loaded.isStream, loaded.textSize)
    }

    private companion object {
        const val MAX_KEPT_BYTES = 16 * 1024
        const val MAX_COUNTED_BYTES = 1024
        const val MAX_NEEDED_BYTES = 2 * 1024 * 1024
        const val MAX_LATEST_BYTES = 4 * 1024 * 1024
        const val MAX_PASSING_BYTES = 1024 * 1024
        const val MAX_REFERENCES = 10
        const val FORM = "Form"
        val SUBTYPE = PdfName("Subtype")
        val PIECE_INFO = PdfName("PieceInfo")
        val PRIVATE = PdfName("Private")
        val APP = PdfName(PdfPrivateNames.APP)
    }
}
