package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfIndirectReference
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfObject
import java.util.BitSet

internal class PdfPartUses(private val objects: PdfSourceObjects, private val most: Int, private val mostSteps: Int, private val isHidden: (layer: PdfObject?) -> Boolean) {
    class Shared {
        val judged = HashMap<Pair<Int, Any>, ArrayDeque<Way>>()
        var steps = 0
    }

    inner class Around(own: PdfDictionary, private val outer: Around?) {
        val shared: Shared = outer?.shared ?: Shared()
        val lists = PdfFormKeys.CATEGORIES.map { dictionary(own[it]) }
        val hidden: Set<PdfName> = hiddenIn(own[PdfFormKeys.PROPERTIES]).let { here ->
            if (outer == null) here else here + outer.hidden.filter { lists[PROPERTIES]?.get(it) == null }
        }
        val isHiding: Boolean by lazy { hidden.isNotEmpty() || holdsAny { _, part -> hidesInside(part) } && holdsWhatNeedsAVersion() }
        val ways = HashMap<Pair<Int, Any>, Way>()

        fun find(category: Int, name: PdfName): PdfObject? {
            var around: Around? = this
            while (around != null) around = around.lists[category]?.get(name)?.let { return it } ?: around.outer
            return null
        }

        fun names(): Map<PdfName, Int> {
            val names = HashMap<PdfName, Int>()
            for (around in generateSequence(this) { it.outer }) for ((category, list) in around.lists.withIndex()) for (name in list?.keys.orEmpty()) names.merge(name, 1 shl category, Int::or)
            return names
        }

        fun meaningOf(category: Int, name: PdfName): Any? = if (category == PROPERTIES) name in hidden else find(category, name)?.let { it as? PdfIndirectReference ?: "$it" }

        private fun holdsAny(isSuch: (category: Int, part: PdfObject) -> Boolean): Boolean = PdfFormKeys.HOLDING.any { category ->
            val list = lists[category]
            list?.keys.orEmpty().any { name -> list?.get(name)?.let { isSuch(category, it) } == true }
        }

        private fun holdsWhatNeedsAVersion(): Boolean {
            val undecided = ArrayList<Way>()
            val isDecided = holdsAny { category, part ->
                val way = if (isPlain(category, part, this)) null else wayTo(category, part, this)
                if (way != null && way.use.needsAVersion == null) undecided += way
                way?.use?.needsAVersion == true
            }
            if (isDecided) return true
            judgeNeeds(undecided)
            return undecided.any { it.needsAVersion }
        }
    }

    data class Ask(val category: Int, val name: PdfName)

    class Use(
        val asks: List<Ask>, val isPlain: Boolean, val isAsking: Boolean = false, val isAboveAHider: Boolean = false, val isAboveABorrower: Boolean = false, val isEndless: Boolean = false,
        valueOf: (Ask) -> Any? = { null }
    ) {
        val meaning: Map<Ask, Any?> by lazy { if (isPlain) emptyMap() else asks.associateWith(valueOf) }
        var needsAVersion: Boolean? = if (isAsking || !isAboveAHider) isAsking else null
        var circle: Set<Any>? = if (isAboveABorrower) null else emptySet()
    }

