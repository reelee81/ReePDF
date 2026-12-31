package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.exceptions.PdfException
import com.itextpdf.kernel.geom.PageSize
import com.itextpdf.kernel.geom.Rectangle
import com.itextpdf.kernel.pdf.IPdfPageExtraCopier
import com.itextpdf.kernel.pdf.PdfArray
import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfObject
import com.itextpdf.kernel.pdf.PdfPage
import com.itextpdf.kernel.pdf.PdfReader
import com.itextpdf.kernel.pdf.PdfStream
import com.itextpdf.kernel.pdf.PdfString
import com.itextpdf.kernel.pdf.PdfWriter
import com.itextpdf.kernel.pdf.canvas.PdfCanvas
import com.itextpdf.kernel.pdf.xobject.PdfFormXObject
import java.io.File
import java.nio.charset.Charset

class PdfVisibleAppearanceCopier(
    private val cacheDir: File,
    private val onMissingAppearance: () -> Unit = {},
    private val generateAppearances: (input: File, output: File) -> Unit = PdfMuPdfAnnotationAppearances::generate,
    textWidth: (String) -> Float = PdfMuPdfAnnotationAppearances::textWidth
) : IPdfPageExtraCopier {
    private val textSize = PdfFieldTextSize(textWidth)

    override fun copy(fromPage: PdfPage, toPage: PdfPage) {
        val visible = PdfCopySupport.repairInvalidBoxes(toPage)
        PdfCopySupport.repairContents(toPage)
        PdfIdentityCMapRepair.repair(fromPage, toPage)
        val optionalContent = optionalContentFor(fromPage.document)
        if (visible) optionalContent?.filterPage(fromPage, toPage)
        val annotations = fromPage.pdfObject.getAsArray(PdfName.Annots)
        if (!visible || annotations == null) {
            toPage.pdfObject.remove(PdfName.Annots)
            return
        }
        val form = runCatching { fromPage.document.catalog.pdfObject.getAsDictionary(PdfName.AcroForm) }.getOrNull()
        val looks = (0 until annotations.size()).flatMap { index ->
            annotations.getAsDictionary(index)?.takeIf { isPainted(it, optionalContent) }?.let { looksOf(it, form) }.orEmpty()
        }
        var canvas: PdfCanvas? = null
        fun contentCanvas(): PdfCanvas = canvas ?: wrappedCanvas(toPage).also { canvas = it }
        val generated = generateWithMuPdf(looks.filter { it.maker == Maker.MUPDF }, toPage)

        try {
            for (look in looks) {
                when (look.maker) {
                    Maker.PDF -> drawAppearance(checkNotNull(look.stored), look.rect, contentCanvas(), toPage.document, isWidget(look.annotation), optionalContent)
                    Maker.LINK_FRAME -> look.frame?.drawOn(contentCanvas(), look.rect)
                    Maker.MUPDF -> {
                        val made = generated?.annotations?.get(look)
                        val appearance = made?.let(::normalAppearance)
                        val rect = rectangle(made, PdfName.Rect)
                        if (appearance == null || rect == null) onMissingAppearance()
                        else if (hasArea(rect)) drawAppearance(appearance, rect, contentCanvas(), toPage.document)
                    }
                }
            }
        } finally {
            try {
                canvas?.release()
            } finally {
                generated?.close(toPage.document)
            }
        }

        toPage.pdfObject.remove(PdfName.Annots)
    }

    private fun wrappedCanvas(page: PdfPage): PdfCanvas {
        page.newContentStreamBefore().outputStream.writeString("q\n")
        val stream = page.newContentStreamAfter()
        stream.outputStream.writeString("BT\nET\nQ\n")
        return PdfCanvas(stream, page.resources, page.document)
    }

    private fun isPainted(annotation: PdfDictionary, optionalContent: PdfOptionalContentFilter?): Boolean {
        val subtype = annotation.getAsName(PdfName.Subtype)
        if (subtype == PdfName.Popup) return false
        if (optionalContent?.isHidden(annotation.getAsDictionary(PdfName.OC)) == true) return false
        val flags = flagsOf(annotation)
        val isUnknown = flags and FLAG_INVISIBLE != 0 && subtype !in standardSubtypes
        return !isUnknown && (isShown(flags) || isWidget(annotation) && flags and FLAG_HIDDEN == 0)
    }

    private fun isShown(flags: Int): Boolean =
        flags and FLAG_PRINT != 0 || flags and (FLAG_HIDDEN or FLAG_NO_VIEW) == 0

    private fun flagsOf(annotation: PdfDictionary): Int = annotation.getAsNumber(PdfName.F)?.intValue() ?: 0

    private fun isWidget(annotation: PdfDictionary): Boolean = annotation.getAsName(PdfName.Subtype) == PdfName.Widget

    private enum class Maker { PDF, LINK_FRAME, MUPDF }

    private class Look(
        val annotation: PdfDictionary,
        val rect: Rectangle,
        val maker: Maker,
        val stored: PdfStream? = null,
        val field: PdfFieldLook? = null,
        val frame: PdfLinkFrame? = null
    )

    private fun looksOf(annotation: PdfDictionary, form: PdfDictionary?): List<Look> {
        val rect = rectangle(annotation, PdfName.Rect) ?: return emptyList()
        val stored = storedAppearance(annotation)
        val isDrawn = annotation.getAsName(PdfName.Subtype) in drawnSubtypes && PdfFieldLook.picturesOf(annotation) !is PdfDictionary
        val made = when {
            isWidget(annotation) -> try {
                missingField(annotation, stored, form)?.let(::partsOf).orEmpty().map { Look(annotation, rect, Maker.MUPDF, field = it) }
            } catch (_: Exception) {
                onMissingAppearance()
                emptyList()
            }
            isDrawn -> listOf(Look(annotation, rect, Maker.MUPDF))
            annotation.getAsName(PdfName.Subtype) == PdfName.Link ->
                listOfNotNull(PdfLinkFrame.of(annotation, rect)?.let { Look(annotation, rect, Maker.LINK_FRAME, frame = it) })
            else -> emptyList()
        }
        val looks = listOfNotNull(stored?.let { Look(annotation, rect, Maker.PDF, stored = it) }) + made
        return looks.filter { hasArea(it.rect) || it.maker == Maker.MUPDF }
    }

    private fun missingField(annotation: PdfDictionary, stored: PdfStream?, form: PdfDictionary?): PdfFieldLook? {
        val flags = flagsOf(annotation)
        if (!isShown(flags) || flags and FLAG_HIDDEN != 0) return null
        if (stored != null && (form?.getAsBool(PdfName.NeedAppearances) != true || mayShowText(stored))) return null
        return PdfFieldLook.of(annotation, form)?.takeIf { if (stored == null) it.showsSomething else it.isText && it.letters.isNotBlank() }
    }

    private fun partsOf(field: PdfFieldLook): List<PdfFieldLook> {
        if (field.kind != PdfFieldLook.Kind.PUSH_BUTTON || standardEncoding.newEncoder().canEncode(field.text)) return listOf(field)
        val caption = field.copy(kind = PdfFieldLook.Kind.TEXT, alignment = PdfFieldLook.CENTERED, frame = PdfFieldLook.Frame(width = field.frame.width))
        return listOf(field.copy(text = ""), caption).filter { it.showsSomething }
    }

    private fun mayShowText(appearance: PdfStream): Boolean {
        try {
            forEachOperator(appearance.bytes, appearance.getAsDictionary(PdfName.Resources)) { operator, operands ->
                if (operator == "Do" || operator == "EI" || operands.any(::hasLetters)) return true
            }
        } catch (_: Exception) {
            return true
        }
        return false
    }

    private fun hasLetters(operand: PdfObject): Boolean = when (operand) {
        is PdfString -> operand.value.isNotBlank()
        is PdfArray -> operand.any(::hasLetters)
        else -> false
    }

    private class GeneratedAppearances(
        val document: PdfDocument,
        val annotations: Map<Look, PdfDictionary>,
        private val files: List<File>
    ) {
        fun close(destination: PdfDocument) {
            try {
                destination.flushCopiedObjects(document)
            } finally {
                try {
                    document.close()
                } finally {
                    files.forEach { it.delete() }
                }
            }
        }
    }

    private fun generateWithMuPdf(looks: List<Look>, toPage: PdfPage): GeneratedAppearances? {
        if (looks.isEmpty()) return null
        val files = ArrayList<File>()
        var document: PdfDocument? = null
        try {
            val input = File.createTempFile("pdf_annotation_appearance_", ".pdf", cacheDir).also { files += it }
            val output = File.createTempFile("pdf_annotation_appearance_", ".pdf", cacheDir).also { files += it }
            PdfDocument(PdfWriter(input.absolutePath)).use { scratch ->
                val page = scratch.addNewPage(PageSize(toPage.mediaBox))
                page.setRotation(toPage.rotation)
                val copied = PdfArray()
                for (look in looks) {
                    val annotation = look.field?.let { it.widget(look.rect, scratch, textSize.of(it, look.rect)) } ?: PdfDictionary().apply {
                        for (key in appearanceKeys) look.annotation.get(key)?.let { put(key, it.copyTo(scratch, true)) }
                    }
                    annotation.put(PdfName.P, page.pdfObject)
                    copied.add(annotation.makeIndirect(scratch))
                }
                page.pdfObject.put(PdfName.Annots, copied)
            }
            generateAppearances(input, output)
            val opened = PdfIo.document(PdfReader(output.absolutePath).setMemorySavingMode(true))
            document = opened
            val made = opened.getPage(1).pdfObject.getAsArray(PdfName.Annots)
            val byLook = HashMap<Look, PdfDictionary>()
            looks.forEachIndexed { position, look ->
                if (made != null && position < made.size()) made.getAsDictionary(position)?.let { byLook[look] = it }
            }
            return GeneratedAppearances(opened, byLook, files)
        } catch (_: Exception) {
            runCatching { document?.close() }
            files.forEach { it.delete() }
            return null
        }
    }

    private var optionalContentSource: PdfDocument? = null
    private var cachedOptionalContent: PdfOptionalContentFilter? = null

    private fun optionalContentFor(document: PdfDocument): PdfOptionalContentFilter? {
        if (optionalContentSource !== document) {
            optionalContentSource = document
            cachedOptionalContent = PdfOptionalContentFilter.of(document)
        }
        return cachedOptionalContent
    }

    private fun storedAppearance(annotation: PdfDictionary): PdfStream? {
        val stored = normalAppearance(annotation) ?: return null
        val isPictureOfAState = PdfFieldLook.picturesOf(annotation) !is PdfStream
        return stored.takeUnless { isPictureOfAState && !it.containsKey(PdfName.BBox) && PdfFieldLook.of(annotation, null)?.frame?.isVisible == true }
    }

    private fun normalAppearance(annotation: PdfDictionary): PdfStream? = when (val pictures = PdfFieldLook.picturesOf(annotation)) {
        is PdfStream -> pictures
        is PdfDictionary -> pictures.getAsStream(PdfFieldLook.stateOf(annotation, pictures))
        else -> null
    }

    private fun drawAppearance(
        stream: PdfStream,
        rect: Rectangle,
        canvas: PdfCanvas,
        destination: PdfDocument,
        allowMissingBounds: Boolean = false,
        optionalContent: PdfOptionalContentFilter? = null
    ) {
        val stored = rectangle(stream, PdfName.BBox)
        val bounds = stored ?: if (allowMissingBounds) Rectangle(0f, 0f, rect.width, rect.height) else return
        if (!hasArea(bounds)) return
        val copied = stream.copyTo(destination, true) as PdfStream
        optionalContent?.filterAppearance(stream, copied)
        if (stored == null) copied.put(PdfName.BBox, PdfArray(bounds))
        val xObject = PdfFormXObject(copied)
        val matrix = FloatArray(6)
        PdfFormXObject.calcAppearanceTransformToAnnotRect(xObject, rect).getMatrix(matrix)
        if (matrix.any { !it.isFinite() }) return
        canvas.saveState()
            .addXObjectWithTransformationMatrix(xObject, matrix[0], matrix[1], matrix[2], matrix[3], matrix[4], matrix[5])
            .restoreState()
    }

    private fun rectangle(owner: PdfDictionary?, key: PdfName): Rectangle? = try {
        owner?.getAsArray(key)?.toRectangle()
    } catch (_: PdfException) {
        null
    }?.takeIf { it.x.isFinite() && it.y.isFinite() && it.width.isFinite() && it.height.isFinite() }

    private fun hasArea(rect: Rectangle): Boolean = rect.width > 0f && rect.height > 0f

    private companion object {
        const val FLAG_INVISIBLE = 1
        const val FLAG_HIDDEN = 2
        const val FLAG_PRINT = 4
        const val FLAG_NO_VIEW = 32
        val standardEncoding: Charset = Charset.forName("windows-1252")
        val standardSubtypes = setOf(
            "Text", "Link", "FreeText", "Line", "Square", "Circle", "Polygon", "PolyLine", "Highlight",
            "Underline", "Squiggly", "StrikeOut", "Caret", "Stamp", "Ink", "Popup", "FileAttachment",
            "Sound", "Movie", "Screen", "Widget", "PrinterMark", "TrapNet", "Watermark", "3D", "Redact",
            "Projection", "RichMedia"
        ).map(::PdfName).toSet()
        val drawnSubtypes = setOf(
            "Text", "FreeText", "Line", "Square", "Circle", "Polygon", "PolyLine", "Highlight", "Underline",
            "Squiggly", "StrikeOut", "Redact", "Stamp", "Caret", "Ink", "FileAttachment", "Sound"
        ).map(::PdfName).toSet()
        val appearanceKeys = PdfAnnotationKeys.appearance.map(::PdfName)
    }
}
