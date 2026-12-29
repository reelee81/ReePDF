package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.OutputFileName
import hu.reelee81.reepdf.core.PdfOperationResult
import hu.reelee81.reepdf.core.ProgressTicker
import hu.reelee81.reepdf.core.WorkFiles
import java.io.File
import java.io.IOException
import kotlin.io.path.createTempDirectory
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

class PdfOutputOperation(
    private val files: Files,
    private val input: Input,
    private val progress: PdfLayoutChangeOperation.Progress
) {
    class Files(val dir: File, val nup: File)

    class Messages(val layoutMissing: String, val renameFailed: String)

    class Input(
        val baseName: String,
        val password: ByteArray?,
        val packed: Boolean,
        val producer: String,
        val messages: Messages,
        val direct: Boolean = false
    )

    class Result(val file: File, val name: String = file.name) : PdfOperationResult

    @Volatile private var folder: File? = null

    suspend fun execute(report: (Int?) -> Unit): Result = withContext(Dispatchers.IO) {
        val tracker = ProgressTracker(progress.clock)
        tracker.reset()
        val job = coroutineContext[Job]

        ProgressTicker.run(
            tick = progress.tickMs.milliseconds,
            percent = { progress.percentOf(tracker) },
            report = report,
            onCancel = tracker::cancel
        ) {
            if (!files.nup.exists()) throw IllegalStateException(input.messages.layoutMissing)

            if (input.direct) return@run Result(files.nup, outputName())

            val named = if (input.packed || input.password != null) {
                packNamed(input.password, tracker::stage) { job?.ensureActive() }
            } else {
                copyNamed { job?.ensureActive() }
            }

            Result(named)
        }
    }

    suspend fun discard() {
        val own = folder ?: return
        withContext(Dispatchers.IO) { own.deleteRecursively() }
    }

    private fun outputName(): String = "${OutputFileName.sanitizeBase(input.baseName)}.pdf"

    private fun namedTarget(): File {
        files.dir.deleteRecursively()
        files.dir.mkdirs()

        val own = createTempDirectory(files.dir.toPath()).toFile()
        folder = own
        return File(own, outputName())
    }

    private fun copyNamed(ensureActive: () -> Unit): File {
        val out = namedTarget()
        WorkFiles.copy(files.nup, out, ensureActive)
        return out
    }

    private fun packNamed(password: ByteArray?, stage: (Long) -> PdfProgress, ensureActive: () -> Unit): File {
        val out = namedTarget()
        val work = File(out.parentFile, PACK_WORK_NAME)

        try {
            PdfObjectSource.open(files.nup).use { source ->
                PdfDocumentWriter(work, packed = true, password, input.producer).use { target ->
                    val progress = stage(source.pages.size.toLong())
                    val copier = PdfPageCopier(source, target, sharing = null, ensureActive)
                    for (page in source.pages.indices) {
                        copier.copyPage(page)
                        progress.advance(1)
                    }
                    copier.finish()
                    target.finish()
                    progress.idle()
                }
            }
        } catch (e: Throwable) {
            runCatching { work.delete() }
            throw e
        }

        if (!work.renameTo(out)) {
            runCatching { work.delete() }
            throw IOException(input.messages.renameFailed)
        }
        return out
    }

    private companion object {
        const val PACK_WORK_NAME = "output_pack.work"
    }
}
