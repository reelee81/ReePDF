package hu.reelee81.reepdf.pdf

import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

class PngCompressorTest {
    @get:Rule
    val timeout: Timeout = Timeout.seconds(30)

    private val made = ArrayList<Watched>()

    @Test
    fun theContentComesBackWholeWhereverItIsCut() {
        PngCompressor().use { compressor ->
            for (size in listOf(0, 1, PIECE - 1, PIECE, PIECE + 1, 2 * PIECE, 4 * PIECE + 1, LARGE)) {
                for ((name, content) in listOf("noise" to noise(size), "flat" to ByteArray(size), "repeated" to repeated(size))) {
                    for (step in listOf(3301, PIECE, PIECE + 5)) {
                        assertArrayEquals("$size bytes of $name by $step", content, read(compressed(compressor, content, step)))
                    }
                }
            }
        }
    }

    @Test
    fun bytesWrittenOneByOneJoinTheRest() {
        val content = repeated(PIECE + 100)
        val target = ByteArrayOutputStream()
        PngCompressor().use { compressor ->
            compressor.into(target).run {
                write(content, 0, PIECE - 50)
                for (at in PIECE - 50 until PIECE + 50) write(content[at].toInt())
                write(content, PIECE + 50, 50)
                finish()
            }
        }
        assertArrayEquals(content, read(target.toByteArray()))
    }

    @Test
    fun aPieceSeesTheEndOfTheOneBefore() {
        for (size in listOf(PIECE, 2 * PIECE, LARGE)) {
            val content = repeated(size)
            val whole = Deflater(4).run {
                setInput(content)
                finish()
                val size = deflate(ByteArray(content.size))
                end()
                size
            }
            val size = PngCompressor().use { compressed(it, content, 3301) }.size
            assertTrue("$size instead of $whole", size < whole * 1.05)
        }
    }

    @Test
    fun theResultDoesNotDependOnHowLateAWorkerIs() {
        val content = noise(PIECE) + repeated(LARGE) + noise(PIECE)
        val expected = PngCompressor().use { compressed(it, content, 3301) }
        val calls = AtomicInteger()
        PngCompressor { watched { Thread.sleep(calls.getAndIncrement() * 7L % 5) } }.use { compressor ->
            repeat(10) { assertArrayEquals("round $it", expected, compressed(compressor, content, 3301)) }
        }
        assertArrayEquals(content, read(expected))
    }

    @Test
    fun threePiecesAreCompressedAtTheSameTime() {
        val started = CountDownLatch(3)
        val together = AtomicInteger()
        val compressor = PngCompressor {
            watched {
                started.countDown()
                if (started.await(10, TimeUnit.SECONDS)) together.incrementAndGet()
            }
        }
        compressor.use { compressed(it, noise(3 * PIECE), 3301) }
        assertTrue(together.get() >= 3)
    }

    @Test
    fun fourPiecesGoAroundAndAllOfThemAreClosed() {
        for ((size, count) in listOf(100 to 1, PIECE + 1 to 2, 3 * PIECE to 3, LARGE to 4)) {
            made.clear()
            closed(PngCompressor { watched {} }) { compressor ->
                repeat(3) { compressed(compressor, noise(size), 25_234) }
                assertEquals("$size bytes", 0, made.count { it.isEnded })
            }
            assertEquals("$size bytes", count, made.size)
        }
    }

    @Test
    fun theFaultOfAWorkerComesOutAsItIs() {
        for (fault in listOf(OutOfMemoryError("full"), IllegalStateException("broken"))) {
            for (faulty in listOf(1, 5, 30)) {
                made.clear()
                val calls = AtomicInteger()
                val failing = PngCompressor {
                    watched {
                        if (calls.incrementAndGet() == faulty) throw fault
                        Thread.sleep(2)
                    }
                }
                assertSame(fault, assertThrows(Throwable::class.java) { closed(failing) { compressed(it, noise(LARGE), 3301) } })
            }
        }
    }

    @Test
    fun closingWaitsForThePiecesStillInWork() {
        val calls = AtomicInteger()
        val slow = PngCompressor {
            watched {
                calls.incrementAndGet()
                Thread.sleep(50)
            }
        }
        closed(slow) { compressor ->
            compressor.into(ByteArrayOutputStream()).write(noise(3 * PIECE))
            while (calls.get() < 2) Thread.sleep(1)
        }
    }

    private class Watched(private val before: () -> Unit) : Deflater(4, true) {
        @Volatile
        private var isBusy = false

        @Volatile
        var isEnded = false
            private set

        @Volatile
        var wasEndedBusy = false
            private set

        override fun deflate(output: ByteArray, off: Int, len: Int, flush: Int): Int {
            isBusy = true
            try {
                before()
                return super.deflate(output, off, len, flush)
            } finally {
                isBusy = false
            }
        }

        override fun end() {
            wasEndedBusy = wasEndedBusy || isBusy
            isEnded = true
            super.end()
        }
    }

    private fun watched(before: () -> Unit): Deflater = Watched(before).also { made += it }

    private fun closed(compressor: PngCompressor, use: (PngCompressor) -> Unit) = try {
        TestThreads.noneLeftBy { compressor.use(use) }
    } finally {
        assertEquals("left open", 0, made.count { !it.isEnded })
        assertEquals("closed at work", 0, made.count { it.wasEndedBusy })
    }

    private fun compressed(compressor: PngCompressor, content: ByteArray, step: Int): ByteArray {
        val target = ByteArrayOutputStream()
        val output = compressor.into(target)
        for (from in content.indices step step) output.write(content, from, minOf(step, content.size - from))
        output.finish()
        return target.toByteArray()
    }

    private fun read(compressed: ByteArray): ByteArray {
        val content = ByteArrayOutputStream()
        val block = ByteArray(100_000)
        val reader = Inflater()
        reader.setInput(compressed)
        while (!reader.finished()) {
            val count = reader.inflate(block)
            check(count > 0 || reader.finished()) { "cut after ${content.size()} bytes" }
            content.write(block, 0, count)
        }
        assertEquals("bytes after the end", 0, reader.remaining)
        reader.end()
        return content.toByteArray()
    }

    private fun noise(size: Int): ByteArray = Random(size).nextBytes(size)

    private fun repeated(size: Int): ByteArray = noise(PERIOD).let { part -> ByteArray(size) { part[it % PERIOD] } }

    private companion object {
        const val PIECE = PngCompressor.PIECE_BYTES
        const val LARGE = 3_300_000
        const val PERIOD = 30_000
    }
}
