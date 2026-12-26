package hu.reelee81.reepdf.operations

import hu.reelee81.reepdf.viewer.MainImageSize
import hu.reelee81.reepdf.viewer.MainSignatureFile
import hu.reelee81.reepdf.viewer.MainWork
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

class SignatureFiles(private val signaturesDir: File, private val folder: WorkFolder, private val platform: OperationPlatform) {
    suspend fun list(): List<MainSignatureFile> = withContext(Dispatchers.IO) {
        (signaturesDir.listFiles { file -> file.isFile }?.toList() ?: emptyList())
            .sortedBy { it.lastModified() }
            .map { MainSignatureFile(it.absolutePath, it.name) }
    }

    suspend fun size(path: String): MainImageSize = withContext(Dispatchers.IO) { platform.imageSize(File(path)) }

    suspend fun delete(path: String): Boolean = withContext(Dispatchers.IO) { File(path).delete() }

    suspend fun add(work: MainWork, file: ExternalFile, again: Boolean, added: suspend () -> Unit) {
        var published: File? = null
        try {
            val copied = cancellableIo {
                file.open()?.use { inputStream ->
                    var fileName = file.name()
                    if (!fileName.startsWith("sign_")) fileName = "sign_$fileName"
                    if (!fileName.endsWith(".png", ignoreCase = true)) {
                        fileName = fileName.substringBeforeLast('.') + ".png"
                    }

                    val copy = folder.newIncoming()
                    try {
                        FileOutputStream(copy).use { outputStream ->
                            val buffer = ByteArray(COPY_BLOCK)
                            var read = inputStream.read(buffer)
                            while (read >= 0) {
                                ensureActive()
                                outputStream.write(buffer, 0, read)
                                read = inputStream.read(buffer)
                            }
                        }
                        published = publishSignature(copy, fileName, again)
                    } finally {
                        folder.discardIncoming(copy)
                    }
                    true
                } ?: false
            }
            if (copied) added()
        } catch (e: CancellationException) {
            if (work.isCancelled) published?.let { withContext(NonCancellable + Dispatchers.IO) { runCatching { it.delete() } } }
            throw e
        }
    }

    private fun CoroutineScope.publishSignature(copy: File, fileName: String, again: Boolean): File? = synchronized(NAMES) {
        ensureActive()
        if (!signaturesDir.exists()) {
            signaturesDir.mkdirs()
        }
        var uniqueFile = File(signaturesDir, fileName)
        var counter = 1
        while (uniqueFile.exists()) {
            if (again && sameContent(copy, uniqueFile)) return null
            val baseName = fileName.substringBeforeLast('.')
            val extension = fileName.substringAfterLast('.', "png")
            uniqueFile = File(signaturesDir, "${baseName}_${counter}.$extension"); counter++
        }
        Files.move(copy.toPath(), uniqueFile.toPath())
        uniqueFile
    }

    private fun sameContent(first: File, second: File): Boolean {
        var left = first.length()
        if (left != second.length()) return false
        val one = ByteArray(COPY_BLOCK)
        val other = ByteArray(COPY_BLOCK)
        DataInputStream(FileInputStream(first)).use { from ->
            DataInputStream(FileInputStream(second)).use { with ->
                while (left > 0) {
                    val size = minOf(left, one.size.toLong()).toInt()
                    from.readFully(one, 0, size)
                    with.readFully(other, 0, size)
                    if (!one.contentEquals(other)) return false
                    left -= size
                }
            }
        }
        return true
    }

    private companion object {
        val NAMES = Any()
    }
}
