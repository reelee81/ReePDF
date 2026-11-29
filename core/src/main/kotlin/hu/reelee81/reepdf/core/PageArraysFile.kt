package hu.reelee81.reepdf.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.locks.ReentrantLock
import java.util.zip.CRC32
import kotlin.concurrent.withLock
import kotlin.math.min

class PageArrays(val rotation: IntArray, val position: IntArray, val crops: Map<Int, PdfCropRect>) {
    override fun equals(other: Any?): Boolean =
        other is PageArrays && rotation.contentEquals(other.rotation) && position.contentEquals(other.position) && crops == other.crops

    override fun hashCode(): Int = (rotation.contentHashCode() * 31 + position.contentHashCode()) * 31 + crops.hashCode()
}

class WorkFileIdentity internal constructor(val length: Long, internal val digest: ByteArray) {
    override fun equals(other: Any?): Boolean = other is WorkFileIdentity && length == other.length && digest.contentEquals(other.digest)

    override fun hashCode(): Int = length.hashCode() * 31 + digest.contentHashCode()

    companion object {
        internal const val DIGEST_BYTES = 32
        private const val TAIL_BYTES = 4096L

        fun of(file: File): WorkFileIdentity? {
            if (!file.isFile) return null
            return try {
                RandomAccessFile(file, "r").use { input ->
                    val length = input.length()
                    val tail = ByteArray(min(length, TAIL_BYTES).toInt())
                    input.seek(length - tail.size)
                    input.readFully(tail)
                    WorkFileIdentity(length, MessageDigest.getInstance("SHA-256").digest(tail))
                }
            } catch (_: IOException) {
                null
            }
        }
    }
}

object PageArraysFormat {
    private const val MAGIC = 0x52454550
    private const val VERSION = 1
    private const val NARROW = 1
    private const val WIDE = 4
    private const val CROP_BYTES = Int.SIZE_BYTES + 4 * Float.SIZE_BYTES
    const val MAX_BYTES = 64L * 1024 * 1024

    class Decoded(val identity: WorkFileIdentity, val arrays: PageArrays)

    fun encode(identity: WorkFileIdentity, arrays: PageArrays): ByteArray {
        val output = ByteArrayOutputStream()
        val data = DataOutputStream(output)
        data.writeInt(MAGIC)
        data.writeByte(VERSION)
        data.writeLong(identity.length)
        data.write(identity.digest)
        data.values(arrays.rotation)
        data.values(arrays.position)
        data.writeInt(arrays.crops.size)
        for ((index, crop) in arrays.crops.entries.sortedBy { it.key }) {
            data.writeInt(index)
            data.writeFloat(crop.left)
            data.writeFloat(crop.bottom)
            data.writeFloat(crop.right)
            data.writeFloat(crop.top)
        }
        data.flush()
        val crc = CRC32().apply { update(output.toByteArray()) }.value.toInt()
        data.writeInt(crc)
        data.flush()
        return output.toByteArray()
    }

    fun decode(bytes: ByteArray): Decoded? {
        val body = bytes.size - Int.SIZE_BYTES
        if (body < 0) return null
        if (CRC32().apply { update(bytes, 0, body) }.value.toInt() != ByteBuffer.wrap(bytes, body, Int.SIZE_BYTES).int) return null
        return try {
            val input = DataInputStream(ByteArrayInputStream(bytes, 0, body))
            if (input.readInt() != MAGIC || input.readUnsignedByte() != VERSION) return null
            val length = input.readLong()
            if (length < 0) return null
            val digest = ByteArray(WorkFileIdentity.DIGEST_BYTES)
            input.readFully(digest)
            val rotation = input.values() ?: return null
            val position = input.values() ?: return null
            val count = input.readInt()
            if (count < 0 || count > input.available() / CROP_BYTES) return null
            val crops = HashMap<Int, PdfCropRect>()
            repeat(count) {
                val index = input.readInt()
                val crop = PdfCropRect(input.readFloat(), input.readFloat(), input.readFloat(), input.readFloat())
                if (index < 0 || crops.put(index, crop) != null) return null
            }
            if (input.available() != 0) return null
            Decoded(WorkFileIdentity(length, digest), PageArrays(rotation, position, crops))
        } catch (_: EOFException) {
            null
        }
    }

    private fun DataOutputStream.values(values: IntArray) {
        val width = if (values.all { it in 0..255 }) NARROW else WIDE
        writeInt(values.size)
        writeByte(width)
        for (value in values) if (width == NARROW) writeByte(value) else writeInt(value)
    }

    private fun DataInputStream.values(): IntArray? {
        val count = readInt()
        val width = readUnsignedByte()
        if ((width != NARROW && width != WIDE) || count < 0 || count.toLong() * width > available()) return null
        return IntArray(count) { if (width == NARROW) readUnsignedByte() else readInt() }
    }
}

class PageArraysFile(dir: File) {
    val file = File(dir, NAME)
    val prepared = File(dir, PREPARED_NAME)
    val copy = File(dir, COPY_NAME)

    fun replace(work: File, target: File, arrays: PageArrays) {
        LOCK.withLock {
            prepare(work, arrays)
            try {
                WorkFiles.replace(work, target)
            } catch (e: IOException) {
                prepared.delete()
                throw e
            }
            Files.move(prepared.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }
    }

    fun read(target: File): PageArrays? =
        LOCK.withLock {
            val identity = WorkFileIdentity.of(target) ?: return null
            decoded(file, identity) ?: decoded(prepared, identity)
        }

    fun settle(target: File) {
        LOCK.withLock {
            val identity = WorkFileIdentity.of(target)
            when {
                identity != null && decoded(file, identity) != null -> prepared.delete()
                identity != null && decoded(prepared, identity) != null ->
                    Files.move(prepared.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                else -> {
                    file.delete()
                    prepared.delete()
                }
            }
        }
    }

    internal fun prepare(work: File, arrays: PageArrays) {
        LOCK.withLock {
            val identity = WorkFileIdentity.of(work) ?: throw IOException("Cannot read ${work.name}")
            val temporary = File(prepared.path + TEMPORARY_SUFFIX)
            try {
                temporary.writeBytes(PageArraysFormat.encode(identity, arrays))
                Files.move(temporary.toPath(), prepared.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (e: IOException) {
                temporary.delete()
                throw e
            }
        }
    }

    private fun decoded(from: File, identity: WorkFileIdentity): PageArrays? {
        if (!from.isFile || from.length() > PageArraysFormat.MAX_BYTES) return null
        val bytes = try {
            from.readBytes()
        } catch (_: IOException) {
            return null
        }
        return PageArraysFormat.decode(bytes)?.takeIf { it.identity == identity }?.arrays
    }

    companion object {
        const val NAME = "page_arrays.bin"
        const val PREPARED_NAME = "$NAME.part"
        const val COPY_NAME = "page_arrays_copy.bin"
        private const val TEMPORARY_SUFFIX = ".tmp"
        private val LOCK = ReentrantLock(true)

        internal fun <T> locked(block: () -> T): T = LOCK.withLock(block)
    }
}
