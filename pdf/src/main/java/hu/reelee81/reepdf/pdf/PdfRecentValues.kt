package hu.reelee81.reepdf.pdf

import java.util.BitSet
import kotlin.math.max
import kotlin.math.min

internal class PdfRecentValues<V>(private val least: Int, private val largest: Int = least, private val limit: Int = least, private val sizeOf: (V) -> Int) {
    private class Kept<V>(val value: V, val size: Int, val room: Int)

    private val values = LinkedHashMap<Int, Kept<V>>(FIRST_SLOTS, LOAD_FACTOR, true)
    private val dropped = BitSet()
    private var most = least
    private var size = 0
    private var room = 0

    fun of(number: Int, isValid: (V) -> Boolean = { true }, read: () -> V): V {
        values[number]?.let { if (isValid(it.value)) return it.value }
        return read().also { keep(number, it) }
    }

    fun known(number: Int): V? = values[number]?.value

    fun keep(number: Int, value: V) {
        remove(number)
        val valueSize = max(sizeOf(value), 1)
        val kept = Kept(value, valueSize, min(valueSize, largest))
        if (dropped[number]) most = min(most + kept.room, limit)
        values[number] = kept
        size += kept.size
        room += kept.room
        while (room > most || room > least && size > limit) values.keys.first().let { oldest ->
            remove(oldest)
            dropped.set(oldest)
        }
    }

    private fun remove(number: Int) {
        val kept = values.remove(number) ?: return
        size -= kept.size
        room -= kept.room
    }

    private companion object {
        const val FIRST_SLOTS = 64
        const val LOAD_FACTOR = 0.75f
    }
}
