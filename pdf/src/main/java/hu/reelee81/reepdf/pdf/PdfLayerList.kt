package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfArray
import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfIndirectReference
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfObject
import hu.reelee81.reepdf.core.PdfString

internal class PdfLayerList {
    private val lists = LISTS.associateWith { PdfArray() }
    private val settings = PdfDictionary()
    private val layers = PdfArray()

    fun add(properties: PdfDictionary, copied: (number: Int) -> Int) {
        val used = mapped(properties[LAYERS], copied) as? PdfArray ?: return
        used.forEach(layers::add)
        val configuration = properties[DEFAULT] as? PdfDictionary ?: return
        for ((name, list) in lists) (mapped(configuration[name], copied) as? PdfArray)?.forEach(list::add)
        for (name in SETTINGS) configuration[name]?.takeIf { settings[name] == null }?.let { settings.put(name, it) }
    }

    fun entry(): String {
        if (layers.size == 0) return ""
        for ((name, list) in lists) if (list.size > 0) settings.put(name, list)
        return "/OCProperties<</OCGs$layers/D$settings>>"
    }

    private fun mapped(value: PdfObject?, copied: (number: Int) -> Int): PdfObject? = when (value) {
        is PdfIndirectReference -> copied(value.objNumber).takeIf { it > 0 }?.let(::PdfIndirectReference)
        is PdfArray -> PdfArray(value.mapNotNull { mapped(it, copied) }).takeIf { list -> list.any { it !is PdfString } }
        is PdfString -> value
        else -> null
    }

    private companion object {
        val LAYERS = PdfName("OCGs")
        val DEFAULT = PdfName("D")
        val LISTS = listOf(PdfName("Order"), PdfName("RBGroups"), PdfName("Locked"))
        val SETTINGS = listOf(PdfName("Name"), PdfName("Intent"), PdfName("ListMode"))
    }
}
