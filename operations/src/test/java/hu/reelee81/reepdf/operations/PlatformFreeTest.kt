package hu.reelee81.reepdf.operations

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformFreeTest {
    @Test
    fun theModuleUsesNothingOfAndroid() {
        val sources = File("src/main").walk().filter { it.extension == "kt" }.toList()

        assertTrue(sources.size > 10)
        assertEquals(emptyList<String>(), sources.filter { Regex("""\b(androidx?)\.""").containsMatchIn(it.readText()) }.map { it.name })
    }
}