    inner class Way(val category: Int, val part: Any, val around: Around, private val place: Int, private val given: PdfDictionary?) {
        val source: PdfDictionary by lazy {
            given ?: PdfIndirectReference(part as Int).let { if (category == FONT) dictionary(it) else objects.stream(it)?.dictionary } ?: PdfDictionary()
        }
        val contents: List<Int> by lazy { if (category == FONT) glyphsOf(source).values.toList() else listOf(part as Int) }
        private val own by lazy { dictionary(source[PdfFormKeys.RESOURCES]) }
        private val isAlone: Boolean get() = category == FONT && own != null
        var settled: Use? = around.shared.judged[category to part]?.find(::isSameAs)?.use
            private set
        val scope: Around by lazy { own?.let { Around(it, around.takeUnless { isAlone }) } ?: around }
        val inside: Around by lazy { own?.takeIf { use.isPlain && use.asks.isEmpty() }?.let { rootOf(source[PdfFormKeys.RESOURCES], it) } ?: scope }
        val use: Use get() = settled ?: when {
            place == 0 -> judged()
            askingNothing[place] -> if (aboveABorrower[place]) PLAIN_ABOVE_A_BORROWER else PLAIN
            else -> recent.of(place, { it != null && isSameHere(it) }) { judged().takeIf { it.asks.size <= MOST_KEPT_ASKS } } ?: checkNotNull(settled)
        }.also { settled = it }
        val circle: Set<Any>? get() = use.circle ?: Circles(listOf(this)).run { if (areFollowed()) changing[part].orEmpty() else null }.also { if (!use.isPlain) use.circle = it }
        val needsAVersion: Boolean get() = use.needsAVersion ?: run {
            judgeNeeds(listOf(this))
            (use.needsAVersion ?: true).also { use.needsAVersion = it }
        }
        val mark: Int by lazy { use.asks.sumOf { ask -> ask.hashCode() * 31 + meaningOf(ask).hashCode() } }

        fun meaningOf(ask: Ask): Any? = around.meaningOf(ask.category, ask.name)

        private fun isSameHere(other: Use): Boolean =
            !other.isEndless && if (other.isPlain) other.asks.none { it.name in around.hidden } else other.meaning.all { (ask, value) -> meaningOf(ask) == value }

        private fun isSameAs(known: Way): Boolean = around === known.around || known.use.asks.all { meaningOf(it) == known.meaningOf(it) }

        fun meansTheSameAs(other: Way): Boolean = use.asks.size == other.use.asks.size && isSameAs(other)

        fun asksOutside(category: Int, name: PdfName): Boolean =
            !isAlone && !(category == COLOR_SPACE && name in BUILT_IN_SPACES) && (own == null || scope.lists[category]?.get(name) == null)

        fun settle(use: Use) {
            settled = use
            if (!use.isPlain || place == 0) return
            remember(place, use)
            around.ways -= category to part
        }

        fun share() {
            val known = around.shared.judged.getOrPut(category to part, ::ArrayDeque)
            if (known.size == MOST_SHARED) known.removeFirst()
            known += this
        }

        private fun judged(): Use {
            var known = emptySet<Ask>()
            var left = most
            while (true) {
                val walk = Walk(known, left)
                if (!walk.isFinishedFrom(this)) return endless()
                left -= walk.size
                known = walk.unknown() ?: return if (walk.isSettled()) checkNotNull(settled) else endless()
            }
        }
    }

    class Node(val way: Way) {
        val ways = linkedSetOf(way)
        val callers = LinkedHashSet<Node>()
        val asks = ArrayList<Ask>()
        var latest: Ask? = null
        var isAsking = false
        var isAboveAHider = false
        var isAboveABorrower = false
        val isPlain: Boolean by lazy { asks.all { it.category == PROPERTIES && it.name !in way.around.hidden } }

        fun judged() = Use(asks, isPlain, isAsking && !isPlain, isAboveAHider && !isPlain, isAboveABorrower, valueOf = way::meaningOf)
    }

