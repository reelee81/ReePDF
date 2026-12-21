package hu.reelee81.reepdf.viewer

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

internal class ViewerSavedEntry(page: Int, val ref: ViewerEditSession.SavedRef, val pieces: List<ViewerSavedMark>) {
    val box: FloatArray? = pieces.mapNotNull { ViewerMarkOrder.boundsIn(it.path, it.width, it.clip) }.reduceOrNull { whole, area ->
        floatArrayOf(min(whole[0], area[0]), min(whole[1], area[1]), max(whole[2], area[2]), max(whole[3], area[3]))
    }

    val copies: List<ViewerMark> by lazy(LazyThreadSafetyMode.NONE) {
        if (pieces.any { it.kind == ViewerMarkKind.TYPED && it.text == null }) return@lazy emptyList()
        pieces.filter { it.clip == null || it.clip.all(Float::isFinite) }
            .map { ViewerMark(page, it.kind, it.color, it.width, it.path, it.text, ViewerRaisedMark(it.id, it.clip)) }
    }
}

internal class ViewerSavedPage(page: Int, saved: ViewerPageMarks, private val fonts: () -> ViewerTextFonts? = { null }) {
    val marks: List<ViewerSavedMark> = saved.marks
    val streams: IntArray = saved.streams
    val labels: List<ViewerLabel> = saved.labels
    private val cuts = HashMap<ViewerMark, List<ViewerMark>>()

    val entries: List<ViewerSavedEntry> by lazy(LazyThreadSafetyMode.NONE) {
        marks.groupBy { ViewerEditSession.SavedRef(page, it.stream, it.id) }.map { (ref, pieces) -> ViewerSavedEntry(page, ref, pieces) }
    }

    private val places: Map<ViewerEditSession.SavedRef, Int> by lazy(LazyThreadSafetyMode.NONE) {
        entries.withIndex().associate { (index, entry) -> entry.ref to index }
    }

    fun placeOf(refs: Set<ViewerEditSession.SavedRef>): Int = refs.mapNotNull(places::get).minOrNull() ?: entries.size

    fun piecesOf(mark: ViewerMark, refs: Set<ViewerEditSession.SavedRef>?, whole: Boolean = false): List<ViewerMark> {
        val looks = looksOf(mark, refs)
        return when {
            looks.any { it.stands } -> looks.map { it.now }
            whole || labels.isEmpty() -> listOf(mark)
            else -> cuts[mark] ?: cut(mark)
        }
    }

    private fun cut(mark: ViewerMark): List<ViewerMark> {
        val id = Random.nextLong().toULong().toString(ID_BASE)
        val pieces = ownersOf(mark).map { label ->
            ViewerMark(mark.page, mark.kind, mark.color, mark.width, mark.path, mark.text, ViewerRaisedMark(id, label.shown))
        }
        if (mark.text == null || fonts() != null) cuts[mark] = pieces
        return pieces
    }

    private fun ownersOf(mark: ViewerMark): List<ViewerLabel> {
        val ink = inkOf(mark.path, mark.text)
        return labels.filter { ViewerMarkOrder.seenArea(mark.kind, ink, mark.width, it.own) != null }
    }

    fun isCut(mark: ViewerMark, refs: Set<ViewerEditSession.SavedRef>?): Boolean {
        val standing = looksOf(mark, refs).filter { it.stands }
        val shown = if (standing.isNotEmpty()) standing.map { it.label } else ownersOf(mark).map { it.shown }
        val labels = shown.map { ViewerSignaturePlacement.framed(it, HAIRLINE) }
        return labels.isNotEmpty() &&
            ViewerMarkHit.flatten(inkOf(mark.path, mark.text)).any { !ViewerSignaturePlacement.covers(labels, ViewerSignaturePlacement.box(it, mark.width)) }
    }

    private fun inkOf(path: ViewerMarkPath, text: ViewerMarkText?): ViewerMarkPath = ViewerMarkOrder.lettersOf(text, fonts()) ?: path

