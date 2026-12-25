package hu.reelee81.reepdf

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class AwayWindowSourcesTest {
    private val sources = File("src/main/java").walk().filter { it.extension == "kt" }.toList()

    @Test
    fun everyWindowThatAnswersOpensThroughTheGuardAndFreesItBeforeAnythingElse() {
        assertEquals(mapOf("MainActivity.kt" to 2), uses("""\b(registerForActivityResult)\("""))
        assertEquals(mapOf("MainActivity.kt" to 1), uses("""registerForActivityResult\(ActivityResultContracts\.RequestPermission\(\)\) \{ }"""))
        assertEquals(
            mapOf("MainActivity.kt" to 1),
            uses("""registerForActivityResult\(ActivityResultContracts\.StartActivityForResult\(\)\) \{ result ->\s+screen\.away\.answered\(\)\s+onAnswer\(result\)""")
        )
        assertEquals(mapOf("MainActivity.kt" to 1), uses("""screen\.away\.open \{ launcher\.launch\(intent\) }"""))
        assertEquals(mapOf("MainActivity.kt" to 5), uses(""" = AwayLauncher \{ result ->"""))
        assertEquals(mapOf("MainActivity.kt" to 1), uses("""\.away\.answered\("""))
        assertEquals(emptyMap<String, Int>(), uses("""\b(startActivityForResult)\("""))
    }

    @Test
    fun theSystemTellsWhetherAWindowIsAboveTheMainScreenAlsoWhenOneWasLeftBelowIt() {
        assertEquals(mapOf("MainActivity.kt" to 1), uses("""override val covered: Boolean\s+get\(\) = task\.isCovered"""))
        assertEquals(mapOf("AndroidTask.kt" to 1), uses("""info\.numActivities > if \(info\.baseActivity == screen\.componentName\) 1 else 2 }"""))
        assertEquals(
            mapOf("AndroidTask.kt" to 1),
            uses("""info\.numActivities > 0 && \(Build\.VERSION\.SDK_INT < Build\.VERSION_CODES\.Q \|\| info\.taskId == screen\.taskId\)""")
        )
    }

    @Test
    fun theExitClosesTheTaskWithAWindowLeftBelowAndInAnyCaseTheScreen() {
        assertEquals(mapOf("MainActivity.kt" to 1), uses("""override fun exitApp\(\) = task\.close\(\)"""))
        assertEquals(
            mapOf("AndroidTask.kt" to 1),
            uses("""if \(screen\.isTaskRoot \|\| own \{ task, _ -> task\.finishAndRemoveTask\(\) } == null\) screen\.finishAndRemoveTask\(\)""")
        )
        assertEquals(mapOf("AndroidTask.kt" to 2), uses("""\b(finishAndRemoveTask)\(\)"""))
    }

    @Test
    fun theFileHandedOverIsCleanedUpOnlyAfterTheReturn() {
        for (start in listOf("""startActivity\(chooser\)""", """printManager\.print\(.*\)""")) {
            assertEquals(start, mapOf("MainActivity.kt" to 1), uses("""$start\s+scheduleCacheCleanupAfterExternalReturn\(\)"""))
        }
        assertEquals(
            mapOf("MainActivity.kt" to 1),
            uses("""fun scheduleCacheCleanupAfterExternalReturn\(\) = screen\.away\.afterReturn \{\s+lifecycleScope\.launch\(Dispatchers\.IO\) \{\s+cleanupCacheExceptTemps\(\)""")
        )
    }

    @Test
    fun aFileGoesIntoTheQueueOfTheBrainOnceAndBeforeTheScreenIsRestored() {
        assertEquals(
            mapOf("MainActivity.kt" to 1),
            uses("""if \(savedInstanceState == null\) receiveShared\(intent\)\s+intent = Intent\(\)\s+savedInstanceState\?\.let\(::adoptOrientationLock\)\s+screen\.restore\(""")
        )
        assertEquals(mapOf("MainActivity.kt" to 1), uses("""super\.onNewIntent\(intent\)\s+receiveShared\(intent\)\s+setIntent\(Intent\(\)\)"""))
        assertEquals(mapOf("MainActivity.kt" to 1), uses("""intent\.sharedFiles\(\)\?\.let\(screen\.works::receive\)"""))
        assertEquals(mapOf("MainActivity.kt" to 1), uses("""result\.data\?\.data\?\.let \{ screen\.works\.receive\(ChosenFile\(it\.toString\(\)\)\) }"""))
        assertEquals(mapOf("MainActivity.kt" to 1), uses("""is ChosenFile -> importUris\(work, listOf\(files\.address\.toUri\(\)\), detectImages = true\)"""))
    }

    @Test
    fun onlyTheNewestScreenAnswersForTheWorkFolder() {
        assertEquals(
            mapOf("MainActivity.kt" to 1),
            uses("""session = if \(savedInstanceState == null\) sessions\.incrementAndGet\(\) else sessions\.get\(\)""")
        )
        assertEquals(
            mapOf("MainActivity.kt" to 1),
            uses("""screen\.destroyed\(finishing = isFinishing && !isChangingConfigurations, newest = session == sessions\.get\(\)\)""")
        )
    }

    @Test
    fun theNotificationOpensTheAppAsTheIconDoes() {
        assertEquals(
            mapOf("PdfProcessingNotifications.kt" to 1),
            uses("""Intent\.makeMainActivity\(ComponentName\(context, MainActivity::class\.java\)\)\.addFlags\(Intent\.FLAG_ACTIVITY_NEW_TASK\)""")
        )
        assertEquals(mapOf("PdfProcessingNotifications.kt" to 1), uses("""FLAG_ACTIVITY_NEW_TASK"""))
        assertEquals(mapOf("AndroidTextApps.kt" to 1), uses("""\.startActivity\("""))
    }

    private fun uses(pattern: String): Map<String, Int> =
        sources.associate { it.name to Regex(pattern).findAll(it.readText()).count() }.filterValues { it > 0 }
}
