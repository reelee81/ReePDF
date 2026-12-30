package hu.reelee81.reepdf.pdf

internal class PdfPageContent(private val source: PdfObjectSource, private val streams: List<Int>) {
    fun readInto(content: PdfByteText, limit: Int): Boolean {
        content.clear()
        var fits = true
        forEachBlock { bytes, count ->
            fits = content.size + count <= limit
            if (fits) content.add(bytes, 0, count)
            fits
        }
        return fits
    }

    fun forEachBlock(use: (bytes: ByteArray, count: Int) -> Boolean) {
        for (number in streams) {
            if (!open(number)) continue
            while (true) {
                val count = source.readBlock()
                if (count == 0) break
                if (!use(source.block, count)) return
            }
            if (!use(LINE_END, LINE_END.size)) return
        }
    }

    private fun open(number: Int): Boolean = try {
        source.openStream(number, isDecoded = true)
        true
    } catch (_: PdfObjectSource.BrokenObjectException) {
        false
    }

    private companion object {
        val LINE_END = byteArrayOf('\n'.code.toByte())
    }
}