    private fun looksOf(mark: ViewerMark, refs: Set<ViewerEditSession.SavedRef>?): List<Look> {
        val cut = refs.orEmpty().mapNotNull(places::get).flatMap { entries[it].pieces }.filter { piece -> piece.clip?.all(Float::isFinite) == true }
        val reshaped = cut.none { it.kind == mark.kind && it.path.standsWhere(mark.path) }
        return cut.mapNotNull { piece -> restyled(piece, mark, reshaped)?.let { Look(piece, it, it.path.standsWhere(mark.path, ViewerMarkPath.SAME_PLACE)) } }
    }

    private fun restyled(piece: ViewerSavedMark, like: ViewerMark, reshaped: Boolean): ViewerMark? {
        val raised = ViewerRaisedMark(piece.id, piece.clip)
        val (text, changed) = piece.text to like.text
        if (text != null && changed != null) {
            val path = changed.carried(like.path, text)
            return ViewerMark(like.page, like.kind, like.color, 0f, path, text.copy(weight = changed.weight), raised).takeIf { changed.text == text.text }
        }
        val symbol = ViewerFormSymbol.of(like.kind).takeIf { piece.kind.formMark }
        if (symbol == null) return if (piece.kind == like.kind && text == null) ViewerMark(like.page, like.kind, like.color, piece.width, piece.path, null, raised) else null
        val own = ViewerMark(like.page, piece.kind, piece.color, piece.width, piece.path)
        val width = ViewerFormMarks.width(like)
        val look = if (reshaped) ViewerFormMarks.reshaped(own, symbol, like.color, width) else ViewerFormMarks.restyled(own, symbol, like.color, width)
        return ViewerMark(look.page, look.kind, look.color, look.width, look.path, null, raised)
    }

    private class Look(val was: ViewerSavedMark, val now: ViewerMark, val stands: Boolean) {
        val label: FloatArray
            get() = checkNotNull(was.clip)
    }

    private companion object {
        const val HAIRLINE = 0.5f
        const val ID_BASE = 36
    }
}

internal object ViewerMarkOrder {
    val NOTHING = Shown(emptyList(), emptySet())

    class Shown(val marks: List<ViewerMark>, val raised: Set<ViewerEditSession.SavedRef>)

    fun fromTheBottom(
        saved: ViewerSavedPage?,
        added: List<ViewerMark>,
        places: Map<ViewerMark, Set<ViewerEditSession.SavedRef>>,
        whole: Set<ViewerMark> = emptySet(),
        onSaved: (ViewerSavedEntry) -> Unit,
        onAdded: (mark: ViewerMark, pieces: List<ViewerMark>) -> Unit
    ) {
        fun add(mark: ViewerMark) = onAdded(mark, saved?.piecesOf(mark, places[mark], mark in whole) ?: listOf(mark))
        val placed = added.mapNotNull { mark -> places[mark]?.let { (saved?.placeOf(it) ?: 0) to mark } }.sortedBy { it.first }
        var next = 0
        for ((index, entry) in saved?.entries.orEmpty().withIndex()) {
            while (next < placed.size && placed[next].first <= index) add(placed[next++].second)
            onSaved(entry)
        }
        while (next < placed.size) add(placed[next++].second)
        for (mark in added) if (mark !in places) add(mark)
    }

    fun boundsIn(path: ViewerMarkPath, width: Float, clip: FloatArray?): FloatArray? {
        if (path.points.isEmpty()) return null
        val ink = ViewerSignaturePlacement.box(path, width)
        if (clip == null) return ink
        val bounds = floatArrayOf(max(ink[0], clip[0]), max(ink[1], clip[1]), min(ink[2], clip[2]), min(ink[3], clip[3]))
        return bounds.takeIf { it[2] > it[0] && it[3] > it[1] }
    }

    fun seenArea(kind: ViewerMarkKind, path: ViewerMarkPath, width: Float, clip: FloatArray?): FloatArray? {
        val bounds = boundsIn(path, width, clip) ?: return null
        if (clip == null || bounds.contentEquals(ViewerSignaturePlacement.box(path, width))) return bounds
        return ViewerMarkHit.seen(kind, path, width, clip)?.takeIf { it[2] - it[0] > ViewerMarkPath.SAME_PLACE && it[3] - it[1] > ViewerMarkPath.SAME_PLACE }
    }

