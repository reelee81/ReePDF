package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfIndirectReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfPartUsesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun form(content: String, resources: String? = null) = RawPdf.stream(content, "/Type/XObject/Subtype/Form/BBox[0 0 9 9]" + resources?.let { "/Resources<<$it>>" }.orEmpty())

    private fun <T> uses(vararg objects: String, most: Int = 1_000, mostSteps: Int = 1_000_000, use: PdfPartUses.() -> T): T {
        val file = RawPdf.write(temp.newFile(), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", "<</Type/Page/Parent 2 0 R/MediaBox[0 0 9 9]>>", *objects)
        return PdfObjectSource.open(file).use { PdfPartUses(PdfSourceObjects(it), most, mostSteps) { layer -> layer == PdfIndirectReference(OFF) }.use() }
    }

    private fun PdfPartUses.around(lists: Int) = PdfIndirectReference(lists).let { rootOf(it, checkNotNull(dictionary(it))) }

    private fun PdfPartUses.way(part: Int, lists: Int = 4, category: Int = PdfPartUses.FORM): PdfPartUses.Way = checkNotNull(wayTo(category, PdfIndirectReference(part), around(lists)))

    private fun namesOf(use: PdfPartUses.Use) = use.asks.mapTo(HashSet()) { it.name.value }

    private fun meaningOf(way: PdfPartUses.Way) = way.use.meaning.entries.associate { (ask, value) -> ask.name.value to "$value" }

    @Test
    fun aPartAsksForWhatNoListOnTheWayHolds() = uses(
        "<</XObject<</A 5 0 R/B 6 0 R/Z 8 0 R>>/Font<</F 9 0 R>>/Properties<</P 1 0 R/Q 2 0 R>>>>", form("/B Do /F 9 Tf", "/XObject<</Z 7 0 R>>"), form("/Z Do"), form("/Y Do /OC /Q BDC EMC"), form("/X Do"),
        "<</Type/Font/Subtype/Type1/BaseFont/Courier>>"
    ) {
        val (first, second) = listOf(way(5), way(6))
        assertEquals("the second part finds another Z inside the first one", setOf("B", "F", "Y", "Q"), namesOf(first.use))
        assertEquals(mapOf("B" to "6 0 R", "F" to "9 0 R", "Y" to "null", "Q" to "false"), meaningOf(first))
        assertEquals(setOf("Z", "X"), namesOf(second.use))
        assertEquals(listOf(false, false, false, false), listOf(first, second).flatMap { listOf(it.use.isPlain, it.needsAVersion) })
    }

    @Test
    fun aPartWithWholeListsMeansTheSameEverywhere() = uses(
        "<</Properties<</P 1 0 R>>>>", "<</Properties<</P 2 0 R>>>>", form("/A Do /F 9 Tf", "/XObject<</A 7 0 R/B 8 0 R>>/Font<</F 9 0 R>>"), form("/B Do"), form("0 g"), "<</Type/Font/Subtype/Type1/BaseFont/Courier>>",
        form("/OC /P BDC EMC"), form("/S sh"), form("/C cs"), form("/A Do", "/XObject<</A 10 0 R>>"), form("/Pattern cs /M scn /DeviceRGB CS /DeviceGray cs /DeviceCMYK cs", "/Pattern<</M 8 0 R>>"), form("/Pattern gs")
    ) {
        for (lists in listOf(4, 5)) way(6, lists).use.let { assertEquals("$lists", listOf(true, emptySet<String>(), emptyMap<String, Any>()), listOf(it.isPlain, namesOf(it), it.meaning)) }
        for (part in listOf(10, 13)) {
            assertEquals("the hidden layer, $part", listOf(false, true, setOf("P")), way(part).use.let { listOf(it.isPlain, it.isAsking, namesOf(it)) })
            assertEquals("the shown layer, $part", listOf(true, false, setOf("P")), way(part, 5).use.let { listOf(it.isPlain, it.isAsking, namesOf(it)) })
        }
        assertEquals("a shading and a color space", listOf(false, false), listOf(11, 12).map { way(it).use.isPlain })
        assertEquals("the color spaces that need no list, and one of their names in another list", listOf(true, false), listOf(14, 15).map { way(it).use.isPlain })
    }

    @Test
    fun whatIsWrittenInPlaceMeansTheSameInEveryListThatHoldsIt() {
        val state = "/ExtGState<</G<</SMask<</S/Luminosity/G 8 0 R>>>>>>"
        uses("<<$state>>", "<<$state/Font<<>>>>", "<<${state.replace("Luminosity", "Alpha")}>>", form("/G gs"), form("0 g")) {
            val (first, second, other) = listOf(4, 5, 6).map { way(7, it).use.meaning }
            assertEquals(first, second)
            assertNotEquals(first, other)
        }
    }

    @Test
    fun onlyPartsThatReturnWithAnotherMeaningStandInACircle() {
        fun circleOf(vararg objects: String, category: Int = PdfPartUses.FORM) = uses(*objects) { way(5, category = category).circle }
        assertEquals("the same meaning", emptySet<Any>(), circleOf("<</XObject<</A 5 0 R/B 6 0 R>>>>", form("/B Do"), form("/A Do /B Do")))
        assertEquals("another meaning", setOf(5, 6), circleOf("<</XObject<</A 5 0 R/B 6 0 R>>>>", form("/B Do"), form("/A Do", "/XObject<</B 7 0 R/A 5 0 R>>"), form("0 g")))
        assertEquals("another meaning without a way back", emptySet<Any>(), circleOf("<</XObject<</A 5 0 R/B 6 0 R/C 7 0 R>>>>", form("/B Do /C Do"), form("/C Do", "/XObject<</D 8 0 R>>"), form("/D Do"), form("0 g")))
        val beside = arrayOf(form("/B Do /C Do", "/XObject<</B 6 0 R/C 7 0 R/Z 8 0 R>>"), form("/A Do /C Do", "/XObject<</A 5 0 R/C 7 0 R/Z 9 0 R>>"), form("/Z Do"), form("0 g"), form("1 g"))
        val exchanged = arrayOf(form("/B Do /M Do /N Do"), form("/A Do", "/XObject<</A 5 0 R/B 6 0 R/M 8 0 R/N 7 0 R>>"), form("0 g"), form("1 g"))
        assertEquals("another meaning with the same parts exchanged", setOf(5, 6), circleOf("<</XObject<</A 5 0 R/B 6 0 R/M 7 0 R/N 8 0 R>>>>", *exchanged))
        assertEquals("another meaning of a part beside the circle", emptySet<Any>(), circleOf("<</XObject<</A 5 0 R>>>>", *beside))
        val letters = "<</Type/Font/Subtype/Type3/CharProcs<</a 6 0 R>>>>"
        assertEquals("a letter", setOf(5, 7), circleOf("<</Font<</F 5 0 R>>/XObject<</X 7 0 R>>>>", letters, RawPdf.stream("0 0 d0 /X Do"), form("/F 1 Tf", "/Font<</F 5 0 R>>/XObject<</X 8 0 R>>"), form("0 g"), category = PdfPartUses.FONT))
        fun pattern(content: String, lists: String) = RawPdf.stream(content, "/PatternType 1/PaintType 1/TilingType 1/BBox[0 0 9 9]/XStep 9/YStep 9$lists")
        assertEquals("a pattern is not cut", emptySet<Any>(), circleOf("<</Pattern<</M 5 0 R/N 6 0 R>>>>", pattern("/N scn", ""), pattern("/M scn", "/Resources<</Pattern<</M 5 0 R/N 7 0 R>>>>"), pattern("0 g", ""), category = PdfPartUses.PATTERN))
    }

    @Test
    fun aVersionIsNeededWhereSomethingHiddenIsAskedForOrReturnsOtherwise() {
        val objects = arrayOf(
            "<</XObject<</A 5 0 R/B 6 0 R/C 7 0 R/D 8 0 R/E 9 0 R>>/Properties<</P 1 0 R/Q 1 0 R>>>>", form("/B Do"), form("/OC /P BDC EMC /X Do"), form("/D Do /Y Do"), form("/OC /P BDC EMC", "/Properties<</P 1 0 R>>"), form("/F Do /Y Do"),
            form("/E Do", "/XObject<</E 9 0 R/F 10 0 R/Y 8 0 R>>/Properties<</P 1 0 R>>"), "<</XObject<</E 9 0 R/F 10 0 R/H 12 0 R/W 13 0 R/Y 7 0 R>>>>", form("/E Do"), form("/E Do", "/XObject<</D 8 0 R/E 9 0 R/F 10 0 R/Y 7 0 R>>"), form("/W Do"),
            "<</XObject<</V 14 0 R/W 13 0 R>>>>"
        )
        uses(*objects) { assertEquals("a whole part that hides", listOf(false, false), way(8).let { listOf(it.use.isAsking, it.needsAVersion) }) }
        uses(*objects) { assertEquals("its caller, one that asks, and the caller of that one", listOf(false, true, true), listOf(7, 6, 5).map { way(it).needsAVersion }) }
        uses(*objects) {
            assertEquals("one that returns with another meaning, and its caller", listOf(true, true), listOf(9, 12).map { way(it, 11).needsAVersion })
            assertEquals("nothing is hidden for them", listOf(false, false), listOf(9, 12).map { way(it, 11).use.isAsking })
            assertEquals("a whole part above them sees to it itself", listOf(true, false), way(14, 11).let { listOf(it.use.isAboveAHider, it.needsAVersion) })
        }
        uses(*objects) { assertEquals("the lists that hold them", listOf(true, false), listOf(11, 15).map { around(it).isHiding }) }
    }

    @Test
    fun whatIsTrueOfAPartDoesNotDependOnThoseAboveItThatWereAskedBefore() {
        val objects = arrayOf(
            "<</XObject<</Above 6 0 R/Green 10 0 R>>>>", form("/Above Do /Green Do"), form("/Asking Do", "/XObject<</Asking 7 0 R/Whole 8 0 R/Named 9 0 R>>"), form("/Whole Do /Named Do"),
            form("/Asking Do /Hiding Do", "/XObject<</Asking 7 0 R/Whole 8 0 R/Named 10 0 R/Hiding 11 0 R>>"), form("0 g"), form("1 g"), form("/OC /P BDC EMC", "/Properties<</P 1 0 R>>")
        )
        for (before in listOf(emptyList(), listOf(5), listOf(5, 6))) uses(*objects) {
            assertEquals("$before", before.map { false }, before.map { way(it).needsAVersion })
            val (changing, returning) = listOf(8, 6).map { checkNotNull(wayTo(PdfPartUses.FORM, PdfIndirectReference(7), way(it).inside)) }.reversed()
            assertEquals("it returns with another name, $before", setOf(7, 8) to true, changing.circle to changing.needsAVersion)
            assertEquals("it returns as it is, $before", emptySet<Any>() to false, returning.circle to returning.needsAVersion)
        }
    }

    @Test
    fun whatIsTrueOfAPartIsTrueOfItsCallersInWhateverOrderTheyAreAsked() {
        val objects = arrayOf(
            "<</XObject<</A 5 0 R/B 6 0 R/Hiding 7 0 R/N 8 0 R/V 9 0 R/W 10 0 R/X 11 0 R>>>>", form("/B Do"), form("/Hiding Do"), form("/OC /P BDC EMC", "/Properties<</P 1 0 R>>"), form("0 g"), form("/N Do"),
            form("/V Do", "/XObject<</N 8 0 R/V 9 0 R>>"), form("0 g /V Do", "/XObject<</N 8 0 R/V 9 0 R>>")
        )
        for (order in listOf((5..11).toList(), (11 downTo 5).toList())) uses(*objects) {
            val asked = order.associateWith { way(it).use }
            assertEquals("above what hides, $order", listOf(5, 6), (5..11).filter { asked.getValue(it).isAboveAHider })
            assertEquals("above a borrower, $order", listOf(5, 6, 9, 10, 11), (5..11).filter { asked.getValue(it).isAboveABorrower })
            assertEquals("whole, $order", listOf(7, 8, 10, 11), (5..11).filter { asked.getValue(it).isPlain })
        }
    }

    @Test
    fun whatIsEndlessForOneCallerIsNotSoForEveryOne() {
        val chain = Array(30) { form("/X${it + 1} Do") }
        val named = (0..29).joinToString("", "<</XObject<<", ">>>>") { "/X$it ${5 + it} 0 R" }
        for (order in listOf(listOf(5, 35), listOf(35, 5))) uses(named, *chain, form("/X0 Do"), "<</XObject<</X0 37 0 R>>>>", form("0 g"), most = 20) {
            assertEquals("$order", listOf(true, true), order.map { way(it).use.isEndless })
            assertEquals("another list, $order", false, way(35, 36).use.isEndless)
        }
    }

    @Test
    fun moreUsesThanTheLimitAreNotFollowed() {
        val levels = 6
        val leaves = 5 + 2 * levels
        val parts = List(2 * levels) { form(if (it / 2 == levels - 1) "/V Do" else "/A${it / 2 + 1} Do /B${it / 2 + 1} Do", "/XObject<</N${it / 2} ${leaves + 1 + it % 2} 0 R>>") }
        val named = (0 until levels).joinToString("", "<</XObject<<", "/V $leaves 0 R>>>>") { "/A$it ${5 + 2 * it} 0 R/B$it ${6 + 2 * it} 0 R" }
        val objects = arrayOf(named, *parts.toTypedArray(), form((0 until levels).joinToString(" ") { "/N$it Do" }), form("0 g"), form("1 g"))
        uses(*objects, most = 40) {
            val use = way(5).use
            assertTrue(use.isEndless && use.isAsking && !use.isPlain)
        }
        uses(*objects) {
            assertEquals((1 until levels).flatMapTo(hashSetOf("V")) { listOf("A$it", "B$it") }, namesOf(way(5).use))
            assertEquals(emptySet<Any>(), way(5).circle)
        }
    }

    @Test
    fun theLimitHoldsForAllTheWalksOfAPartTogether() {
        val steps = 12
        val named = (0 until steps).joinToString("", "<</XObject<<", ">>>>") { "/S$it ${7 + 3 * it} 0 R/W$it ${8 + 3 * it} 0 R/N$it 5 0 R" }
        val parts = (0 until steps).flatMap { step -> listOf(form("/S$step Do /W$step Do"), form("/N$step Do"), form("/S$step Do", "/XObject<</N$step ${if (step == steps - 1) 5 else 9 + 3 * step} 0 R>>")) }
        val objects = arrayOf(named, form("0 g"), *parts.toTypedArray())
        uses(*objects) { assertEquals((0 until steps).flatMapTo(HashSet()) { listOf("S$it", "W$it", "N$it") }, namesOf(way(6).use)) }
        uses(*objects, most = 8 * steps) { assertTrue(way(6).use.isEndless) }
        uses("<</XObject<</A 5 0 R/B 6 0 R/C 7 0 R>>>>", form("/B Do"), form("/C Do"), form("0 g"), most = 3) { assertFalse("one walk is enough where no part comes twice", way(5).use.isEndless) }
    }

    @Test
    fun theWorkIsCountedForEveryPageAnew() {
        val named = (0..9).joinToString("", "<</XObject<<", ">>>>") { "/X$it ${5 + it} 0 R" }
        val chain = Array(10) { form(if (it < 9) "/X${it + 1} Do" else "/Y Do") }
        for ((mostSteps, isEndless) in listOf(20 to true, 200 to false)) uses(named, *chain, form("/X0 Do"), mostSteps = mostSteps) {
            val first = way(5)
            assertEquals("$mostSteps", isEndless, first.use.isEndless)
            assertEquals("the same page, $mostSteps", isEndless, way(13).use.isEndless)
            beginPage()
            assertEquals("the next page, $mostSteps", false, way(13).use.isEndless)
            assertEquals("the list is kept as long as its work is not spent, $mostSteps", !isEndless, around(4) === first.around)
        }
    }

    @Test
    fun onlyAnAnswerOfOneBitIsKeptForEveryPart() {
        fun number(unit: Int, place: Int) = 5 + 4 * unit + place
        val objects = (0 until UNITS).flatMap { unit ->
            listOf(
                form("/OC /P BDC EMC").replace("/BBox", "/Resources<</Properties ${number(unit, 2)} 0 R>>/BBox"), form("/OC /Q BDC EMC"), "<</P 2 0 R/Hidden_$unit 1 0 R>>", "<</SMask<</S/Alpha/G ${number(unit, 1)} 0 R>>>>"
            )
        }
        uses("<</Properties<</Q 2 0 R>>>>", *objects.toTypedArray()) {
            val lists = around(4)
            class Question(val name: String, val isKept: Boolean = false, val ask: (unit: Int) -> Boolean)
            val questions = listOf(
                Question("a whole part", isKept = true) { isPlain(PdfPartUses.FORM, PdfIndirectReference(number(it, 0)), lists) }, Question("a part that asks for a layer") { isPlain(PdfPartUses.FORM, PdfIndirectReference(number(it, 1)), lists) },
                Question("the hidden names of a list") { Around(PdfDictionary().apply { put(PdfFormKeys.PROPERTIES, PdfIndirectReference(number(it, 2))) }, null).hidden.size == 1 },
                Question("a part that stands elsewhere") { isPlain(PdfPartUses.STATE, PdfIndirectReference(number(it, 3)), lists) }
            )
            for (unit in 0 until UNITS) for (question in questions) assertTrue("${question.name} $unit", question.ask(unit))
            for (question in questions) {
                val (long, latest) = List(2) { TestMemory.allocatedBy { question.ask(0) } }
                assertTrue("${question.name}: $long, then $latest", latest < 1_000)
                assertEquals("${question.name} is read again: $long", !question.isKept, long > 1_000)
            }
        }
    }

    @Test
    fun aPartOnAHiddenLayerHoldsNothing() = uses(
        "<</XObject<</Hidden 5 0 R/Shown 6 0 R/Bare 7 0 R/Picture 8 0 R/Font 9 0 R/Number 10 0 R>>/Pattern<</Hidden 5 0 R>>>>", form("/Y Do").replace("/BBox", "/OC 1 0 R/BBox"), form("/Y Do").replace("/BBox", "/OC 2 0 R/BBox"), form("/Y Do"),
        RawPdf.stream("x", "/Type/XObject/Subtype/Image/OC 1 0 R"), "<</OC 1 0 R>>", "7"
    ) {
        val lists = around(4)
        fun reference(number: Int) = PdfIndirectReference(number)
        for (round in 1..2) {
            assertEquals("$round", listOf(5, 8), (5..10).filter { isHiddenPart(reference(it)) })
            assertEquals("$round", listOf(6, 7), (5..10).filter { wayTo(PdfPartUses.FORM, reference(it), lists) != null })
            assertEquals("as a pattern it is drawn, $round", 5, wayTo(PdfPartUses.PATTERN, reference(5), lists)?.part)
        }
        assertEquals("what is written already, and what stands in place", listOf(false, false), listOf(reference(-5), PdfDictionary()).map(::isHiddenPart))
    }

    @Test
    fun aWholePartIsSeenFromItsOwnListsWhoeverCallsIt() = uses(
        "<</XObject<</A 6 0 R/B 7 0 R>>>>", "<</XObject<</A 6 0 R/B 7 0 R/C 9 0 R>>>>", form("/C Do", "/XObject 8 0 R"), form("/B Do /C Do", "/XObject 8 0 R"), "<</C 9 0 R>>", form("0 g")
    ) {
        assertSame(way(6).inside, way(6, 5).inside)
        assertNotSame("it asks for itself", way(7).inside, way(7, 5).inside)
    }

    @Test
    fun aWholePartIsNotKeptWithTheListsThatHoldIt() = uses("<</XObject<</A 5 0 R/B 6 0 R/C 7 0 R>>>>", form("/X Do", "/XObject<</X 7 0 R>>"), form("/C Do"), form("0 g")) {
        val around = way(5).around
        repeat(2) { for (part in 5..7) assertEquals("$part", part != 6, isPlain(PdfPartUses.FORM, PdfIndirectReference(part), around)) }
        assertEquals(listOf(6), around.ways.keys.map { it.second })
    }

    @Test
    fun whatMeansTheSameOnAPageIsJudgedOnce() = uses(
        "<</XObject<</A 5 0 R/B 6 0 R/C 7 0 R/N 8 0 R/V 9 0 R>>>>", form("/V Do", "/XObject<</M 8 0 R>>"), form("/V Do", "/XObject<</M 9 0 R>>"), form("/V Do", "/XObject<</N 9 0 R>>"), form("0 g"), form("/N Do")
    ) {
        val (first, second, third) = listOf(5, 6, 7).map { way(it).also { caller -> caller.use }.scope }.map { scope -> checkNotNull(wayTo(PdfPartUses.FORM, PdfIndirectReference(9), scope)).use }
        assertSame(first, second)
        assertNotSame("another N", first, third)
        assertEquals(listOf("8 0 R", "9 0 R"), listOf(first, third).map { "${it.meaning.values.single()}" })
    }

    @Test
    fun aStreamCanBeAPatternWhereItIsNoForm() = uses("<</XObject<</X 5 0 R>>/Pattern<</X 5 0 R>>/Properties<</P 1 0 R>>>>", RawPdf.stream("/OC /P BDC EMC", "/PatternType 1/PaintType 1/TilingType 1/BBox[0 0 9 9]/XStep 9/YStep 9")) {
        val lists = PdfIndirectReference(4)
        val around = rootOf(lists, checkNotNull(dictionary(lists)))
        assertEquals(listOf(true, false), listOf(PdfPartUses.FORM, PdfPartUses.PATTERN).map { isPlain(it, PdfIndirectReference(5), around) })
        assertTrue(way(5, category = PdfPartUses.PATTERN).needsAVersion)
    }

    @Test
    fun aLongChainOfWholePartsIsFollowedOnlyToTheLimit() {
        val chain = Array(60) { form("/A Do", "/XObject<</A ${6 + it} 0 R/N 66 0 R>>") }
        val named = "<</XObject<</A 5 0 R/Caller 67 0 R/Both 68 0 R>>>>"
        uses(named, *chain, form("0 g"), form("0 g"), most = 40) { assertTrue(way(5).use.isEndless) }
        val others = arrayOf(form("0 g", "/Properties<</P 1 0 R>>"), form("/A Do"), form("/A Do /B Do", "/XObject<</A 5 0 R/B 69 0 R/N 66 0 R>>"), form("/N Do"))
        for ((last, circle) in listOf("/N Do" to null, "0 g" to emptySet<Any>())) uses(named, *chain, form(last), *others, most = 40) {
            for (part in 64 downTo 5) assertTrue("$part", way(part).use.isPlain)
            assertEquals("each of them is known, above $last", circle, way(5).circle)
            assertEquals("beside a part that asks, above $last", circle, way(68).circle)
            assertEquals("a caller that is not whole, above $last", last == "/N Do", way(67).needsAVersion)
        }
        uses(named, *chain, form("/N Do"), form("0 g")) { assertEquals(emptySet<Any>(), way(5).circle) }
    }

    private companion object {
        const val OFF = 1
        const val UNITS = 17_000
    }
}
