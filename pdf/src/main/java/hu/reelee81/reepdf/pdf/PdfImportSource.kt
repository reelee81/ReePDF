package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfArray
import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfIndirectReference
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfObject
import java.io.Closeable
import java.io.File
import java.io.IOException

internal class PdfImportSource private constructor(private val source: PdfObjectSource) : Closeable {
    private val objects = PdfSourceObjects(source, onBroken = {})
    private val changes = PdfSourceChanges(objects)
    private val modified by lazy(PdfTexts::now)
    private val turns = ArrayList<Int>()
    private var unreadable = 0

    val pages: Int get() = source.pages.size

    val quarterTurns: IntArray get() = turns.toIntArray()

    val lostPages: Int get() = if (unreadable == 0) 0 else maxOf(unreadable, declaredPages() - turns.size)

    fun copier(target: PdfDocumentWriter, sharing: PdfContentTable, ensureActive: () -> Unit) =
        PdfPageCopier(source, target, sharing, ensureActive, isSourceKept = true, changes, onBroken = {})

    fun copyPage(index: Int, copier: PdfPageCopier): Boolean {
        val taken = copier.takePage(index)
        if (taken == null) {
            unreadable++
            return false
        }
        val page = PdfImportedPage(taken, objects)
        val change = changes.ofPage(taken[PdfFormKeys.RESOURCES], { streamsOf(page.contents) }, copier)
        val contents = change.content?.let { listOf(copier.writeStream(PdfByteText().apply { add("<<") }, it)) } ?: copyContents(page.contents, copier)
        val entries = page.entries { modified }
        change.resources?.let { entries.put(PdfFormKeys.RESOURCES, it) }
        copier.writeTakenPage(entries, contents)
        turns += page.quarterTurns
        return true
    }

    override fun close() = source.close()

    private fun copyContents(contents: PdfObject?, copier: PdfPageCopier): List<Int> {
        if (contents is PdfIndirectReference) copier.copyStream(contents.objNumber).let { if (it > 0) return listOf(it) }
        val items = objects.value(contents) as? PdfArray ?: return emptyList()
        return items.filterIsInstance<PdfIndirectReference>().map { copier.copyStream(it.objNumber) }.filter { it > 0 }
    }

    private fun streamsOf(contents: PdfObject?): List<Int> =
        objects.stream(contents)?.let { listOf(it.number) } ?: (objects.value(contents) as? PdfArray)?.mapNotNull { objects.stream(it)?.number }.orEmpty()

    private fun declaredPages(): Int = objects.number((objects.catalogEntry(PAGES) as? PdfDictionary)?.get(COUNT))?.intValue() ?: 0

    companion object {
        private val PAGES = PdfName("Pages")
        private val COUNT = PdfName("Count")

        fun open(file: File, password: ByteArray?, noPages: String): PdfImportSource {
            val source = PdfObjectSource.open(file, password ?: ByteArray(0))
            try {
                val loaded = PdfObjectSource.Loaded()
                val isReadable = source.pages.indices.any { page ->
                    source.loadPage(page, loaded)
                    loaded.toObject() is PdfDictionary
                }
                if (!isReadable) throw IOException(noPages)
                return PdfImportSource(source)
            } catch (e: Throwable) {
                source.close()
                throw e
            }
        }
    }
}