    fun lettersOf(text: ViewerMarkText?, fonts: ViewerTextFonts?): ViewerMarkPath? = text?.let { typed -> fonts?.font(typed.weight)?.let(typed::letters) }

    fun reaches(kind: ViewerMarkKind, ink: ViewerMarkPath, width: Float, clip: FloatArray?, point: ViewerTextPoint, tolerance: Float): Boolean =
        clip == null || (ViewerMarkHit.within(clip, point.x, point.y, tolerance) && seenArea(kind, ink, width, clip) != null)

    fun touches(
        kind: ViewerMarkKind,
        path: ViewerMarkPath,
        width: Float,
        clip: FloatArray?,
        point: ViewerTextPoint,
        tolerance: Float,
        letters: ViewerMarkPath?
    ): Boolean {
        val (x, y) = point
        if (!ViewerMarkHit.within(clip, x, y, tolerance) || !ViewerMarkHit.hits(kind, path, width, x, y, tolerance)) return false
        if (clip == null) return true
        val near = floatArrayOf(max(clip[0], x - tolerance), max(clip[1], y - tolerance), min(clip[2], x + tolerance), min(clip[3], y + tolerance))
        val seen = seenArea(kind, path, width, near) ?: return false
        return hypot(max(max(seen[0] - x, x - seen[2]), 0f), max(max(seen[1] - y, y - seen[3]), 0f)) <= tolerance &&
            (letters == null || seenArea(kind, letters, width, clip) != null)
    }

    fun shown(
        saved: ViewerSavedPage?,
        added: List<ViewerMark>,
        places: Map<ViewerMark, Set<ViewerEditSession.SavedRef>>,
        kept: Set<ViewerEditSession.SavedRef>,
        hidden: Set<ViewerMark>,
        isVisible: (ViewerEditSession.SavedRef) -> Boolean,
        whole: Set<ViewerMark> = emptySet()
    ): Shown {
        if (kept.isEmpty() && added.none { it in places }) {
            return Shown(added.filter { it !in hidden }.flatMap { saved?.piecesOf(it, null, it in whole) ?: listOf(it) }, emptySet())
        }
        return lifted(saved, added, places, hidden, isVisible, whole) { entry, under, _ ->
            val box = entry.box
            if (box != null && (entry.ref in kept || under.any { meets(it, box) })) entry.copies else emptyList()
        }
    }

    fun written(
        saved: ViewerSavedPage?,
        added: List<ViewerMark>,
        places: Map<ViewerMark, Set<ViewerEditSession.SavedRef>>,
        isVisible: (ViewerEditSession.SavedRef) -> Boolean
    ): Shown = lifted(saved, added, places, emptySet(), isVisible, emptySet()) { entry, _, below -> if (below) entry.copies else emptyList() }

    private fun lifted(
        saved: ViewerSavedPage?,
        added: List<ViewerMark>,
        places: Map<ViewerMark, Set<ViewerEditSession.SavedRef>>,
        hidden: Set<ViewerMark>,
        isVisible: (ViewerEditSession.SavedRef) -> Boolean,
        whole: Set<ViewerMark>,
        copiesOf: (entry: ViewerSavedEntry, under: List<FloatArray>, below: Boolean) -> List<ViewerMark>
    ): Shown {
        val marks = ArrayList<ViewerMark>()
        val raised = LinkedHashSet<ViewerEditSession.SavedRef>()
        val under = ArrayList<FloatArray>()
        var below = false
        fromTheBottom(
            saved, added, places, whole,
            onSaved = { entry ->
                val copies = if (isVisible(entry.ref)) copiesOf(entry, under, below) else emptyList()
                if (copies.isNotEmpty()) {
                    raised += entry.ref
                    marks += copies
                    entry.box?.let(under::add)
                }
            },
            onAdded = { mark, pieces ->
                below = true
                if (mark !in hidden) marks += pieces
                pieces.mapNotNullTo(under) { boundsIn(it.path, it.width, it.raised?.clip) }
            }
        )
        return Shown(marks, raised)
    }

    private fun meets(first: FloatArray, second: FloatArray): Boolean =
        first[0] < second[2] && first[2] > second[0] && first[1] < second[3] && first[3] > second[1]
}
