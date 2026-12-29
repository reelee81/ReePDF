package hu.reelee81.reepdf.operations

import hu.reelee81.reepdf.core.MainOperations
import hu.reelee81.reepdf.core.PdfOperationKeepAlive
import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.core.PdfOperationResult
import hu.reelee81.reepdf.core.PdfOperationRunner
import hu.reelee81.reepdf.core.ProgressNotifyPacing
import hu.reelee81.reepdf.core.WorkFileCleaner
import hu.reelee81.reepdf.core.WorkspacePresence
import hu.reelee81.reepdf.pdf.PdfLayoutChangeOperation
import hu.reelee81.reepdf.pdf.PdfSourceParts
import hu.reelee81.reepdf.viewer.MainOperationBackup
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext

class OperationHost(
    val folder: WorkFolder,
    val main: CoroutineDispatcher,
    keepAlive: PdfOperationKeepAlive,
    val clock: () -> Long,
    private val warn: (source: String, message: String, error: Throwable) -> Unit
) {
    val runner = PdfOperationRunner(CoroutineScope(SupervisorJob() + main), keepAlive, firstId = System.currentTimeMillis())

    val cleaner = WorkFileCleaner(CoroutineScope(SupervisorJob() + Dispatchers.IO))

    val stateBackup = MainOperationBackup()

    val workspace = WorkspacePresence()

    private val recovered = CompletableDeferred<Unit>()

    private var outputs = 0

    init {
        cleaner.afterEarlier {
            try {
                folder.backup.recover()
            } finally {
                recovered.complete(Unit)
            }
        }
    }

    suspend fun awaitRecovery() = recovered.await()

    fun clearAll(ready: suspend () -> Boolean = { true }) {
        workspace.cleared()
        cleaner.clear(folder::create, folder::isIncoming, {
            runCatching { folder.backup.forget() }
            ready().also { if (it) runCatching { folder.backup.recover() } }
        })
        folder.cache?.let { cleaner.clear(it, folder::isRoot) }
    }

    fun clearWorkspace() {
        workspace.cleared()
        cleaner.clear(folder::create, { folder.isIncoming(it) || folder.isOutput(it) })
    }

    fun cleanUpOutput() = cleaner.clear(folder::create, folder::isWork, { !runner.state.value.isBusy })

    fun cleanUpLeftovers() = cleaner.clear(folder::create, { folder.isWork(it) || folder.isOutput(it) }, { !runner.state.value.isBusy })

    fun outputStarted() {
        outputs++
    }

    fun outputRemoval(): () -> Unit {
        val current = outputs
        return { if (outputs == current) cleaner.delete(folder::create, listOf(WorkFolder.OUTPUT)) }
    }

    fun dropCancelCopies() = cleaner.delete(folder::create, WorkFolder.CANCEL_COPIES)

    suspend fun workspaceFiles(): WorkspacePresence.Files =
        withContext(Dispatchers.IO) { WorkspacePresence.Files(folder.nup.exists(), PdfSourceParts.exists(folder.source)) }

    fun progress(share: Int = 100): PdfLayoutChangeOperation.Progress =
        PdfLayoutChangeOperation.Progress(clock, ProgressNotifyPacing.TICK_MS, PROGRESS_IDLE_MS, share)

    fun warning(source: String): (message: String, error: Throwable) -> Unit = { message, error -> warn(source, message, error) }

    fun run(
        kind: PdfOperationKind,
        message: String,
        onCancelled: suspend () -> Unit,
        work: suspend (report: (percent: Int?) -> Unit) -> PdfOperationResult?
    ): Long? {
        val workspace = workspace.takeUnless { MainOperations.isOutput(kind) }
        var started: WorkspacePresence.Mark? = null
        suspend fun readWorkspace() {
            val mark = started ?: return
            workspace?.update(mark, workspaceFiles())
        }
        return runner.start(kind, message, onCancelled = {
            try {
                onCancelled()
            } finally {
                readWorkspace()
            }
        }) { report ->
            started = workspace?.operationStarted()
            OpenViewerDocuments.awaitClosing()
            cleaner.awaitIdle()
            withContext(Dispatchers.IO) { folder.create() }
            runner.state.value.request?.let { folder.files.operation = it.id }
            val result = try {
                work(report)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                readWorkspace()
                throw e
            }
            val mark = started
            val changed = result as? PdfLayoutChangeOperation.Result
            when {
                mark == null -> Unit
                changed == null -> readWorkspace()
                else -> workspace?.update(mark, if (changed.cleared) WorkspacePresence.Files.NONE else WorkspacePresence.Files.BOTH)
            }
            result
        }
    }

    companion object {
        internal const val PROGRESS_IDLE_MS = 5_000L
    }
}