    private inner class Walk(private val known: Set<Ask>, private val limit: Int) {
        private val nodes = LinkedHashMap<Any, Node>()
        private val waiting = ArrayDeque<Node>()
        private val meanings = HashMap<Around, List<Any?>>()
        private val asking = LinkedHashMap<Ask, MutableList<Node>>()
        private var hasMerged = false
        private var isEndless = false
        val size: Int get() = nodes.size

        fun isFinishedFrom(way: Way): Boolean {
            nodeOf(way)
            while (waiting.isNotEmpty() && size <= limit && !isEndless) waiting.removeFirst().let { node -> for (content in node.way.contents) read(node, namesIn(content) ?: node.way.scope.names()) }
            return size <= limit && !isEndless
        }

        private fun isTooMuch(around: Around, steps: Int): Boolean {
            around.shared.steps += steps
            return steps > 0 && around.shared.steps > mostSteps
        }

        fun unknown(): Set<Ask>? = if (hasMerged && !known.containsAll(asking.keys)) known + asking.keys else null

        fun isSettled(): Boolean {
            if (!areNamesSpread()) return false
            for (node in nodes.values) if (node.asks.isNotEmpty()) node.isAboveABorrower = true
            spread({ it.isAsking && !it.isPlain }) { it.isAsking = !it.isPlain }
            spread({ it.isAboveAHider }) { it.isAboveAHider = true }
            spread({ it.isAboveABorrower }) { it.isAboveABorrower = true }
            for (node in nodes.values) node.judged().let { use -> for (way in node.ways) way.settle(use) }
            for (node in nodes.values) if (!node.isPlain) node.way.share()
            return true
        }

        private fun areNamesSpread(): Boolean {
            for ((ask, direct) in asking) {
                val reached = ArrayDeque(direct)
                while (reached.isNotEmpty()) {
                    val node = reached.removeLast()
                    if (node.latest === ask) continue
                    node.latest = ask
                    if (!node.way.asksOutside(ask.category, ask.name)) continue
                    node.asks += ask
                    reached += node.callers
                    if (isTooMuch(node.way.around, node.callers.size)) return false
                }
            }
            return true
        }

        private fun spread(isSuch: (Node) -> Boolean, mark: (Node) -> Unit) {
            val marked = ArrayDeque(nodes.values.filter(isSuch))
            while (marked.isNotEmpty()) for (caller in marked.removeFirst().callers) if (!isSuch(caller)) {
                mark(caller)
                if (isSuch(caller)) marked += caller
            }
        }

        private fun nodeOf(way: Way): Node {
            val meaning = meanings.getOrPut(way.around) { known.map { (category, name) -> way.around.meaningOf(category, name) } }
            val node = nodes.getOrPut(way.part to meaning) { Node(way).also(waiting::add) }
            if (node.ways.add(way)) hasMerged = true
            return node
        }

        private fun read(node: Node, names: Map<PdfName, Int>) {
            for ((name, bits) in names) for (category in PdfFormKeys.CATEGORIES.indices) if (PdfFormKeys.hasBit(bits, category)) {
                note(node, Ask(category, name))
                if (category == PROPERTIES && name in node.way.scope.hidden) node.isAsking = true
                if (category in PdfFormKeys.HOLDING) node.way.scope.find(category, name)?.let { follow(node, category, it) }
            }
        }

        private fun note(node: Node, ask: Ask) {
            if (!node.way.asksOutside(ask.category, ask.name)) return
            val nodes = asking.getOrPut(ask) { ArrayList(1) }
            if (nodes.lastOrNull() !== node) nodes += node
        }

        private fun follow(node: Node, category: Int, value: PdfObject) {
            if (!node.isAboveAHider && hidesInside(value)) node.isAboveAHider = true
            val layers = layersAskedBy(category, value, node.way.scope)
            if (layers?.isNotEmpty() == true || aboveABorrower[placeOf(category, value)]) node.isAboveABorrower = true
            for (layer in layers.orEmpty()) note(node, layer)
            val next = (if (layers == null) wayTo(category, value, node.way.scope) else null) ?: return
            val use = next.settled
            isEndless = isEndless || isTooMuch(node.way.around, steps = 1)
            if (use == null) {
                nodeOf(next).callers += node
                return
            }
            for (ask in use.asks) note(node, ask)
            isEndless = isEndless || use.isEndless
            node.isAsking = node.isAsking || use.isAsking
            node.isAboveAHider = node.isAboveAHider || use.isAboveAHider
            node.isAboveABorrower = node.isAboveABorrower || use.isAboveABorrower
        }
    }

    private class Met(val way: Way, val isStart: Boolean) {
        val callers = LinkedHashSet<Met>()
    }

    private inner class Circles(private val starts: List<Way>) {
        private val met = ArrayList<Met>()
        private val waiting = ArrayDeque<Met>()
        private val byMeaning = HashMap<Pair<Any, Int>, MutableList<Met>>()
        private val drawn = LinkedHashMap<Any, MutableSet<Any>>()
        private val different = HashSet<Any>()
        private var isStartInNeed = false
        val changing: Map<Any, Set<Any>> by lazy { PdfCircles.of(drawn).filter { it.any(different::contains) }.flatMap { circle -> circle.map { it to circle } }.toMap() }

        fun areFollowed(): Boolean {
            for (start in starts) meet(start, isStart = true)
            while (waiting.isNotEmpty()) {
                if (met.size > most) return false
                val one = waiting.removeFirst()
                for (next in waysIn(one.way)) if (next.use.isAboveABorrower) {
                    meet(next, isStart = false).callers += one
                    drawn.getValue(one.way.part) += next.part
                }
            }
            for (one in met) if (!one.way.use.isPlain && one.way.part !in changing) one.way.use.circle = emptySet()
            return true
        }

        private fun meet(way: Way, isStart: Boolean): Met {
            val alike = byMeaning.getOrPut(way.part to way.mark, ::ArrayList)
            alike.find { it.way.meansTheSameAs(way) }?.let { return it }
            if (way.part !in drawn) drawn[way.part] = LinkedHashSet() else if (way.category != PATTERN) different += way.part
            return Met(way, isStart).also {
                alike += it
                met += it
                waiting += it
            }
        }

        fun settleNeeds() {
            for (one in met) {
                if (one.way.use.needsAVersion ?: (one.way.part in changing && one.way.part in one.way.circle.orEmpty())) spreadNeed(one)
                if (isStartInNeed) return
            }
            for (one in met) if (one.way.use.needsAVersion == null) one.way.use.needsAVersion = false
        }

        private fun spreadNeed(from: Met) {
            val needing = ArrayDeque(listOf(from))
            while (needing.isNotEmpty()) needing.removeFirst().let { one ->
                one.way.use.needsAVersion = true
                isStartInNeed = isStartInNeed || one.isStart
                needing += one.callers.filter { it.way.use.needsAVersion == null }
            }
        }
    }

