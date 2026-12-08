package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.MainDialog
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MainScreenDialogsTest {
    private val scheduler = TestCoroutineScheduler()
    private val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(scheduler))
    private val answers = mutableListOf<String?>()
    private val calls = mutableListOf<String>()
    private var current: Int? = 5
    private var held = false
    private var free = true
    private val shell = FakeDialogShell(calls)
    private val dialogs: MainScreenDialogs = MainScreenDialogs(
        "3.35",
        shell,
        { slots ->
            calls += "current $slots"
            current
        },
        { slots, position, fromMainWindow -> calls += "position $slots $position $fromMainWindow" },
        { shell.showLayer(dialogs.shown.isNotEmpty()) },
        { held },
        { free }
    )

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun theLastOpenedDialogIsOnTop() {
        dialogs.open(MainScreenDialog.About)
        dialogs.open(MainScreenDialog.MaxCoordinates(157, 279, imageTooLarge = false))
        assertShown(listOf(MainDialog.ABOUT, MainDialog.MAX_COORDINATES))
        assertCalls("layer true", "layer true")
    }

    @Test
    fun reopeningADialogReplacesItAndRaisesIt() {
        dialogs.open(MainScreenDialog.MaxCoordinates(157, 279, imageTooLarge = false))
        dialogs.open(MainScreenDialog.ExitApp)
        dialogs.open(MainScreenDialog.MaxCoordinates(-3, 12, imageTooLarge = true))
        assertShown(listOf(MainDialog.EXIT_APP, MainDialog.MAX_COORDINATES))
        val coordinates = dialogs.shown.last() as MainScreenDialog.MaxCoordinates
        assertEquals(-3, coordinates.x)
        assertTrue(coordinates.imageTooLarge)
    }

    @Test
    fun theLayerHidesOnlyWhenTheLastDialogCloses() {
        dialogs.open(MainScreenDialog.Notifications)
        dialogs.open(MainScreenDialog.ExitApp)
        dialogs.close(MainDialog.NOTIFICATIONS)
        dialogs.close(MainDialog.EXIT_APP)
        assertShown(emptyList())
        assertCalls("layer true", "layer true", "layer false")
    }

    @Test
    fun closingADialogThatIsNotOpenChangesNothing() {
        dialogs.open(MainScreenDialog.About)
        dialogs.close(MainDialog.EXIT_APP)
        assertShown(listOf(MainDialog.ABOUT))
        assertCalls("layer true")
    }

    @Test
    fun importWarningsListTheirLinesPerFileInTheExistingOrder() {
        dialogs.showImportWarnings(
            listOf(
                MainImportWarning("a.pdf", skippedPages = 0, missingContent = true, earlierRevision = true),
                MainImportWarning("b.pdf", skippedPages = 2, missingContent = false, earlierRevision = false),
                MainImportWarning("c.pdf", skippedPages = 1, missingContent = true, earlierRevision = false)
            )
        )
        val warnings = dialogs.shown.single() as MainScreenDialog.ImportWarnings
        assertEquals(
            listOf(
                "MISSING_CONTENT a.pdf 0",
                "EARLIER_REVISION a.pdf 0",
                "SKIPPED_PAGES b.pdf 2",
                "SKIPPED_PAGES c.pdf 1",
                "MISSING_CONTENT c.pdf 0"
            ),
            warnings.lines.map { "${it.kind} ${it.name} ${it.pages}" }
        )
    }

    @Test
    fun importWarningsWithoutALineOpenNothing() {
        dialogs.showImportWarnings(emptyList())
        dialogs.showImportWarnings(listOf(MainImportWarning("a.pdf", skippedPages = 0, missingContent = false, earlierRevision = false)))
        assertShown(emptyList())
        assertCalls()
    }

    @Test
    fun theBatteryOkClosesTheDialogBeforeOpeningTheSettings() {
        dialogs.openBatterySettings()
        dialogs.open(MainScreenDialog.BatteryOptimization)
        dialogs.openBatterySettings()
        dialogs.openBatterySettings()
        assertShown(emptyList())
        assertCalls("layer true", "layer false", "batterySettings")
    }

    @Test
    fun theNotificationOkClosesTheDialogBeforeOpeningTheSettings() {
        dialogs.open(MainScreenDialog.ExitApp)
        dialogs.open(MainScreenDialog.Notifications)
        dialogs.openNotificationSettings()
        dialogs.openNotificationSettings()
        assertShown(listOf(MainDialog.EXIT_APP))
        assertCalls("layer true", "layer true", "notificationSettings")
    }

    @Test
    fun theExitButtonLeavesTheQuestionOpenWhileTheAppCloses() {
        dialogs.exit()
        dialogs.open(MainScreenDialog.ExitApp)
        dialogs.exit()
        assertShown(listOf(MainDialog.EXIT_APP))
        assertCalls("layer true", "exitApp")
    }

    @Test
    fun linksAndMailOpenOnlyFromTheAboutDialog() {
        dialogs.openLink("https://example.com/a")
        dialogs.writeEmail("one@example.com")
        dialogs.open(MainScreenDialog.About)
        dialogs.openLink("https://example.com/b")
        dialogs.writeEmail("two@example.com")
        assertCalls("layer true", "link https://example.com/b", "email two@example.com")
        assertFalse(dialogs.isOpen(MainDialog.EXIT_APP))
        assertEquals("3.35", dialogs.version)
    }

    @Test
    fun thePositionDialogOpensOnTheCurrentPositionWithOkDisabled() {
        dialogs.openPosition(listOf(2, 0), fromMainWindow = false)
        assertShown(listOf(MainDialog.POSITION))
        assertPosition(slots = listOf(2, 0), fromMainWindow = false, mark = 5, accepted = false)
        assertCalls("current [2, 0]", "layer true")
    }

    @Test
    fun mixedPositionsOpenOnTheEmptyGridWithOkDisabled() {
        current = null
        dialogs.openPosition(listOf(1, 3), fromMainWindow = true)
        assertPosition(slots = listOf(1, 3), fromMainWindow = true, mark = 0, accepted = false)
    }

    @Test
    fun onlyAnotherCellEnablesOk() {
        dialogs.openPosition(listOf(0), fromMainWindow = false)
        dialogs.selectPosition(9)
        assertPosition(slots = listOf(0), fromMainWindow = false, mark = 9, accepted = true)
        dialogs.selectPosition(5)
        assertPosition(slots = listOf(0), fromMainWindow = false, mark = 5, accepted = false)
        dialogs.selectPosition(1)
        assertPosition(slots = listOf(0), fromMainWindow = false, mark = 1, accepted = true)
    }

    @Test
    fun everyCellEnablesOkForMixedPositions() {
        current = null
        dialogs.openPosition(listOf(0, 1), fromMainWindow = true)
        dialogs.selectPosition(5)
        assertPosition(slots = listOf(0, 1), fromMainWindow = true, mark = 5, accepted = true)
    }

    @Test
    fun okClosesTheDialogBeforeThePositionStarts() {
        dialogs.openPosition(listOf(1, 3), fromMainWindow = true)
        dialogs.selectPosition(7)
        dialogs.acceptPosition()
        dialogs.openPosition(listOf(2), fromMainWindow = false)
        dialogs.selectPosition(3)
        dialogs.acceptPosition()
        assertShown(emptyList())
        assertCalls(
            "current [1, 3]", "layer true", "layer false", "position [1, 3] 7 true",
            "current [2]", "layer true", "layer false", "position [2] 3 false"
        )
    }

    @Test
    fun okWithoutAnotherPositionStartsNothing() {
        dialogs.openPosition(listOf(0), fromMainWindow = false)
        dialogs.acceptPosition()
        dialogs.selectPosition(5)
        dialogs.acceptPosition()
        assertShown(listOf(MainDialog.POSITION))
        assertCalls("current [0]", "layer true")
    }

    @Test
    fun cancelClosesThePositionDialogWithoutAnOperation() {
        dialogs.openPosition(listOf(0), fromMainWindow = false)
        dialogs.selectPosition(9)
        dialogs.close(MainDialog.POSITION)
        dialogs.acceptPosition()
        assertShown(emptyList())
        assertCalls("current [0]", "layer true", "layer false")
    }

    @Test
    fun withoutSlotsThePositionDialogDoesNotOpen() {
        dialogs.openPosition(emptyList(), fromMainWindow = true)
        dialogs.selectPosition(9)
        dialogs.acceptPosition()
        assertShown(emptyList())
        assertCalls()
    }

    @Test
    fun theCurrentPositionIsReadOnlyWhenTheDialogOpens() {
        dialogs.openPosition(listOf(0), fromMainWindow = false)
        current = 9
        dialogs.selectPosition(9)
        assertPosition(slots = listOf(0), fromMainWindow = false, mark = 9, accepted = true)
        dialogs.selectPosition(5)
        assertPosition(slots = listOf(0), fromMainWindow = false, mark = 5, accepted = false)
    }

    @Test
    fun reopeningThePositionDialogStartsFromTheNewCurrentPosition() {
        dialogs.openPosition(listOf(0), fromMainWindow = false)
        dialogs.selectPosition(9)
        current = 2
        dialogs.openPosition(listOf(1), fromMainWindow = true)
        assertShown(listOf(MainDialog.POSITION))
        assertPosition(slots = listOf(1), fromMainWindow = true, mark = 2, accepted = false)
    }

    @Test
    fun theTimestampDialogOpensWithEveryRowUnchecked() {
        dialogs.openTimestamp()
        assertShown(listOf(MainDialog.TIMESTAMP))
        assertTimestampChecked()
        assertCalls("layer true")
    }

    @Test
    fun aRowTapTogglesOnlyThatRow() {
        dialogs.openTimestamp()
        dialogs.toggleTimestamp(2)
        assertTimestampChecked(2)
        dialogs.toggleTimestamp(5)
        dialogs.toggleTimestamp(2)
        assertTimestampChecked(5)
    }

    @Test
    fun okInsertsTheCheckedTokensInTheirFixedOrderBeforeClosing() {
        dialogs.openTimestamp()
        dialogs.toggleTimestamp(6)
        dialogs.toggleTimestamp(0)
        dialogs.toggleTimestamp(3)
        dialogs.acceptTimestamp()
        assertShown(emptyList())
        assertCalls("layer true", "name [YYYY][DD][ss]", "layer false")
    }

    @Test
    fun everyTokenFollowsTheRowOrderWithoutSeparator() {
        dialogs.openTimestamp()
        for (row in 6 downTo 0) dialogs.toggleTimestamp(row)
        assertTimestampChecked(0, 1, 2, 3, 4, 5, 6)
        dialogs.acceptTimestamp()
        assertCalls("layer true", "name [YYYY][YY][MM][DD][hh][mm][ss]", "layer false")
    }

    @Test
    fun okIsRefusedWhileNoRowIsChecked() {
        dialogs.openTimestamp()
        dialogs.acceptTimestamp()
        dialogs.toggleTimestamp(4)
        dialogs.toggleTimestamp(4)
        dialogs.acceptTimestamp()
        assertShown(listOf(MainDialog.TIMESTAMP))
        assertTimestampChecked()
        assertCalls("layer true")
    }

    @Test
    fun okIsEnabledOnlyWhileARowIsChecked() {
        dialogs.openTimestamp()
        dialogs.toggleTimestamp(3)
        assertTimestampChecked(3)
        dialogs.toggleTimestamp(6)
        dialogs.toggleTimestamp(3)
        assertTimestampChecked(6)
        dialogs.toggleTimestamp(6)
        assertTimestampChecked()
    }

    @Test
    fun cancelClosesTheTimestampDialogWithoutInserting() {
        dialogs.openTimestamp()
        dialogs.toggleTimestamp(1)
        dialogs.close(MainDialog.TIMESTAMP)
        dialogs.acceptTimestamp()
        dialogs.toggleTimestamp(1)
        assertShown(emptyList())
        assertCalls("layer true", "layer false")
    }

    @Test
    fun reopeningTheTimestampDialogStartsUnchecked() {
        dialogs.openTimestamp()
        dialogs.toggleTimestamp(3)
        dialogs.close(MainDialog.TIMESTAMP)
        dialogs.openTimestamp()
        assertTimestampChecked()
        dialogs.toggleTimestamp(4)
        dialogs.acceptTimestamp()
        assertCalls("layer true", "layer false", "layer true", "name [hh]", "layer false")
    }

    @Test
    fun rowsOutsideTheListChangeNothing() {
        dialogs.openTimestamp()
        dialogs.toggleTimestamp(-1)
        dialogs.toggleTimestamp(7)
        assertTimestampChecked()
        dialogs.acceptTimestamp()
        assertShown(listOf(MainDialog.TIMESTAMP))
        assertCalls("layer true")
    }

    @Test
    fun theTimestampChecksSurviveADialogOpenedAbove() {
        dialogs.openTimestamp()
        dialogs.toggleTimestamp(1)
        dialogs.open(MainScreenDialog.MaxCoordinates(157, 279, imageTooLarge = false))
        dialogs.toggleTimestamp(5)
        dialogs.close(MainDialog.MAX_COORDINATES)
        assertTimestampChecked(1, 5)
        dialogs.acceptTimestamp()
        assertCalls("layer true", "layer true", "name [YY][mm]", "layer false")
    }

    private fun assertTimestampChecked(vararg rows: Int) {
        val timestamp = dialogs.shown.last() as MainScreenDialog.Timestamp
        assertEquals(List(7) { it in rows } to rows.isNotEmpty(), timestamp.checked to timestamp.accepted)
    }

    private fun assertPosition(slots: List<Int>, fromMainWindow: Boolean, mark: Int, accepted: Boolean) {
        val position = dialogs.shown.last() as MainScreenDialog.Position
        assertEquals(
            listOf(slots, fromMainWindow, mark, accepted),
            listOf(position.slots, position.fromMainWindow, position.mark, position.accepted)
        )
    }

    @Test
    fun theInputPasswordAsksWithTheFileNameAndWithoutAHintFirst() {
        ask { askInputPassword("locked.pdf", wrong = false) }
        assertPassword(MainPasswordTitle.ENTER, "locked.pdf", null)
        assertFalse(password().visible)
        assertEquals(0, password().length)
        assertCalls("password true", "layer true")
    }

    @Test
    fun aRetriedInputPasswordShowsTheWrongPasswordHint() {
        ask { askInputPassword("locked.pdf", wrong = true) }
        assertPassword(MainPasswordTitle.ENTER, "locked.pdf", MainPasswordError.WRONG)
    }

    @Test
    fun okAnswersTheTypedTextUntrimmedAndRestoresTheWindow() {
        ask { askInputPassword("locked.pdf", wrong = false) }
        val dialog = password()
        dialog.enter(" a b ")
        dialogs.acceptPassword()
        settle()
        assertAnswers(" a b ")
        assertEquals(0, dialog.length)
        assertShown(emptyList())
        assertCalls("password true", "layer true", "layer false", "password false")
    }

    @Test
    fun anEmptyInputPasswordIsTriedToo() {
        ask { askInputPassword("locked.pdf", wrong = false) }
        dialogs.acceptPassword()
        settle()
        assertAnswers("")
    }

    @Test
    fun cancelAnswersNothingAndClearsTheText() {
        ask { askInputPassword("locked.pdf", wrong = true) }
        val dialog = password()
        dialog.enter("secret")
        dialogs.close(MainDialog.PASSWORD)
        settle()
        assertAnswers(null)
        assertEquals(0, dialog.length)
        assertCalls("password true", "layer true", "layer false", "password false")
    }

    @Test
    fun theOutputPasswordAsksTwiceAndAnswersWhenBothMatch() {
        ask { askOutputPassword() }
        assertPassword(MainPasswordTitle.ENTER, null, null)
        typeAndAccept("Pw 1")
        assertPassword(MainPasswordTitle.AGAIN, null, null)
        typeAndAccept("Pw 1")
        assertAnswers("Pw 1")
        assertShown(emptyList())
        assertCalls(
            "password true", "layer true", "layer false", "password false",
            "password true", "layer true", "layer false", "password false"
        )
    }

    @Test
    fun anEmptyOutputPasswordAsksAgainWithTheEmptyHint() {
        ask { askOutputPassword() }
        typeAndAccept("")
        assertPassword(MainPasswordTitle.ENTER, null, MainPasswordError.EMPTY)
        typeAndAccept("a")
        assertPassword(MainPasswordTitle.AGAIN, null, null)
        typeAndAccept("a")
        assertAnswers("a")
    }

    @Test
    fun differentOutputPasswordsAskTheFirstAgainWithTheMismatchHint() {
        ask { askOutputPassword() }
        typeAndAccept("abc")
        typeAndAccept("abd")
        assertPassword(MainPasswordTitle.ENTER, null, MainPasswordError.MISMATCH)
        assertTrue(answers.isEmpty())
        typeAndAccept("abd")
        typeAndAccept("abd")
        assertAnswers("abd")
    }

    @Test
    fun cancellingTheFirstOutputPromptCancelsTheOutput() {
        ask { askOutputPassword() }
        typeAndAccept("")
        dialogs.close(MainDialog.PASSWORD)
        settle()
        assertAnswers(null)
        assertShown(emptyList())
    }

    @Test
    fun cancellingTheSecondOutputPromptCancelsTheOutput() {
        ask { askOutputPassword() }
        typeAndAccept("abc")
        dialogs.close(MainDialog.PASSWORD)
        settle()
        assertAnswers(null)
        assertShown(emptyList())
    }

    @Test
    fun theHintChangesBackOnlyWhenTheFirstCharacterIsTyped() {
        ask { askOutputPassword() }
        typeAndAccept("")
        dialogs.passwordChanged()
        assertEquals(MainPasswordError.EMPTY, password().error)
        password().enter("x")
        dialogs.passwordChanged()
        password().enter("")
        dialogs.passwordChanged()
        assertPassword(MainPasswordTitle.ENTER, null, null)
    }

    @Test
    fun theEyeTogglesVisibilityAndEveryPromptStartsHidden() {
        ask { askOutputPassword() }
        dialogs.togglePasswordVisible()
        assertTrue(password().visible)
        dialogs.togglePasswordVisible()
        dialogs.togglePasswordVisible()
        typeAndAccept("abc")
        assertFalse(password().visible)
    }

    @Test
    fun cancellingTheWaitingWorkClosesThePromptAndRestoresTheWindow() {
        val job = ask { askInputPassword("locked.pdf", wrong = false) }
        val dialog = password()
        dialog.enter("secret")
        job.cancel()
        settle()
        assertShown(emptyList())
        assertEquals(0, dialog.length)
        assertTrue(answers.isEmpty())
        assertCalls("password true", "layer true", "layer false", "password false")
    }

    @Test
    fun aDialogAboveThePasswordKeepsTheWindowSecured() {
        ask { askInputPassword("locked.pdf", wrong = false) }
        dialogs.open(MainScreenDialog.MaxCoordinates(157, 279, imageTooLarge = false))
        dialogs.close(MainDialog.MAX_COORDINATES)
        assertShown(listOf(MainDialog.PASSWORD))
        dialogs.close(MainDialog.PASSWORD)
        settle()
        assertCalls("password true", "layer true", "layer true", "layer false", "password false")
    }

    @Test
    fun aNewPromptAnswersTheReplacedOneWithNothing() {
        ask { askInputPassword("first.pdf", wrong = false) }
        ask { askInputPassword("second.pdf", wrong = true) }
        assertAnswers(null)
        assertPassword(MainPasswordTitle.ENTER, "second.pdf", MainPasswordError.WRONG)
        assertCalls("password true", "layer true", "layer true")
    }

    @Test
    fun cancelEndsTheAutofillSessionBeforeThePromptGoes() {
        ask { askInputPassword("locked.pdf", wrong = false) }
        watchAutofill("locked")
        password().enter("secret")
        dialogs.close(MainDialog.PASSWORD)
        settle()
        assertAnswers(null)
        assertCalls("password true", "layer true", "autofill cancel locked", "layer false", "password false")
    }

    @Test
    fun okKeepsTheAutofillSessionForTheSaveOffer() {
        ask { askInputPassword("locked.pdf", wrong = true) }
        watchAutofill("locked")
        typeAndAccept("secret")
        assertAnswers("secret")
        assertCalls("password true", "layer true", "layer false", "password false")
    }

    @Test
    fun theOutputPromptsKeepTheAutofillSessionUntilTheyMatch() {
        ask { askOutputPassword() }
        watchAutofill("first")
        typeAndAccept("abc")
        watchAutofill("again")
        typeAndAccept("abd")
        watchAutofill("mismatch")
        typeAndAccept("")
        watchAutofill("empty")
        typeAndAccept("abd")
        watchAutofill("last")
        typeAndAccept("abd")
        assertAnswers("abd")
        assertEquals(emptyList<String>(), calls.filter { it.startsWith("autofill") })
    }

    @Test
    fun cancellingTheSecondOutputPromptEndsTheAutofillSessionOnce() {
        ask { askOutputPassword() }
        watchAutofill("first")
        typeAndAccept("abc")
        watchAutofill("again")
        dialogs.close(MainDialog.PASSWORD)
        settle()
        assertAnswers(null)
        assertEquals(listOf("autofill cancel again"), calls.filter { it.startsWith("autofill") })
    }

    @Test
    fun cancellingTheWaitingWorkEndsTheAutofillSession() {
        val job = ask { askInputPassword("locked.pdf", wrong = false) }
        watchAutofill("locked")
        job.cancel()
        settle()
        assertCalls("password true", "layer true", "autofill cancel locked", "layer false", "password false")
    }

    @Test
    fun aNewPromptEndsTheAutofillSessionOfTheReplacedOne() {
        ask { askInputPassword("first.pdf", wrong = false) }
        watchAutofill("first")
        ask { askInputPassword("second.pdf", wrong = true) }
        watchAutofill("second")
        assertAnswers(null)
        assertCalls("password true", "layer true", "autofill cancel first", "layer true")
    }

    @Test
    fun closingADialogAboveThePasswordKeepsTheAutofillSession() {
        ask { askInputPassword("locked.pdf", wrong = false) }
        watchAutofill("locked")
        dialogs.open(MainScreenDialog.MaxCoordinates(157, 279, imageTooLarge = false))
        dialogs.close(MainDialog.MAX_COORDINATES)
        assertShown(listOf(MainDialog.PASSWORD))
        assertCalls("password true", "layer true", "layer true")
    }

    @Test
    fun aDestroyedScreenEndsOnlyTheAutofillSessionOfItsPrompt() {
        ask { askInputPassword("locked.pdf", wrong = false) }
        watchAutofill("locked")
        password().enter("secret")
        dialogs.open(MainScreenDialog.MaxCoordinates(157, 279, imageTooLarge = false))
        dialogs.destroyed()
        settle()
        assertShown(listOf(MainDialog.PASSWORD, MainDialog.MAX_COORDINATES))
        assertTrue(answers.isEmpty())
        assertCalls("password true", "layer true", "layer true", "autofill cancel locked")
    }

    @Test
    fun noDialogOpensWhileAControlIsHeld() {
        held = true
        dialogs.open(MainScreenDialog.ExitApp)
        dialogs.open(MainScreenDialog.About)
        dialogs.open(MainScreenDialog.BatteryOptimization)
        dialogs.open(MainScreenDialog.Notifications)
        dialogs.openTimestamp()
        dialogs.openPosition(listOf(2, 0), fromMainWindow = false)
        dialogs.openPosition(listOf(1, 3), fromMainWindow = true)
        assertFalse(dialogs.mayOpen)
        assertShown(emptyList())
        assertCalls("current [2, 0]", "current [1, 3]")
        held = false
        dialogs.openTimestamp()
        assertShown(listOf(MainDialog.TIMESTAMP))
    }

    @Test
    fun theOutputPasswordAnswersNothingAtOnceWhileAControlIsHeld() {
        held = true
        ask { askOutputPassword() }
        assertAnswers(null)
        held = false
        elapse(2_000)
        assertShown(emptyList())
        assertCalls()
    }

    @Test
    fun theInputPasswordIsAskedOnlyAfterTheHoldEnds() {
        held = true
        ask { askInputPassword("locked.pdf", wrong = false) }
        elapse(2_000)
        assertShown(emptyList())
        held = false
        elapse(RETRY_MS)
        assertPassword(MainPasswordTitle.ENTER, "locked.pdf", null)
        typeAndAccept("secret")
        assertAnswers("secret")
        assertCalls("password true", "layer true", "layer false", "password false")
    }

    @Test
    fun theInputPasswordIsAskedOnlyOnAFreeScreen() {
        free = false
        ask { askInputPassword("locked.pdf", wrong = false) }
        elapse(2_000)
        assertShown(emptyList())
        free = true
        elapse(RETRY_MS)
        assertPassword(MainPasswordTitle.ENTER, "locked.pdf", null)
    }

    @Test
    fun passwordActionsWithoutAPromptChangeNothing() {
        dialogs.acceptPassword()
        dialogs.togglePasswordVisible()
        dialogs.passwordChanged()
        dialogs.close(MainDialog.PASSWORD)
        assertShown(emptyList())
        assertCalls()
    }

    private fun ask(question: suspend MainScreenDialogs.() -> String?): Job =
        scope.launch { answers += dialogs.question() }.also { settle() }

    private fun typeAndAccept(text: String) {
        password().enter(text)
        dialogs.acceptPassword()
        settle()
    }

    private fun watchAutofill(name: String) {
        password().autofillCancel = { calls += "autofill cancel $name" }
    }

    private fun settle() = scheduler.runCurrent()

    private fun elapse(ms: Long) {
        scheduler.advanceTimeBy(ms.milliseconds)
        scheduler.runCurrent()
    }

    private fun password(): MainScreenDialog.Password = dialogs.shown.last() as MainScreenDialog.Password

    private fun assertPassword(title: MainPasswordTitle, fileName: String?, error: MainPasswordError?) {
        val dialog = password()
        assertEquals(listOf(title, fileName, error), listOf(dialog.title, dialog.fileName, dialog.error))
    }

    private fun assertAnswers(vararg expected: String?) {
        assertEquals(expected.toList(), answers)
    }

    private fun assertShown(expected: List<MainDialog>) {
        assertEquals(expected, dialogs.shown.map { it.kind })
    }

    private fun assertCalls(vararg expected: String) {
        assertEquals(expected.toList(), calls)
    }

    private companion object {
        const val RETRY_MS = 500L
    }
}
