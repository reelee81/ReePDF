package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.ProgressMath
import hu.reelee81.reepdf.core.SourcePartPlan
import java.io.File
import java.io.IOException

internal class PdfImportParts(
    private val files: PdfLayoutChangeOperation.Files,
    private val noPages: String,
    private val tracker: ProgressTracker,
    private val ensureActive: () -> Unit
) {
    class Added(val first: Int, val quarterTurns: IntArray, val lostPages: Int, val isEarlier: Boolean)

    var parts = if (PdfSourceParts.exists(files.sourceDir)) PdfSourceParts.open(files.sourceDir) else PdfSourceParts.empty(files.sourceDir)
        private set

    fun add(file: File, password: ByteArray?, laterPages: Int): Added {
        val wholeSave = PdfRevisionRecovery.lastWholeSaveBeforeACut(file, ensureActive)
        if (wholeSave != null) addEarlier(file, password, laterPages, listOf(wholeSave))?.let { return it }
        val incoming = try {
            PdfImportSource.open(file, password, noPages)
        } catch (e: IOException) {
            return addEarlier(file, password, laterPages) ?: throw e
        }
        return incoming.use { add(it, laterPages, isEarlier = false) }
    }

    private fun addEarlier(
        file: File, password: ByteArray?, laterPages: Int, ends: List<Long> = PdfRevisionRecovery.earlierEnds(file, ensureActive)
    ): Added? {
        var added: Added? = null
        PdfRevisionRecovery.withEarlierRevision(file, files.workDir, ensureActive, isUsable = { isUsable(it, password) }, ends) { revision ->
            added = PdfImportSource.open(revision, password, noPages).use { add(it, laterPages, isEarlier = true) }
        }
        return added
    }

    private fun isUsable(revision: File, password: ByteArray?): Boolean = try {
        PdfImportSource.open(revision, password, noPages).close()
        true
    } catch (_: IOException) {
        false
    }

    private fun add(incoming: PdfImportSource, laterPages: Int, isEarlier: Boolean): Added {
        val first = parts.total
        val plan = SourcePartPlan.append(parts.layout, listOf(SourcePartPlan.Piece.Incoming(0, 0, incoming.pages - 1)))
        parts = parts.add(plan, incoming, tracker.stage(ProgressMath.importUnits(plan.writtenPages, laterPages, first + incoming.pages)))
        return Added(first, incoming.quarterTurns, incoming.lostPages, isEarlier)
    }
}