    private val contents = PdfRecentValues<Map<PdfName, Int>?>(MAX_KEPT_NAMES) { it?.size ?: 0 }
    private val recent = PdfRecentValues<Use?>(MAX_KEPT_NAMES) { use -> use?.let { it.meaning.size + it.asks.size } ?: 0 }
    private val listed by lazy { PdfListedForms(objects) { hiddenIn(it[PdfFormKeys.PROPERTIES]).isNotEmpty() } }
    private val hiddenNames = PdfRecentValues<Set<PdfName>>(MAX_KEPT_NAMES) { it.size }
    private val hiddenParts = PdfKnownAnswers()
    private val roots = LinkedHashMap<Any, Around>(KEPT_ROOTS, LOAD_FACTOR, true)
    private val partNumbers = PdfRecentValues<Int>(MAX_KEPT_NAMES) { 1 }
    private val holdingNothing = BitSet()
    private val holdingItself = BitSet()
    private val askingNothing = BitSet()
    private val aboveABorrower = BitSet()
    private val askingForLayers = PdfRecentValues<List<Ask>>(MAX_KEPT_NAMES) { it.size }

    fun dictionary(of: PdfObject?): PdfDictionary? =
        (objects.value(of) as? PdfDictionary)?.let { if (objects.stream(of) == null) it else it.copy(leftOut = PdfSourceChanges.STREAM_KEYS) }

    fun beginPage() {
        roots.values.removeAll { it.shared.steps > mostSteps }
        for (root in roots.values) root.shared.steps = 0
    }

    fun rootOf(resources: PdfObject?, own: PdfDictionary): Around {
        val lists = PdfFormKeys.CATEGORIES.map { own[it] }
        val key: Any = objects.placeOf(resources).takeIf { it > 0 } ?: lists.takeIf { all -> all.none { it is PdfDictionary } } ?: return Around(own, null)
        return roots[key] ?: Around(own, null).also {
            if (roots.size == KEPT_ROOTS) roots.keys.remove(roots.keys.first())
            roots[key] = it
        }
    }

    fun rootWay(category: Int, part: Any, source: PdfDictionary): Way =
        Way(category, part, Around(PdfDictionary(), null), if (part is Int) placeOf(category, PdfIndirectReference(part)) else 0, source)

    fun wayTo(category: Int, value: PdfObject, around: Around): Way? {
        val place = placeOf(category, value)
        if (place == 0) return dictionary(value)?.let { inPlace(category, it, around) }
        if (holdingNothing[place]) return null
        val number = numberAt(place, category, value as PdfIndirectReference)
        return if (number > 0) around.ways.getOrPut(category to number) { Way(category, number, around, place, given = null) } else null
    }

    private fun inPlace(category: Int, value: PdfDictionary, around: Around): Way? {
        val number = if (category == FONT) 0 else numberOf(category, value)
        val part: Any = if (number > 0) number else if (category == FONT && value[PdfFormKeys.GLYPHS] != null) "$value" else return null
        return around.ways.getOrPut(category to part) { Way(category, part, around, place = 0, value.takeIf { category == FONT }) }
    }

    private fun numberAt(place: Int, category: Int, value: PdfIndirectReference): Int {
        if (holdingItself[place]) return value.objNumber
        return partNumbers.known(place) ?: numberOf(category, value).also { number ->
            when (number) {
                0 -> holdingNothing.set(place)
                value.objNumber -> holdingItself.set(place)
                else -> partNumbers.keep(place, number)
            }
        }
    }

    private fun numberOf(category: Int, value: PdfObject): Int = when {
        category == FORM && isHiddenPart(value) -> 0
        category != FONT -> PdfFormKeys.partsOf(category, value, objects).singleOrNull()?.number ?: 0
        dictionary(value)?.get(PdfFormKeys.GLYPHS) == null -> 0
        else -> objects.placeOf(value)
    }

    fun isHiddenPart(part: PdfObject): Boolean =
        part is PdfIndirectReference && part.objNumber > 0 && hiddenParts.of(part.objNumber) { isHidden(objects.stream(part)?.dictionary?.get(PdfFormKeys.OPTIONAL)) }

