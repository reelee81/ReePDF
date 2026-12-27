package hu.reelee81.reepdf.pdf

import com.artifex.mupdf.fitz.Context
import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.PDFGraftMap
import com.artifex.mupdf.fitz.PDFObject
import com.artifex.mupdf.fitz.Rect
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.min

object PdfMuPdfRepair {
    class Repaired(val skippedPages: Int, val annotationsLost: Boolean)

    private class Parts(val files: List<File>, val skippedPages: Int, val annotationsLost: Boolean)

    private class Part(val end: Int, val pages: Int, val annotationsLost: Boolean)

    fun withRepairedParts(
        input: File,
        password: ByteArray?,
        workDir: File,
        batchSize: Int,
        ensureActive: () -> Unit,
        block: (List<File>) -> Unit
    ): Repaired? {
        val partDir = File(workDir, "mupdf_repair_${System.nanoTime()}")
        try {
            val parts = try {
                createParts(input, password, partDir, batchSize, ensureActive)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: return null
            block(parts.files)
            return Repaired(parts.skippedPages, parts.annotationsLost)
        } finally {
            partDir.deleteRecursively()
        }
    }

    fun rejectsPassword(input: File, password: ByteArray?): Boolean {
        val document = try {
            Document.openDocument(input.absolutePath)
        } catch (_: RuntimeException) {
            return false
        }
        var pdf: PDFDocument? = null
        return try {
            pdf = document.asPDF()
            pdf != null && pdf.needsPassword() && !pdf.authenticatePasswordBytes(password)
        } catch (_: RuntimeException) {
            false
        } finally {
            pdf?.destroy()
            document.destroy()
            Context.emptyStore()
        }
    }

    private fun createParts(
        input: File,
        password: ByteArray?,
        partDir: File,
        batchSize: Int,
        ensureActive: () -> Unit
    ): Parts? {
        if (!partDir.mkdirs()) return null
        val total = withSource(input, password) { it.countPages() } ?: return null
        if (total <= 0) return null

        val parts = ArrayList<File>()
        val split = PdfRepairSplit(input.length())
        var copiedPages = 0
        var annotationsLost = false
        var from = 0
        while (from < total) {
            ensureActive()
            val to = min(from + batchSize.coerceAtLeast(1), total)
            withSource(input, password) { source ->
                while (from < to) {
                    ensureActive()
                    val file = File(partDir, "part_${parts.size}.pdf")
                    val part = copyPart(source, from, to, file, split)
                    if (part.pages > 0) parts += file
                    copiedPages += part.pages
                    if (part.annotationsLost) annotationsLost = true
                    from = part.end
                }
            } ?: return null
        }
        if (parts.isEmpty()) return null
        return Parts(parts, total - copiedPages, annotationsLost)
    }

    private fun copyPart(source: PDFDocument, from: Int, to: Int, file: File, split: PdfRepairSplit): Part = try {
        graftPart(source, from, to, file, split, keepsImages = true)
    } catch (_: RuntimeException) {
        graftPart(source, from, to, file, split, keepsImages = false)
    }

    private fun graftPart(source: PDFDocument, from: Int, to: Int, file: File, split: PdfRepairSplit, keepsImages: Boolean): Part {
        val target = PDFDocument()
        val map = target.newPDFGraftMap()
        try {
            val streams = CopiedStreams(target)
            var pages = 0
            var hasFields = false
            var annotationsLost = false
            var index = from
            split.startPart()
            do {
                try {
                    map.graftPage(pages, source, index)
                    runCatching { ensureMediaBox(target, pages) }
                    runCatching { copyGroup(map, source, index, target, pages) }
                    runCatching { if (copyAnnotations(map, source, index, target, pages)) hasFields = true }.onFailure { annotationsLost = true }
                    pages++
                } catch (_: RuntimeException) {
                }
                index++
            } while (!split.endsPart(streams.scan()) && index < to)
            if (pages > 0) {
                runCatching { copyLayers(map, source, target) }
                if (hasFields) runCatching { copyFormDefaults(map, source, target) }
                streams.scan()
                val images = if (keepsImages && !streams.hasSharedHexFilter) ",compress-images" else ""
                target.save(file.absolutePath, "decompress,compress,pretty$images")
            }
            return Part(index, pages, annotationsLost)
        } finally {
            map.destroy()
            target.destroy()
            Context.emptyStore()
        }
    }

    private class CopiedStreams(private val target: PDFDocument) {
        private var next = 1
        var hasSharedHexFilter = false
            private set

        fun scan(): Long {
            var bytes = 0L
            val end = target.countObjects()
            while (next < end) {
                val stream = target.newIndirect(next++, 0)
                try {
                    if (!stream.isStream) continue
                    bytes += lengthOf(stream)
                    if (isHexFilterShared(stream)) hasSharedHexFilter = true
                } finally {
                    stream.destroy()
                }
            }
            return bytes
        }

        private fun lengthOf(stream: PDFObject): Int {
            val length = stream.get("Length")
            try {
                return length.asInteger()
            } finally {
                length.destroy()
            }
        }

        private fun isHexFilterShared(stream: PDFObject): Boolean {
            val filter = stream.get("Filter")
            val parameters = stream.get("DecodeParms")
            val first = filter.get(0)
            try {
                return (filter.isIndirect || parameters.isIndirect) && first.isName && first.asName() == "ASCIIHexDecode"
            } finally {
                first.destroy()
                parameters.destroy()
                filter.destroy()
            }
        }
    }

    private fun copyGroup(map: PDFGraftMap, source: PDFDocument, sourceIndex: Int, target: PDFDocument, targetIndex: Int) {
        val sourcePage = source.findPage(sourceIndex)
        val targetPage = target.findPage(targetIndex)
        try {
            copyEntry(map, sourcePage, targetPage, "Group")
        } finally {
            targetPage.destroy()
            sourcePage.destroy()
        }
    }

    private fun copyLayers(map: PDFGraftMap, source: PDFDocument, target: PDFDocument) {
        val sourceCatalog = catalog(source)
        val targetCatalog = catalog(target)
        try {
            copyEntry(map, sourceCatalog, targetCatalog, "OCProperties")
        } finally {
            targetCatalog.destroy()
            sourceCatalog.destroy()
        }
    }

    private fun copyFormDefaults(map: PDFGraftMap, source: PDFDocument, target: PDFDocument) {
        val sourceCatalog = catalog(source)
        val form = sourceCatalog.get("AcroForm")
        val targetCatalog = catalog(target)
        val defaults = target.newDictionary()
        try {
            if (!form.isDictionary) return
            for (key in formDefaultKeys) runCatching { copyEntry(map, form, defaults, key) }
            targetCatalog.put("AcroForm", defaults)
        } finally {
            defaults.destroy()
            targetCatalog.destroy()
            form.destroy()
            sourceCatalog.destroy()
        }
    }

    private fun copyEntry(map: PDFGraftMap, source: PDFObject, target: PDFObject, key: String) {
        val value = source.get(key)
        try {
            if (value.isNull) return
            val copied = map.graftObject(value)
            try {
                target.put(key, copied)
            } finally {
                copied.destroy()
            }
        } finally {
            value.destroy()
        }
    }

    private fun catalog(document: PDFDocument): PDFObject {
        val trailer = document.trailer
        try {
            return trailer.get("Root")
        } finally {
            trailer.destroy()
        }
    }

    private fun copyAnnotations(map: PDFGraftMap, source: PDFDocument, sourceIndex: Int, target: PDFDocument, targetIndex: Int): Boolean {
        val sourcePage = source.findPage(sourceIndex)
        val annotations = sourcePage.get("Annots")
        val drawn = source.newArray()
        try {
            if (!annotations.isArray || annotations.size() == 0) return false
            var hasFields = false
            for (index in 0 until annotations.size()) {
                val annotation = annotations.get(index)
                try {
                    if (annotation.isDictionary && addDrawnPart(source, annotation, drawn)) hasFields = true
                } finally {
                    annotation.destroy()
                }
            }
            val copied = map.graftObject(drawn)
            val targetPage = target.findPage(targetIndex)
            try {
                targetPage.put("Annots", copied)
            } finally {
                targetPage.destroy()
                copied.destroy()
            }
            return hasFields
        } finally {
            drawn.destroy()
            annotations.destroy()
            sourcePage.destroy()
        }
    }

    private fun addDrawnPart(source: PDFDocument, annotation: PDFObject, drawn: PDFObject): Boolean {
        val subtype = annotation.get("Subtype")
        val isWidget = try {
            subtype.isName && subtype.asName() == "Widget"
        } finally {
            subtype.destroy()
        }
        val part = source.newDictionary()
        try {
            for (key in PdfAnnotationKeys.drawn) addValue(part, key, annotation.get(key))
            if (isWidget) {
                for (key in PdfAnnotationKeys.field) addValue(part, key, fieldValue(annotation, key))
            }
            drawn.put(drawn.size(), part)
        } finally {
            part.destroy()
        }
        return isWidget
    }

    private fun addValue(target: PDFObject, key: String, value: PDFObject) {
        try {
            if (!value.isNull) target.put(key, value)
        } finally {
            value.destroy()
        }
    }

    private fun fieldValue(annotation: PDFObject, key: String): PDFObject {
        val value = try {
            annotation.getInheritable(key)
        } catch (_: RuntimeException) {
            return PDFObject.Null
        }
        if (!value.isDictionary || value.isStream) return value
        value.destroy()
        return PDFObject.Null
    }

    private val formDefaultKeys = arrayOf("DA", "Q", "NeedAppearances")

    private fun ensureMediaBox(document: PDFDocument, index: Int) {
        val page = document.findPage(index)
        try {
            val box = page.getInheritable("MediaBox")
            try {
                if (box.isArray && box.size() >= 4) return
            } finally {
                box.destroy()
            }
            page.put("MediaBox", Rect(0f, 0f, 612f, 792f))
        } finally {
            page.destroy()
        }
    }

    private fun <T> withSource(input: File, password: ByteArray?, block: (PDFDocument) -> T): T? {
        val document = Document.openDocument(input.absolutePath)
        var pdf: PDFDocument? = null
        try {
            pdf = document.asPDF() ?: return null
            if (pdf.needsPassword() && !pdf.authenticatePasswordBytes(password)) return null
            return block(pdf)
        } finally {
            pdf?.destroy()
            document.destroy()
            Context.emptyStore()
        }
    }
}
