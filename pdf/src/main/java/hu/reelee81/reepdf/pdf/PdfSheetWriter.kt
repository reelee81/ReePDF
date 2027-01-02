package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.NupBox
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfObject

internal class PdfSheetWriter(
    private val target: PdfDocumentWriter,
    private val generation: String,
    private val privateText: PdfPrivateText,
    private val width: Float,
    private val height: Float
) {
    private val content = PdfByteText()
    private val pageContent = PdfByteText()
    private val head = PdfByteText()
    private val names = LinkedHashMap<Int, String>()
    private val cells = ArrayList<PdfEditProjection.Cell>()
    private var group: PdfObject? = null

    fun place(part: PdfSourcePart, page: PdfSourcePage, cell: PdfEditProjection.Cell, box: NupBox, isWholeSheet: Boolean) {
        markLayer(part, page, cell)
        val source = PdfPageContent(part.source, page.streams)
        val whole = pageContent.takeIf { source.readInto(it, MAX_CONTENT_BYTES) }
        val isSheet = whole != null && page.isSheet(whole)
        val parts = if (isSheet || page.isContentMoved) whole?.let { takenApart(part.copier, page, it, isWholeSheet) } else null
        val matrix = PdfNumberText.of(*cell.matrix)
        if (parts != null && isSheet && isWholeSheet && matrix == UNCHANGED && box == NupBox(0f, 0f, width, height)) {
            content.add(parts.bytes, 0, parts.size - 1)
        } else {
            content.add("q\n${matrix}cm\n")
            if (parts != null) {
                content.add("${PdfNumberText.of(box.x.toDouble(), box.y.toDouble(), box.width.toDouble(), box.height.toDouble())}re W n\n")
                content.add(parts.bytes, 0, parts.size)
            } else {
                val corners = listOf(box.x, box.y, box.x + box.width, box.y + box.height).joinToString(" ") { it.toBigDecimal().toPlainString() }
                content.add("/${nameOf(part.copier.copyLoadedPageAsForm(corners, source, whole, whole?.let { page.resourcesOfThePlaced(it, part.copier) }))} Do\n")
            }
            content.add("${OPEN_ENDS_DROPPED}Q\n")
        }
        cells += cell
    }

    fun frame(slot: NupBox) {
        val numbers = PdfNumberText.of(slot.x.toDouble(), slot.y.toDouble(), slot.width.toDouble(), slot.height.toDouble(), decimals = FRAME_DECIMALS)
        content.add("0 0 0 RG\n1 w\n${numbers}re\nS\n")
    }

    fun finish(copier: PdfPageCopier) {
        head.clear()
        head.add("<<")
        val stream = copier.writeStream(head, content)
        val size = "[0 0 ${listOf(width, height).joinToString(" ") { it.toBigDecimal().toPlainString() }}]"
        val record = PdfByteText()
        record.add("<</Type/Page/MediaBox$size/TrimBox$size/Contents $stream 0 R/Resources<</XObject<<")
        for ((number, name) in names) record.add("/$name $number 0 R")
        record.add(">>>>")
        group?.let { record.add("/Group $it") }
        record.add(privateText.of("/${PdfPrivateNames.BASE}<<${baseEntries()}>>"))
        record.add(privateText.modified)
        target.writePage(record)
        content.clear()
        names.clear()
        cells.clear()
        group = null
    }

    private fun markLayer(part: PdfSourcePart, page: PdfSourcePage, cell: PdfEditProjection.Cell) {
        if (page.layer == 0) return
        val marks = "/${PdfPrivateNames.LAYER} true/${PdfPrivateNames.SOURCE} ${cell.sourceIndex}/${PdfPrivateNames.GENERATION}${PdfTexts.of(generation)}"
        part.copier.copyMarked(page.layer, privateText.of(marks))
    }

    private fun takenApart(copier: PdfPageCopier, page: PdfSourcePage, whole: PdfByteText, isWholeSheet: Boolean): PdfByteText? {
        val pageGroup = page.group
        if (pageGroup != null && !isWholeSheet || page.hasColorSpaces) return null
        val copies = PdfContentRules.placedParts(whole)?.associateWith { copier.copyObject(page.part(it)) } ?: return null
        if (copies.isEmpty() || copies.containsValue(0)) return null
        group = pageGroup?.let(copier::copied)
        return PdfContentRules.renamed(whole, mapOf(PdfFormKeys.X_OBJECT to copies.mapValues { (_, number) -> PdfName(nameOf(number)) }))
    }

    private fun nameOf(number: Int): String = names.getOrPut(number) { "${PdfPrivateNames.PART}${names.size + 1}" }

    private fun baseEntries(): String {
        val entries = StringBuilder("/${PdfPrivateNames.STREAMS} 1/${PdfPrivateNames.LENGTH} ${content.size}")
        entries.append("/${PdfPrivateNames.CELLS}[")
        for (cell in cells) entries.append(cell.sourceIndex).append(' ').append(PdfNumberText.of(*cell.matrix))
        entries.append("]/${PdfPrivateNames.GENERATION}${PdfTexts.of(generation)}")
        entries.append(boxes(PdfPrivateNames.AREAS) { listOf(it.box, it.slot) })
        entries.append(boxes(PdfPrivateNames.CROPS) { listOf(it.page, it.crop) })
        return entries.toString()
    }

    private fun boxes(name: String, of: (PdfEditProjection.Cell) -> List<NupBox?>): String {
        val boxes = cells.flatMap(of)
        if (boxes.any { it == null }) return ""
        return "/$name[${boxes.filterNotNull().joinToString("") { PdfNumberText.of(it.x.toDouble(), it.y.toDouble(), it.width.toDouble(), it.height.toDouble()) }}]"
    }

    private companion object {
        const val FRAME_DECIMALS = 2
        const val MAX_CONTENT_BYTES = 4 * 1024 * 1024
        const val UNCHANGED = "1 0 0 1 0 0 "
        const val OPEN_ENDS_DROPPED = "0 0 m\nn\nBT\nET\n"
    }
}
