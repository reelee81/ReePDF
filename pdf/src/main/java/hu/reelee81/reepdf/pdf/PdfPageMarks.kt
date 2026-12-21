package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.NupArea
import hu.reelee81.reepdf.core.NupBox
import hu.reelee81.reepdf.core.NupCellArea
import kotlin.math.max
import kotlin.math.min

class PdfPageMarks(val toPage: DoubleArray, val marks: List<PdfPageMark>, val streams: IntArray, val labels: List<PdfPageLabel> = emptyList()) {
    companion object {
        val NONE = PdfPageMarks(PdfMatrix.IDENTITY, emptyList(), IntArray(0))
    }
}

class PdfPageMark(val mark: PdfMark, val stream: Int, val clip: FloatArray? = null)

class PdfPageLabel(val shown: FloatArray, val own: FloatArray)

class PdfStreamEdit(val blank: Boolean, val erased: Set<String>) {
    val isOriginal: Boolean
        get() = !blank && erased.isEmpty()

    internal fun applyTo(original: ByteArray): ByteArray {
        if (blank) return ByteArray(0)
        val content = PdfMarkContent.without(original, erased)
        return if (PdfMarkContent.isBlank(content)) ByteArray(0) else content
    }

    companion object {
        val ORIGINAL = PdfStreamEdit(false, emptySet())
        val BLANK = PdfStreamEdit(true, emptySet())
    }
}

internal class PdfPageEditData(
    val toPage: DoubleArray,
    val cells: List<PdfEditProjection.Cell>,
    val appended: List<Stream>,
    val layers: List<Stream>
) {
    class Stream(val number: Int, val content: ByteArray, val sourceIndex: Int = -1)

    fun read(): PdfPageMarks {
        val marks = ArrayList<PdfPageMark>()
        val parts = ArrayList<List<PdfPageMark>>()
        for (layer in layers) {
            val stored = PdfMarkContent.read(layer.content)
            if (stored.isEmpty()) continue
            for (cell in cells) {
                if (cell.sourceIndex != layer.sourceIndex) continue
                val toPageFromLayer = PdfMatrix.concat(cell.matrix, toPage)
                val box = cell.box
                val slot = cell.slot
                val area = if (box != null && slot != null) {
                    NupCellArea.of(box, cell.matrix, slot)?.let { doubleArrayOf(it.left, it.bottom, it.right, it.top) } ?: NOTHING
                } else {
                    null
                }
                parts += stored.map { item ->
                    val piece = item.clip?.let { PdfMatrix.bounds(it, cell.matrix) }
                    val visible = when {
                        piece == null -> area
                        area == null -> piece
                        else -> doubleArrayOf(max(piece[0], area[0]), max(piece[1], area[1]), min(piece[2], area[2]), min(piece[3], area[3]))
                    }
                    PdfPageMark(item.mark.transformed(toPageFromLayer), layer.number, visible?.let { pageClip(it, area ?: it) })
                }
            }
        }
        marks += inOrder(parts)
        for (stream in appended) {
            for (stored in PdfMarkContent.read(stream.content)) {
                marks += PdfPageMark(stored.mark.transformed(toPage), stream.number, stored.clip?.let { pageClip(it) })
            }
        }
        val streams = IntArray(appended.size + layers.size)
        appended.forEachIndexed { index, stream -> streams[index] = stream.number }
        layers.forEachIndexed { index, stream -> streams[appended.size + index] = stream.number }
        return PdfPageMarks(toPage, marks, streams, labels())
    }

    private fun labels(): List<PdfPageLabel> = cells.mapNotNull { cell ->
        val box = cell.box ?: return@mapNotNull null
        val slot = cell.slot ?: return@mapNotNull null
        val shown = NupCellArea.of(box, cell.matrix, slot) ?: return@mapNotNull null
        PdfPageLabel(onPage(shown), onPage(cell.kept(shown).within(slot) ?: shown))
    }

    private fun onPage(area: NupArea): FloatArray {
        val page = PdfMatrix.bounds(doubleArrayOf(area.left, area.bottom, area.right, area.top), toPage)
        return floatArrayOf(page[0].toFloat(), page[1].toFloat(), page[2].toFloat(), page[3].toFloat())
    }

    private fun inOrder(parts: List<List<PdfPageMark>>): List<PdfPageMark> {
        if (parts.size < 2) return parts.flatten()
        val places = HashMap<String, MutableList<Pair<Int, Int>>>()
        parts.forEachIndexed { part, marks ->
            marks.forEachIndexed { index, found -> places.getOrPut(found.mark.id) { ArrayList(1) } += part to index }
        }
        val next = IntArray(parts.size)
        val taken = HashSet<String>()
        val ordered = ArrayList<PdfPageMark>()
        fun take(part: Int, end: Int) {
            while (next[part] < end) {
                val id = parts[part][next[part]++].mark.id
                if (!taken.add(id)) continue
                val pieces = places.getValue(id)
                for ((other, index) in pieces) if (other != part) take(other, index)
                for ((other, index) in pieces) ordered += parts[other][index]
            }
        }
        for (part in parts.indices) take(part, parts[part].size)
        return ordered
    }

    private fun pageClip(box: DoubleArray, area: DoubleArray = box): FloatArray {
        if (area === NOTHING) return FloatArray(4) { Float.NaN }
        val page = PdfMatrix.bounds(if (box[2] - box[0] > SLIVER && box[3] - box[1] > SLIVER) box else middle(area), toPage)
        return floatArrayOf(page[0].toFloat(), page[1].toFloat(), page[2].toFloat(), page[3].toFloat())
    }

    private fun middle(area: DoubleArray): DoubleArray {
        val x = (area[0] + area[2]) / 2
        val y = (area[1] + area[3]) / 2
        return doubleArrayOf(x, y, x, y)
    }

    companion object {
        private const val SLIVER = 0.01
        private val NOTHING = DoubleArray(4)

        fun cells(values: FloatArray, areas: FloatArray? = null, crops: FloatArray? = null): List<PdfEditProjection.Cell> {
            val count = values.size / 7
            val boxes = areas?.takeIf { it.size == count * 8 && it.all(Float::isFinite) }
            val pages = crops?.takeIf { it.size == count * 8 && it.all(Float::isFinite) }
            return List(count) { index ->
                val offset = index * 7
                val matrix = DoubleArray(6) { values[offset + 1 + it].toDouble() }
                val area = index * 8
                PdfEditProjection.Cell(
                    values[offset].toInt(), matrix,
                    boxes?.let { NupBox(it[area], it[area + 1], it[area + 2], it[area + 3]) },
                    boxes?.let { NupBox(it[area + 4], it[area + 5], it[area + 6], it[area + 7]) },
                    pages?.let { NupBox(it[area], it[area + 1], it[area + 2], it[area + 3]) },
                    pages?.let { NupBox(it[area + 4], it[area + 5], it[area + 6], it[area + 7]) }
                )
            }
        }
    }
}
