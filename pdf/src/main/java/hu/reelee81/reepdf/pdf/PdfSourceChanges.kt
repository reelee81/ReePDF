package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfArray
import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfIndirectReference
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfNumber
import hu.reelee81.reepdf.core.PdfObject

internal class PdfSourceChanges(private val objects: PdfSourceObjects, private val most: Int = LEAST_LIMIT + objects.count * USES_OF_AN_OBJECT, private val mostSteps: Int = PdfPartUses.MOST_STEPS) {
    class Change(val dictionary: PdfDictionary, val content: PdfByteText? = null)

    class PageChange(val resources: PdfObject?, val content: PdfByteText?)

    private class Circle(val parts: Set<Any>, val forms: Set<Any>, val fonts: Set<Any>) {
        fun startedFor(way: PdfPartUses.Way): Set<Any> = if (way.part !in parts) emptySet() else if (way.category == PdfPartUses.FONT) fonts else forms + fonts

        fun with(way: PdfPartUses.Way): Circle = when {
            way.part !in parts || way.category == PdfPartUses.PATTERN -> this
            way.category == PdfPartUses.FONT -> Circle(parts, emptySet(), fonts + way.part)
            else -> Circle(parts, forms + way.part, fonts)
        }
    }

    private class Lists(val own: PdfDictionary?, val others: Map<PdfName, Map<PdfName, PdfName>>)

    private val optional by lazy { PdfOptionalContent.of(objects) }
    private val uses by lazy { PdfPartUses(objects, most, mostSteps) { optional?.isHidden(it) == true } }
    private var versions = 0

    val mayHide: Boolean get() = optional != null

    fun of(number: Int, source: PdfDictionary, isStream: Boolean, copier: PdfPageCopier, depth: Int): Change? {
        val work = Work(copier, depth)
        val change = if (!mayHide) null else if (isStream) work.plainPart(number, source) else work.plainFont(number, PdfIndirectReference(number), source)
        val finished = work.finished(change?.dictionary ?: source) ?: return change
        return Change(finished, change?.content)
    }

    fun ofPage(resources: PdfObject?, streams: () -> List<Int>, copier: PdfPageCopier): PageChange {
        versions = 0
        if (mayHide) uses.beginPage()
        val work = Work(copier, first = 1)
        val own = if (mayHide) uses.dictionary(resources) else null
        val around = own?.let { uses.rootOf(resources, it) }?.takeIf { it.isHiding }
        val content = around?.let { objects.wholeContent(streams()) } ?: return PageChange((resources as? PdfDictionary)?.let(work::finished), null)
        val visible = withoutHidden(content, around)
        val lists = work.listsFor(around, own, PdfContentRules.names(visible) ?: around.names(), isVersion = false, isOther = false)
        val drawn = PdfContentRules.renamed(visible, lists.others)
        return PageChange((lists.own ?: resources as? PdfDictionary)?.let(work::finished) ?: lists.own, drawn.takeIf { it !== content })
    }

    private fun contentOf(number: Int): PdfByteText = objects.content(number, Int.MAX_VALUE) ?: throw OutOfMemoryError()

    private fun withoutHidden(content: PdfByteText, around: PdfPartUses.Around): PdfByteText = PdfHiddenContent.without(around.hidden, content) { name ->
        objects.name(uses.dictionary(around.find(PdfPartUses.FONT, name))?.get(SUBTYPE)) == "Type3"
    } ?: content

