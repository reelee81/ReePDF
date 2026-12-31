package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfName
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.util.BitSet

internal class PdfPartMemory(private val version: List<Any?> = emptyList()) {
    val beyondLimits = BitSet()
    private val selfContained = BitSet()
    private val borrowing = HashMap<Int, Map<PdfName, Int>>()
    private var room = MAX_NAMES

    fun needsNothing(number: Int): Boolean = selfContained[number]

    fun neededBy(number: Int): Map<PdfName, Int>? = borrowing[number]

    fun keep(number: Int, needed: Map<PdfName, Int>) {
        if (needed.isEmpty()) {
            selfContained.set(number)
        } else if (needed.size <= room) {
            borrowing[number] = needed
            room -= needed.size
        }
    }

    companion object {
        const val MAX_NAMES = 4096
        private val files = HashMap<String, PdfPartMemory>()

        @Synchronized
        fun of(file: File): PdfPartMemory {
            val version = versionOf(file)
            files[file.path]?.takeIf { it.version == version }?.let { return it }
            files.keys.removeAll { !File(it).exists() }
            return PdfPartMemory(version).also { files[file.path] = it }
        }

        private fun versionOf(file: File): List<Any?> =
            Files.readAttributes(file.toPath(), BasicFileAttributes::class.java).run { listOf(fileKey(), size(), lastModifiedTime()) }
    }
}
