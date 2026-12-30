package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfNumber
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal class PdfDrawPath {
    class Operation(val operator: String, val values: DoubleArray, val bytes: ByteArray)

    val operations = ArrayList<Operation>()
    var clip: String? = null

    val isEmpty: Boolean get() = operations.isEmpty()

    fun addTo(text: PdfByteText) {
        for (operation in operations) text.add(operation.bytes)
    }

    fun clear() {
        operations.clear()
        clip = null
    }
}

internal class PdfDrawState private constructor(
    private val base: DoubleArray,
    private var matrix: DoubleArray,
    private var clip: DoubleArray,
    val operations: MutableList<ByteArray>,
    val graphics: LinkedHashMap<String, ByteArray>
) {
    constructor(base: DoubleArray) : this(base, IDENTITY, base, ArrayList(), LinkedHashMap())

    fun copy() = PdfDrawState(base, matrix, clip, ArrayList(operations), LinkedHashMap(graphics))

    fun concat(values: DoubleArray, bytes: ByteArray) {
        if (IDENTITY.indices.any { abs(values[it] - IDENTITY[it]) >= EPSILON }) operations += bytes
        val m = matrix
        matrix = doubleArrayOf(
            values[0] * m[0] + values[1] * m[2],
            values[0] * m[1] + values[1] * m[3],
            values[2] * m[0] + values[3] * m[2],
            values[2] * m[1] + values[3] * m[3],
            values[4] * m[0] + values[5] * m[2] + m[4],
            values[4] * m[1] + values[5] * m[3] + m[5]
        )
    }

    fun clip(path: PdfDrawPath) {
        val single = path.operations.singleOrNull()
        val corners = single?.let(::cornersOf)
        if (corners != null && isUpright()) {
            val rect = mapped(corners)
            if (contains(rect, clip)) return
            val left = max(clip[0], rect[0])
            val bottom = max(clip[1], rect[1])
            clip = doubleArrayOf(left, bottom, max(left, min(clip[2], rect[2])), max(bottom, min(clip[3], rect[3])))
        }
        val text = PdfByteText()
        path.addTo(text)
        text.add(if (path.clip == "W*") "\nW* n" else "\nW n")
        operations += text.toByteArray()
    }

    fun enter(form: PdfSourceForm, objects: PdfSourceObjects): Boolean {
        val written = form.dictionary[PdfFormKeys.MATRIX]
        if (written != null) {
            val numbers = objects.numbers(written, MATRIX_SIZE) ?: return false
            concat(numbers.values(), "${numbers.joinToString(" ")} cm".toByteArray(Charsets.ISO_8859_1))
        }
        val box = objects.numbers(form.dictionary[PdfFormKeys.BOX], BOX_SIZE) ?: return false
        val (left, bottom, right, top) = box
        val path = PdfDrawPath()
        val outline = "$left $bottom m\n$right $bottom l\n$right $top l\n$left $top l\nh"
        path.operations += PdfDrawPath.Operation(BOX, box.values(), outline.toByteArray(Charsets.ISO_8859_1))
        path.clip = "W"
        clip(path)
        return true
    }

    private fun cornersOf(operation: PdfDrawPath.Operation): DoubleArray? {
        val v = operation.values
        if (v.size != BOX_SIZE) return null
        return when (operation.operator) {
            BOX -> v
            "re" -> doubleArrayOf(v[0], v[1], v[0] + v[2], v[1] + v[3])
            else -> null
        }
    }

    private fun isUpright(): Boolean =
        abs(matrix[1]) < EPSILON && abs(matrix[2]) < EPSILON || abs(matrix[0]) < EPSILON && abs(matrix[3]) < EPSILON

    private fun mapped(corners: DoubleArray): DoubleArray {
        val m = matrix
        val firstX = m[0] * corners[0] + m[2] * corners[1] + m[4]
        val firstY = m[1] * corners[0] + m[3] * corners[1] + m[5]
        val secondX = m[0] * corners[2] + m[2] * corners[3] + m[4]
        val secondY = m[1] * corners[2] + m[3] * corners[3] + m[5]
        return doubleArrayOf(min(firstX, secondX), min(firstY, secondY), max(firstX, secondX), max(firstY, secondY))
    }

    private fun contains(outer: DoubleArray, inner: DoubleArray): Boolean =
        outer[0] <= inner[0] + TOLERANCE && outer[1] <= inner[1] + TOLERANCE && outer[2] >= inner[2] - TOLERANCE && outer[3] >= inner[3] - TOLERANCE

    companion object {
        private const val BOX = "box"
        private const val BOX_SIZE = 4
        private const val MATRIX_SIZE = 6
        private const val EPSILON = 1e-6
        private const val TOLERANCE = 1e-3
        private val IDENTITY = doubleArrayOf(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)

        private fun List<PdfNumber>.values() = DoubleArray(size) { this[it].doubleValue() }
    }
}