    private inner class Work(private val copier: PdfPageCopier, private val first: Int) {
        private var circle = NO_CIRCLE
        private var nesting = 0
        private val depth: Int get() = first + nesting

        fun plainPart(number: Int, source: PdfDictionary): Change? =
            plain(if (source[PATTERN_KIND] == null) PdfPartUses.FORM else PdfPartUses.PATTERN, number, source) { uses.mayReturnTo(number) }

        fun plainFont(font: Any, value: PdfObject, source: PdfDictionary): Change? =
            if (source[PdfFormKeys.GLYPHS] == null) null else plain(PdfPartUses.FONT, font, source) { uses.hidesInside(value) }

        private fun plain(category: Int, part: Any, source: PdfDictionary, mayReturn: () -> Boolean): Change? {
            val around = uses.dictionary(source[PdfFormKeys.RESOURCES])?.let { uses.rootOf(source[PdfFormKeys.RESOURCES], it) } ?: return null
            val isReturning = mayReturn()
            if (!isReturning && !around.isHiding) return null
            val way = uses.rootWay(category, part, source)
            if (way.use.isEndless) return nothingFor(way)
            if (!way.use.isPlain) return null
            val parts = if (isReturning) way.circle ?: return nothingFor(way) else emptySet()
            return if (parts.isEmpty() && !around.isHiding) null else within(way, parts) { changed(way, isVersion = false) }
        }

        private fun <T> within(way: PdfPartUses.Way, parts: Set<Any>, draw: () -> T): T {
            val outer = circle
            circle = (if (parts === outer.parts) outer else Circle(parts, emptySet(), emptySet())).with(way)
            nesting++
            return draw().also {
                nesting--
                circle = outer
            }
        }

        private fun changed(way: PdfPartUses.Way, isVersion: Boolean): Change? {
            val contents = way.contents.map(::contentOf)
            val visible = contents.map { withoutHidden(it, way.inside) }
            val isOther = visible.indices.any { visible[it] !== contents[it] }
            val lists = listsFor(way.inside, uses.dictionary(way.source[PdfFormKeys.RESOURCES]), namesIn(visible) ?: way.inside.names(), isVersion, isOther)
            if (lists.own == null && !isOther) return null
            val drawn = visible.map { PdfContentRules.renamed(it, lists.others) }
            val source = if (lists.own == null) way.source else way.source.with(PdfFormKeys.RESOURCES, lists.own)
            if (way.category != PdfPartUses.FONT) return Change(source, drawn.single())

            val glyphs = checkNotNull(uses.dictionary(source[PdfFormKeys.GLYPHS])).copy()
            uses.glyphsOf(source).entries.forEachIndexed { index, (name, number) ->
                if (drawn[index] !== contents[index]) glyphs.put(name, copier.writeChanged(complete(Change(PdfSourceForm(number, objects).dictionary, drawn[index])), depth))
            }
            return Change(source.with(PdfFormKeys.GLYPHS, glyphs))
        }

        private fun namesIn(contents: List<PdfByteText>): Map<PdfName, Int>? {
            val names = HashMap<PdfName, Int>()
            for (content in contents) for ((name, bits) in PdfContentRules.names(content) ?: return null) names.merge(name, bits, Int::or)
            return names
        }

        fun listsFor(around: PdfPartUses.Around, own: PdfDictionary?, used: Map<PdfName, Int>, isVersion: Boolean, isOther: Boolean): Lists {
            val versions = PdfFormKeys.CATEGORIES.map { HashMap<PdfName, PdfObject>() }
            val asked = HashMap<PdfName, Int>()
            for (category in PdfFormKeys.HOLDING) for ((name, bits) in used) if (PdfFormKeys.hasBit(bits, category)) {
                val value = around.find(category, name) ?: continue
                val version = entry(category, value, around)
                if (version != null) versions[category][name] = version else for ((next, nextName) in uses.askedBy(category, value, around)) asked.merge(nextName, 1 shl next, Int::or)
            }
            if (!(isVersion && isOther) && versions.all { it.isEmpty() }) return NO_LISTS

            val taken by lazy { HashSet(used.keys + asked.keys) }
            val others = HashMap<PdfName, HashMap<PdfName, PdfName>>()
            var lists = own
            for ((category, key) in PdfFormKeys.CATEGORIES.withIndex()) {
                val known = if (own == null) null else around.lists[category]
                val list = PdfDictionary()
                for (name in PdfFormKeys.DEFAULT_COLORS) around.lists[category]?.get(name)?.let { list.put(name, it) }
                for (name in used.keys + asked.keys) {
                    val isAsked = PdfFormKeys.hasBit(asked[name] ?: 0, category)
                    if (isAsked || PdfFormKeys.hasBit(used[name] ?: 0, category)) around.find(category, name)?.let { list.put(name, it) }
                    val version = versions[category][name] ?: continue
                    val other = if (isAsked) generateSequence(1) { it + 1 }.map { PdfName("${name.value}_$it") }.first(taken::add) else name
                    if (isAsked) others.getOrPut(key, ::HashMap)[name] = other
                    list.put(other, version)
                }
                if (list.keys.any { list[it] !== known?.get(it) }) {
                    lists = (lists ?: PdfDictionary()).with(key, written(listed(key, list) ?: list))
                } else if (list.keys.size < (known?.keys?.size ?: 0) && (isVersion || own?.get(key) is PdfDictionary)) {
                    lists = lists?.with(key, list)
                }
            }
            return Lists(lists.takeIf { it !== own }, others)
        }

        private fun entry(category: Int, value: PdfObject, around: PdfPartUses.Around): PdfObject? {
            if (circle.parts.isEmpty() && uses.isPlain(category, value, around)) return null
            val version = uses.wayTo(category, value, around)?.let(::versionFor) ?: return null
            if (category != PdfPartUses.STATE) return version
            val state = checkNotNull(uses.dictionary(value))
            val mask = checkNotNull(uses.dictionary(state[PdfFormKeys.SOFT_MASK]))
            return written(state.with(PdfFormKeys.SOFT_MASK, mask.with(PdfFormKeys.MASK_FORM, version)))
        }

        private fun versionFor(way: PdfPartUses.Way): PdfObject? {
            val started = circle.startedFor(way)
            if (started.isEmpty() && !way.needsAVersion) return null
            if (way.part in started || nesting >= MAX_NESTING) return copier.writeChanged(nothingFor(way), depth)
            return copier.variantOf(listOf(way.part, way.use.meaning, started), depth) {
                val parts = if (way.use.isEndless || versions++ >= most) null else if (started.isEmpty()) way.circle else circle.parts
                if (parts == null) nothingFor(way) else within(way, parts) { changed(way, isVersion = true) }?.let(::complete)
            }
        }

        private fun nothingFor(way: PdfPartUses.Way): Change = when (way.category) {
            PdfPartUses.FONT -> Change(way.source.with(PdfFormKeys.GLYPHS, PdfDictionary()))
            PdfPartUses.PATTERN -> NO_PATTERN
            else -> NOTHING
        }

        private fun complete(change: Change): Change = Change(finished(change.dictionary) ?: change.dictionary, change.content)

        private fun written(dictionary: PdfDictionary): PdfObject = copier.writeChanged(Change(dictionary), depth)

        fun finished(source: PdfDictionary): PdfDictionary? {
            if (isLayer(source)) return source.copy(leftOut = CONDITIONS)
            PdfIdentityMaps.of(source, objects)?.let { maps ->
                return source.with(PdfIdentityMaps.ENCODING, copier.writeChanged(Change(PdfIdentityMaps.ENCODING_ENTRIES, maps.encoding), depth))
                    .with(PdfIdentityMaps.UNICODE, copier.writeChanged(Change(PdfIdentityMaps.UNICODE_ENTRIES, maps.unicode), depth))
            }
            return source.withOthers { key, value -> if (key in LISTS) otherList(key, value) else inPlace(value) }
        }

        private fun isLayer(source: PdfDictionary): Boolean {
            val type = objects.name(source[TYPE])
            return type in LAYER_TYPES || type == null && (objects.value(source[USAGE]) as? PdfDictionary)?.keys.orEmpty().any(USES::contains)
        }

        private fun inPlace(value: PdfObject): PdfObject? = (value as? PdfDictionary)?.let { fontInPlace(it) ?: finished(it) }

        private fun otherList(key: PdfName, list: PdfObject): PdfObject? = when {
            list is PdfDictionary -> listed(key, list)
            key == PdfFormKeys.X_OBJECT && mayHide && list is PdfIndirectReference && list.objNumber > 0 -> copier.variantOf(list, depth) { uses.dictionary(list)?.let { listed(key, it) }?.let(::Change) }
            else -> null
        }

        private fun listed(key: PdfName, list: PdfDictionary): PdfDictionary? =
            list.withOthers { _, part -> if (key == PdfFormKeys.X_OBJECT && mayHide && uses.isHiddenPart(part)) nothingInsteadOf(part) else inPlace(part) }

        private fun nothingInsteadOf(part: PdfObject): PdfObject {
            val group = objects.stream(part)?.dictionary?.get(PdfFormKeys.GROUP)
            return copier.writeChanged(if (group == null) NOTHING else Change(NOTHING.dictionary.with(PdfFormKeys.GROUP, group), NOTHING.content), depth)
        }

        private fun fontInPlace(font: PdfDictionary): PdfObject? {
            if (!mayHide || font[PdfFormKeys.GLYPHS] == null) return null
            val key = "$font"
            return copier.variantOf(key, depth) { Work(copier, depth).run { plainFont(key, font, font)?.let(::complete) } }
        }
    }

