package hu.reelee81.reepdf.operations

import hu.reelee81.reepdf.core.ChosenFile
import hu.reelee81.reepdf.core.ChosenSettings
import hu.reelee81.reepdf.core.ChosenSignature
import hu.reelee81.reepdf.core.IncomingChoice
import hu.reelee81.reepdf.core.IncomingFile
import hu.reelee81.reepdf.core.IncomingFileKind
import hu.reelee81.reepdf.core.IncomingFiles
import hu.reelee81.reepdf.core.MainFailure
import hu.reelee81.reepdf.core.NupConfig
import hu.reelee81.reepdf.core.OutputFileName
import hu.reelee81.reepdf.core.PageArrays
import hu.reelee81.reepdf.core.PageBatch
import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.core.PdfOperationResult
import hu.reelee81.reepdf.core.ProgressMath
import hu.reelee81.reepdf.core.SavedPages
import hu.reelee81.reepdf.core.SharedFiles
import hu.reelee81.reepdf.core.SignatureGeometry.refPxForSignatureDpi
import hu.reelee81.reepdf.pdf.PdfImportOperation
import hu.reelee81.reepdf.pdf.PdfLayoutChangeOperation
import hu.reelee81.reepdf.pdf.PdfOutputOperation
import hu.reelee81.reepdf.pdf.PdfPasswords
import hu.reelee81.reepdf.pdf.PdfSignOperation
import hu.reelee81.reepdf.pdf.PdfViewerEditOperation
import hu.reelee81.reepdf.pdf.ProgressTracker
import hu.reelee81.reepdf.pdf.SignedPageRenderer
import hu.reelee81.reepdf.viewer.MainApplied
import hu.reelee81.reepdf.viewer.MainArraysRead
import hu.reelee81.reepdf.viewer.MainChange
import hu.reelee81.reepdf.viewer.MainImageSize
import hu.reelee81.reepdf.viewer.MainImportWarning
import hu.reelee81.reepdf.viewer.MainListActions
import hu.reelee81.reepdf.viewer.MainListCells
import hu.reelee81.reepdf.viewer.MainOperationCommon
import hu.reelee81.reepdf.viewer.MainPanelActions
import hu.reelee81.reepdf.viewer.MainProgressReading
import hu.reelee81.reepdf.viewer.MainReload
import hu.reelee81.reepdf.viewer.MainScreenCommon
import hu.reelee81.reepdf.viewer.MainScreenMessage
import hu.reelee81.reepdf.viewer.MainScreenState
import hu.reelee81.reepdf.viewer.MainSignRequest
import hu.reelee81.reepdf.viewer.MainSignatureCommon
import hu.reelee81.reepdf.viewer.MainSignatureFile
import hu.reelee81.reepdf.viewer.MainStart
import hu.reelee81.reepdf.viewer.MainStarter
import hu.reelee81.reepdf.viewer.MainStartupCommon
import hu.reelee81.reepdf.viewer.MainViewerRequest
import hu.reelee81.reepdf.viewer.MainWork
import hu.reelee81.reepdf.viewer.MainWorkKind
import hu.reelee81.reepdf.viewer.MainWorkspaceRead
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

