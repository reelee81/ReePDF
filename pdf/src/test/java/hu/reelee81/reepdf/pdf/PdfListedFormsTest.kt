package hu.reelee81.reepdf.pdf

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfListedFormsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val picture = RawPdf.stream("x", "/Type/XObject/Subtype/Image/Width 1/Height 1/ColorSpace/DeviceGray/BitsPerComponent 8")

    private fun form(resources: String?) = RawPdf.stream("0 g", "/Type/XObject/Subtype/Form/BBox[0 0 9 9]" + if (resources == null) "" else "/Resources $resources")

    private fun names(numbers: List<Int>) = numbers.withIndex().joinToString("", "<<", ">>") { (name, number) -> "/N$name $number 0 R" }

    private fun list(vararg numbers: Int) = "<</XObject${names(numbers.toList())}>>"

    private fun <T> listed(vararg objects: String, mostWaiting: Int = 1_000_000, use: (PdfListedForms) -> T): T {
        val file = RawPdf.write(temp.newFile(), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", "<</Type/Page/Parent 2 0 R/MediaBox[0 0 9 9]>>", *objects)
        return PdfObjectSource.open(file).use { use(PdfListedForms(PdfSourceObjects(it), mostWaiting)) }
    }

    @Test
    fun aCircleIsFoundThroughEveryListedForm() = listed(
        form(list(5, 7, 6)), picture, form(list(8)), form("<</Font<<>>>>"), form("9 0 R"), "<</XObject 10 0 R>>", "<</Back 11 0 R/Same 6 0 R/None 99 0 R/Direct 5>>", form(null)
    ) { forms ->
        repeat(2) { round ->
            assertEquals("round $round", listOf(6, 8), (4..11).filter(forms::isInCircle))
            assertEquals("round $round", listOf(6 to 6, 6 to 8, 8 to 6, 8 to 8), listOf(4, 6, 8, 11).flatMap { first -> listOf(6, 7, 8, 99).map { first to it } }.filter { (first, second) -> forms.areInOneCircle(first, second) })
        }
    }

    @Test
    fun aFormStandsInItsOwnCircleOnlyWhereItListsItself() = listed(form(list(4)), form(list(4, 6)), form(null)) { forms ->
        assertEquals(listOf(true, false, false), (4..6).map(forms::isInCircle))
        assertTrue("drawn by itself", forms.areInOneCircle(6, 6))
        assertEquals(listOf(false, false, false), listOf(5 to 4, 4 to 5, 5 to 6).map { (first, second) -> forms.areInOneCircle(first, second) })
    }

    @Test
    fun aFormBehindTwoReferencesIsTheSameForm() = listed(form(list(5)), "6 0 R", form(list(5)), form(list(8)), form(null)) { forms ->
        repeat(2) { assertEquals(listOf(false, true, false), listOf(4, 6, 7).map(forms::isInCircle)) }
        assertFalse(forms.areInOneCircle(6, 4))
    }

    @Test
    fun aCircleIsFoundThroughEverythingThatHoldsContent() {
        val pattern = RawPdf.stream("0 g", "/PatternType 1/PaintType 1/TilingType 1/BBox[0 0 9 9]/XStep 9/YStep 9/Resources ${list(4)}")
        val ways = mapOf(
            "a pattern" to listOf("<</Pattern<</P 5 0 R>>>>", pattern),
            "a mask" to listOf("<</ExtGState<</G<</SMask<</S/Alpha/G 5 0 R>>>>>>>>", form(list(4))),
            "a mask behind references" to listOf("<</ExtGState<</G 5 0 R>>>>", "<</SMask 6 0 R>>", "<</S/Alpha/G 7 0 R>>", form(list(4))),
            "a drawn font" to listOf("<</Font<</F 5 0 R>>>>", "<</Type/Font/Subtype/Type3/CharProcs<<>>/Resources ${list(4)}>>"),
            "a drawn font in the list itself" to listOf("<</Font<</F<</Subtype/Type3/CharProcs<<>>/Resources ${list(4)}>>>>>>"),
            "a drawn font that lists itself" to listOf("<</Font<</F 5 0 R>>>>", "<</Subtype/Type3/CharProcs<<>>/Resources<</Font<</F 5 0 R>>/XObject<</W 4 0 R>>>>>>"),
            "lists that stand apart" to listOf("5 0 R", "<</Pattern 6 0 R/Font 7 0 R>>", "<</P 8 0 R>>", "<<>>", pattern),
            "lists that are streams" to listOf("5 0 R", RawPdf.stream("", "/XObject 6 0 R"), RawPdf.stream("", "/W 4 0 R"))
        )
        for ((way, objects) in ways) listed(form(objects.first()), *objects.drop(1).toTypedArray()) { assertTrue(way, it.isInCircle(4)) }
        val none = mapOf(
            "a written font" to listOf("<</Font<</F 5 0 R>>>>", "<</Type/Font/Subtype/Type1/Resources ${list(4)}>>"),
            "a state without a mask" to listOf("<</ExtGState<</G<</SMask/None/G 4 0 R>>>>>>"),
            "a shading" to listOf("<</Shading<</S 4 0 R>>/ColorSpace<</C 4 0 R>>/Properties<</M 4 0 R>>>>"),
            "what is missing" to listOf("<</XObject<</A 8388607 0 R/B 99 0 R/C null/D 5>>/Font 99 0 R>>")
        )
        for ((way, objects) in none) listed(form(objects.first()), *objects.drop(1).toTypedArray()) { assertFalse(way, it.isInCircle(4)) }
    }

    @Test
    fun theAnswersAreThoseOfAWalkThroughEveryWay() {
        val kinds = listOf("XObject", "Pattern", "ExtGState", "Font")
        for (seed in 1..400) {
            val random = Random(seed)
            val count = 2 + random.nextInt(9)
            val lists = List(3) { List(random.nextInt(4)) { random.nextInt(count) } }
            val shared = List(count) { random.nextInt(12) }
            val ways = List(count) { part -> lists.getOrNull(shared[part]) ?: List(random.nextInt(if (seed % 3 == 0) 2 else 4)) { random.nextInt(count) } }
            val first = 4
            val masks = first + count
            val aliases = masks + count
            val apart = aliases + count
            val categories = List(count) { kinds[random.nextInt(kinds.size)].takeUnless { random.nextBoolean() } ?: "XObject" }
            fun entry(part: Int) = when {
                categories[part] == "ExtGState" -> "${masks + part} 0 R"
                random.nextInt(5) == 0 -> "${aliases + part} 0 R"
                else -> "${first + part} 0 R"
            }
            fun resourcesOf(parts: List<Int>) = parts.withIndex().groupBy { (_, part) -> categories[part] }.entries.joinToString("", "<<", ">>") { (category, entries) ->
                entries.joinToString("", "/$category<<", ">>") { (name, part) -> "/N$name ${entry(part)}" }
            }
            val objects = List(count) { part ->
                val resources = "/Resources " + if (shared[part] in lists.indices) "${apart + shared[part]} 0 R" else resourcesOf(ways[part])
                if (categories[part] == "Font") "<</Type/Font/Subtype/Type3/CharProcs<<>>$resources>>" else RawPdf.stream("0 g", "/Subtype/Form/BBox[0 0 9 9]$resources")
            } + List(count) { "<</SMask<</G ${first + it} 0 R>>>>" } + List(count) { "${first + it} 0 R" } +
                lists.map(::resourcesOf).map { list -> if (seed % 5 == 0) RawPdf.stream("", list.substring(2, list.length - 2)) else list }
            val reached = List(count) { from ->
                HashSet<Int>().also { met ->
                    val waiting = ArrayDeque(ways[from])
                    while (waiting.isNotEmpty()) waiting.removeFirst().let { if (met.add(it)) waiting += ways[it] }
                }
            }
            val asked = (0 until count).filter { categories[it] != "Font" }
            val pairs = asked.flatMap { one -> asked.map { one to it } }.shuffled(random)
            listed(*objects.toTypedArray()) { forms ->
                for ((one, other) in pairs) {
                    assertEquals("$seed: $one", one in reached[one], forms.isInCircle(first + one))
                    assertEquals("$seed: $one and $other", one == other || other in reached[one] && one in reached[other], forms.areInOneCircle(first + one, first + other))
                }
            }
        }
    }

    @Test(timeout = 20_000)
    fun aLongListIsOpenedOnceHoweverManyFormsHaveIt() {
        val count = 5_000
        val all = names(List(count) { 6 + it })
        for ((way, resources) in mapOf("one list" to "4 0 R", "one list of names" to "<</XObject 5 0 R>>")) {
            listed("<</XObject 5 0 R>>", all, *Array(count) { form(resources) }, form(list(6)), mostWaiting = 3 * count) { forms ->
                assertFalse("only leads to them, $way", forms.isInCircle(6 + count))
                assertTrue(way, (0 until count).all { forms.isInCircle(6 + it) && forms.areInOneCircle(6 + it, 6) })
            }
        }
        val copies = 700
        listed(*Array(copies) { form(list(*IntArray(copies) { 4 + it })) }) { forms -> assertTrue("a copy for every form", (0 until copies).all { forms.areInOneCircle(4 + it, 4) }) }
        listed(*Array(copies) { form(list(*IntArray(copies - it) { more -> 5 + it + more })) }, form(null)) { forms -> assertTrue("no way back", (0 until copies).none { forms.isInCircle(4 + it) }) }
        listed(*Array(count) { form(list(5 + it)) }, form(list(4 + count / 2))) { forms ->
            assertEquals("any depth", listOf(false, false, true, true), listOf(0, count / 2 - 1, count / 2, count).map { forms.isInCircle(4 + it) })
        }
    }

    @Test
    fun whatWouldFillTheMemoryCountsAsACircle() {
        fun judged(mostWaiting: Int) = listed(form(list(7)), form(list(7, 7, 7)), form(list(5, 5, 8)), form(null), form(list(7, 7, 7)), form(null), mostWaiting = mostWaiting) { forms ->
            listOf(4, 6, 5, 9).map(forms::isInCircle) to forms.areInOneCircle(4, 7)
        }

        assertEquals("what is done waits no more", listOf(false, false, false, false) to false, judged(6))
        assertEquals("from there on", listOf(false, true, true, true) to true, judged(5))
        assertEquals(listOf(true, true, true, true) to true, judged(0))
    }

    @Test
    fun aNumberThatTheFileDoesNotHaveCostsNoMemory() {
        val lists = "<</XObject<</A 8388607 0 R>>/Font 8388606 0 R>>"
        listed(form(lists)) { forms -> assertTrue(TestMemory.allocatedBy { forms.isInCircle(4) } < 1_000_000) }
    }
}
