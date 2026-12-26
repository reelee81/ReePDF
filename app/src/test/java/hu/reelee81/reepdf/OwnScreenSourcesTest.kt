package hu.reelee81.reepdf

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class OwnScreenSourcesTest {
    private val main = source("MainActivity.kt")
    private val shell = source("AndroidOwnScreens.kt")

    @Test
    fun theWindowTellsTheScreenAboveTheMainOneWhatHappensToIt() {
        for (call in listOf("follow(frame)", "decorInsetsApplied(insets)", "resumed()", "destroyed()")) {
            assertEquals(call, 1, main.split("ownScreens.$call").size - 1)
        }
        assertEquals(1, uses(main, """super\.onTrimMemory\(level\)\s+screen\.own\.trimMemory\(\)"""))
        assertEquals(1, uses(main, """MainTouchFilter\(\{ screen\.own }, """))
    }

    @Test
    fun aRestoredTextBoxKeepsItsFocus() {
        assertEquals(1, uses(main, """if \(!screen\.own\.isOpen\) window\?\.decorView\?\.post\(::leaveFields\)"""))
    }

    @Test
    fun theMenuKeyIsTheMainScreensOnly() {
        assertEquals(1, uses(main, """if \(event\.keyCode != KeyEvent\.KEYCODE_MENU \|\| screen\.own\.isOpen\) return super\.dispatchKeyEvent\(event\)"""))
    }

    @Test
    fun theKeyboardModeTheBarsAndTheServiceFollowTheScreenThatIsShown() {
        assertEquals(
            1,
            uses(
                shell,
                """setSoftInputMode\(if \(opened == null\) MAIN_KEYBOARD else WindowManager\.LayoutParams\.SOFT_INPUT_ADJUST_NOTHING\)\s+applyBars\(\)\s+""" +
                    """waits\?\.cancel\(\)\s+stopService\(\)\s+viewer = opened"""
            )
        )
        assertEquals(1, uses(shell, """MAIN_KEYBOARD = WindowManager\.LayoutParams\.SOFT_INPUT_STATE_HIDDEN or WindowManager\.LayoutParams\.SOFT_INPUT_ADJUST_PAN"""))
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertEquals(1, uses(manifest, """android:windowSoftInputMode="stateHidden\|adjustPan""""))
        assertEquals(1, uses(manifest, """android:windowSoftInputMode="""))
    }

    @Test
    fun thePlanOfASaveIsMadeInTheBackground() {
        assertEquals(1, uses(shell, """withContext\(Dispatchers\.IO\) \{ document\.markPlan\(plan\) }"""))
        assertEquals(1, uses(shell, """\.markPlan\("""))
    }

    private fun source(name: String): String = File("src/main/java/hu/reelee81/reepdf/$name").readText()

    private fun uses(text: String, pattern: String): Int = Regex(pattern).findAll(text).count()
}
