package hu.reelee81.reepdf.pdf

import java.security.MessageDigest

internal class PdfContentTable(private val maxEntries: Int = MAX_ENTRIES) {
    private val digest = MessageDigest.getInstance("SHA-256")
    private val hash = ByteArray(HASH_BYTES)
    private val key = LongArray(KEY_WORDS)
    private val outlines = HashSet<Long>()
    private var keys = LongArray(FIRST_SLOTS * KEY_WORDS)
    private var numbers = IntArray(FIRST_SLOTS)

    var entries = 0
        private set

    fun begin(text: PdfByteText, isStream: Boolean) {
        digest.reset()
        digest.update(text.bytes, 0, text.size)
        digest.update(if (isStream) STREAM else OTHER)
    }

    fun update(bytes: ByteArray, from: Int, count: Int) = digest.update(bytes, from, count)

    fun finish() {
        digest.digest(hash, 0, HASH_BYTES)
        for (word in 0 until KEY_WORDS) {
            var value = 0L
            for (byte in 0 until Long.SIZE_BYTES) value = value shl 8 or (hash[word * Long.SIZE_BYTES + byte].toLong() and 0xff)
            key[word] = value
        }
    }

    fun number(): Int = numbers[slotOf(key, 0)]

    fun remember(number: Int) {
        if (entries >= maxEntries) return
        if (entries * 3 >= numbers.size * 2) grow()
        val slot = slotOf(key, 0)
        if (numbers[slot] == 0) entries++
        key.copyInto(keys, slot * KEY_WORDS)
        numbers[slot] = number
    }

    fun isNewOutline(text: PdfByteText, length: Long): Boolean {
        var hash = FNV_OFFSET xor length
        for (index in 0 until text.size) hash = (hash xor (text.bytes[index].toLong() and 0xff)) * FNV_PRIME
        return outlines.add(hash)
    }

    private fun slotOf(from: LongArray, at: Int): Int {
        var slot = from[at].toInt() and numbers.size - 1
        while (numbers[slot] != 0 && !isKeyAt(slot, from, at)) slot = slot + 1 and numbers.size - 1
        return slot
    }

    private fun isKeyAt(slot: Int, from: LongArray, at: Int): Boolean {
        for (word in 0 until KEY_WORDS) if (keys[slot * KEY_WORDS + word] != from[at + word]) return false
        return true
    }

    private fun grow() {
        val oldKeys = keys
        val oldNumbers = numbers
        keys = LongArray(oldKeys.size * 2)
        numbers = IntArray(oldNumbers.size * 2)
        for (old in oldNumbers.indices) {
            if (oldNumbers[old] == 0) continue
            val slot = slotOf(oldKeys, old * KEY_WORDS)
            oldKeys.copyInto(keys, slot * KEY_WORDS, old * KEY_WORDS, (old + 1) * KEY_WORDS)
            numbers[slot] = oldNumbers[old]
        }
    }

    private companion object {
        const val MAX_ENTRIES = 300_000
        const val HASH_BYTES = 32
        const val KEY_WORDS = 4
        const val FIRST_SLOTS = 1 shl 12
        const val STREAM: Byte = 1
        const val OTHER: Byte = 0
        const val FNV_OFFSET = -0x340d631b7bdddcdbL
        const val FNV_PRIME = 0x100000001b3L
    }
}
