package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfIndirectReference
import hu.reelee81.reepdf.core.PdfName
import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfOptionalContentTest {
    @get:Rule
    val temp = TemporaryFolder()

    private data class Layer(
        val isListed: Boolean = true, val isSwitchedOn: Boolean = false, val isSwitchedOff: Boolean = false, val screen: String? = null, val paper: String? = null,
        val automated: Set<String> = emptySet(), val intent: String? = null
    ) {
        val text: String
            get() {
                val usage = listOf("View" to screen, "Print" to paper).joinToString("") { (event, state) -> state?.let { "/$event<</${event}State/$it>>" }.orEmpty() }
                return "<</Type/OCG/Name(Layer)${if (usage.isEmpty()) "" else "/Usage<<$usage>>"}${intent?.let { "/Intent $it" }.orEmpty()}>>"
            }

        fun views(baseState: String? = null): List<Boolean> {
            val isOnAtFirst = !isSwitchedOff && (baseState != "OFF" || isSwitchedOn)
            fun isOn(state: String?) = when (state) {
                "ON" -> true
                "OFF" -> false
                else -> isOnAtFirst
            }
            if (!isListed || intent !in VIEWED) return List(4) { true }
            return listOf(isOn(screen.takeIf { "View" in automated }), isOn(paper.takeIf { "Print" in automated }), isOn(screen), isOn(paper ?: screen))
        }
    }

    private class Written(private val way: Int, private val first: Int) {
        val objects = ArrayList<String>()

        fun entry(value: String): String = when (way) {
            0 -> value
            1 -> referredTo(value)
            2 -> referredTo(referredTo(value))
            else -> if (value.startsWith("<<")) referredTo(RawPdf.stream("", value.removeSurrounding("<<", ">>"))) else value
        }

        private fun referredTo(value: String): String {
            objects += value
            return " ${first + objects.size - 1} 0 R"
        }
    }

    @Test
    fun aLayerIsHiddenOnlyWhereNeitherTheScreenNorThePaperShowsIt() {
        for (baseState in listOf(null, "ON", "OFF", "Unchanged")) {
            val hidden = judged(ALL, baseState) { isHidden -> ALL.indices.filter { isHidden(FIRST + it) } }
            assertEquals("$baseState", ALL.filter { layer -> layer.views(baseState).none { it } }, hidden.map(ALL::get))
        }
    }

    @Test
    fun everyEntryIsReadHoweverItIsReferredTo() {
        val entries = listOf(
            "properties", "layers", "configuration", "off", "automation", "usages", "event", "category", "named", "automated", "usage", "screen", "shown", "paper", "printed", "intent", "viewed", "type", "members", "policy", "expression", "operator"
        )
        for (way in 0..3) for (varied in entries) {
            val written = Written(way, first = 13)
            fun entry(name: String, value: String) = if (name == varied) written.entry(value) else value
            fun usage(event: String) = entry("usages", "<</Event${entry("event", "/$event")}/Category${entry("category", "[${entry("named", "/$event")}]")}/OCGs${entry("automated", "[7 0 R]")}>>")
            val configuration = "<</OFF${entry("off", "[4 0 R 5 0 R 6 0 R 9 0 R 10 0 R]")}/AS${entry("automation", "[${usage("View")}${usage("Print")}]")}>>"
            val properties = entry("properties", "<</OCGs${entry("layers", "[4 0 R 5 0 R 6 0 R 7 0 R 9 0 R 10 0 R]")}/D${entry("configuration", configuration)}>>")
            val layers = arrayOf(
                "<</Type/OCG>>", "<</Type/OCG/Usage${entry("usage", "<</View${entry("screen", "<</ViewState${entry("shown", "/ON")}>>")}>>")}>>",
                "<</Type/OCG/Intent${entry("intent", "/Design")}>>", "<</Type/OCG/Usage<</View<</ViewState/OFF>>/Print<</PrintState/OFF>>>>>>",
                "<</Type${entry("type", "/OCMD")}/OCGs 4 0 R>>", "<</Type/OCG/Intent[/Design${entry("viewed", "/View")}]>>",
                "<</Type/OCG/Usage<</Print${entry("paper", "<</PrintState${entry("printed", "/ON")}>>")}>>>>",
                "<</Type/OCMD/OCGs${entry("members", "[6 0 R]")}/P${entry("policy", "/AllOff")}>>", "<</Type/OCMD/VE${entry("expression", "[${entry("operator", "/Not")} 6 0 R]")}>>"
            )
            val hidden = opened("/OCProperties$properties", *layers, *written.objects.toTypedArray()) { (4..12).filter(it) }
            assertEquals("$varied, way $way", listOf(4, 7, 8, 9, 11, 12), hidden)
        }
        for (way in 0..2) {
            val written = Written(way, first = 6)
            val properties = "/OCProperties<</OCGs[4 0 R 5 0 R]/D<</BaseState${written.entry("/OFF")}/ON${written.entry("[5 0 R]")}>>>>"
            val hidden = opened(properties, "<</Type/OCG>>", "<</Type/OCG>>", *written.objects.toTypedArray()) { (4..5).filter(it) }
            assertEquals("off at first, way $way", listOf(4), hidden)
        }
    }

    @Test
    fun onlyItsOwnAutomationDecidesAboutALayer() {
        val usages = mapOf(
            "/Event/View/Category[/View]/OCGs[4 0 R]" to true, "/Event/View/Category[/Zoom/View]/OCGs[4 0 R]" to true, "/Event/View/Category[/View]/OCGs 4 0 R" to true, "/Event/View/Category[/View]/OCGs 5 0 R" to true,
            "/Event/View/Category[/View]/OCGs[6 0 R]" to false, "/Event/View/Category[/Zoom]/OCGs[4 0 R]" to false, "/Event/View/Category[]/OCGs[4 0 R]" to false, "/Event/View/OCGs[4 0 R]" to false,
            "/Event/View/Category/View/OCGs[4 0 R]" to false, "/Category[/View]/OCGs[4 0 R]" to false, "/Event/Export/Category[/View]/OCGs[4 0 R]" to false, "/Event/Print/Category[/View]/OCGs[4 0 R]" to false,
            "/Event/View/Category[/View]" to false, "/Event/View/Category[/View]/OCGs[null 7]" to false
        )
        val layer = "<</Type/OCG/Usage<</View<</ViewState/OFF>>/Print<</PrintState/OFF>>>>>>"
        for ((usage, isAutomated) in usages) for (others in listOf("", "null 7<<>>")) {
            val properties = "/OCProperties<</OCGs[4 0 R 6 0 R]/D<</AS[$others<<$usage>><</Event/Print/Category[/Print]/OCGs[4 0 R]>>]>>>>"
            assertEquals("$others $usage", isAutomated, opened(properties, layer, "[4 0 R]", "<</Type/OCG>>") { it(4) })
        }
    }

    @Test
    fun theListsOfLayersHoldTheReferencesThemselves() {
        val lists = mapOf(
            "/OCGs[4 0 R]/D<</OFF[4 0 R]>>" to true, "/OCGs[5 0 R]/D<</OFF[5 0 R]>>" to false, "/OCGs[4 0 R]/D<</OFF[5 0 R]>>" to false, "/OCGs[5 0 R]/D<</OFF[4 0 R]>>" to false,
            "/OCGs[5 0 R 4 0 R]/D<</OFF[4 0 R]>>" to true, "/OCGs[4 0 R 4 0 R]/D<</OFF[null 4 0 R 4 0 R]>>" to true, "/OCGs[<<>>7 null]/D<</OFF[4 0 R]>>" to false,
            "/OCGs[4 0 R]/D<</OFF[[4 0 R]]>>" to false, "/OCGs[4 0 R]/D<</OFF 4 0 R>>" to false, "/OCGs[4 0 R]/D<</ON[4 0 R]>>" to false, "/OCGs[4 0 R]/D<</BaseState/OFF>>" to true,
            "/OCGs[4 0 R]/D 7" to false, "/OCGs[4 0 R]" to false, "/OCGs[4 0 R 5 0 R]/D<</OFF[5 0 R]>>" to false, "/OCGs[4 0 R 5 0 R]/D<</OFF[4 0 R]>>" to true, "/OCGs[4 0 R 99 0 R]/D<</OFF[4 0 R 99 0 R]>>" to true, "/OCGs[2 0 R 4 0 R 7 0 R]/D<</OFF[2 0 R 4 0 R 6 0 R 7 0 R]>>" to true
        )
        for ((written, expected) in lists) opened("/OCProperties<<$written>>", "<</Type/OCG>>", "4 0 R", "null", "[4 0 R]") { isHidden ->
            for (number in listOf(4, 5, 4)) assertEquals("$written, asked for $number", expected, isHidden(number))
            for (nothing in listOf(99, 6, 7)) assertFalse("$written, asked for $nothing", isHidden(nothing))
        }
    }

    @Test
    fun aDocumentThatListsNoLayersHidesNothing() {
        for (properties in listOf("", "/OCProperties 7", "/OCProperties 99 0 R", "/OCProperties<<>>", "/OCProperties<</OCGs[]>>", "/OCProperties<</OCGs 4 0 R/D<</OFF[4 0 R]>>>>", "/OCProperties<</OCGs null>>")) {
            PdfObjectSource.open(file(properties, "<</Type/OCG>>")).use { assertNull(properties, PdfOptionalContent.of(PdfSourceObjects(it))) }
        }
        PdfObjectSource.open(file("/OCProperties<</OCGs[4 0 R]>>", "<</Type/OCG>>")).use { assertNotNull(PdfOptionalContent.of(PdfSourceObjects(it))) }
    }

    @Test
    fun aMembershipAmongTheLayersIsStillAMembership() {
        for ((policy, expected) in listOf("" to true, "/P/AllOff" to false)) for (off in listOf("4 0 R", "4 0 R 5 0 R")) {
            val isHidden = opened("/OCProperties<</OCGs[4 0 R 5 0 R]/D<</OFF[$off]>>>>", "<</Type/OCG>>", "<</Type/OCMD/OCGs 4 0 R$policy>>") { it(5) }
            assertEquals("$policy $off", expected, isHidden)
        }
    }

    @Test
    fun aLayerIsReadOnlyWhenTheFileIsOpened() {
        val large = "<</Type/OCG/Name(${"x".repeat(100_000)})>>"
        val fillers = Array(70) { "<</Key(${"$it ".repeat(1_500)})>>" }
        val layered = file("/OCProperties<</OCGs[4 0 R 5 0 R]/D<</OFF[4 0 R]>>>>", large, large, *fillers)
        fun takenByAsking() = PdfObjectSource.open(layered).use { source ->
            val objects = PdfSourceObjects(source)
            val optional = checkNotNull(PdfOptionalContent.of(objects))
            for (number in 6..75) objects.value(PdfIndirectReference(number))
            TestMemory.allocatedBy { assertEquals(listOf(true, false), listOf(4, 5).map { optional.isHidden(PdfIndirectReference(it)) }) }
        }

        takenByAsking()
        val read = takenByAsking()
        assertTrue("$read", read < 10_000)
    }

    @Test
    fun aMembershipFollowsItsPolicyInEveryViewByItself() {
        val pairs = KINDS.indices.flatMap { first -> KINDS.indices.map { first to it } }
        for (policy in listOf(null, "AnyOn", "AllOn", "AnyOff", "AllOff", "Unknown")) {
            fun isShown(on: List<Boolean>) = when (policy) {
                "AllOn" -> on.all { it }
                "AnyOff" -> on.any { !it }
                "AllOff" -> on.none { it }
                else -> on.any { it }
            }
            val written = pairs.map { (first, second) -> "<</Type/OCMD/OCGs[${FIRST + first} 0 R ${FIRST + second} 0 R]${policy?.let { "/P/$it" }.orEmpty()}>>" }
            val expected = pairs.filter { pair -> (0..3).none { view -> isShown(pair.toList().map { KINDS[it].views()[view] }) } }
            val hidden = judged(KINDS, others = written) { isHidden -> pairs.indices.filter { isHidden(FIRST + KINDS.size + it) } }
            assertEquals("$policy", expected, hidden.map(pairs::get))
        }
    }

    @Test
    fun onlyTheLayersOfAMembershipCount() {
        val members = mapOf(
            "/OCGs 5 0 R" to true, "/OCGs[5 0 R]" to true, "/OCGs[null 5 0 R 7/Name[5 0 R]99 0 R]" to true, "/OCGs 4 0 R/P/AllOff" to true, "/OCGs 5 0 R/P/AllOff" to false, "/OCGs 7 0 R" to true, "/OCGs 7 0 R/P/AnyOff" to false,
            "/OCGs 8 0 R" to true, "/OCGs 6 0 R" to false, "/OCGs 6 0 R/P/AllOff" to true, "/OCGs 6 0 R/P/AnyOff" to true, "/OCGs<<>>" to false, "/OCGs<<>>/P/AllOff" to true, "/OCGs 9 0 R" to false, "/OCGs 9 0 R/P/AllOff" to true,
            "" to false, "/P/AllOff" to false, "/P/AnyOff" to false, "/OCGs[]/P/AllOff" to false, "/OCGs[null]/P/AllOff" to false, "/OCGs[99 0 R]/P/AllOff" to false, "/OCGs null/P/AllOff" to false, "/OCGs 7/P/AllOff" to false
        )
        val layers = listOf(Layer(), Layer(isSwitchedOff = true), Layer(isListed = false, isSwitchedOff = true))
        val others = listOf("[5 0 R]", "5 0 R", "<</Type/OCMD/OCGs 5 0 R>>")
        for (type in listOf("/Type/OCMD", "", "/Type/OCG", "/Type(OCMD)")) {
            val answers = judged(layers, others = others + members.keys.map { "<<$type$it>>" }) { isHidden -> members.keys.mapIndexed { index, written -> written to isHidden(FIRST + 6 + index) } }
            assertEquals(type, members.map { (written, expected) -> written to (expected && type == "/Type/OCMD") }, answers)
        }
    }

    @Test
    fun anExpressionIsWorkedOutInEveryViewByItself() {
        for (seed in 0..200) {
            val made = Expressions(Random(seed))
            val hidden = judged(KINDS, others = made.objects) { isHidden -> made.memberships.keys.filter { isHidden(it) } }
            assertEquals("seed $seed: ${made.objects}", made.memberships.filterValues { views -> views.none { it } }.keys.toList(), hidden)
        }
    }

    @Test
    fun anExpressionComesBeforeTheListAndThePolicy() {
        val expressions = mapOf(
            "/OCGs 5 0 R/VE[/And 4 0 R]" to false, "/OCGs 4 0 R/VE[/And 5 0 R]" to true, "/OCGs 5 0 R/P/AllOff/VE[/And 5 0 R]" to true, "/OCGs 5 0 R/VE 7" to true, "/OCGs 5 0 R/VE<<>>" to true, "/OCGs 5 0 R/VE null" to true,
            "/OCGs 5 0 R/VE[]" to false, "/OCGs 5 0 R/VE[/Unknown 5 0 R]" to false, "/OCGs 5 0 R/VE[5 0 R]" to false, "/OCGs 5 0 R/VE[/And]" to false, "/OCGs 4 0 R/VE[/Or]" to true, "/OCGs 5 0 R/VE[/Not]" to false,
            "/VE[/And 7/Name null 99 0 R 5 0 R]" to true, "/VE[/Or 7 5 0 R]" to true, "/VE[/Not 7 4 0 R 5 0 R]" to true, "/VE[/Not 5 0 R 4 0 R]" to false, "/VE[/Or<<>>]" to false, "/VE[/Not<<>>]" to true, "/VE[/And 6 0 R]" to true,
            "/VE 8 0 R" to true, "/VE[7 0 R 5 0 R]" to true, "/VE[/Or[/And 4 0 R 5 0 R][/Not 4 0 R]]" to true, "/VE[/Or[/And 4 0 R 5 0 R][/Not 5 0 R]]" to false
        )
        val answers = judged(ON_AND_OFF, others = listOf("5 0 R", "/Or", "[/Or 5 0 R]") + expressions.keys.map { "<</Type/OCMD$it>>" }) { isHidden ->
            expressions.keys.mapIndexed { index, written -> written to isHidden(FIRST + 5 + index) }
        }
        assertEquals(expressions.toList(), answers)
    }

    @Test(timeout = 20_000)
    fun anExpressionThatLeadsBackToItselfOrIsSharedByManyEnds() {
        fun isHidden(vararg arrays: String) = judged(ON_AND_OFF, others = arrays.asList() + "<</Type/OCMD/VE 6 0 R>>") { it(FIRST + 2 + arrays.size) }
        fun chain(length: Int) = Array(length) { if (it == length - 1) "[/And 5 0 R]" else "[/And ${it + 7} 0 R]" }

        assertEquals("twice as many ways at every level", true, isHidden(*Array(200) { "[/And ${it + 7} 0 R ${it + 7} 0 R]" }, "[/Or 5 0 R]"))
        val circles = mapOf("[/And 6 0 R 5 0 R]" to true, "[/And 6 0 R 4 0 R]" to false, "[/Or 6 0 R 5 0 R]" to false, "[/And[/And 6 0 R]5 0 R]" to true, "[/And 7 0 R 5 0 R]" to true, "[/Or 7 0 R 5 0 R]" to false)
        for ((circle, expected) in circles) assertEquals(circle, expected, isHidden(circle, "[/And 6 0 R]"))
        assertEquals("nobody goes on for ever", listOf(true, true, false, false), listOf(1, 256, 257, 10_000).map { isHidden(*chain(it)) })
    }

    private class Expressions(private val random: Random) {
        private val arrays = ArrayList<Pair<String, List<Boolean>>>()
        val objects = ArrayList<String>()
        val memberships = LinkedHashMap<Int, List<Boolean>>()

        init {
            repeat(12) {
                val (text, views) = expression(0)
                objects += text
                arrays += "${FIRST + KINDS.size + objects.lastIndex} 0 R" to views
                objects += "<</Type/OCMD/VE ${if (random.nextBoolean()) text else arrays.last().first}>>"
                memberships[FIRST + KINDS.size + objects.lastIndex] = views
            }
        }

        private fun expression(depth: Int): Pair<String, List<Boolean>> {
            val operands = List(random.nextInt(4)) { operand(depth) }
            val counted = operands.mapNotNull { it.second }
            val operator = listOf("And", "Or", "Not", "Not", "Unknown").random(random)
            val views = List(4) { view ->
                when (operator) {
                    "And" -> counted.all { it[view] }
                    "Or" -> counted.any { it[view] }
                    "Not" -> counted.firstOrNull()?.get(view) != true
                    else -> true
                }
            }
            return operands.joinToString(" ", "[/$operator ", "]") { it.first } to views
        }

        private fun operand(depth: Int): Pair<String, List<Boolean>?> = when (random.nextInt(8)) {
            0 -> listOf("null", "7", "/Name", "99 0 R").random(random) to null
            1 -> "<<>>" to List(4) { true }
            2, 3 -> if (depth < 3) expression(depth + 1) else operand(depth)
            4, 5 -> arrays.randomOrNull(random) ?: operand(depth)
            else -> KINDS.indices.random(random).let { "${FIRST + it} 0 R" to KINDS[it].views() }
        }
    }

    private fun <T> judged(layers: List<Layer>, baseState: String? = null, others: List<String> = emptyList(), use: (isHidden: (Int) -> Boolean) -> T): T {
        fun listed(which: (Layer) -> Boolean) = layers.indices.filter { which(layers[it]) }.joinToString(" ", "[", "]") { "${FIRST + it} 0 R" }
        val automation = listOf("View", "Print").joinToString("", "[", "]") { event -> "<</Event/$event/Category[/$event]/OCGs${listed { event in it.automated }}>>" }
        val configuration = "<<${baseState?.let { "/BaseState/$it" }.orEmpty()}/ON${listed(Layer::isSwitchedOn)}/OFF${listed(Layer::isSwitchedOff)}/AS$automation>>"
        return opened("/OCProperties<</OCGs${listed(Layer::isListed)}/D$configuration>>", *layers.map(Layer::text).toTypedArray(), *others.toTypedArray(), use = use)
    }

    private fun <T> opened(properties: String, vararg others: String, use: (isHidden: (Int) -> Boolean) -> T): T = PdfObjectSource.open(file(properties, *others)).use { source ->
        val objects = PdfSourceObjects(source)
        val optional = checkNotNull(PdfOptionalContent.of(objects))
        assertFalse("nothing at all", optional.isHidden(null))
        use { number ->
            val isHidden = optional.isHidden(PdfIndirectReference(number))
            assertEquals("$number, asked again", isHidden, optional.isHidden(PdfIndirectReference(number)))
            val value = objects.value(PdfIndirectReference(number))
            val isMembership = objects.name((value as? PdfDictionary)?.get(PdfName("Type"))) == "OCMD"
            assertEquals("$number, written in place", isHidden && isMembership, optional.isHidden(value))
            isHidden
        }
    }

    private fun file(properties: String, vararg others: String): File =
        RawPdf.write(File(temp.root, "layers.pdf"), "<</Type/Catalog/Pages 2 0 R$properties>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", "<</Type/Page/Parent 2 0 R/MediaBox[0 0 9 9]>>", *others)

    private companion object {
        const val FIRST = 4
        val VIEWED = setOf(null, "/View", "/All", "[/Design/View]", "[/All]", "7")
        val ON_AND_OFF = listOf(Layer(), Layer(isSwitchedOff = true))
        val ALL = buildList {
            val states = listOf(null, "ON", "OFF", "Unknown")
            for (isListed in listOf(true, false)) for (switched in 0..3) for (screen in states) for (paper in states) for (automated in listOf(emptySet(), setOf("View"), setOf("Print"), setOf("View", "Print"))) {
                for (intent in VIEWED + setOf("/Design", "[/Design]", "[]")) add(Layer(isListed, switched and 1 > 0, switched and 2 > 0, screen, paper, automated, intent))
            }
        }
        val KINDS = ALL.distinctBy { it.views() }.also { assertEquals("every set of views a layer can have", 14, it.size) }
    }
}
