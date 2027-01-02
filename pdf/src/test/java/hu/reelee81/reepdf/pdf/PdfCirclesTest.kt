package hu.reelee81.reepdf.pdf

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfCirclesTest {
    private fun drawn(parts: Iterable<Int>, next: (Int) -> List<Int>): Map<Any, Set<Any>> = buildMap { for (part in parts) put(part, next(part).toSet()) }

    private fun reachedFrom(first: Any, drawn: Map<Any, Set<Any>>): Set<Any> = HashSet<Any>().also { reached ->
        val waiting = ArrayDeque(drawn.getValue(first))
        while (waiting.isNotEmpty()) waiting.removeFirst().let { if (reached.add(it)) waiting.addAll(drawn.getValue(it)) }
    }

    @Test
    fun aCircleHoldsThePartsThatLeadToOneAnother() {
        for (seed in 1..3_000) {
            val random = Random(seed)
            val count = random.nextInt(1, 9)
            val drawn = drawn((0 until count).shuffled(random)) { List(random.nextInt(4)) { random.nextInt(count) } }
            val reached = drawn.keys.associateWith { reachedFrom(it, drawn) }
            val expected = drawn.keys.mapTo(HashSet()) { part -> drawn.keys.filterTo(HashSet()) { it in reached.getValue(part) && part in reached.getValue(it) } } - setOf(emptySet())
            val circles = PdfCircles.of(drawn)
            assertEquals("seed $seed", expected, circles.toSet())
            assertEquals("seed $seed, each of them once", expected.size, circles.size)
        }
    }

    @Test(timeout = 20_000)
    fun manyPartsAreFollowedOnceHoweverDeepTheyAre() {
        val count = 100_000
        val chain = PdfCircles.of(drawn(0 until count) { part -> if (part < count - 1) listOf(part + 1) else emptyList() })
        assertTrue("a chain", chain.isEmpty())
        val ring = PdfCircles.of(drawn(0 until count) { listOf((it + 1) % count) })
        assertEquals("a ring", count, ring.single().size)
    }
}
