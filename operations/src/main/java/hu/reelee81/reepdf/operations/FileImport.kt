package hu.reelee81.reepdf.operations

import hu.reelee81.reepdf.core.IncomingFileKind
import hu.reelee81.reepdf.core.MainFailure
import hu.reelee81.reepdf.pdf.PdfImportOperation
import hu.reelee81.reepdf.pdf.PdfPasswordProbe
import hu.reelee81.reepdf.viewer.MainScreenMessage
import hu.reelee81.reepdf.viewer.MainStarter
import hu.reelee81.reepdf.viewer.MainWork
import java.io.FileOutputStream
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

class FileImport(
    private val host: OperationHost,
    private val platform: OperationPlatform,
    private val native: NativePdf,
    private val tell: (MainScreenMessage) -> Unit,
    private val start: (List<PdfImportOperation.Source>) -> Boolean
) {
    private val folder = host.folder

    suspend fun read(work: MainWork, files: List<ExternalFile>, detectImages: Boolean) {
        val sources = ArrayList<PdfImportOperation.Source>()
        var handedOver = false
        try {
            withContext(Dispatchers.IO) {
                for (file in files) {
                    ensureActive()
                    prepareImport(file, detectImages, work)?.let { sources += it }
                }
            }
            if (sources.isEmpty()) return
            work.awaitStart(MainStarter.INCOMING)
            work.proceed { handedOver = start(sources) }
        } finally {
            if (handedOver) {
                host.cleaner.afterEarlier { for (source in sources) folder.releaseIncoming(source.file) }
            } else if (sources.isNotEmpty()) {
                withContext(NonCancellable + Dispatchers.IO) {
                    for (source in sources) folder.discardIncoming(source.file)
                }
            }
        }
    }

    private suspend fun prepareImport(file: ExternalFile, detectImages: Boolean, work: MainWork): PdfImportOperation.Source? {
        val fileName = file.name()
        val tempSrc = folder.newIncoming()
        try {
            val isImage = detectImages && IncomingFileKind.isSupportedImage(file.type(), fileName)

            val context = currentCoroutineContext()
            file.open()?.use { inputStream ->
                FileOutputStream(tempSrc).use { outputStream ->
                    val buffer = ByteArray(COPY_BLOCK)
                    var bytesRead: Int
                    while (inputStream.read(buffer).also { bytesRead = it } > 0) {
                        context.ensureActive()
                        outputStream.write(buffer, 0, bytesRead)
                    }
                }
            } ?: throw IOException(platform.text(OperationText.INPUT_MISSING))
            context.ensureActive()

            if (isImage) return PdfImportOperation.Source(tempSrc, null, null, isImage = true, name = fileName)

            var typed: String? = null
            var attempt = 0
            var openFailure: Exception? = null
            var pages: Int
            var password: ByteArray?

            while (true) {
                val probe = errorsAsFailures({ platform.text(OperationText.OUT_OF_MEMORY) }) {
                    if (native.importsAlone) PdfPasswordProbe.of(tempSrc, typed, context::ensureActive)
                    else PdfImportOperation.probe(tempSrc, typed, context::ensureActive, native.rejectsPassword)
                }
                pages = probe.pages
                password = probe.password
                if (probe.noPages) openFailure = IOException(platform.text(OperationText.NO_PAGES))
                probe.failure?.let { openFailure = it }

                if (probe.canOpen) break

                val entered: String? = withContext(host.main) {
                    work.askInputPassword(fileName, wrong = attempt > 0)
                }

                if (entered == null) {
                    folder.discardIncoming(tempSrc)
                    return null
                }

                typed = entered
                attempt++
            }

            return PdfImportOperation.Source(tempSrc, password, openFailure, name = fileName, pages = pages)
        } catch (e: CancellationException) {
            folder.discardIncoming(tempSrc)
            throw e
        } catch (e: Exception) {
            folder.discardIncoming(tempSrc)
            withContext(host.main) { tell(MainScreenMessage.OperationFailed(MainFailure.IMPORT, e.message)) }
            return null
        }
    }
}
