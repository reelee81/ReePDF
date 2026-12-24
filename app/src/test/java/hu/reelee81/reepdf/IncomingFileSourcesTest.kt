package hu.reelee81.reepdf

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class IncomingFileSourcesTest {
    private val main = File("src/main/java/hu/reelee81/reepdf/MainActivity.kt").readText()

    @Test
    fun aFileGivenToTheImportIsProtectedUntilTheRunningCleanupEnds() {
        assertEquals(1, uses("""cleaner\.afterEarlier \{ for \(source in sources\) releaseIncomingFile\(source\.file\) }"""))
        assertEquals(1, uses("""runCatching \{ file\.delete\(\) }\s+releaseIncomingFile\(file\)"""))
        assertEquals(1, uses("""private fun releaseIncomingFile\(file: File\)"""))
        assertEquals(3, uses("""(releaseIncomingFile)\("""))
    }

    private fun uses(pattern: String): Int = Regex(pattern).findAll(main).count()
}
