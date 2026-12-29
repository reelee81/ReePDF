package hu.reelee81.reepdf.pdf

import java.io.File
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MuPdfStartTest {
    @Test
    fun threadsThatEnterMuPdfTogetherDoNotWaitForEachOther() {
        repeat(5) {
            val process = ProcessBuilder(
                File(System.getProperty("java.home"), "bin/java").path, "-D$LIBRARY_PATH=${System.getProperty(LIBRARY_PATH)}",
                "-cp", System.getProperty("java.class.path"), "${MuPdfStartTest::class.java.name}Kt"
            ).redirectErrorStream(true).start()
            val ended = process.waitFor(20, TimeUnit.SECONDS)
            if (!ended) process.destroyForcibly()

            assertTrue("The threads wait for each other", ended)
            assertEquals(process.inputStream.bufferedReader().readText(), 0, process.exitValue())
        }
    }

    @Test
    fun everyFirstStepIntoMuPdfStandsInOnePlace() {
        val step = Regex("""\b(Document\.openDocument|Image|Font)\(""")
        val files = File("src/main/java").walk().filter { it.extension == "kt" && step.containsMatchIn(it.readText()) }

        assertEquals(listOf("MuPdfStart.kt"), files.map { it.name }.toList())
    }

    private companion object {
        const val LIBRARY_PATH = "java.library.path"
    }
}

fun main() {
    val missing = File("missing.pdf")
    val steps = listOf(
        { MuPdfStart.document(missing.path) },
        { MuPdfImageSize.of(missing) },
        { PdfMuPdfAnnotationAppearances.textWidth("text") },
        { PdfObjectSource.open(missing) }
    )
    val together = CyclicBarrier(steps.size)
    val threads = steps.map { step ->
        thread {
            together.await()
            runCatching { step() }
        }
    }
    threads.forEach(Thread::join)
}
