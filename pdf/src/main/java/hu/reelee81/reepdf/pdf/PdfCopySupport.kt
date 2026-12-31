package hu.reelee81.reepdf.pdf

import com.itextpdf.io.source.PdfTokenizer
import com.itextpdf.io.source.RandomAccessFileOrArray
import com.itextpdf.io.source.RandomAccessSourceFactory
import com.itextpdf.kernel.geom.PageSize
import com.itextpdf.kernel.geom.Rectangle
import com.itextpdf.kernel.pdf.PdfArray
import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfNumber
import com.itextpdf.kernel.pdf.PdfObject
import com.itextpdf.kernel.pdf.PdfPage
import com.itextpdf.kernel.pdf.PdfResources
import com.itextpdf.kernel.pdf.PdfStream
import com.itextpdf.kernel.pdf.canvas.parser.util.InlineImageParsingUtils
import com.itextpdf.kernel.pdf.canvas.parser.util.PdfCanvasParser

object PdfCopySupport {
    private val RESOURCE_FREE_OPERATORS = setOf(
        "q", "Q", "cm",
        "m", "l", "c", "v", "y", "h", "re",
        "S", "s", "f", "F", "f*", "B", "B*", "b", "b*", "n", "W", "W*", "BT", "ET",
        "g", "G", "rg", "RG", "k", "K",
        "w", "J", "j", "M", "d", "i"
    )
    private val PATH_OPERATORS = setOf("m", "l", "c", "v", "y", "h", "re")
    private val PATH_ENDING_OPERATORS = setOf("S", "s", "f", "F", "f*", "B", "B*", "b", "b*", "n")
    private val CONTENT_OPERATORS = setOf(
        "b", "B", "b*", "B*", "BDC", "BI", "BMC", "BT", "BX", "c", "cm", "CS", "cs", "d", "d0", "d1", "Do", "DP",
        "EI", "EMC", "ET", "EX", "f", "F", "f*", "G", "g", "gs", "h", "i", "ID", "j", "J", "K", "k", "l", "m", "M",
        "MP", "n", "q", "Q", "re", "RG", "rg", "ri", "s", "S", "SC", "sc", "SCN", "scn", "sh", "T*", "Tc", "Td", "TD",
        "Tf", "Tj", "TJ", "TL", "Tm", "Tr", "Ts", "Tw", "Tz", "v", "w", "W", "W*", "y", "'", "\""
    )

    fun onlyPlacesForms(content: ByteArray, resources: PdfDictionary): Boolean {
        var saves = 0
        var forms = 0
        var pathPending = false
        try {
            PdfTokenizer(RandomAccessFileOrArray(RandomAccessSourceFactory().createSource(content))).use { tokenizer ->
                val parser = PdfCanvasParser(tokenizer, PdfResources(PdfDictionary()))
                val operands = ArrayList<PdfObject>()
                while (parser.parse(operands).isNotEmpty()) {
                    val operator = operands.last().toString()
                    val arguments = operands.subList(0, operands.size - 1)
                    if (operator in PATH_OPERATORS) pathPending = true
                    if (operator in PATH_ENDING_OPERATORS) pathPending = false
                    if (operator == "Do") {
                        if (pathPending || arguments.size != 1) return false
                        val name = arguments[0] as? PdfName ?: return false
                        val form = resources.getAsDictionary(PdfName.XObject)?.getAsStream(name) ?: return false
                        if (form.isFlushed || form.getAsName(PdfName.Subtype) != PdfName.Form) return false
                        forms++
                    } else {
                        if (operator !in RESOURCE_FREE_OPERATORS || !arguments.all(::isNumeric)) return false
                        if (operator == "q") saves++
                        if (operator == "Q" && --saves < 0) return false
                    }
                }
            }
        } catch (_: Exception) {
            return false
        }
        return saves == 0 && forms > 0
    }

    private fun isNumeric(operand: PdfObject): Boolean =
        operand is PdfNumber || (operand is PdfArray && (0 until operand.size()).all { operand.get(it) is PdfNumber })

    internal class ContentScan(val unclosed: Int?, val broken: Boolean)

    internal fun scanContent(content: ByteArray, resources: PdfDictionary): ContentScan {
        var depth = 0
        var restoredTooOften = false
        var broken = false
        var compatibility = 0
        try {
            PdfTokenizer(RandomAccessFileOrArray(RandomAccessSourceFactory().createSource(content))).use { tokenizer ->
                val parser = PdfCanvasParser(tokenizer, PdfResources(resources))
                val operands = ArrayList<PdfObject>()
                while (parser.parse(operands).isNotEmpty()) {
                    when (val operator = operands.last().toString()) {
                        "q" -> depth++
                        "Q" -> if (--depth < 0) restoredTooOften = true
                        "BX" -> compatibility++
                        "EX" -> if (compatibility > 0) compatibility--
                        "BI" -> InlineImageParsingUtils.parse(parser, resources.getAsDictionary(PdfName.ColorSpace))
                        else -> if (compatibility == 0 && operator !in CONTENT_OPERATORS) broken = true
                    }
                }
            }
        } catch (_: Exception) {
            return ContentScan(null, true)
        }
        return ContentScan(depth.takeUnless { restoredTooOften }, broken)
    }

    fun repairInvalidBoxes(page: PdfPage): Boolean {
        if (!validRectangle(page.pageSize)) page.setMediaBox(Rectangle(PageSize.LETTER))
        val media = page.pageSize
        val crop = page.cropBox
        if (!validRectangle(crop)) {
            page.setCropBox(Rectangle(media))
            return true
        }
        if (crop.right <= media.left || crop.left >= media.right || crop.top <= media.bottom || crop.bottom >= media.top) {
            page.setCropBox(Rectangle(media))
            page.pdfObject.remove(PdfName.Contents)
            return false
        }
        return true
    }

    fun repairContents(page: PdfPage) {
        val dictionary = page.pdfObject
        val contents = try {
            dictionary.getAsArray(PdfName.Contents)
        } catch (_: RuntimeException) {
            null
        } ?: return
        val valid = PdfArray()
        for (index in 0 until contents.size()) {
            val stream = try {
                contents.get(index) as? PdfStream
            } catch (_: RuntimeException) {
                null
            } ?: continue
            valid.add(contents.get(index, false) ?: stream)
        }
        if (valid.size() == contents.size()) return
        if (valid.isEmpty) dictionary.remove(PdfName.Contents) else dictionary.put(PdfName.Contents, valid)
    }

    fun flushCopiedObjects(destination: PdfDocument, source: PdfDocument) {
        destination.catalog.getOCProperties(false)?.layers?.forEach { it.isOn = true }
        destination.flushCopiedObjects(source)
    }

    private fun validRectangle(rect: Rectangle): Boolean =
        rect.x.isFinite() && rect.y.isFinite() && rect.width.isFinite() && rect.height.isFinite() &&
            rect.right.isFinite() && rect.top.isFinite() &&
            rect.width > 0f && rect.height > 0f
}
