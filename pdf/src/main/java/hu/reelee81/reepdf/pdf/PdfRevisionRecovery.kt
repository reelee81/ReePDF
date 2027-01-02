package hu.reelee81.reepdf.pdf

import java.io.File
import java.io.RandomAccessFile

object PdfRevisionRecovery {
    fun withEarlierRevision(
        input: File,
        workDir: File,
        ensureActive: () -> Unit,
        isUsable: (File) -> Boolean,
        ends: List<Long> = earlierEnds(input, ensureActive),
        block: (File) -> Unit
    ): Boolean {
        val revision = File(workDir, "revision_${System.nanoTime()}.pdf")
        try {
            for (end in ends.asReversed()) {
                ensureActive()
                copyPrefix(input, revision, end, ensureActive)
                if (isUsable(revision)) {
                    block(revision)
                    return true
                }
            }
            return false
        } finally {
            revision.delete()
        }
    }

    fun earlierEnds(input: File, ensureActive: () -> Unit): List<Long> = endOfFileMarkers(input, ensureActive).dropLast(1)

    fun lastWholeSaveBeforeACut(input: File, ensureActive: () -> Unit): Long? = RandomAccessFile(input, "r").use { file ->
        val isWhole = wholeSavesOf(file)
        val end = Saves(maxOf(0L, file.length() - END_BYTES))
        end.read(file, ensureActive)
        if (!end.isCut && end.ends.lastOrNull()?.let(isWhole) == true) {
            null
        } else {
            val saves = Saves(0L)
            saves.read(file, ensureActive)
            saves.ends.takeIf { saves.isCut }?.lastOrNull(isWhole)?.place
        }
    }

    private fun wholeSavesOf(file: RandomAccessFile): (End) -> Boolean {
        fun textAt(place: Long, count: Int): String {
            if (place !in 0 until file.length()) return ""
            file.seek(place)
            val bytes = ByteArray(count)
            return String(bytes, 0, maxOf(file.read(bytes), 0), Charsets.ISO_8859_1)
        }

        val header = textAt(0L, HEADER_BYTES).indexOf(HEADER).coerceAtLeast(0)
        return { end -> listOf(end.table, end.table + header).any { START_OF_TABLE.containsMatchIn(textAt(it, START_BYTES)) } }
    }

    private class End(val place: Long, val table: Long)

    private class Saves(private var position: Long) {
        val ends = ArrayList<End>()
        var isCut = false
            private set
        private val buffer = ByteArray(LOOK_BACK + BUFFER_SIZE)
        private var attachedFiles = 0
        private var isInStream = false

        fun read(file: RandomAccessFile, ensureActive: () -> Unit) {
            file.seek(position)
            while (true) {
                ensureActive()
                val count = file.read(buffer, LOOK_BACK, BUFFER_SIZE)
                if (count < 0) return
                for (at in LOOK_BACK until LOOK_BACK + count) {
                    position++
                    when (buffer[at].toInt()) {
                        '-'.code -> if (beginsAttachedFile(at)) {
                            attachedFiles++
                            isInStream = false
                        }
                        'm'.code -> if (attachedFiles > 0) followStream(at)
                        'j'.code -> if (isObject(at)) isCut = ends.isNotEmpty() else if (endsWith(END_OF_OBJECT, at)) isInStream = false
                        'f'.code -> if (attachedFiles == 0 && isTable(at)) isCut = false
                        'F'.code -> tableAtTheEnd(at)?.let { table ->
                            isInStream = false
                            if (attachedFiles == 0 && table > 0) addEnd(table)
                        }
                    }
                }
                buffer.copyInto(buffer, 0, count, count + LOOK_BACK)
            }
        }

        private fun addEnd(table: Long) {
            ends += End(position, table)
            isCut = false
        }

        private fun beginsAttachedFile(at: Int): Boolean =
            HEADERS.any { endsWith(it, at) } && endsWith(STREAM, skip(at - HEADER.length, ::isSpace))

        private fun followStream(at: Int) {
            if (endsWith(END_OF_STREAM, at)) {
                if (!isInStream) attachedFiles--
                isInStream = false
            } else if (endsWith(STREAM, at) && endsWith(END_OF_DICTIONARY, skip(at - STREAM.size, ::isSpace))) {
                isInStream = true
            }
        }

