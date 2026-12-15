package hu.reelee81.reepdf.viewer

import java.io.File
import org.jetbrains.compose.resources.StringResource
import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenSourcesTest {
    private val sources = listOf("commonMain", "androidMain").flatMap { File("src/$it/kotlin").walk() }.filter { it.extension == "kt" }

    @Test
    fun everyTextIsReadInTheLanguageOfTheScreen() {
        val library = StringResource::class.java.name.substringBeforeLast('.')
        assertEquals(setOf("ViewerStrings.kt"), uses("""import ${Regex.escape(library)}\.[a-z*]""").keys)
    }

    @Test
    fun theLanguageOfTheScreenIsAskedBeforeEveryTextWithoutSkipping() {
        val neverSkipped = uses("""@NonRestartableComposable\s+internal (expect|actual) fun SpeakScreenLanguage\b""")
        assertEquals(mapOf("ViewerStrings.kt" to 1, "ViewerStrings.android.kt" to 1), neverSkipped)
    }

    @Test
    fun everyScreenFollowsTheBoldTextOfThePhone() {
        assertEquals(mapOf("ViewerView.kt" to 1), uses("""\b(setContent)\b"""))
    }

    @Test
    fun theTextOfThePageNeverFollowsTheBoldTextOfThePhone() {
        assertEquals(mapOf("ViewerPages.kt" to 1, "ViewerEditPanels.kt" to 1), uses("""LocalFontFamilyResolver provides pageFonts\b"""))
    }

    private fun uses(pattern: String): Map<String, Int> =
        sources.associate { it.name to Regex(pattern).findAll(it.readText()).count() }.filterValues { it > 0 }
}