class ScreenOperations(
    private val host: OperationHost,
    private val platform: OperationPlatform,
    signaturesDir: File,
    private val tell: (MainScreenMessage) -> Unit,
    private val native: NativePdf = NativePdf(),
    private val brain: () -> MainScreenState
) : MainOperationCommon, MainStartupCommon, MainSignatureCommon, MainScreenCommon, MainPanelActions, MainListActions {
    internal val progressTracker = ProgressTracker(host.clock)

    private val folder = host.folder
    private val signatureFiles = SignatureFiles(signaturesDir, folder, native.imageSize)
    private val listReader = ListReader(host, progressTracker::stage)
    private val fileImport = FileImport(host, platform, native, tell, ::startImport)

    private val screen: MainScreenState
        get() = brain()

    override val hasWorkFile: Boolean
        get() = host.workspace.nup

    override val hasSourceParts: Boolean
        get() = host.workspace.parts

    override fun launchChange(start: MainStart): Long? = startLayoutChange(start)

    override fun changeOf(result: PdfOperationResult?): MainApplied? =
        (result as? PdfLayoutChangeOperation.Result)?.let {
            MainApplied(PageArrays(it.rotation, it.position, it.crops), it.defaultPosition, it.config, it.selected, it.cleared, it.pageSizes)
        }

    override fun resetProgress() = progressTracker.reset()

    override fun readProgress(): MainProgressReading {
        val now = host.clock()
        return MainProgressReading(now, progressTracker.startedAt) { progressTracker.percent(now, OperationHost.PROGRESS_IDLE_MS) }
    }

    override fun acceptProgress() {
        progressTracker.accepting = true
    }

    override fun cancelProgress() = progressTracker.cancel()

    override fun continueProgress(result: PdfOperationResult?) {
        (result as? PdfLayoutChangeOperation.Result)?.let { progressTracker.continueFrom(it.progress) }
    }

    override suspend fun readCells(reload: MainReload, per: Int, layout: NupConfig): MainListCells = listReader.read(per, layout, reload.pageSizes)

    override fun dropCancelCopies() = host.dropCancelCopies()

    override fun clearWorkspace() = host.clearWorkspace()

    override fun clearAll() = host.clearAll()

    override fun cleanupOutput() = host.cleanUpOutput()

    override fun cleanupLeftovers() = host.cleanUpLeftovers()

    override suspend fun readArrays(): MainArraysRead {
        val pages = folder.pages
        val nup = folder.nup
        val (arrays, workspaceLeft) = withContext(Dispatchers.IO) { pages.read(nup) to nup.exists() }
        return MainArraysRead(arrays, workspaceLeft)
    }

    override fun showImportWarnings(result: PdfOperationResult?) {
        val warnings = (result as? PdfLayoutChangeOperation.Result)?.importWarnings.orEmpty()
        screen.dialogs.showImportWarnings(warnings.map { MainImportWarning(it.name, it.skippedPages, it.missingContent, it.earlierRevision) })
    }

    override fun deliver(kind: PdfOperationKind?, result: PdfOperationResult?) {
        if (result is OpenResult) {
            screen.own.openViewer(MainViewerRequest(result.file.absolutePath, result.name, result.pageIndex))
            return
        }

        val file = (result as? PdfOutputOperation.Result)?.file ?: return

        when (kind) {
            PdfOperationKind.PRINT -> printExported(file)
            PdfOperationKind.SEND -> shareExported(file)
            PdfOperationKind.SAVE_EXPORT -> askSaveLocation(file)
            else -> Unit
        }
    }

    override fun observe() = screen.whileShown { host.runner.state.collect(screen.operations::onState) }

    override suspend fun readFiles(work: MainWork, files: IncomingFiles) = when (files) {
        is SharedFiles -> readSharedFiles(work, files)
        is ChosenFile -> fileImport.read(work, listOf(platform.external(files.address)), detectImages = true)
        is ChosenSignature -> addSignature(work, files)
        is ChosenSettings -> useSettings(work, files)
    }

    override suspend fun readSavedPages(): SavedPages? {
        host.awaitRecovery()
        val workspace = host.workspace
        val workspaceRead = workspace.mark()
        val (pages, found) = withContext(Dispatchers.IO) { folder.pages.readSaved(folder.nup) to host.workspaceFiles() }
        workspace.confirm(workspaceRead, found)
        return pages.takeIf { workspace.nup && workspace.parts }
    }

    override suspend fun readWorkspace(): MainWorkspaceRead {
        val workspace = host.workspace
        val read = workspace.mark()
        val found = host.workspaceFiles()
        return MainWorkspaceRead(found.nup, found.parts, workspace.isCurrent(read))
    }

    override fun editedInViewer(path: String) = handleEditedPdfFromViewer(File(path))

    override fun abandonWorkspace(ready: suspend () -> Boolean) = host.clearAll(ready)

    override suspend fun signatures(): List<MainSignatureFile> = signatureFiles.list()

    override suspend fun size(path: String): MainImageSize = signatureFiles.size(path)

    override suspend fun delete(path: String): Boolean = signatureFiles.delete(path)

    override fun sign(request: MainSignRequest) = signSelectedPagesOnSourceTemp(request)

    override fun open(slot: Int) = openNupPdf(screen.list.group(slot))

    override fun crop(slot: Int) = screen.own.openCropper(slot)

    override fun print() = startOutput(PdfOperationKind.PRINT, password = null)

    override fun save() = startOutputAsked(PdfOperationKind.SAVE_EXPORT)

    override fun share() = startOutputAsked(PdfOperationKind.SEND)

    fun fileChosen(address: String) = screen.works.receive(ChosenFile(address))

    fun signatureChosen(address: String) = screen.works.receive(ChosenSignature(address, again = false))

    fun settingsTargetChosen(address: String) = screen.works.receive(ChosenSettings(address, saves = true))

    fun settingsFileChosen(address: String) = screen.works.receive(ChosenSettings(address, saves = false))

    fun saveTargetChosen(address: String?) {
        if (address != null) {
            screen.operations.startWhenFree(MainStarter.RESULT) { startSaveWrite(platform.external(address)) }
        } else {
            screen.operations.saveTargetCancelled()
        }
    }

    private suspend fun readSharedFiles(work: MainWork, files: SharedFiles) {
        when (val choice = withContext(Dispatchers.IO) { IncomingFileKind.choose(files.addresses.map(::describe), files.single) }) {
            is IncomingChoice.Read -> {
                platform.awaitWindow()
                fileImport.read(work, choice.addresses.map(platform::external), choice.detectsImages)
            }
            IncomingChoice.UnsupportedImage -> tell(MainScreenMessage.UnsupportedImage)
            IncomingChoice.Ignored -> Unit
        }
    }

    private fun describe(address: String): IncomingFile {
        val file = platform.external(address)
        return IncomingFile(address, file.type(), try { file.name() } catch (_: Exception) { "" })
    }

    private suspend fun useSettings(work: MainWork, chosen: ChosenSettings) {
        val file = ExternalSettingsFile(platform.external(chosen.address), platform)
        if (chosen.saves) screen.settingsFile.save(work, file) else screen.settingsFile.load(work, file)
    }

    private suspend fun addSignature(work: MainWork, chosen: ChosenSignature) {
        try {
            signatureFiles.add(work, platform.external(chosen.address), chosen.again) { screen.signatures.reopen(work) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            tell(MainScreenMessage.SignatureCopyFailed(e.message))
        }
    }

    private fun startImport(sources: List<PdfImportOperation.Source>): Boolean =
        screen.operations.start(PdfOperationKind.IMPORT, MainStarter.INCOMING) { start ->
            val images = ImagePages(
                folder,
                native.imageSize,
                ImagePages.Messages(
                    unreadable = platform.text(OperationText.IMAGE_UNREADABLE),
                    tooLarge = platform.text(OperationText.IMAGE_TOO_LARGE)
                )
            )
            val operation = PdfImportOperation(
                files = folder.files,
                input = PdfImportOperation.Input(
                    sources = sources,
                    oldPerGroup = start.per,
                    config = start.layout,
                    crops = start.arrays.crops,
                    rotation = start.arrays.rotation.copyOf(),
                    position = start.arrays.position.copyOf(),
                    defaultPosition = start.defaultPosition,
                    batchSize = PageBatch.PAGES,
                    selected = start.selected
                ),
                progress = host.progress(ProgressMath.THUMBNAIL_PHASE_START),
                imageToPdf = images::toPdf,
                repair = native.repair,
                noPages = if (native.importsAlone) platform.text(OperationText.NO_PAGES) else null,
                warn = host.warning(FIT_BOUNDS)
            )

            run(start, onCancelled = operation::restoreIfBackedUp, work = operation::execute)
        }

    private fun startLayoutChange(start: MainStart): Long? {
        val change = when (val change = start.change ?: return null) {
            is MainChange.Crop -> PdfLayoutChangeOperation.Change.Crop(change.group, change.crop, change.allPages)
            is MainChange.Rotate -> PdfLayoutChangeOperation.Change.Rotate(change.groups)
            is MainChange.Position -> PdfLayoutChangeOperation.Change.Position(change.groups, change.position)
            is MainChange.Rebuild -> PdfLayoutChangeOperation.Change.Rebuild(change.oldPer, resetPositions = change.resetPositions)
            is MainChange.DeleteGroups -> PdfLayoutChangeOperation.Change.DeleteGroups(change.groups)
            MainChange.AddEmptyPage -> PdfLayoutChangeOperation.Change.AddEmptyPage
            is MainChange.Reorder -> PdfLayoutChangeOperation.Change.Reorder(change.order)
        }

        val operation = PdfLayoutChangeOperation(
            files = folder.files,
            input = PdfLayoutChangeOperation.Input(
                change = change,
                perGroup = start.per,
                config = start.layout,
                crops = start.arrays.crops,
                rotation = start.arrays.rotation.copyOf(),
                position = start.arrays.position.copyOf(),
                defaultPosition = start.defaultPosition,
                batchSize = PageBatch.PAGES,
                selected = start.selected
            ),
            progress = host.progress(ProgressMath.THUMBNAIL_PHASE_START),
            warn = host.warning(FIT_BOUNDS)
        )

        return run(start, onCancelled = operation::restoreIfBackedUp, work = operation::execute)
    }

    private fun run(
        start: MainStart,
        onCancelled: suspend () -> Unit,
        work: suspend (report: (percent: Int?) -> Unit) -> PdfOperationResult?
    ): Long? {
        val outOfMemory = platform.text(OperationText.OUT_OF_MEMORY)
        return host.run(start.kind, start.message, onCancelled) { report -> errorsAsFailures({ outOfMemory }) { work(report) } }
    }

    private fun handleEditedPdfFromViewer(edited: File) {
        screen.operations.applyEdits(edited.path) { start ->
            val operation = PdfViewerEditOperation(
                files = folder.files,
                input = PdfViewerEditOperation.Input(
                    config = start.layout,
                    builtConfig = start.built,
                    crops = start.arrays.crops,
                    rotation = start.arrays.rotation.copyOf(),
                    position = start.arrays.position.copyOf(),
                    defaultPosition = start.defaultPosition,
                    batchSize = PageBatch.PAGES,
                    selected = start.selected
                ),
                progress = host.progress(ProgressMath.THUMBNAIL_PHASE_START),
                edited = edited,
                warn = host.warning(FIT_BOUNDS)
            )

            run(start, onCancelled = operation::restoreIfBackedUp, work = operation::execute)
        }
    }

    private fun openNupPdf(initialPageIndex: Int) {
        screen.operations.start(PdfOperationKind.OPEN, MainStarter.USER) { start ->
            val operation = outputOperation(password = null, packed = false, direct = true)
            run(
                start,
                onCancelled = operation::discard,
                work = { report ->
                    val opened = operation.execute(report)
                    OpenResult(opened.file, initialPageIndex, opened.name)
                }
            )
        }
    }

    private class OpenResult(val file: File, val pageIndex: Int, val name: String) : PdfOperationResult

    private fun outputOperation(password: ByteArray?, packed: Boolean, direct: Boolean = false): PdfOutputOperation =
        PdfOutputOperation(
            files = PdfOutputOperation.Files(folder.output, folder.nup),
            input = PdfOutputOperation.Input(
                baseName = buildOutputFileName().ifBlank { OutputFileName.defaultDate() },
                password = password,
                packed = packed,
                producer = platform.producer,
                messages = PdfOutputOperation.Messages(
                    layoutMissing = platform.text(OperationText.LAYOUT_MISSING),
                    renameFailed = platform.text(OperationText.RENAME_FAILED)
                ),
                direct = direct
            ),
            progress = host.progress()
        )

    private fun startOutput(kind: PdfOperationKind, password: ByteArray?) {
        screen.operations.start(kind, MainStarter.USER) { start ->
            host.outputStarted()
            val operation = outputOperation(password, packed = kind == PdfOperationKind.SAVE_EXPORT || kind == PdfOperationKind.SEND)
            run(start, onCancelled = operation::discard, work = operation::execute)
        }
    }

    private fun printExported(named: File) {
        host.cleanUpLeftovers()
        val done = host.outputRemoval()
        try {
            platform.print(named, done)
        } catch (e: Exception) {
            done()
            tell(MainScreenMessage.OperationFailed(MainFailure.GENERATE, e.message))
        }
    }

    private fun startOutputAsked(kind: PdfOperationKind) {
        if (!screen.fields.password) {
            startOutput(kind, password = null)
            return
        }

        screen.works.start(MainWorkKind.MOMENTARY) { work ->
            val password = work.askOutputPassword(PdfPasswords::outputAccepted)?.let(PdfPasswords::outputBytes) ?: return@start
            work.awaitStart(MainStarter.USER)
            work.proceed { startOutput(kind, password) }
        }
    }

    private fun askSaveLocation(named: File) {
        screen.operations.saveTargetAsked(named.absolutePath, named.name)
        try {
            platform.askSaveLocation(named.name)
        } catch (e: Exception) {
            screen.operations.saveTargetCancelled()
            tell(MainScreenMessage.OperationFailed(MainFailure.GENERATE, e.message))
        }
    }

    private fun startSaveWrite(target: ExternalFile) {
        val source = screen.operations.pendingSavePath?.takeIf { it.isNotEmpty() }?.let(::File)
        val notFound = platform.text(OperationText.LAYOUT_MISSING)
        val streamNull = platform.text(OperationText.OUTPUT_MISSING)
        val discardTarget: suspend () -> Unit = {
            withContext(Dispatchers.IO) { runCatching { target.delete() } }
        }

        screen.operations.start(PdfOperationKind.SAVE_WRITE, MainStarter.RESULT) { start ->
            run(start, onCancelled = discardTarget) {
                withContext(Dispatchers.IO) {
                    try {
                        if (source == null || !source.exists()) throw IllegalStateException(notFound)

                        target.openEmptied()?.use { out ->
                            FileInputStream(source).use { inp ->
                                val buffer = ByteArray(16 * 1024)
                                var read: Int
                                while (inp.read(buffer).also { read = it } > 0) {
                                    ensureActive()
                                    out.write(buffer, 0, read)
                                }
                                out.flush()
                            }
                        } ?: throw IOException(streamNull)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        discardTarget()
                        throw e
                    }
                    null
                }
            }
        }
    }

    private fun shareExported(named: File) {
        screen.works.start(MainWorkKind.MOMENTARY) {
            try {
                if (platform.share(named)) host.cleanUpLeftovers() else host.cleanUpOutput()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                tell(MainScreenMessage.OperationFailed(MainFailure.SHARE, e.message))
            }
        }
    }

    private fun buildOutputFileName(): String = OutputFileName.replaceTimeTokens(screen.fields.outputTemplate())

    private fun signSelectedPagesOnSourceTemp(request: MainSignRequest) {
        screen.operations.sign(request.starter) { start ->
            val operation = PdfSignOperation(
                files = folder.files,
                input = PdfSignOperation.Input(
                    signature = SignedPageRenderer.Signature(
                        file = File(request.path),
                        width = request.width,
                        height = request.height,
                        refPx = refPxForSignatureDpi(request.dpiIndex),
                        xMm = request.xMm,
                        yMm = request.yMm,
                        isLandscape = screen.fields.landscape,
                        scanEffect = request.scanEffect,
                        grayscale = request.grayscale
                    ),
                    highDpi = request.dpiIndex == 1,
                    nupIndices = start.groups,
                    perGroup = start.per,
                    config = start.layout,
                    crops = start.arrays.crops,
                    rotation = start.arrays.rotation.copyOf(),
                    position = start.arrays.position.copyOf(),
                    defaultPosition = start.defaultPosition,
                    batchSize = PageBatch.PAGES
                ),
                progress = host.progress(ProgressMath.THUMBNAIL_PHASE_START),
                renderer = native.signedPages(host.warning(SIGNED_PAGES)),
                warn = host.warning(FIT_BOUNDS)
            )

            run(start, onCancelled = operation::restoreIfBackedUp, work = operation::execute)
        }
    }

    private companion object {
        const val FIT_BOUNDS = "PdfMuPdfFitBounds"
        const val SIGNED_PAGES = "MainActivity"
    }
}