    fun isPlain(category: Int, value: PdfObject, around: Around): Boolean =
        layersAskedBy(category, value, around) != null || wayTo(category, value, around)?.use?.isPlain != false

    fun askedBy(category: Int, value: PdfObject, around: Around): List<Ask> = layersAskedBy(category, value, around) ?: wayTo(category, value, around)?.use?.asks.orEmpty()

    fun namesIn(content: Int): Map<PdfName, Int>? = contents.of(content) { objects.contentInPassing(content, MAX_BYTES)?.let(PdfContentRules::names) }

    fun glyphsOf(font: PdfDictionary): Map<PdfName, Int> =
        dictionary(font[PdfFormKeys.GLYPHS])?.let { glyphs -> glyphs.keys.mapNotNull { name -> objects.stream(glyphs[name])?.let { name to it.number } }.toMap() }.orEmpty()

    fun hidesInside(part: PdfObject): Boolean = listed.leadsToSought(part)

    fun mayReturnTo(part: Int): Boolean = listed.isInCircle(part) && hidesInside(PdfIndirectReference(part))

    private fun judgeNeeds(starts: List<Way>) {
        val circles = Circles(starts)
        if (circles.areFollowed()) circles.settleNeeds()
    }

    private fun waysIn(way: Way): List<Way> = way.contents.flatMap { content ->
        (namesIn(content) ?: way.inside.names()).flatMap { (name, bits) ->
            PdfFormKeys.HOLDING.filter { PdfFormKeys.hasBit(bits, it) }.mapNotNull { category -> way.inside.find(category, name)?.let { wayTo(category, it, way.inside) } }
        }
    }

    private fun layersAskedBy(category: Int, value: PdfObject, around: Around): List<Ask>? {
        val place = placeOf(category, value)
        if (place == 0) return null
        return if (askingNothing[place] || holdingNothing[place]) emptyList() else askingForLayers.known(place)?.takeIf { layers -> layers.none { it.name in around.hidden } }
    }

    private fun placeOf(category: Int, value: PdfObject): Int = if (value is PdfIndirectReference) value.objNumber * PdfFormKeys.CATEGORIES.size + category else 0

    private fun remember(place: Int, use: Use) {
        if (use.asks.isEmpty()) askingNothing.set(place) else askingForLayers.keep(place, use.asks)
        if (use.isAboveABorrower) aboveABorrower.set(place)
    }

    private fun hiddenIn(properties: PdfObject?): Set<PdfName> {
        fun read(): Set<PdfName> = dictionary(properties)?.let { named -> named.keys.filterTo(HashSet()) { isHidden(named[it]) } }?.ifEmpty { null }.orEmpty()
        return if (properties is PdfIndirectReference) hiddenNames.of(properties.objNumber) { read() } else read()
    }

    private fun endless() = Use(emptyList(), isPlain = false, isAsking = true, isAboveAHider = true, isAboveABorrower = true, isEndless = true)

    companion object {
        private val PLAIN = Use(emptyList(), isPlain = true)
        private val PLAIN_ABOVE_A_BORROWER = Use(emptyList(), isPlain = true, isAboveABorrower = true)
        private const val KEPT_ROOTS = 16
        private const val LOAD_FACTOR = 0.75f
        private const val MAX_BYTES = 16 * 1024 * 1024
        private const val MAX_KEPT_NAMES = 16 * 1024
        private const val MOST_KEPT_ASKS = 100
        private const val MOST_SHARED = 16
        const val MOST_STEPS = 32_000_000
        private val BUILT_IN_SPACES = listOf("DeviceGray", "DeviceRGB", "DeviceCMYK", "Pattern").map(::PdfName).toSet()
        private val COLOR_SPACE = PdfFormKeys.CATEGORIES.indexOf(PdfFormKeys.COLOR_SPACE)
        private val PROPERTIES = PdfFormKeys.CATEGORIES.indexOf(PdfFormKeys.PROPERTIES)
        val FORM = PdfFormKeys.CATEGORIES.indexOf(PdfFormKeys.X_OBJECT)
        val PATTERN = PdfFormKeys.CATEGORIES.indexOf(PdfFormKeys.PATTERN)
        val STATE = PdfFormKeys.CATEGORIES.indexOf(PdfFormKeys.GRAPHICS_STATE)
        val FONT = PdfFormKeys.CATEGORIES.indexOf(PdfFormKeys.FONT)
    }
}
