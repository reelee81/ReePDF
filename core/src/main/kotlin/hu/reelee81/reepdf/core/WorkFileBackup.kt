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
    private val isPending: (File) -> Boolean = { false },
    private val isKept: (File) -> Boolean = { false }
) {
    private val source = File(dir, sourceName)
    private val nup = File(dir, nupName)
    private val sourceCopy = File(dir, sourceCopyName)
    private val nupCopy = File(dir, nupCopyName)
    private val unfinished = File(dir, UNFINISHED_NAME)

    fun backup(operation: Long = 0L, ensureActive: () -> Unit = {}) {
        finish()
        pages?.settle(nup)
        discardCopies()
        try {
            if (source.exists()) copy(source, sourceCopy, ensureActive)
            if (nup.exists()) copy(nup, nupCopy, ensureActive)
            if (pages != null && pages.file.exists()) WorkFiles.copy(pages.file, pages.copy, ensureActive)
            val copied = copies()
            PageArraysFile.locked {
                ensureActive()
                note(listOf(operation.toString()) + copied)
            }
        } catch (e: Throwable) {
            runCatching { discardCopies() }
            throw e
        }
    }

    fun finish() {
        PageArraysFile.locked { if (unfinished.length() > 0L) unfinished.delete() }
    }

    fun forget() = note(emptyList())

    fun recover() {
        PageArraysFile.locked {
            val noted = noted()
            when {
                noted == null -> if (source.exists() && !nup.exists()) restoreFiles(emptyList())
                isInPlace(noted) -> {
                    pages?.settle(nup)
                    finish()
                }
                else -> restore()
            }
        }
    }

    fun restore(): Boolean = PageArraysFile.locked {
        val noted = noted() ?: (listOf(RETURNING) + copies())
        val copied = noted.drop(1)
        val isWhole = noted.firstOrNull() == RETURNING || copied.all { File(dir, it).exists() }
        val returning = if (isWhole) copied else emptyList()
        runCatching { note(listOf(RETURNING) + returning) }
        restoreFiles(returning).also { unfinished.delete() }
    }

    private fun isInPlace(noted: List<String>): Boolean {
        val operation = noted.firstOrNull()?.toLongOrNull() ?: return false
        return pages?.readSaved(nup)?.shown?.operation == operation
    }

    private fun restoreFiles(copied: List<String>): Boolean {
        val arrays = pages?.takeIf { it.copy.name in copied }
        val moved = arrays?.prepared?.takeUnless { arrays.copy.exists() }
        val kept = setOfNotNull(sourceCopy, nupCopy, source, nup, pages?.file, arrays?.copy, moved, unfinished)
        dir.listFiles()?.forEach { f ->
            if (f !in kept && !isKept(f) && (copied.isEmpty() || !isPending(f))) {
                runCatching { f.delete() }
            }
        }

        if (arrays != null && arrays.copy.exists()) arrays.copy.renameTo(arrays.prepared)
        val sourceBack = putBack(sourceCopy, source, sourceCopy.name in copied)
        val nupBack = putBack(nupCopy, nup, nupCopy.name in copied)
        if (pages != null) putBack(pages.prepared, pages.file, arrays != null)
        if (sourceBack == null || nupBack == null) {
            throw IOException("Could not restore ${if (sourceBack == null) source.name else nup.name}")
        }
        return nupBack
    }

    private fun putBack(copy: File, target: File, isCopied: Boolean): Boolean? {
        if (!isCopied) {
            runCatching { copy.deleteRecursively() }
            runCatching { target.deleteRecursively() }
            return false
        }
        if (!copy.exists()) return if (target.exists()) true else null
        if (target.exists() && !target.deleteRecursively()) return null
        return if (copy.renameTo(target)) true else null
    }

    private fun copies(): List<String> =
        listOfNotNull(sourceCopy, nupCopy, pages?.copy).filter { it.exists() }.flatMap { it.walk() }.map { it.relativeTo(dir).path }

    private fun noted(): List<String>? = if (unfinished.exists()) unfinished.readLines() else null

    private fun note(lines: List<String>) = PageArraysFile.locked {
        val prepared = File(dir, "$UNFINISHED_NAME.part")
        prepared.writeText(lines.joinToString("\n"))
        WorkFiles.replace(prepared, unfinished)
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

    companion object {
        const val UNFINISHED_NAME = "unfinished.txt"
        private const val RETURNING = "returning"
    }
}