    companion object {
        val STREAM_KEYS = listOf("Filter", "DecodeParms", "Length").map(::PdfName).toSet()
        private const val MAX_NESTING = 128
        private const val LEAST_LIMIT = 50_000
        private const val USES_OF_AN_OBJECT = 4
        private val TYPE = PdfName("Type")
        private val SUBTYPE = PdfName("Subtype")
        private val USAGE = PdfName("Usage")
        private val PATTERN_KIND = PdfName("PatternType")
        private val LAYER_TYPES = setOf("OCG", "OCMD")
        private val USES = listOf("View", "Print", "Export", "Zoom", "Language", "User", "CreatorInfo", "PageElement").map(::PdfName).toSet()
        private val CONDITIONS = listOf("Usage", "Intent", "OCGs", "VE", "P").map(::PdfName).toSet()
        private val LISTS = (PdfFormKeys.CATEGORIES + PdfFormKeys.GLYPHS).toSet()
        private val NO_CIRCLE = Circle(emptySet(), emptySet(), emptySet())
        private val NO_LISTS = Lists(own = null, emptyMap())
        private val SMALL_BOX = PdfArray(listOf(0, 0, 1, 1).map(::PdfNumber))
        private val NOTHING = empty(TYPE to PdfFormKeys.X_OBJECT, SUBTYPE to PdfName("Form"), PdfFormKeys.BOX to SMALL_BOX)
        private val NO_PATTERN = empty(
            TYPE to PdfFormKeys.PATTERN, PATTERN_KIND to PdfNumber(1), PdfName("PaintType") to PdfNumber(1), PdfName("TilingType") to PdfNumber(1),
            PdfFormKeys.BOX to SMALL_BOX, PdfName("XStep") to PdfNumber(1), PdfName("YStep") to PdfNumber(1), PdfFormKeys.RESOURCES to PdfDictionary()
        )

        private fun empty(vararg entries: Pair<PdfName, PdfObject>) = Change(PdfDictionary().apply { for ((key, value) in entries) put(key, value) }, PdfByteText(capacity = 1))

        private fun PdfDictionary.with(key: PdfName, value: PdfObject): PdfDictionary = copy().apply { put(key, value) }

        private inline fun PdfDictionary.withOthers(other: (key: PdfName, value: PdfObject) -> PdfObject?): PdfDictionary? {
            var changed: PdfDictionary? = null
            for (key in keys) this[key]?.let { other(key, it) }?.let { value -> (changed ?: copy().also { changed = it }).put(key, value) }
            return changed
        }
    }
}
