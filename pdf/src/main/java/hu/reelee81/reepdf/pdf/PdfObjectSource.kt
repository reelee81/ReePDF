package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfIndirectReference
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfObject
import hu.reelee81.reepdf.core.PdfTokens
import hu.reelee81.reepdf.mupdf.ObjectReader
import java.io.Closeable
import java.io.File
import java.io.IOException

internal class PdfObjectSource private constructor(private val reader: Long) : Closeable {
    class Loaded {
        var bytes = ByteArray(FIRST_BYTES)
            internal set
        var textSize = 0
            internal set
        var dataSize = ObjectReader.NO_STREAM
            internal set
        var length = 0L
            internal set

        val isStream: Boolean get() = dataSize != ObjectReader.NO_STREAM
        val isLarge: Boolean get() = dataSize == ObjectReader.LARGE_STREAM

        fun toObject(): PdfObject = PdfTokens.objectOf(bytes, textSize)
    }

    class BrokenObjectException(message: String) : IOException(message)

    val pages: IntArray = ObjectReader.pages(reader)

    val objectCount: Int get() = ObjectReader.objectCount(reader)

    val block by lazy { ByteArray(BLOCK_BYTES) }

    private val sizes = LongArray(3)
    private var loads = 0
    private var isOpen = true

    fun loadPage(index: Int, into: Loaded) = take(ObjectReader.loadPage(reader, index, into.bytes, sizes), into)

    fun loadObject(number: Int, into: Loaded) = take(ObjectReader.loadObject(reader, number, into.bytes, sizes), into)

    fun openStream(number: Int, isDecoded: Boolean) = check(reader, ObjectReader.openStream(reader, number, isDecoded))

    fun readBlock(): Int {
        val count = ObjectReader.readStream(reader, block)
        if (count < 0) check(reader, -count)
        return count
    }

    fun catalogEntry(name: PdfName): PdfObject? {
        val loaded = Loaded()
        fun load(number: Int): PdfObject = loaded.also { loadObject(number, it) }.toObject()
        val entry = (load(ObjectReader.catalog(reader)) as? PdfDictionary)?.get(name)
        return if (entry is PdfIndirectReference) load(entry.objNumber) else entry
    }

    override fun close() {
        if (isOpen) ObjectReader.close(reader)
        isOpen = false
    }

    private fun take(result: Int, into: Loaded) {
        check(reader, result)
        into.textSize = sizes[0].toInt()
        into.dataSize = sizes[1].toInt()
        into.length = sizes[2]
        val needed = into.textSize + maxOf(into.dataSize, 0)
        if (needed > into.bytes.size) {
            into.bytes = ByteArray(needed + needed / 2)
            ObjectReader.take(reader, into.bytes)
        }
        if (++loads >= maxOf(KEPT_OBJECTS, objectCount / RELEASES)) {
            loads = 0
            check(reader, ObjectReader.release(reader))
        }
    }

    companion object {
        private const val FIRST_BYTES = 8 * 1024
        private const val BLOCK_BYTES = 64 * 1024
        private const val KEPT_OBJECTS = 4000
        private const val RELEASES = 100
        private const val ENCRYPTION_MEMORY = 16L * 1024 * 1024

        fun open(file: File, password: ByteArray = ByteArray(0), memory: Long = Runtime.getRuntime().maxMemory()): PdfObjectSource {
            val reader = newReader(memory)
            try {
                check(reader, ObjectReader.open(reader, file.path.toByteArray(), password))
                return PdfObjectSource(reader)
            } catch (e: Throwable) {
                ObjectReader.close(reader)
                throw e
            }
        }

        fun encryption(password: ByteArray, permissions: Int): ByteArray {
            val reader = newReader(ENCRYPTION_MEMORY)
            try {
                val values = ByteArray(ObjectReader.ENCRYPTION_BYTES)
                check(reader, ObjectReader.newEncryption(reader, password, permissions, values))
                return values
            } finally {
                ObjectReader.close(reader)
            }
        }

        private fun newReader(memory: Long): Long {
            val reader = ObjectReader.create(memory)
            if (reader == 0L) throw OutOfMemoryError()
            return reader
        }

        private fun check(reader: Long, result: Int) {
            if (result == ObjectReader.DONE) return
            val message = ObjectReader.message(reader).decodeToString()
            throw when (result) {
                ObjectReader.NO_MEMORY -> OutOfMemoryError(message)
                ObjectReader.BROKEN -> BrokenObjectException(message)
                else -> IOException(message)
            }
        }
    }
}
