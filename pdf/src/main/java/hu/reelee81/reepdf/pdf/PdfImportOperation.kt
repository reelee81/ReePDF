package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.exceptions.BadPasswordException
import hu.reelee81.reepdf.core.NupConfig
import hu.reelee81.reepdf.core.PageArrays
import hu.reelee81.reepdf.core.PageGroups
import hu.reelee81.reepdf.core.PdfCropRect
import hu.reelee81.reepdf.core.ProgressMath
import hu.reelee81.reepdf.core.ProgressTicker
import hu.reelee81.reepdf.core.SourcePageArrays
import hu.reelee81.reepdf.core.SourcePartPlan
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlin.math.min
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

class PdfImportOperation(
    private val files: PdfLayoutChangeOperation.Files,
    private val input: Input,
    private val progress: PdfLayoutChangeOperation.Progress,
    private val imageToPdf: (image: File, ensureActive: () -> Unit) -> File,
    private val repair: Repair = Repair(PdfMuPdfRepair::withRepairedParts),
    private val noPages: String? = null,
    private val warn: (message: String, error: Throwable) -> Unit = { _, _ -> }
) {
    class Source(
        val file: File,
        val password: ByteArray?,
        val openFailure: Exception?,
        val isImage: Boolean = false,
        val name: String = file.name,
        val pages: Int = 0
    )

    class Input(
        val sources: List<Source>,
        val oldPerGroup: Int,
        val config: NupConfig,
        val crops: Map<Int, PdfCropRect>,
        val rotation: IntArray,
        val position: IntArray,
        val defaultPosition: Int,
        val batchSize: Int,
        val selected: List<Int>
    )

    fun interface Repair {
        fun withRepairedParts(
            input: File,
            password: ByteArray?,
            workDir: File,
            batchSize: Int,
            ensureActive: () -> Unit,
            block: (List<File>) -> Unit
        ): PdfMuPdfRepair.Repaired?
    }

    class Probe(val canOpen: Boolean, val noPages: Boolean, val failure: Exception?, val pages: Int = 0, val password: ByteArray? = null)

    private class Loss {
        var skippedPages = 0
        var missingContent = false
        var earlierRevision = false

        fun warningFor(name: String): PdfImportWarning? =
            if (skippedPages > 0 || missingContent || earlierRevision) {
                PdfImportWarning(name, skippedPages, missingContent, earlierRevision)
            } else null
    }

    private class OwnRotations(val first: Int, val quarterTurns: IntArray)

    @Volatile private var backedUp = false

    suspend fun execute(report: (Int?) -> Unit): PdfLayoutChangeOperation.Result = withContext(Dispatchers.IO) {
        val tracker = ProgressTracker(progress.clock)
        tracker.reset()
        val job = coroutineContext[Job]
        val ensureActive = { job?.ensureActive(); Unit }

        try {
            ProgressTicker.run(
                tick = progress.tickMs.milliseconds,
                percent = { progress.percentOf(tracker) },
                report = report,
                onCancel = tracker::cancel
            ) {
                val oldTotal = sourcePageCount()
                val selectedPages: Set<Int> = if (input.selected.isNotEmpty() && oldTotal > 0) {
                    PageGroups.sourcePagesOfGroups(input.selected, input.oldPerGroup, oldTotal)
                } else emptySet()

                files.begin(ensureActive)
                backedUp = true

                try {
                    var rotation = input.rotation
                    var position = input.position
                    val warnings = ArrayList<PdfImportWarning>()
                    val ownRotations = ArrayList<OwnRotations>()
                    val knownPages = input.sources.map { if (it.isImage) 1 else it.pages }
                    val adding = noPages?.let { PdfImportParts(files, it, tracker, ensureActive) }
                    fun add(pdf: File, password: ByteArray?, laterPages: Int, loss: Loss): Boolean {
                        val added = adding?.add(pdf, password, laterPages) ?: return false
                        loss.skippedPages = added.lostPages
                        loss.earlierRevision = added.isEarlier
                        return ownRotations.add(OwnRotations(added.first, added.quarterTurns))
                    }
                    for ((index, source) in input.sources.withIndex()) {
                        val loss = Loss()
                        val laterPages = knownPages.drop(index + 1).sum()
                        if (source.isImage) {
                            val imagePdf = imageToPdf(source.file, ensureActive)
                            try {
                                if (!add(imagePdf, null, laterPages, loss)) append(listOf(imagePdf), null, laterPages, tracker, loss, ownRotations)
                            } finally {
                                runCatching { imagePdf.delete() }
                            }
                        } else if (!add(source.file, source.password, laterPages, loss)) {
                            appendOrRepair(source, laterPages, tracker, ensureActive, loss, ownRotations)
                        }
                        loss.warningFor(source.name)?.let(warnings::add)
                        runCatching { source.file.delete() }

                        val grownTotal = adding?.parts?.total ?: sourcePageCount()
                        rotation = SourcePageArrays.rotationsGrown(rotation, grownTotal)
                        position = SourcePageArrays.positionsSized(position, grownTotal, input.defaultPosition)
                    }

                    val source = adding?.parts ?: PdfSourceParts.open(files.sourceDir)
                    val total = source.total
                    rotation = SourcePageArrays.rotationsSized(rotation, total)
                    for (own in ownRotations) rotation = SourcePageArrays.withOwnRotations(rotation, own.first, own.quarterTurns)
                    position = SourcePageArrays.positionsSized(position, total, input.defaultPosition)

                    val work = File(files.workDir, "${files.nup.name}.part")
                    if (work.exists()) work.delete()
                    val pageSizes = PdfNupBuilder.build(
                        source = source,
                        outFile = work,
                        config = input.config,
                        rotation = rotation,
                        position = position,
                        crop = input.crops,
                        progressStage = tracker::stage,
                        warn = warn
                    )

                    val per = max(1, min(100, input.config.rows)) * max(1, min(100, input.config.cols))
                    val selected = if (selectedPages.isNotEmpty()) {
                        PageGroups.groupsOfSourcePages(selectedPages, per).toList()
                    } else emptyList()
                    files.complete(work, PageArrays(rotation, position, input.crops), selected, input.config, input.defaultPosition)

                    PdfLayoutChangeOperation.Result(
                        input.crops, rotation, position, input.defaultPosition, input.config,
                        selected, tracker.snapshot(), pageSizes, importWarnings = warnings
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    runCatching { files.backup.restore() }.exceptionOrNull()?.let(e::addSuppressed)
                    backedUp = false
                    throw e
                }
            }
        } finally {
            for (source in input.sources) runCatching { source.file.delete() }
        }
    }

    private fun appendOrRepair(
        source: Source,
        laterPages: Int,
        tracker: ProgressTracker,
        ensureActive: () -> Unit,
        loss: Loss,
        ownRotations: MutableList<OwnRotations>
    ) {
        val doneBefore = tracker.doneUnits()
        val failure = source.openFailure ?: try {
            PdfIo.failingOnDeepNesting { append(listOf(source.file), source.password, laterPages, tracker, loss, ownRotations) }
            return
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            tracker.resetDoneUnits(doneBefore)
            e
        }
        loss.missingContent = false

        ensureActive()
        val repaired = repair.withRepairedParts(
            input = source.file,
            password = source.password,
            workDir = files.workDir,
            batchSize = input.batchSize,
            ensureActive = ensureActive
        ) { parts -> append(parts, null, laterPages, tracker, loss, ownRotations) }
        if (repaired != null) {
            loss.skippedPages = repaired.skippedPages
            if (repaired.annotationsLost) loss.missingContent = true
            return
        }

        ensureActive()
        val recovered = PdfRevisionRecovery.withEarlierRevision(
            input = source.file,
            workDir = files.workDir,
            ensureActive = ensureActive,
            isUsable = { revision ->
                try {
                    PdfIo.failingOnDeepNesting { PdfIo.document(revision.absolutePath, source.password).use { it.numberOfPages > 0 } }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
            }
        ) { revision -> append(listOf(revision), source.password, laterPages, tracker, loss, ownRotations) }
        if (!recovered) throw failure
        loss.earlierRevision = true
    }

    private fun append(
        srcPdfs: List<File>,
        password: ByteArray?,
        laterPages: Int,
        tracker: ProgressTracker,
        loss: Loss,
        ownRotations: MutableList<OwnRotations>
    ) {
        val source = if (PdfSourceParts.exists(files.sourceDir)) PdfSourceParts.open(files.sourceDir) else PdfSourceParts.empty(files.sourceDir)
        val pages = srcPdfs.map { file -> PdfIo.document(file.absolutePath, password).use { it.numberOfPages } }
        val pieces = pages.mapIndexedNotNull { index, count -> if (count > 0) SourcePartPlan.Piece.Incoming(index, 0, count - 1) else null }
        val plan = SourcePartPlan.append(source.layout, pieces)
        val stage = tracker.stage(ProgressMath.importUnits(plan.writtenPages, laterPages, source.total + pages.sum()))
        val firstPages = pages.runningFold(0, Int::plus)
        var turned: IntArray? = null

        source.write(
            plan,
            input.batchSize,
            stage,
            PdfSourceParts.Inputs(
                incoming = srcPdfs.mapIndexed { index, file ->
                    PdfSourceParts.Incoming(
                        file,
                        password,
                        onMissingAppearance = { loss.missingContent = true },
                        onOwnRotation = { page, quarterTurns ->
                            val collected = turned ?: IntArray(pages.sum()).also { turned = it }
                            collected[firstPages[index] + page] = quarterTurns
                        }
                    )
                },
                copierDir = files.workDir
            )
        )
        turned?.let { ownRotations += OwnRotations(source.total, it) }
    }

    suspend fun restoreIfBackedUp() {
        if (!backedUp) return
        withContext(Dispatchers.IO) {
            files.backup.restore()
        }
    }

    private fun sourcePageCount(): Int {
        if (!PdfSourceParts.exists(files.sourceDir)) return 0
        return try { PdfSourceParts.open(files.sourceDir).total } catch (_: Exception) { 0 }
    }

    companion object {
        fun probe(
            file: File,
            typed: String?,
            ensureActive: () -> Unit,
            rejectsPassword: (File, ByteArray?) -> Boolean = PdfMuPdfRepair::rejectsPassword
        ): Probe {
            val candidates = typed?.let(PdfPasswords::inputCandidates) ?: listOf(null)
            return candidates.asSequence().map { attempt(file, it, ensureActive, rejectsPassword) }.firstOrNull { it.canOpen }
                ?: Probe(canOpen = false, noPages = false, failure = null)
        }

        private fun attempt(
            file: File,
            password: ByteArray?,
            ensureActive: () -> Unit,
            rejectsPassword: (File, ByteArray?) -> Boolean
        ): Probe = try {
            ensureActive()
            val (encrypted, pageCount) = PdfIo.failingOnDeepNesting {
                PdfIo.document(file.absolutePath, password).use { it.reader.isEncrypted to it.numberOfPages }
            }
            if (encrypted) ensureActive()
            Probe(
                canOpen = !encrypted || !rejectsPassword(file, password),
                noPages = pageCount == 0,
                failure = null,
                pages = pageCount,
                password = password
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isBadPassword(e)) {
                Probe(canOpen = false, noPages = false, failure = null)
            } else {
                Probe(canOpen = true, noPages = false, failure = e, password = password)
            }
        }

        private fun isBadPassword(t: Throwable): Boolean {
            if (t is BadPasswordException) return true
            val msg = t.message?.lowercase().orEmpty()
            return msg.contains("bad user password") || msg.contains("bad password")
        }
    }
}
