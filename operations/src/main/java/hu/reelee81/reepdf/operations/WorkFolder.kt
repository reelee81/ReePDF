package hu.reelee81.reepdf.operations

import hu.reelee81.reepdf.core.PageArraysFile
import hu.reelee81.reepdf.core.WorkFileBackup
import hu.reelee81.reepdf.pdf.PdfLayoutChangeOperation
import java.io.File

class WorkFolder(private val root: File, val cache: (() -> File)? = null, private val created: () -> File = { root.apply { mkdirs() } }) {
    val source = File(root, SOURCE)
    val nup = File(root, NUP)
    val output = File(root, OUTPUT)
    val pages = PageArraysFile(root)
    val backup = WorkFileBackup(root, SOURCE, NUP, SOURCE_COPY, NUP_COPY, pages, isPending = ::isEdited) { isIncoming(it) || isOutput(it) }
    val files = PdfLayoutChangeOperation.Files(root, source, nup, backup, pages)

    private val incoming = HashSet<String>()
    private var incomingSequence = 0L
    private val timeStamp = System.currentTimeMillis()

    fun create(): File = created()

    fun isRoot(file: File): Boolean = file.name == root.name

    fun isIncoming(file: File): Boolean = synchronized(incoming) { file.name in incoming }

    fun isWork(file: File): Boolean = file.name in WORK || isIncoming(file)

    fun isOutput(file: File): Boolean = file.name == OUTPUT

    private fun isEdited(file: File): Boolean = file.name.startsWith(EDITED)

    fun newIncoming(): File = synchronized(incoming) {
        incomingSequence++
        File(create(), "${timeStamp}_in_$incomingSequence").also { incoming += it.name }
    }

    fun releaseIncoming(file: File) {
        synchronized(incoming) { incoming -= file.name }
    }

    fun discardIncoming(file: File) {
        runCatching { file.delete() }
        releaseIncoming(file)
    }

    fun newImagePdf(): File = File(create(), "${timeStamp}_from_image_${System.currentTimeMillis()}.pdf")

    fun newEdited(): File = File(create(), "$EDITED${System.currentTimeMillis()}.pdf")

    companion object {
        private const val SOURCE = "source_temp"
        private const val NUP = "nup_temp.pdf"
        private const val SOURCE_COPY = "source_temp_copy"
        private const val NUP_COPY = "nup_temp_copy.pdf"
        private const val EDITED = "edited_"
        private val WORK = setOf(SOURCE, NUP, PageArraysFile.NAME, PageArraysFile.PREPARED_NAME)

        const val OUTPUT = "output"
        val CANCEL_COPIES = listOf(SOURCE_COPY, NUP_COPY, PageArraysFile.COPY_NAME)
    }
}
