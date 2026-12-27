package hu.reelee81.reepdf.pdf

internal class PdfRepairSplit(private val fileBytes: Long, private val budget: Long = PdfBatchBudget.bytes()) {
    private var total = 0L
    private var added = 0L
    private var isFirstPage = true

    fun startPart() {
        added = 0
        isFirstPage = true
    }

    fun endsPart(pageBytes: Long): Boolean {
        total += pageBytes
        if (isFirstPage) isFirstPage = false else added += pageBytes
        return added >= budget && total <= 2 * fileBytes
    }
}
