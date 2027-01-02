package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfArray
import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfIndirectReference
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfNull
import hu.reelee81.reepdf.core.PdfNumber
import hu.reelee81.reepdf.core.PdfObject

internal class PdfSourceObjects(
    private val source: PdfObjectSource,
    private val onBroken: (PdfObjectSource.BrokenObjectException) -> Unit = { throw it }
) {
    private class Entry(val number: Int, val value: PdfObject, val isStream: Boolean, val size: Int)

    private val loaded = PdfObjectSource.Loaded()
    private val recent = PdfRecentValues(MAX_KEPT_BYTES, MAX_COUNTED_BYTES, MAX_NEEDED_BYTES, Entry::size)

    fun catalogEntry(name: PdfName): PdfObject? = value(dictionary(PdfIndirectReference(source.catalog))?.get(name))

    fun value(of: PdfObject?): PdfObject? = if (of is PdfIndirectReference) entry(of)?.value else of

    fun dictionary(of: PdfObject?): PdfDictionary? =
        (if (of is PdfIndirectReference) entry(of)?.takeUnless { it.isStream }?.value else of) as? PdfDictionary

    fun dictionaries(of: PdfObject?): List<PdfObject> = when (val value = value(of)) {
        is PdfDictionary -> listOfNotNull(of)
        is PdfArray -> value.filter { value(it) is PdfDictionary }
        else -> emptyList()
    }

    fun placeOf(of: PdfObject?): Int = (of as? PdfIndirectReference)?.let(::entry)?.number ?: 0

    fun name(of: PdfObject?): String? = (value(of) as? PdfName)?.value

    fun number(of: PdfObject?): PdfNumber? = value(of) as? PdfNumber

    fun numbers(of: PdfObject?, count: Int): List<PdfNumber>? {
        val array = (value(of) as? PdfArray)?.takeIf { it.size == count } ?: return null
        return array.mapNotNull { number(it) }.takeIf { it.size == count }
    }

    fun stream(of: PdfObject?): Int? = (of as? PdfIndirectReference)?.let(::entry)?.takeIf { it.isStream }?.number

    fun streams(of: PdfObject?): List<Int> {
        val entry = (of as? PdfIndirectReference)?.let(::entry)
        if (entry?.isStream == true) return listOf(entry.number)
        val array = (if (of is PdfIndirectReference) entry?.value else of) as? PdfArray ?: return emptyList()
        return array.mapNotNull { (it as? PdfIndirectReference)?.objNumber }
    }

    fun privateData(dictionary: PdfDictionary): PdfDictionary? =
        dictionary(dictionary[PIECE_INFO])?.let { dictionary(it[APP]) }?.let { dictionary(it[PRIVATE]) }

    fun content(number: Int, limit: Int): PdfByteText? = PdfByteText().takeIf { PdfPageContent(source, listOf(number)).readInto(it, limit) }

    private fun entry(reference: PdfIndirectReference): Entry? {
        var number = reference.objNumber
        repeat(MAX_REFERENCES) {
            val entry = recent.of(number) { load(number) }
            number = (entry.value as? PdfIndirectReference ?: return entry).objNumber
        }
        return null
    }

    private fun load(number: Int): Entry = try {
        source.loadObject(number, loaded)
        Entry(number, loaded.toObject(), loaded.isStream, loaded.textSize)
    } catch (e: PdfObjectSource.BrokenObjectException) {
        onBroken(e)
        Entry(number, PdfNull, isStream = false, size = 0)
    }

    private companion object {
        const val MAX_KEPT_BYTES = 16 * 1024
        const val MAX_COUNTED_BYTES = 1024
        const val MAX_NEEDED_BYTES = 2 * 1024 * 1024
        const val MAX_REFERENCES = 10
        val PIECE_INFO = PdfName("PieceInfo")
        val PRIVATE = PdfName("Private")
        val APP = PdfName(PdfPrivateNames.APP)
    }
}
