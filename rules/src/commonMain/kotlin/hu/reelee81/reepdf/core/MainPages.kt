package hu.reelee81.reepdf.core

import kotlin.math.min

data class MainListButtons(val hasPages: Boolean, val hasSelection: Boolean, val allSelected: Boolean) {
    val selectionActions: Boolean
        get() = hasPages && hasSelection

    companion object {
        fun of(groups: Int, selected: Int): MainListButtons = MainListButtons(
            hasPages = groups > 0,
            hasSelection = selected > 0,
            allSelected = groups > 0 && selected == groups
        )
    }
}

class CropperStart(val firstPage: Int, val quarterTurns: Int, val frame: FloatArray, val allPages: Boolean)

class PageSelection private constructor(val size: Int, private val words: LongArray) {
    val count: Int = words.sumOf { it.countOneBits() }

    val indices: List<Int>
        get() = buildList {
            words.forEachIndexed { word, bits ->
                var rest = bits
                while (rest != 0L) {
                    add(word * Long.SIZE_BITS + rest.countTrailingZeroBits())
                    rest = rest and (rest - 1)
                }
            }
        }

    operator fun contains(index: Int): Boolean =
        index in 0 until size && words[index / Long.SIZE_BITS] and (1L shl index) != 0L

    fun with(index: Int, selected: Boolean): PageSelection {
        if (index !in 0 until size || contains(index) == selected) return this
        val changed = words.copyOf()
        changed[index / Long.SIZE_BITS] = changed[index / Long.SIZE_BITS] xor (1L shl index)
        return PageSelection(size, changed)
    }

    fun toLongArray(): LongArray = words.copyOf()

    override fun equals(other: Any?): Boolean = other is PageSelection && size == other.size && words.contentEquals(other.words)

    override fun hashCode(): Int = size * 31 + words.contentHashCode()

    override fun toString(): String = "PageSelection(size=$size, indices=$indices)"

    companion object {
        fun none(size: Int): PageSelection = PageSelection(size, LongArray(wordsFor(size)))

        fun of(size: Int, indices: Iterable<Int>): PageSelection {
            val words = LongArray(wordsFor(size))
            for (index in indices) {
                if (index in 0 until size) words[index / Long.SIZE_BITS] = words[index / Long.SIZE_BITS] or (1L shl index)
            }
            return PageSelection(size, words)
        }

        private fun wordsFor(size: Int): Int = (size.coerceAtLeast(0) + Long.SIZE_BITS - 1) / Long.SIZE_BITS
    }
}

object MainPages {
    const val MIXED_POSITION = 10

    fun perGroup(config: NupConfig): Int = config.rows.coerceIn(1, 100) * config.cols.coerceIn(1, 100)

    fun groupCount(totalPages: Int, per: Int): Int = (totalPages + per - 1) / per

    fun label(group: Int, groups: Int): String = "${group + 1}/$groups"

    fun firstPage(group: Int, per: Int): Int = group * per

    fun cellSize(group: Int, per: Int, totalPages: Int, sizes: PageSizes, fallbackWidth: Float, fallbackHeight: Float): Pair<Float, Float> {
        val first = firstPage(group, per)
        return if (first in 0 until totalPages) sizes.widths[first] to sizes.heights[first] else fallbackWidth to fallbackHeight
    }

    fun positionsOf(groups: Iterable<Int>, per: Int, positions: IntArray, defaultPosition: Int): Set<Int> {
        val found = HashSet<Int>()
        for (group in groups) {
            val start = firstPage(group, per)
            if (start >= positions.size) {
                found.add(defaultPosition)
                continue
            }
            val end = min(positions.size, start + per)
            for (page in start until end) found.add(NupGeometry.validPosition(positions[page]))
        }
        return found
    }

    fun positionMark(positions: Set<Int>, defaultPosition: Int): Int = when {
        positions.isEmpty() -> defaultPosition
        positions.size > 1 -> MIXED_POSITION
        else -> positions.first()
    }

    fun positionTargets(selected: List<Int>, groups: Int): List<Int> = selected.ifEmpty { (0 until groups).toList() }

    fun isCropped(group: Int, per: Int, crops: Map<Int, PdfCropRect>): Boolean {
        if (crops.isEmpty()) return false
        val start = firstPage(group, per)
        return (start until start + per).any { it in crops }
    }

    fun cropperStart(group: Int, per: Int, rotation: IntArray, crops: Map<Int, PdfCropRect>, allPages: Boolean): CropperStart {
        val first = firstPage(group, per)
        val turns = rotation.getOrElse(first) { 0 }
        return CropperStart(first, turns, PdfCrops.toDisplay(crops[first], turns), allPages)
    }

    fun positionAccepted(chosen: Int?, current: Int?): Boolean = chosen != null && chosen != current

    fun defaultAfterPosition(fromMainButton: Boolean, chosen: Int, defaultPosition: Int): Int =
        if (fromMainButton) chosen else defaultPosition

    fun groupAt(slot: Int, from: Int, to: Int): Int = when {
        slot == to -> from
        from < to && slot in from until to -> slot + 1
        from > to && slot in to + 1..from -> slot - 1
        else -> slot
    }
}
