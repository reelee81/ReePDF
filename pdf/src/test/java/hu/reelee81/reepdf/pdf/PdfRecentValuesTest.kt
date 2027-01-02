package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfIndirectReference
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfRecentValuesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val read = ArrayList<Int>()

    private fun PdfRecentValues<String?>.ask(vararg numbers: Int, size: Int = 1) {
        read.clear()
        for (number in numbers) of(number) { "x".repeat(size).also { read += number } }
    }

    @Test
    fun theLatestValuesStayUntilTheyAreTooManyTogether() {
        val values = PdfRecentValues<String?>(4) { it?.length ?: 0 }

        values.ask(1, 2, 3, 4, 1, 2, 3, 4)
        assertEquals(listOf(1, 2, 3, 4), read)
        values.ask(1, 5, 1, 3, 4, 5, 2)
        assertEquals("the one asked for longest ago goes", listOf(5, 2), read)
        values.ask(11, 12, 13, 14, 15, 11, size = 0)
        assertEquals("an empty one counts too", listOf(11, 12, 13, 14, 15, 11), read)
        values.ask(1, 5, 1, 3, 4, 5, 2)
        values.ask(6, size = 3)
        values.ask(2, 6, 5)
        assertEquals("a large one needs the place of three", listOf(5), read)
    }

    @Test
    fun aValueLargerThanEverythingStaysTheLatest() {
        val values = PdfRecentValues<String?>(4) { it?.length ?: 0 }

        values.ask(1, 2)
        values.ask(3, 3, size = 100)
        assertEquals(listOf(3), read)
        values.ask(3, 1, 3)
        assertEquals(listOf(1, 3), read)
    }

    @Test
    fun aLargeOneCountsOnlyUpToTheLimit() {
        val values = PdfRecentValues<String?>(4, largest = 2) { it?.length ?: 0 }

        values.ask(1, 2, 1, 2, size = 100)
        assertEquals(listOf(1, 2), read)
        values.ask(3, 1, 2, 3)
        assertEquals("the first of the large ones went", listOf(3, 1), read)
    }

    @Test
    fun whatHasToBeReadAgainMakesRoomForItself() {
        val values = PdfRecentValues<String?>(3, limit = 5) { it?.length ?: 0 }

        values.ask(1, 2, 3, 4, 5, 6, 4, 5, 6)
        assertEquals("a new one needs no more room", listOf(1, 2, 3, 4, 5, 6), read)
        values.ask(3, 4, 5, 6, 3)
        assertEquals("the one read again fits beside the others", listOf(3), read)
        values.ask(1, 3, 4, 5, 6, 1)
        assertEquals("up to the limit", listOf(1), read)
        values.ask(2, 3, 4, 5, 6, 1)
        assertEquals("then the oldest goes", listOf(2, 3, 4, 5, 6, 1), read)
        val large = PdfRecentValues<String?>(3, limit = 8) { it?.length ?: 0 }
        large.ask(1, 2, 1, 2, 1, 2, size = 3)
        assertEquals("a large one makes room for all of itself", listOf(1, 2, 1), read)
        val lists = PdfRecentValues<String?>(4, largest = 1, limit = 10) { it?.length ?: 0 }
        lists.ask(1, 2, 3, 4, 1, 2, 3, 4, size = 5)
        assertEquals("as many as ever, whatever their size", listOf(1, 2, 3, 4), read)
        repeat(2) { lists.ask(5, 1, 2, 3, 4, size = 5) }
        assertEquals("more room only up to the limit of their real size", listOf(5, 1, 2, 3, 4), read)
        repeat(2) { lists.ask(6, 7, 8, 9, 10, 11) }
        lists.ask(6, 7, 8, 9, 10, 11)
        assertEquals("small ones fit into it", emptyList<Int>(), read)
    }

    @Test
    fun theRoomNeverGrowsBeyondEveryNumber() {
        val values = PdfRecentValues<Int>(1_000_000_000) { it }
        var count = 0

        repeat(10) { for (number in 1..2) values.of(number) { count++; 1_000_000_000 } }
        assertEquals("only one of them has room", 20, count)
    }

    @Test
    fun nothingIsAValueToo() {
        val values = PdfRecentValues<String?>(4) { it?.length ?: 0 }
        var count = 0

        repeat(3) { assertNull(values.of(1) { null.also { count++ } }) }
        assertEquals(1, count)
        assertEquals("a value read while another one is", "outer", values.of(2) { values.of(3) { "in" }; values.of(2) { "x" }; "outer" })
        assertEquals("outer", values.of(2) { "again" })
    }

    @Test
    fun theObjectsOfAPageAreKeptHoweverManyThereAre() {
        val (few, small) = 800 to 2_000
        val file = RawPdf.write(
            File(temp.root, "in.pdf"), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", "<</Type/Page/Parent 2 0 R/MediaBox[0 0 9 9]>>",
            *Array(4) { "<<${(0 until 10_000).joinToString("") { name -> "/N$name 1 0 R" }}>>" }, *Array(small) { "<</Key $it>>" }, *Array(600) { "<<${(0 until 100).joinToString("") { name -> "/N$name 1 0 R" }}>>" }, *Array(300) { "<<${(0 until 1_000).joinToString("") { name -> "/N$name 1 0 R" }}>>" }
        )
        PdfObjectSource.open(file).use { source ->
            val objects = PdfSourceObjects(source)
            fun of(number: Int) = objects.dictionary(PdfIndirectReference(number))
            val large = (4..7).map(::of)
            val first = of(8)
            for (number in 8 until 8 + few) of(number)
            assertSame(first, of(8))
            for ((number, value) in (4..7).zip(large)) assertSame("a long list counts little", value, of(number))
            for (number in 8 until 8 + small) of(number)
            assertNotSame("the objects of earlier pages go", first, of(8))
            val medium = 8 + small until 8 + small + 600
            val long = medium.last + 1..medium.last + 300
            for (number in long.take(100)) of(number)
            assertNotSame(large[0], of(4))
            fun again(numbers: IntRange): Int {
                repeat(3) { numbers.forEach(::of) }
                val values = numbers.map(::of)
                return numbers.zip(values).count { (number, value) -> of(number) === value }
            }
            assertEquals("a page that needs more gets more", 600, again(medium))
            assertEquals("many small ones too", small, again(8 until 8 + small))
            assertEquals("up to two megabytes", 0, again(long))
        }
    }

    @Test
    fun aContentReadJustNowIsNotUnpackedAgain() {
        val contents = listOf("0 g ".repeat(1_000), "0 g ".repeat(20_000), "0 g ".repeat(1_100_000))
        val file = RawPdf.write(
            File(temp.root, "in.pdf"), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", "<</Type/Page/Parent 2 0 R/MediaBox[0 0 9 9]>>", *contents.map { RawPdf.stream(it) }.toTypedArray()
        )
        PdfObjectSource.open(file).use { source ->
            val objects = PdfSourceObjects(source)
            val small = objects.content(4, 1_000_000)
            assertEquals(4_001, small?.size)
            assertSame(small, objects.content(4, 4_001))
            assertNull("over the limit", objects.content(4, 4_000))
            assertNull("cut at the limit", objects.content(5, 64 * 1024))
            val whole = objects.content(5, 100_000)
            assertEquals("the rest is read then", 80_001, whole?.size)
            assertSame(whole, objects.content(5, 80_001))
            assertNull(objects.content(5, 80_000))
            assertNotSame("only the latest one", small, objects.content(4, 4_001))
            assertNull("too long", objects.content(5, 70_000))
            assertEquals("what did not fit is read again", 80_001, objects.content(5, 90_000)?.size)
            assertNotSame("more than four megabytes are not kept", objects.content(6, 5_000_000), objects.content(6, 5_000_000))
            assertEquals("the same in passing", listOf(4_001, null), listOf(4_001, 4_000).map { objects.contentInPassing(4, it)?.size })
        }
    }

    @Test
    fun aValueThatNoLongerHoldsIsReadAgainAndReplaced() {
        val values = PdfRecentValues(10, sizeOf = String::length)
        val read = ArrayList<String>()
        fun of(valid: String, next: String) = values.of(1, { it == valid }) { next.also(read::add) }
        assertEquals(listOf("one", "one", "two", "two"), listOf(of("one", "one"), of("one", "never"), of("two", "two"), of("two", "never")))
        assertEquals(listOf("one", "two"), read)
        for (number in 2..3) values.of(number) { "1234" }
        assertEquals("the room of the replaced value is free", "1234", values.of(2) { "never" })
    }

    @Test
    fun aValueCanBeKeptAndAskedForWithoutBeingRead() {
        val values = PdfRecentValues(10, sizeOf = String::length)
        assertNull(values.known(1))
        for (number in 1..3) values.keep(number, "123")
        assertEquals("the first one is asked for again", "123", values.known(1))
        values.keep(4, "1234")
        assertEquals(listOf("123", null, "123", "1234"), (1..4).map(values::known))
        values.keep(3, "1")
        assertEquals("a new value takes the place of the old one", listOf("1", "never"), listOf(values.of(3) { "never" }, values.of(2) { "never" }))
    }
}
