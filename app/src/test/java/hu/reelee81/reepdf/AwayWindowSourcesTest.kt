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
        assertEquals(mapOf("MainActivity.kt" to 8), uses(""" = AwayLauncher \{ result ->"""))
        assertEquals(mapOf("MainActivity.kt" to 1), uses("""\.away\.answered\("""))
        assertEquals(emptyMap<String, Int>(), uses("""\b(startActivityForResult)\("""))
    }

    @Test
    fun theSystemTellsWhetherAWindowIsAboveTheMainScreen() {
        assertEquals(
            mapOf("MainActivity.kt" to 1),
            uses("""override val covered: Boolean\s+get\(\) = AndroidInstances\.isCovered\(this@MainActivity\)""")
        )
        assertEquals(mapOf("AndroidInstances.kt" to 1), uses("""info\.taskId == screen\.taskId\) && info\.numActivities > 1"""))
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
    fun theMainScreenPassesAFileOnAndAsksWhoOwnsTheAppBeforeAnythingElse() {
        assertEquals(
            mapOf("MainActivity.kt" to 1),
            uses(
                """override fun onCreate\(savedInstanceState: Bundle\?\) \{\s+val received = savedInstanceState == null && receiveShared\(intent\)\s+""" +
                    """if \(received \|\| !instances\.begin\(instance, restored = savedInstanceState != null\)\) \{"""
            )
        )
        assertEquals(mapOf("MainActivity.kt" to 2), uses("""\b(receiveShared)\(intent\)"""))
        assertEquals(mapOf("MainActivity.kt" to 1), uses("""super\.onNewIntent\(intent\)\s+receiveShared\(intent\)"""))
    }

    @Test
    fun aMainScreenStartedIntoAClearedTaskNeverStartsAnother() {
        assertEquals(
            mapOf("MainActivity.kt" to 1),
            uses("""\(!isTaskRoot && !AndroidInstances\.isCleared\(intent\)\) \|\| AndroidInstances\.hasOtherTask\(this@MainActivity\)""")
        )
        assertEquals(mapOf("AndroidInstances.kt" to 1), uses("""CLEARED = Intent\.FLAG_ACTIVITY_NEW_TASK or Intent\.FLAG_ACTIVITY_CLEAR_TASK"""))
        assertEquals(mapOf("AndroidInstances.kt" to 1), uses("""start\.flags and CLEARED == CLEARED"""))
    }

    @Test
    fun theAppIsOpenedOnlyByTheRuleThatClosesAWindowLeftAlone() {
        assertEquals(mapOf("FileEntry.kt" to 1, "MainActivity.kt" to 1), uses("""AndroidInstances\.openBack\("""))
        assertEquals(mapOf("MainActivity.kt" to 1), uses("""if \(!isTaskRoot\) \{\s+AndroidInstances\.openBack\(this\)\s+finish\(\)\s+return"""))
        assertEquals(
            mapOf("MainActivity.kt" to 1),
            uses("""AndroidInstances\.otherTasks\(this\)\.isNotEmpty\(\)\) startActivity\(AndroidInstances\.launchIntent\(this\)\)""")
        )
        assertEquals(mapOf("MainActivity.kt" to 1), uses("""AndroidInstances\.launchIntent\("""))
        assertEquals(mapOf("AndroidInstances.kt" to 1), uses("""FileTarget\.Cleared -> launchIntent\(context\)\.addFlags\(Intent\.FLAG_ACTIVITY_CLEAR_TASK\)"""))
        assertEquals(mapOf("AndroidInstances.kt" to 1), uses("""name\?\.packageName != screen\.packageName -> FileTarget\.Window\.FOREIGN"""))
    }

    @Test
    fun besideAWindowLeftAloneEveryWayBackNamesTheTaskOfTheApp() {
        assertEquals(
            mapOf("AndroidInstances.kt" to 1),
            uses(
                """own = FileTarget\.taskOf\(target, left\)\?\.let \{ tasks\[it]\.first }\s+""" +
                    """if \(own == null \|\| !reaches\(own\) \{ it\.startActivity\(from, start, null\) }\) from\.startActivity\(start\)"""
            )
        )
        assertEquals(mapOf("AndroidInstances.kt" to 2, "AndroidTextApps.kt" to 1), uses("""\.startActivity\("""))
        assertEquals(
            mapOf("AndroidInstances.kt" to 1),
            uses("""ownTask\(leftOf\(tasks, screen\)\)\?\.let \{ reaches\(tasks\[it]\.first, ActivityManager\.AppTask::moveToFront\) }""")
        )
        assertEquals(
            mapOf("NotificationReturn.kt" to 1),
            uses("""if \(isTaskRoot\) \{\s+startActivity\(Intent\.makeRestartActivityTask\(.*\)\s+} else \{\s+AndroidInstances\.raiseOwn\(this\)\s+}\s+finish\(\)""")
        )
        assertEquals(mapOf("AndroidInstances.kt" to 4, "PdfProcessingNotifications.kt" to 1), uses("""FLAG_ACTIVITY_NEW_TASK"""))
    }

    @Test
    fun theProbeComesBackAsTheNotificationDoes() {
        val notification = sources.single { it.name == "NotificationReturn.kt" }.readText()
        assertEquals(notification.replace("NotificationReturn", "ProbeReturn"), File("src/debug/java/hu/reelee81/reepdf/ProbeReturn.kt").readText())
    }

    @Test
    fun theFileEntryKeepsTheFilesBeforeItOpensTheAppAndCloses() {
        assertEquals(
            mapOf("FileEntry.kt" to 1),
            uses(
                """files = intent\.sharedFiles\(\)\s+files\?\.let\(AndroidInstances\.of\(this\)::receive\)\s+""" +
                    """if \(files != null \|\| intent\.action == ACTION_RECEIVED\) AndroidInstances\.openFiles\(this\) else """ +
                    """AndroidInstances\.openBack\(this\)\s+finish\(\)"""
            )
        )
    }

    @Test
    fun onlyTheEntryDecidesWhatAFileClosesAndAlwaysFromATaskOfItsOwn() {
        assertEquals(mapOf("FileEntry.kt" to 1), uses("""AndroidInstances\.openFiles\("""))
        assertEquals(mapOf("MainActivity.kt" to 1), uses("""AndroidInstances\.entryIntent\("""))
        assertEquals(mapOf("MainActivity.kt" to 1), uses("""if \(received\) passToEntry\(\) else stepAside\(\)\s+return"""))
        assertEquals(
            mapOf("MainActivity.kt" to 1),
            uses("""fun passToEntry\(\) \{\s+startActivity\(AndroidInstances\.entryIntent\(this\)\)\s+finishAndRemoveTask\(\)""")
        )
        assertEquals(
            mapOf("AndroidInstances.kt" to 1),
            uses("""ACTION_RECEIVED, null, context, FileEntry::class\.java\)\s+\.addFlags\(Intent\.FLAG_ACTIVITY_NEW_TASK or Intent\.FLAG_ACTIVITY_MULTIPLE_TASK\)""")
        )
        assertEquals(
            mapOf("AndroidInstances.kt" to 1),
            uses("""screen is FileEntry && name == screen\.componentName && !screen\.isTaskRoot -> FileTarget\.Window\.ENTRY""")
        )
    }

    @Test
    fun everyOwnScreenOpenedAboveTheMainOneFollowsTheWaitingFiles() {
        val main = sources.single { it.name == "MainActivity.kt" }.readText()
        val opened = Regex("""Intent\(this(?:@MainActivity)?, (\w+)::class\.java\)""").findAll(main).map { it.groupValues[1] }.toSet()
        assertEquals(setOf("PdfViewer", "SignaturePlacer", "PageCropper"), opened)
        assertEquals(opened.associate { "$it.kt" to 1 }, uses("""AndroidInstances\.follow\(this, state\.waitingFiles\)"""))
    }

    @Test
    fun aRightToASharedFileIsTakenBackOnlyFromThisApp() {
        assertEquals(mapOf("AndroidInstances.kt" to 1), uses("""\.revokeUriPermission\("""))
        assertEquals(mapOf("AndroidInstances.kt" to 1), uses("""\.revokeUriPermission\(context\.packageName, """))
    }

    private fun uses(pattern: String): Map<String, Int> =
        sources.associate { it.name to Regex(pattern).findAll(it.readText()).count() }.filterValues { it > 0 }
}