        private fun isObject(at: Int): Boolean {
            if (!endsWith(OBJECT, at)) return false
            var before = at - OBJECT.size
            repeat(2) {
                val number = skip(before, ::isSpace)
                if (number == before) return false
                before = skip(number, ::isDigit)
                if (before == number) return false
            }
            return true
        }

        private fun isTable(at: Int): Boolean = endsWith(TABLE_STREAM, at) || endsWith(TABLE, at) && !endsWith(PLACE_OF_TABLE, at)

        private fun tableAtTheEnd(at: Int): Long? {
            if (!endsWith(END_OF_FILE, at)) return null
            val last = skip(at - END_OF_FILE.size, ::isSpace)
            val before = skip(last, ::isDigit)
            if (!endsWith(PLACE_OF_TABLE, skip(before, ::isSpace))) return null
            return String(buffer, before + 1, last - before, Charsets.ISO_8859_1).toLongOrNull()
        }

        private fun endsWith(word: ByteArray, at: Int): Boolean =
            at >= word.size - 1 && word.indices.all { buffer[at - word.size + 1 + it] == word[it] }

        private inline fun skip(from: Int, isSkipped: (Byte) -> Boolean): Int {
            var at = from
            while (at > 0 && isSkipped(buffer[at])) at--
            return at
        }

        private fun isSpace(byte: Byte) = byte == SPACE || byte in TAB..RETURN

        private fun isDigit(byte: Byte) = byte in ZERO..NINE
    }

    private fun endOfFileMarkers(input: File, ensureActive: () -> Unit): List<Long> {
        val ends = ArrayList<Long>()
        val buffer = ByteArray(BUFFER_SIZE)
        var state = 0
        var position = 0L
        input.inputStream().use { stream ->
            while (true) {
                ensureActive()
                val read = stream.read(buffer)
                if (read < 0) break
                for (index in 0 until read) {
                    position++
                    state = when (buffer[index].toInt()) {
                        '%'.code -> if (state == 1 || state == 2) 2 else 1
                        'E'.code -> if (state == 2) 3 else 0
                        'O'.code -> if (state == 3) 4 else 0
                        'F'.code -> if (state == 4) 5 else 0
                        else -> 0
                    }
                    if (state == 5) {
                        ends += position
                        state = 0
                    }
                }
            }
        }
        return ends
    }

    private fun copyPrefix(input: File, output: File, length: Long, ensureActive: () -> Unit) {
        val buffer = ByteArray(BUFFER_SIZE)
        input.inputStream().use { source ->
            output.outputStream().use { target ->
                var remaining = length
                while (remaining > 0) {
                    ensureActive()
                    val read = source.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                    if (read < 0) break
                    target.write(buffer, 0, read)
                    remaining -= read
                }
            }
        }
    }

    private const val BUFFER_SIZE = 64 * 1024
    private const val LOOK_BACK = 64
    private const val END_BYTES = 1024L
    private const val HEADER_BYTES = 1024
    private const val START_BYTES = 64
    private const val HEADER = "%PDF-"
    private const val SPACE = ' '.code.toByte()
    private const val TAB = '\t'.code.toByte()
    private const val RETURN = '\r'.code.toByte()
    private const val ZERO = '0'.code.toByte()
    private const val NINE = '9'.code.toByte()
    private val HEADERS = listOf(HEADER, "%FDF-").map(String::toByteArray)
    private val STREAM = "stream".toByteArray()
    private val END_OF_STREAM = "endstream".toByteArray()
    private val END_OF_DICTIONARY = ">>".toByteArray()
    private val OBJECT = "obj".toByteArray()
    private val END_OF_OBJECT = "endobj".toByteArray()
    private val TABLE = "xref".toByteArray()
    private val PLACE_OF_TABLE = "startxref".toByteArray()
    private val TABLE_STREAM = "/XRef".toByteArray()
    private val END_OF_FILE = "%%EOF".toByteArray()
    private val START_OF_TABLE = Regex("^\\s*(xref|\\d+\\s+\\d+\\s+obj)")
}
