package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfObject

internal class PdfSourceChanges(private val objects: PdfSourceObjects) {
    val optional by lazy { PdfOptionalContent.of(objects) }

    fun of(source: PdfDictionary, copier: PdfPageCopier, depth: Int): PdfDictionary? {
        PdfIdentityMaps.of(source, objects)?.let { maps ->
            return source.copy().apply {
                put(PdfIdentityMaps.ENCODING, copier.writeNew(PdfIdentityMaps.ENCODING_ENTRIES, depth, maps.encoding))
                put(PdfIdentityMaps.UNICODE, copier.writeNew(PdfIdentityMaps.UNICODE_ENTRIES, depth, maps.unicode))
            }
        }
        var changed: PdfDictionary? = null
        for (key in source.keys) inPlace(source[key], copier, depth)?.let { value -> (changed ?: source.copy().also { changed = it }).put(key, value) }
        return changed
    }

    fun isLayer(source: PdfDictionary): Boolean =
        objects.name(source[TYPE]) in LAYER_TYPES || (objects.value(source[USAGE]) as? PdfDictionary)?.keys.orEmpty().any(USES::contains)

    private fun inPlace(value: PdfObject?, copier: PdfPageCopier, depth: Int): PdfObject? = when {
        value !is PdfDictionary -> null
        isLayer(value) -> copier.layer(value)
        else -> of(value, copier, depth)
    }

    companion object {
        val LAYER_TYPES = listOf("OCG", "OCMD")
        private val TYPE = PdfName("Type")
        private val USAGE = PdfName("Usage")
        private val USES = listOf("View", "Print", "Export", "Zoom", "Language", "User", "CreatorInfo", "PageElement").map(::PdfName).toSet()
    }
}
