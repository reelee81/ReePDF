package hu.reelee81.reepdf.pdf

import java.security.MessageDigest

internal class PdfContentTable(private val maxEntries: Int = MAX_ENTRIES) {
    private class Unread(val number: Int, val head: ByteArray, val read: () -> Boolean)

    private class Block {
        val keys = LongArray(BLOCK_ENTRIES * KEY_WORDS)
        val numbers = IntArray(BLOCK_ENTRIES)
    }

    private val digest = MessageDigest.getInstance("SHA-256")
    private val hash = ByteArray(HASH_BYTES)
    private val key = LongArray(KEY_WORDS)
    private val outlines = HashMap<Long, Unread?>()
    private val blocks = arrayListOf(Block())
    private var slots = IntArray(FIRST_SLOTS)

    var entries = 0
        private set

    fun begin(text: PdfByteText, isStream: Boolean) = begin(text.bytes, text.size, isStream)

    fun update(bytes: ByteArray, from: Int, count: Int) = digest.update(bytes, from, count)

    fun finish() {
        digest.digest(hash, 0, HASH_BYTES)
        for (word in 0 until KEY_WORDS) {
            var value = 0L
            for (byte in 0 until Long.SIZE_BYTES) value = value shl 8 or (hash[word * Long.SIZE_BYTES + byte].toLong() and 0xff)
            key[word] = value
        }
    }

    fun number(): Int = slots[slotOf()].let { entry -> blocks[entry / BLOCK_ENTRIES].numbers[entry % BLOCK_ENTRIES] }

    fun remember(number: Int) {
        if (entries >= maxEntries) return
        if (entries * 3 >= slots.size * 2) grow()
        val slot = slotOf()
        if (slots[slot] == 0) {
            slots[slot] = ++entries
            if (entries % BLOCK_ENTRIES == 0) blocks += Block()
            key.copyInto(blocks[entries / BLOCK_ENTRIES].keys, entries % BLOCK_ENTRIES * KEY_WORDS)
        }
        val entry = slots[slot]
        blocks[entry / BLOCK_ENTRIES].numbers[entry % BLOCK_ENTRIES] = number
    }

    fun isNewOutline(text: PdfByteText, length: Long): Boolean {
        val outline = outlineOf(text, length)
        if (outline !in outlines) {
            outlines[outline] = null
            return true
        }
        outlines.put(outline, null)?.let { first ->
            begin(first.head, first.head.size, isStream = true)
            if (first.read()) {
                finish()
                remember(first.number)
            }
        }
        return false
    }

    fun readLater(text: PdfByteText, length: Long, number: Int, read: () -> Boolean) {
        outlines[outlineOf(text, length)] = Unread(number, text.toByteArray(), read)
    }

    private fun begin(bytes: ByteArray, count: Int, isStream: Boolean) {
        digest.reset()
        digest.update(bytes, 0, count)
        digest.update(if (isStream) STREAM else OTHER)
    }

    private fun outlineOf(text: PdfByteText, length: Long): Long {
        var hash = FNV_OFFSET xor length
        for (index in 0 until text.size) hash = (hash xor (text.bytes[index].toLong() and 0xff)) * FNV_PRIME
        return hash
    }

    private fun slotOf(): Int {
        var slot = key[0].toInt() and slots.size - 1
        while (slots[slot] != 0 && !isKeyOf(slots[slot])) slot = slot + 1 and slots.size - 1
        return slot
    }

    private fun isKeyOf(entry: Int): Boolean {
        val keys = blocks[entry / BLOCK_ENTRIES].keys
        val at = entry % BLOCK_ENTRIES * KEY_WORDS
        for (word in 0 until KEY_WORDS) if (keys[at + word] != key[word]) return false
        return true
    }

    private fun grow() {
        slots = IntArray(slots.size * 2)
        for (entry in 1..entries) {
            var slot = blocks[entry / BLOCK_ENTRIES].keys[entry % BLOCK_ENTRIES * KEY_WORDS].toInt() and slots.size - 1
            while (slots[slot] != 0) slot = slot + 1 and slots.size - 1
            slots[slot] = entry
        }
    }

    private companion object {
        const val MAX_ENTRIES = 300_000
        const val HASH_BYTES = 32
        const val KEY_WORDS = 4
        const val FIRST_SLOTS = 1 shl 12
        const val BLOCK_ENTRIES = 1 shl 12
        const val STREAM: Byte = 1
        const val OTHER: Byte = 0
        const val FNV_OFFSET = -0x340d631b7bdddcdbL
        const val FNV_PRIME = 0x100000001b3L
    }
}
