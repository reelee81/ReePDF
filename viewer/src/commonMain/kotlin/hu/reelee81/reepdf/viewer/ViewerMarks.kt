package hu.reelee81.reepdf.viewer

import kotlin.math.abs

enum class ViewerMarkKind {
    PEN,
    HIGHLIGHTER,
    TEXT_HIGHLIGHT,
    UNDERLINE,
    STRIKETHROUGH,
    SIGNATURE,
    TYPED,
    BOX_X,
    BOX_CHECK,
    BOX_DASH,
    BOX_DOT,
    BOX_SQUARE;

    internal val fills: Boolean
        get() = this == TEXT_HIGHLIGHT || this == UNDERLINE || this == STRIKETHROUGH || this == TYPED || this == BOX_DOT || this == BOX_SQUARE

    internal val formMark: Boolean
        get() = this == BOX_X || this == BOX_CHECK || this == BOX_DASH || this == BOX_DOT || this == BOX_SQUARE

    internal val stretches: Boolean
        get() = this == BOX_SQUARE

    internal val translucent: Boolean
        get() = this == HIGHLIGHTER || this == TEXT_HIGHLIGHT
}

class ViewerMarkPath(val verbs: ByteArray, val points: FloatArray) {
    init {
        require(points.size == verbs.sumOf { pointsOf(it) }) { "The path has ${points.size} coordinates for its verbs" }
    }

    internal fun standsWhere(other: ViewerMarkPath, shift: Float = UNSAVABLE_SHIFT): Boolean =
        verbs.contentEquals(other.verbs) && points.size == other.points.size && points.indices.all { abs(points[it] - other.points[it]) <= shift }

    companion object {
        const val MOVE: Byte = 0
        const val LINE: Byte = 1
        const val CUBIC: Byte = 2
        const val CLOSE: Byte = 3
        const val UNSAVABLE_SHIFT = 0.0005f
        const val SAME_PLACE = 0.01f

        fun pointsOf(verb: Byte): Int = when (verb) {
            MOVE, LINE -> 2
            CUBIC -> 6
            CLOSE -> 0
            else -> throw IllegalArgumentException("Unknown path verb $verb")
        }

        fun quads(corners: FloatArray): ViewerMarkPath {
            val verbs = ByteArray(corners.size / ViewerTextRectangles.QUAD_SIZE * 5) { if (it % 5 == 0) MOVE else if (it % 5 == 4) CLOSE else LINE }
            return ViewerMarkPath(verbs, corners)
        }
    }
}

class ViewerMark(
    val page: Int,
    val kind: ViewerMarkKind,
    val color: Int,
    val width: Float,
    val path: ViewerMarkPath,
    val text: ViewerMarkText? = null,
    val raised: ViewerRaisedMark? = null
) {
    init {
        require((kind == ViewerMarkKind.TYPED) == (text != null)) { "Only a typed mark carries text" }
    }

    internal fun uncut(): ViewerMark = if (raised == null) this else ViewerMark(page, kind, color, width, path, text)
}

class ViewerRaisedMark(val id: String, val clip: FloatArray?)

class ViewerSavedMark(
    val id: String,
    val stream: Int,
    val kind: ViewerMarkKind,
    val color: Int,
    val width: Float,
    val path: ViewerMarkPath,
    val clip: FloatArray? = null,
    val text: ViewerMarkText? = null
)

class ViewerLabel(val shown: FloatArray, val own: FloatArray)

class ViewerPageMarks(val marks: List<ViewerSavedMark>, val streams: IntArray, val labels: List<ViewerLabel> = emptyList()) {
    companion object {
        val NONE = ViewerPageMarks(emptyList(), IntArray(0))
    }
}

class ViewerStreamEdit(val blank: Boolean, val erased: Set<String>) {
    val isOriginal: Boolean
        get() = !blank && erased.isEmpty()

    override fun equals(other: Any?): Boolean = other is ViewerStreamEdit && other.blank == blank && other.erased == erased

    override fun hashCode(): Int = 31 * blank.hashCode() + erased.hashCode()

    companion object {
        val ORIGINAL = ViewerStreamEdit(false, emptySet())
        val BLANK = ViewerStreamEdit(true, emptySet())
    }
}

interface ViewerMarkSource {
    suspend fun pageMarks(page: Int, blank: Boolean): ViewerPageMarks

    suspend fun editStreams(edits: Map<Int, ViewerStreamEdit>)
}

class ViewerEditPlan(
    val added: Map<Int, List<ViewerMark>>,
    val erased: Map<Int, Set<String>>,
    val blankPages: Set<Int>,
    val blankAll: Boolean,
    val erasedPages: Set<Int> = emptySet()
) {
    val isEmpty: Boolean
        get() = added.isEmpty() && erased.isEmpty() && blankPages.isEmpty() && !blankAll
}
