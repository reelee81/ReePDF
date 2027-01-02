package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.pdf.PdfArray
import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfIndirectReference
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfObject
import com.itextpdf.kernel.pdf.PdfStream
import com.itextpdf.kernel.pdf.PdfString
import com.itextpdf.kernel.pdf.PdfWriter
import com.itextpdf.kernel.pdf.WriterProperties
import com.itextpdf.kernel.utils.ICopyFilter
import java.io.ByteArrayOutputStream
import java.util.WeakHashMap

internal open class PdfCopyingWriter(path: String, properties: WriterProperties) : PdfWriter(path, properties) {
    var isSourceOurs = false

    private var depth = 0
    private val layers = HashMap<Boolean, PdfDictionary>()
    private val written = WeakHashMap<PdfIndirectReference, PdfIndirectReference?>()

    final override fun copyObject(
        obj: PdfObject,
        documentTo: PdfDocument,
        allowDuplicating: Boolean,
        copyFilter: ICopyFilter
    ): PdfObject {
        if (isSourceOurs) layerFor(obj, documentTo)?.let { return it }
        depth++
        try {
            val copy = makeCopy(obj, documentTo, allowDuplicating, copyFilter)
            if (depth > 1 && isLargeImage(copy)) copy.flush()
            return copy
        } finally {
            depth--
        }
    }

    protected open fun makeCopy(
        obj: PdfObject,
        documentTo: PdfDocument,
        allowDuplicating: Boolean,
        copyFilter: ICopyFilter
    ): PdfObject {
        val source = (if (obj is PdfIndirectReference) obj.refersTo else obj) as? PdfStream
        if (crypto != null && source != null) takeFilterInside(source)
        val reference = source?.indirectReference
        if (reference == null || !isImage(source)) return super.copyObject(obj, documentTo, allowDuplicating, copyFilter)
        if (!allowDuplicating) written[reference]?.let { return it.refersTo }
        val content = if (depth > 1 && reference !in written) PdfFileRange.of(source) else null
        if (content == null) {
            written[reference] = null
            return super.copyObject(obj, documentTo, allowDuplicating, copyFilter)
        }
        val copy = PdfStoredStream()
        copy.makeIndirect(documentTo)
        written[reference] = copy.indirectReference
        for (name in source.keySet()) {
            val value = source.get(name, false)
            if (copyFilter.shouldProcess(copy, name, value)) copy.put(name, copyObject(value, documentTo, false, copyFilter))
        }
        copy.store(content)
        return copy
    }

    private fun layerFor(obj: PdfObject, documentTo: PdfDocument): PdfObject? {
        val source = (if (obj is PdfIndirectReference) obj.refersTo else obj) as? PdfDictionary
        if (source?.getAsName(PdfName.Type) !in LAYER_TYPES) return null
        val off = configurationOf(source?.indirectReference?.document)?.getAsArray(PdfName.OFF)
        val isHidden = off?.contains(source) == true
        return layers.getOrPut(isHidden) {
            val layer = PdfDictionary()
            layer.put(PdfName.Type, PdfName.OCG)
            layer.put(PdfName.Name, PdfString(if (isHidden) "Hidden" else "Visible"))
            layer.makeIndirect(documentTo)
            val catalog = documentTo.catalog.pdfObject
            val properties = catalog.getAsDictionary(PdfName.OCProperties) ?: PdfDictionary().also { catalog.put(PdfName.OCProperties, it) }
            val listed = properties.getAsArray(PdfName.OCGs) ?: PdfArray().also { properties.put(PdfName.OCGs, it) }
            listed.add(layer)
            val configuration = properties.getAsDictionary(PdfName.D) ?: PdfDictionary().also { properties.put(PdfName.D, it) }
            if (isHidden) configuration.put(PdfName.OFF, PdfArray(layer))
            layer
        }
    }

    private fun configurationOf(document: PdfDocument?): PdfDictionary? =
        document?.catalog?.pdfObject?.getAsDictionary(PdfName.OCProperties)?.getAsDictionary(PdfName.D)

    private fun takeFilterInside(stream: PdfStream) {
        val filter = stream.get(PdfName.Filter) ?: return
        stream.put(PdfName.Filter, if (filter is PdfArray) PdfArray(filter.map { it.clone() }) else filter.clone())
    }

    private fun isImage(stream: PdfStream): Boolean =
        !stream.isFlushed && stream.getAsName(PdfName.Subtype) == PdfName.Image && !stream.containsKey(PdfName.OC)

    private fun isLargeImage(copy: PdfObject): Boolean =
        copy is PdfStream && (copy is PdfStoredStream || isImage(copy)) &&
            ((copy.outputStream?.outputStream as? ByteArrayOutputStream)?.size() ?: 0) > MAX_KEPT_IMAGE_BYTES

    companion object {
        const val MAX_KEPT_IMAGE_BYTES = 256 * 1024
        private val LAYER_TYPES = setOf(PdfName.OCG, PdfName.OCMD)
    }
}
