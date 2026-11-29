package hu.reelee81.reepdf.core

import java.io.File
import java.io.IOException

class WorkFileBackup(
    private val dir: File,
    sourceName: String,
    nupName: String,
    sourceCopyName: String,
    nupCopyName: String,
    private val pages: PageArraysFile? = null,
    private val isKept: (File) -> Boolean = { false }
) {
    private val source = File(dir, sourceName)
    private val nup = File(dir, nupName)
    private val sourceCopy = File(dir, sourceCopyName)
    private val nupCopy = File(dir, nupCopyName)

    fun backup(ensureActive: () -> Unit = {}) {
        pages?.settle(nup)
        discardCopies()
        try {
            if (source.exists()) copy(source, sourceCopy, ensureActive)
            if (nup.exists()) copy(nup, nupCopy, ensureActive)
            if (pages != null && pages.file.exists()) WorkFiles.copy(pages.file, pages.copy, ensureActive)
        } catch (e: Exception) {
            runCatching { discardCopies() }
            throw e
        }
    }

    fun restore(): Boolean = PageArraysFile.locked(::restoreFiles)

    private fun restoreFiles(): Boolean {
        val kept = setOfNotNull(sourceCopy, nupCopy, source, nup, pages?.file, pages?.copy)
        dir.listFiles()?.forEach { f ->
            if (f !in kept && !isKept(f)) {
                runCatching { f.delete() }
            }
        }

        if (pages != null && pages.copy.exists()) pages.copy.renameTo(pages.prepared)
        val sourceBack = putBack(sourceCopy, source)
        val nupBack = putBack(nupCopy, nup)
        if (pages != null) putBack(pages.prepared, pages.file)
        if (sourceBack == null || nupBack == null) {
            throw IOException("Could not restore ${if (sourceBack == null) source.name else nup.name}")
        }
        return nupBack
    }

    private fun putBack(copy: File, target: File): Boolean? {
        if (!copy.exists()) {
            runCatching { target.deleteRecursively() }
            return false
        }
        if (target.exists() && !target.deleteRecursively()) return null
        return if (copy.renameTo(target)) true else null
    }

    private fun discardCopies() {
        if (sourceCopy.exists() && !sourceCopy.deleteRecursively()) throw IOException("Could not delete ${sourceCopy.name}")
        if (nupCopy.exists() && !nupCopy.deleteRecursively()) throw IOException("Could not delete ${nupCopy.name}")
        if (pages != null && pages.copy.exists() && !pages.copy.delete()) throw IOException("Could not delete ${pages.copy.name}")
    }

    private fun copy(from: File, to: File, ensureActive: () -> Unit) {
        if (!from.isDirectory) {
            WorkFiles.copy(from, to, ensureActive)
            return
        }
        for (file in from.walkTopDown().onFail { _, error -> throw error }) {
            val target = File(to, file.relativeTo(from).path)
            if (file.isDirectory) {
                if (!target.isDirectory && !target.mkdirs()) throw IOException("Could not copy ${from.name}")
            } else {
                WorkFiles.copy(file, target, ensureActive)
            }
        }
    }
}
