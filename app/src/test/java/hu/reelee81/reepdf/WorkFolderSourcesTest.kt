package hu.reelee81.reepdf

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class WorkFolderSourcesTest {
    private val sources = File("src/main/java").walk().filter { it.extension == "kt" }.toList()

    @Test
    fun everyWorkFileIsInTheOneFolderTheSystemDeletesOnlyAsAWhole() {
        assertEquals(mapOf(HOST to 3), uses("""\b(cacheDir|getCacheDir|codeCacheDir|externalCacheDir)\b|"cache"""))
        assertEquals(mapOf(HOST to 1), uses("""\.setCacheBehaviorGroup\(folder, true\)"""))
        assertEquals(mapOf(JOURNAL to 1), uses("""PdfOperations\.of\(app\)\.folder\.create\(\)"""))
    }

    @Test
    fun theCleanupKnowsTheWholeCacheAroundTheWorkFolder() {
        assertEquals(mapOf(HOST to 1), uses(""", app::getCacheDir\) \{ workFolder\(app\) }"""))
    }

    private fun uses(pattern: String): Map<String, Int> =
        sources.associate { it.name to Regex(pattern).findAll(it.readText()).count() }.filterValues { it > 0 }

    private companion object {
        const val HOST = "PdfOperations.kt"
        const val JOURNAL = "AndroidEditJournal.kt"
    }
}
