package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.EditorTransfer
import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainDialog
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainPlacerResult
import hu.reelee81.reepdf.core.MainSetting
import hu.reelee81.reepdf.core.MainSettings
import hu.reelee81.reepdf.core.MainValues
import hu.reelee81.reepdf.core.PageArrays
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsStore
import hu.reelee81.reepdf.core.SignatureGeometry
import kotlin.math.floor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MainScreenSignaturesTest {
    private val scheduler = TestCoroutineScheduler()
    private val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(scheduler))
    private val calls = mutableListOf<String>()
    private val runner = FakeRunner(calls)
    private val shell = FakeShell(calls)
    private val store = FakeStore()
    private val files = FakeSignatureShell(calls)
    private val state = MainScreenState(
        scope, FakeSettings(store), FakeProfiles(), shell, runner, FakeWork(runner, calls), FakeStartup(calls), MainOperationBackup(),
        FakeDialogShell(calls), files, FakeListShell(calls), FakeRenderer(calls), "3.35"
    )
    private val signatures = state.signatures
    private val dialogs = state.dialogs
    private val list = state.list
    private val fields = state.fields

    init {
        fields.loadCurrent()
        state.started()
        state.resumed()
        list.loaded(MainListCells(4, null, null, 595f, 842f))
        list.applied(PageArrays(IntArray(4), IntArray(4) { 5 }, emptyMap()), 5, fields.layout())
        files.files = listOf(
            MainSignatureFile(FIRST, "sign_first_label.png"),
            MainSignatureFile("/s/notes.txt", "notes.txt"),
            MainSignatureFile(UPPER, "sign_Upper.PNG"),
            MainSignatureFile("/s/label.png", "label.png"),
            MainSignatureFile(LARGE, "sign_large.png")
        )
        files.sizes[FIRST] = MainImageSize(300, 100)
        files.sizes[UPPER] = MainImageSize(600, 200)
        files.sizes[LARGE] = MainImageSize(3000, 3000)
        fields.onText(MainField.X, "20")
        fields.onText(MainField.Y, "30")
        calls.clear()
        store.writes = 0
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun withoutASelectedPageTheChooserAsksForAPage() {
        signatures.open()
        settle()
        assertCalls("tell SelectAPage")
        assertTrue(dialogs.shown.isEmpty())
    }

    @Test
    fun theChooserListsOnlySignatureImagesInTheirOrderAndOpensAfterTheList() {
        list.select(1, checked = true)
        files.listing = CompletableDeferred()
        signatures.open()
        settle()
        assertTrue(dialogs.shown.isEmpty())
        assertEquals(MainWorkKind.MOMENTARY, state.works.current?.kind)
        files.listing?.complete(Unit)
        settle()
        val chooser = chooser()
        assertEquals(listOf("first label", "Upper.PNG", "large"), chooser.signatures.map { it.name })
        assertEquals(listOf(FIRST, UPPER, LARGE), chooser.signatures.map { it.path })
        assertEquals(7, chooser.rows)
        assertNull(chooser.selected)
        assertEquals(listOf(0, 0, 0), listOf(chooser.dpi, flag(chooser.scanEffect), flag(chooser.grayscale)))
        assertCalls("layer true", "list", "layer true", "layer true", "maybeRecreate")
    }

    @Test
    fun theChooserStartsWithTheStoredSettings() {
        list.select(1, checked = true)
        store.write(
            MainSettings.currentValue(MainSettings.SIGNATURE_DPI, 1) +
                MainSettings.currentValue(MainSettings.SCAN_EFFECT, true) +
                MainSettings.currentValue(MainSettings.GRAYSCALE, true)
        )
        opened()
        assertEquals(listOf(1, 1, 1), listOf(chooser().dpi, flag(chooser().scanEffect), flag(chooser().grayscale)))
        store.write(mapOf(MainSettings.SIGNATURE_DPI.current to EditorTransfer.Value.Number(-2)))
        opened()
        assertEquals(0, chooser().dpi)
        store.write(mapOf(MainSettings.SIGNATURE_DPI.current to EditorTransfer.Value.Number(5)))
        opened()
        assertEquals(1, chooser().dpi)
        assertEquals(1, dialogs.shown.size)
    }

    @Test
    fun onlyAListedSignatureIsPreselected() {
        list.select(1, checked = true)
        reopened(UPPER)
        assertEquals(1, chooser().selected)
        reopened("/s/label.png")
        assertNull(chooser().selected)
    }

    @Test
    fun theSettingRowsAreStoredAtOnce() {
        list.select(1, checked = true)
        opened()
        signatures.selectDpi(1)
        signatures.selectDpi(2)
        signatures.toggleScanEffect()
        signatures.toggleGrayscale()
        signatures.toggleGrayscale()
        assertEquals(listOf(1, 1, 0), listOf(chooser().dpi, flag(chooser().scanEffect), flag(chooser().grayscale)))
        assertEquals(1, stored(MainSettings.SIGNATURE_DPI))
        assertTrue(stored(MainSettings.SCAN_EFFECT))
        assertFalse(stored(MainSettings.GRAYSCALE))
        assertEquals(4, store.writes)
    }

    @Test
    fun theOkAndTheRemovalNeedASignatureAndThePencilOneSelectedPage() {
        list.select(1, checked = true)
        opened()
        signatures.accept()
        signatures.remove()
        settle()
        assertCalls()
        signatures.selectSignature(1)
        signatures.selectSignature(3)
        assertEquals(UPPER, chooser().selectedSignature?.path)
        assertTrue(signatures.canPlace(chooser(), 1))
        assertFalse(signatures.canPlace(chooser(), 0))
        list.select(2, checked = true)
        assertFalse(signatures.canPlace(chooser(), 1))
        signatures.place(1)
        settle()
        assertCalls()
    }

    @Test
    fun theOkSignsWithTheShownPositionAndThenClosesTheChooser() {
        list.select(1, checked = true)
        opened()
        signatures.selectDpi(1)
        signatures.toggleGrayscale()
        signatures.selectSignature(0)
        fields.onText(MainField.X, " 20.5 ")
        fields.onText(MainField.Y, "")
        signatures.accept()
        settle()
        assertCalls("layer true", "size $FIRST", "sign $FIRST USER", "layer true", "layer false", "maybeRecreate")
        val request = files.signed.single()
        assertEquals(listOf(300, 100), listOf(request.width, request.height))
        assertEquals(listOf(20.5f, 0f), listOf(request.xMm, request.yMm))
        assertEquals(listOf(1, 0, 1), listOf(request.dpiIndex, flag(request.scanEffect), flag(request.grayscale)))
        assertTrue(dialogs.shown.isEmpty())
    }

    @Test
    fun anUnreadablePositionOrImageKeepsTheChooserOpenWithAMessage() {
        list.select(1, checked = true)
        opened()
        signatures.selectSignature(0)
        fields.onText(MainField.Y, "3,5")
        signatures.accept()
        settle()
        assertCalls("tell EnterValue0To100")
        fields.onText(MainField.Y, "30")
        files.sizes[FIRST] = MainImageSize(0, 100)
        signatures.accept()
        settle()
        assertCalls("tell EnterValue0To100", "layer true", "size $FIRST", "tell SignatureImageInvalid", "layer true", "maybeRecreate")
        assertEquals(listOf(MainDialog.SIGNATURE_CHOOSER), dialogs.shown.map { it.kind })
    }

    @Test
    fun aPositionOffThePageClosesTheChooserAndShowsTheLargestOne() {
        list.select(1, checked = true)
        opened()
        signatures.selectSignature(0)
        fields.onText(MainField.X, "158")
        signatures.accept()
        settle()
        val (maxX, maxY) = SignatureGeometry.maxPositionMm(300, 100, SignatureGeometry.refPxForSignatureDpi(0), false)
        assertCoordinates(floor(maxX).toInt(), floor(maxY).toInt(), imageTooLarge = false)
        assertEquals(listOf(157, 279), listOf(floor(maxX).toInt(), floor(maxY).toInt()))
        opened()
        signatures.selectSignature(2)
        fields.onText(MainField.X, "0")
        fields.onText(MainField.Y, "0")
        signatures.accept()
        settle()
        assertCoordinates(-320, -233, imageTooLarge = true)
        assertTrue(files.signed.isEmpty())
    }

    @Test
    fun theOkGoesOnOnlyForTheSameOpenChooserAndNothingReopensItMeanwhile() {
        list.select(1, checked = true)
        opened()
        signatures.selectSignature(0)
        files.hold = CompletableDeferred()
        signatures.accept()
        settle()
        dialogs.close(MainDialog.SIGNATURE_CHOOSER)
        files.hold?.complete(Unit)
        settle()
        assertTrue(files.signed.isEmpty())
        opened()
        signatures.selectSignature(0)
        val chooser = chooser()
        files.hold = CompletableDeferred()
        signatures.accept()
        settle()
        signatures.open()
        signatures.accept()
        signatures.pickNew()
        settle()
        assertSame(chooser, chooser())
        files.hold?.complete(Unit)
        settle()
        assertEquals(listOf(FIRST), files.signed.map { it.path })
        assertFalse(calls.any { it.startsWith("tell ") || it == "pickNew" })
        assertTrue(dialogs.shown.isEmpty())
    }

    @Test
    fun thePencilOpensThePlacerForTheSelectedPageAndTheRecordReopensTheChooser() {
        list.select(2, checked = true)
        opened()
        signatures.selectDpi(1)
        signatures.toggleScanEffect()
        signatures.selectSignature(1)
        fields.onText(MainField.X, " 12.5 ")
        fields.onText(MainField.Y, "x")
        signatures.place(1)
        settle()
        assertCalls("layer true", "size $UPPER", "placer $UPPER", "layer true", "maybeRecreate")
        val request = files.placed.single()
        val refPx = SignatureGeometry.refPxForSignatureDpi(1)
        val (width, height) = SignatureGeometry.signatureSizeMm(600, 200, refPx, false)
        val (maxX, maxY) = SignatureGeometry.maxPositionMm(600, 200, refPx, false)
        assertEquals(2, request.group)
        assertEquals(listOf(210f, 297f, width, height), listOf(request.pageWidthMm, request.pageHeightMm, request.signatureWidthMm, request.signatureHeightMm))
        assertEquals(listOf(floor(maxX), floor(maxY), 12.5f, 0f), listOf(request.maxXMm, request.maxYMm, request.startXMm, request.startYMm))
        assertEquals(listOf(1, 1, 0), listOf(request.dpiIndex, flag(request.scanEffect), flag(request.grayscale)))
        assertEquals(listOf(MainDialog.SIGNATURE_CHOOSER), dialogs.shown.map { it.kind })
        val placer = requireNotNull(state.startup.saved(null).placer)
        assertFalse(placer.saved)
        assertEquals(UPPER, placer.signaturePath)
        dialogs.close(MainDialog.SIGNATURE_CHOOSER)
        assertNull(state.startup.saved(null).placer)
    }

    @Test
    fun reopeningTheChooserForgetsTheOpenedPlacer() {
        list.select(2, checked = true)
        opened()
        signatures.selectSignature(0)
        signatures.place(0)
        settle()
        opened()
        assertNull(state.startup.saved(null).placer)
    }

    @Test
    fun thePencilReportsWhatStopsThePlacer() {
        list.select(0, checked = true)
        opened()
        signatures.selectSignature(0)
        files.sizes[FIRST] = MainImageSize(300, -1)
        signatures.place(0)
        settle()
        signatures.selectSignature(2)
        signatures.place(2)
        settle()
        assertEquals(listOf(MainDialog.SIGNATURE_CHOOSER, MainDialog.MAX_COORDINATES), dialogs.shown.map { it.kind })
        val coordinates = dialogs.shown.last() as MainScreenDialog.MaxCoordinates
        assertEquals(listOf(-320, -233), listOf(coordinates.x, coordinates.y))
        assertTrue(coordinates.imageTooLarge)
        dialogs.close(MainDialog.MAX_COORDINATES)
        signatures.selectSignature(1)
        shell.hasWorkFile = false
        signatures.place(1)
        settle()
        shell.hasWorkFile = true
        files.opens = false
        signatures.place(1)
        settle()
        assertEquals(
            listOf("tell SignatureImageInvalid", "tell TemporaryPdfNotFound", "placer $UPPER", "tell EditorOpenError"),
            calls.filter { it.startsWith("tell ") || it.startsWith("placer ") }
        )
    }

    @Test
    fun thePencilGoesOnOnlyForTheSameOpenChooser() {
        list.select(0, checked = true)
        opened()
        signatures.selectSignature(0)
        files.hold = CompletableDeferred()
        signatures.place(0)
        settle()
        dialogs.close(MainDialog.SIGNATURE_CHOOSER)
        files.hold?.complete(Unit)
        settle()
        assertTrue(files.placed.isEmpty())
    }

    @Test
    fun newAsksForAnImageAndClosesTheChooser() {
        signatures.pickNew()
        list.select(0, checked = true)
        opened()
        signatures.pickNew()
        assertCalls("pickNew", "layer false")
        assertTrue(dialogs.shown.isEmpty())
    }

    @Test
    fun aRemovedSignatureRefreshesTheOpenChooserInPlace() {
        list.select(0, checked = true)
        opened()
        val chooser = chooser()
        signatures.selectSignature(0)
        signatures.place(0)
        settle()
        signatures.selectSignature(1)
        calls.clear()
        signatures.remove()
        settle()
        assertCalls("layer true", "delete $UPPER", "list", "layer true", "maybeRecreate")
        assertSame(chooser, chooser())
        assertEquals(listOf("first label", "large"), chooser.signatures.map { it.name })
        assertNull(chooser.selected)
        assertEquals(1, chooser.listed)
        assertNull(state.startup.saved(null).placer)
    }

    @Test
    fun aFailedRemovalKeepsTheChooserAndTellsIt() {
        list.select(0, checked = true)
        opened()
        signatures.selectSignature(2)
        files.deletes = false
        signatures.remove()
        settle()
        assertCalls("layer true", "delete $LARGE", "tell SignatureDeleteFailed", "layer true", "maybeRecreate")
        assertEquals(2, chooser().selected)
        assertEquals(0, chooser().listed)
    }

    @Test
    fun aRemovalGoesOnOnlyForTheSameOpenChooser() {
        list.select(0, checked = true)
        opened()
        signatures.selectSignature(0)
        files.hold = CompletableDeferred()
        signatures.remove()
        settle()
        dialogs.close(MainDialog.SIGNATURE_CHOOSER)
        files.hold?.complete(Unit)
        settle()
        assertCalls("layer true", "delete $FIRST", "layer true", "layer false", "maybeRecreate")
    }

    @Test
    fun aSavedPlacerSignsThroughTheResultPathAndClosesTheChooser() {
        list.select(0, checked = true)
        opened()
        placerSaved(MainPlacerResult(saved = true, xMm = 12f, yMm = 30f, signaturePath = UPPER, dpiIndex = 1, scanEffect = true, grayscale = false))
        settle()
        assertCalls("layer true", "size $UPPER", "sign $UPPER RESULT", "layer true", "layer false", "maybeRecreate")
        val request = files.signed.single()
        assertEquals(listOf(12f, 30f), listOf(request.xMm, request.yMm))
        assertEquals(listOf(1, 1, 0), listOf(request.dpiIndex, flag(request.scanEffect), flag(request.grayscale)))
        files.hold = CompletableDeferred()
        placerSaved(MainPlacerResult(saved = true, xMm = 200f, yMm = 30f, signaturePath = FIRST, dpiIndex = 0, scanEffect = false, grayscale = false))
        settle()
        files.hold?.complete(Unit)
        settle()
        assertCoordinates(157, 279, imageTooLarge = false)
    }

    @Test
    fun aCancelledPlacerReopensTheChooserOnlyWhenItIsClosed() {
        list.select(0, checked = true)
        opened()
        val open = chooser()
        signatures.placerCancelled(LARGE)
        settle()
        assertSame(open, chooser())
        assertNull(open.selected)
        dialogs.close(MainDialog.SIGNATURE_CHOOSER)
        signatures.placerCancelled(LARGE)
        settle()
        assertEquals(2, chooser().selected)
    }

    private fun opened() {
        signatures.open()
        settle()
        calls.clear()
    }

    private fun reopened(preselect: String) {
        dialogs.close(MainDialog.SIGNATURE_CHOOSER)
        signatures.placerCancelled(preselect)
        settle()
        calls.clear()
    }

    private fun placerSaved(result: MainPlacerResult) {
        scope.launch { signatures.placerSaved(result) {} }
    }

    private fun chooser(): MainScreenDialog.SignatureChooser = dialogs.shown.filterIsInstance<MainScreenDialog.SignatureChooser>().single()

    private fun assertCoordinates(x: Int, y: Int, imageTooLarge: Boolean) {
        val coordinates = dialogs.shown.single() as MainScreenDialog.MaxCoordinates
        assertEquals(listOf(x, y), listOf(coordinates.x, coordinates.y))
        assertEquals(imageTooLarge, coordinates.imageTooLarge)
    }

    private fun <T : Any> stored(setting: MainSetting<T>): T = MainSettings.readCurrent(store, setting, TEMPLATES)

    private fun flag(value: Boolean): Int = if (value) 1 else 0

    private fun settle() = scheduler.runCurrent()

    private fun assertCalls(vararg expected: String) = assertEquals(expected.toList(), calls.toList())

    private class FakeShell(private val calls: MutableList<String>) : MainScreenShell {
        override val templates = TEMPLATES
        override var hasWorkFile = true

        override fun show(texts: List<MainField>) = Unit

        override fun showSwitches() = Unit

        override fun refresh(field: MainField) = Unit

        override fun clearFocus(fields: List<MainField>) = Unit

        override fun dropFocus(field: MainField) = Unit

        override fun chooseFile() = Unit

        override fun tell(message: MainScreenMessage) {
            calls += "tell $message"
        }

        override fun showButtons() = Unit
    }

    private class FakeStore : SettingsStore {
        private val values = HashMap<String, EditorTransfer.Value>()
        var writes = 0

        override fun text(key: String): String? = (values[key] as? EditorTransfer.Value.Text)?.text

        override fun number(key: String): Int? = (values[key] as? EditorTransfer.Value.Number)?.number

        override fun flag(key: String): Boolean? = (values[key] as? EditorTransfer.Value.Flag)?.flag

        override fun write(values: Map<String, EditorTransfer.Value>) {
            writes++
            this.values.putAll(values)
        }
    }

    private class FakeSettings(private val store: SettingsStore) : MainScreenSettings {
        override fun <T> locked(block: (SettingsStore) -> T): T = block(store)
    }

    private class FakeProfiles : MainScreenProfiles {
        override suspend fun loadEditor() = Unit

        override suspend fun read(profile: SettingsProfile): MainValues = throw UnsupportedOperationException()

        override suspend fun save(values: Map<String, EditorTransfer.Value>) = Unit
    }

    private companion object {
        const val FIRST = "/s/sign_first_label.png"
        const val UPPER = "/s/sign_Upper.PNG"
        const val LARGE = "/s/sign_large.png"
        val TEMPLATES = FileNameTemplates("Sheet_1_", "Sheet_2_")
    }
}
