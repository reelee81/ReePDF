package hu.reelee81.reepdf.viewer

import org.junit.Assert.assertEquals
import org.junit.Test

class ProcessLanguagesTest {
    private val phone = listOf("de-DE", "hu-HU")
    private val screen = listOf("hu-HU", "de-DE")
    private var process = phone
    private val written = mutableListOf<List<String>>()
    private val languages = ProcessLanguages({ process }, ::use) { it.first() }

    @Test
    fun aTextIsReadInTheLanguageAndroidChoseForTheApp() {
        languages.follow(screen)
        assertEquals(screen, process)
        assertEquals(listOf(screen), written)
    }

    @Test
    fun thePhoneOrderTheSystemPutsBackLastsOnlyUntilTheNextText() {
        repeat(3) {
            process = phone
            languages.follow(screen)
            assertEquals(screen, process)
        }
        assertEquals(3, written.size)
    }

    @Test
    fun theSameLanguageIsWrittenOnlyOnce() {
        repeat(5) { languages.follow(screen) }
        assertEquals(listOf(screen), written)
    }

    @Test
    fun aProcessAlreadyInTheScreensLanguageIsLeftAlone() {
        for (order in listOf(listOf("hu-HU"), listOf("hu-HU", "en-US"), listOf("hu-HU", "de-DE", "ja-JP"))) {
            process = order
            languages.follow(screen)
            assertEquals(order, process)
        }
        assertEquals(0, written.size)
    }

    @Test
    fun aLanguageThatOnlyReachedTheScreenIsUsedAtOnce() {
        process = listOf("en-US")
        languages.follow(listOf("hu-HU"))
        assertEquals(listOf("hu-HU"), process)
    }

    private fun use(next: List<String>) {
        process = next
        written += next
    }
}
