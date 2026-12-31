package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.NupBox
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
        content.add("q\n${PdfNumberText.of(*cell.matrix)}cm\n")
        val source = PdfPageContent(part.source, page.streams)
        val whole = pageContent.takeIf { source.readInto(it, PdfWrapperForms.MAX_CONTENT_BYTES) }
        if (whole == null || !placeFlat(part, page, whole, cell, box, isWholeSheet)) {
            markLayer(part, page, cell)
            val corners = listOf(box.x, box.y, box.x + box.width, box.y + box.height).joinToString(" ") { it.toBigDecimal().toPlainString() }
            val form = whole?.let { collapsed(part, page, it, corners) } ?: part.copier.copyLoadedPageAsForm(corners, source, whole)
            content.add("/${nameOf(form)} Do\n")
        }
        content.add("${OPEN_ENDS_DROPPED}Q\n")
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

    private fun placeFlat(
        part: PdfSourcePart, page: PdfSourcePage, whole: PdfByteText, cell: PdfEditProjection.Cell, box: NupBox, isWholeSheet: Boolean
    ): Boolean {
        val pageGroup = page.group
        if (pageGroup != null && !isWholeSheet) return false
        val base = doubleArrayOf(box.x.toDouble(), box.y.toDouble(), (box.x + box.width).toDouble(), (box.y + box.height).toDouble())
        val placement = PdfFlatPlacement(part, page, base)
        if (!placement.read(whole)) return false
        if (placement.places(page.layer)) markLayer(part, page, cell)
        placement.write(content, part.copier, privateText, ::nameOf)
        if (pageGroup != null) group = part.copier.copied(pageGroup)
        return true
    }

    private fun collapsed(part: PdfSourcePart, page: PdfSourcePage, whole: PdfByteText, corners: String): Int? {
        val collapsed = PdfWrapperForms(part, page).collapse(whole) ?: return null
        val innermost = collapsed.innermost
        head.clear()
        head.add("<</Type/XObject/Subtype/Form/BBox[$corners]")
        for ((name, key) in listOf("Resources" to PdfFormKeys.RESOURCES, "Group" to PdfFormKeys.GROUP)) {
            innermost.dictionary[key]?.let { head.add("/$name ${part.copier.copied(it)}") }
        }
        if (part.copier.isCopied(innermost.number) && part.listedForms.isInCircle(innermost.number)) return null
        return part.copier.writeStream(head, collapsed.content)
    }

    private fun nameOf(number: Int): String = names.getOrPut(number) { "Fm${names.size + 1}" }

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
        const val OPEN_ENDS_DROPPED = "0 0 m\nn\nBT\nET\n"
    }
}
