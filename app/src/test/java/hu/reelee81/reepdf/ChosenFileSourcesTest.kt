package hu.reelee81.reepdf

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class ChosenFileSourcesTest {
    private val sources = File("src/main/java").walk().filter { it.extension == "kt" }.toList()

    @Test
    fun everyChosenFileIsEmptiedBeforeItIsWritten() {
        assertEquals(mapOf(FILE to 1), uses("""\bEMPTY_THEN_WRITE = "wt"\n"""))
        assertEquals(mapOf(FILE to 1), uses("""\.openOutputStream\("""))
        assertEquals(mapOf(FILE to 1), uses("""\.openOutputStream\(uri, EMPTY_THEN_WRITE\)"""))
        assertEquals(emptyMap<String, Int>(), uses("""\.open(Asset|TypedAsset)?FileDescriptor\("""))
    }

    @Test
    fun onlyOneClassKnowsTheFilesOfOtherApps() {
        assertEquals(setOf(FILE), uses("""contentResolver|DocumentsContract\.|OpenableColumns\.""").keys)
        assertEquals(mapOf(FILE to 1), uses("""context\.applicationContext\.contentResolver"""))
    }

    private fun uses(pattern: String): Map<String, Int> =
        sources.associate { it.name to Regex(pattern).findAll(it.readText()).count() }.filterValues { it > 0 }

    private companion object {
        const val FILE = "AndroidExternalFile.kt"
    }
}
