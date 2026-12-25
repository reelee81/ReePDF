package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.ChosenFile
import hu.reelee81.reepdf.core.CropperStart
import hu.reelee81.reepdf.core.IncomingFiles
import hu.reelee81.reepdf.core.MainSavedReader
import hu.reelee81.reepdf.core.MainSavedValue
import hu.reelee81.reepdf.core.MainScreenSaved
import hu.reelee81.reepdf.core.SharedFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MainWindowSavedTest {
    private val main = MainScreenSaved(
        spot = MainScreenSaved.Spot(12, -240, 291),
        selection = null,
        built = null,
        savePath = "/cache/output/Label.pdf",
        saveName = "Label.pdf",
        placer = null,
        crop = null,
        viewerResult = null,
        fields = null,
        away = false
    )
    private val spot = ViewerSpot(2, 123.456789012345, 5.000000000001, 1.75f)
    private val editing = MainOwnSaved.Viewer(
        MainViewerRequest("/cache/edited_1.pdf", "Label.pdf", 3),
        edited = true,
        ViewerResume(
            spot = spot,
            editing = true,
            paused = true,
            panel = ViewerEditPanel.COLORS,
            rowOpen = true,
            question = ViewerEditQuestion.ERASE_ALL,
            deleting = 1,
            saving = true
        )
    )
    private val cropping = MainOwnSaved.Cropper(
        MainCropperRequest(4, CropperStart(9, 3, floatArrayOf(0f, 0.25f, 1f, 0.75f), allPages = true)),
        floatArrayOf(0.1f, 0.2f, 0.8f, 0.9f),
        allPages = false,
        asking = true,
        spot
    )
    private val placing = MainOwnSaved.Placer(
        MainPlacerRequest(
            group = 6,
            path = "/files/Signatures/sign_label.png",
            pageWidthMm = 210f,
            pageHeightMm = 297f,
            signatureWidthMm = 50f,
            signatureHeightMm = 20f,
            maxXMm = 160f,
            maxYMm = 277f,
            startXMm = 10f,
            startYMm = 11f,
            dpiIndex = 1,
            scanEffect = true,
            grayscale = false
        ),
        80.5f,
        90.25f,
        asking = true,
        spot
    )

    @Test
    fun aViewerComesBackWithItsPdfItsPlaceAndItsEditor() {
        val read = readBack(editing)

        val viewer = read.own as MainOwnSaved.Viewer
        assertEquals(listOf("/cache/edited_1.pdf", "Label.pdf"), listOf(viewer.request.path, viewer.request.title))
        assertEquals(3, viewer.request.page)
        assertEquals(true, viewer.edited)
        assertSpot(viewer.resume.spot)
        assertEquals(listOf(true, true, true, true), viewer.resume.let { listOf(it.editing, it.paused, it.rowOpen, it.saving) })
        assertEquals(ViewerEditPanel.COLORS, viewer.resume.panel)
        assertEquals(ViewerEditQuestion.ERASE_ALL, viewer.resume.question)
        assertEquals(1, viewer.resume.deleting)
        assertMain(read)
    }

    @Test
    fun aViewerThatIsOnlyReadKeepsNothingOfTheEditor() {
        val resume = ViewerResume(
            spot = null,
            editing = false,
            paused = false,
            panel = null,
            rowOpen = false,
            question = null,
            deleting = null,
            saving = false
        )
        val viewer = readBack(MainOwnSaved.Viewer(MainViewerRequest("/cache/a.pdf", "a", 0), edited = false, resume)).own as MainOwnSaved.Viewer

        assertEquals(false, viewer.edited)
        assertNull(viewer.resume.spot)
        assertEquals(listOf(false, false, false, false), viewer.resume.let { listOf(it.editing, it.paused, it.rowOpen, it.saving) })
        assertNull(viewer.resume.panel)
        assertNull(viewer.resume.question)
        assertNull(viewer.resume.deleting)
    }

    @Test
    fun aCropperComesBackWithItsPageItsStartAndItsFrame() {
        val read = readBack(cropping)

        val cropper = read.own as MainOwnSaved.Cropper
        assertEquals(listOf(4, 9, 3), listOf(cropper.request.group, cropper.request.start.firstPage, cropper.request.start.quarterTurns))
        assertEquals(listOf(0f, 0.25f, 1f, 0.75f), cropper.request.start.frame.toList())
        assertEquals(listOf(0.1f, 0.2f, 0.8f, 0.9f), cropper.frame.toList())
        assertEquals(listOf(true, false, true), listOf(cropper.request.start.allPages, cropper.allPages, cropper.asking))
        assertSpot(cropper.spot)
        assertMain(read)
    }

    @Test
    fun aPlacerComesBackWithItsRequestAndTheMovedSignature() {
        val read = readBack(placing)

        val placer = read.own as MainOwnSaved.Placer
        val back = placer.request
        assertEquals(listOf(6, 1), listOf(back.group, back.dpiIndex))
        assertEquals("/files/Signatures/sign_label.png", back.path)
        assertEquals(
            listOf(210f, 297f, 50f, 20f, 160f, 277f, 10f, 11f),
            listOf(
                back.pageWidthMm, back.pageHeightMm, back.signatureWidthMm, back.signatureHeightMm, back.maxXMm, back.maxYMm, back.startXMm,
                back.startYMm
            )
        )
        assertEquals(listOf(true, false, true), listOf(back.scanEffect, back.grayscale, placer.asking))
        assertEquals(listOf(80.5f, 90.25f), listOf(placer.xMm, placer.yMm))
        assertSpot(placer.spot)
        assertMain(read)
    }

    @Test
    fun theWaitingFilesComeBackInTheirOrder() {
        val waiting = listOf(
            SharedFiles(listOf("content://mail/1"), "content://mail/1"),
            ChosenFile("content://documents/2"),
            SharedFiles(listOf("content://files/a", "content://files/b"), null),
            ChosenFile("content://documents/4")
        )

        val read = readBack(null, waiting)

        assertEquals(waiting, read.waiting)
        assertNull(read.own)
        assertMain(read)
    }

    @Test
    fun aMainScreenAloneWritesOnlyItsOwnKeys() {
        val saved = MainWindowSaved(main, null, emptyList())

        assertEquals(main.entries().map { it.key }, saved.entries().map { it.key })
        assertEquals(emptyList<IncomingFiles>(), readBack(null).waiting)
    }

    @Test
    fun noKeyIsWrittenTwice() {
        val waiting = listOf(SharedFiles(listOf("content://mail/1"), null), ChosenFile("content://documents/2"))
        for (own in listOf(editing, cropping, placing)) {
            val keys = MainWindowSaved(main, own, waiting + waiting).entries().map { it.key }

            assertEquals(keys.distinct(), keys)
        }
    }

    @Test
    fun anOwnScreenWithoutItsRequestIsNotRestored() {
        for (kind in listOf("viewer", "cropper", "placer", "unknown")) {
            assertNull(kind, MainWindowSaved.read(SavedValues(mapOf("own_screen" to MainSavedValue.Text(kind)))).own)
        }
    }

    private fun readBack(own: MainOwnSaved?, waiting: List<IncomingFiles> = emptyList()): MainWindowSaved =
        MainWindowSaved.read(SavedValues(MainWindowSaved(main, own, waiting).entries().associate { it.key to it.value }))

    private fun assertSpot(actual: ViewerSpot?) {
        val read = checkNotNull(actual)
        assertEquals(spot.page, read.page)
        assertEquals(spot.top, read.top, 0.0)
        assertEquals(spot.left, read.left, 0.0)
        assertEquals(spot.zoom, read.zoom, 0f)
    }

    private fun assertMain(read: MainWindowSaved) {
        val place = checkNotNull(read.main.spot)
        assertEquals(listOf(12, -240, 291), listOf(place.first, place.offset, place.rootScroll))
        assertEquals("/cache/output/Label.pdf", read.main.savePath)
    }

    private class SavedValues(private val values: Map<String, MainSavedValue>) : MainSavedReader {
        override fun has(key: String): Boolean = key in values

        override fun flag(key: String): Boolean = (values[key] as? MainSavedValue.Flag)?.value ?: false

        override fun whole(key: String, default: Int): Int = (values[key] as? MainSavedValue.Whole)?.value ?: default

        override fun fraction(key: String): Float = (values[key] as? MainSavedValue.Fraction)?.value ?: 0f

        override fun exact(key: String): Double = (values[key] as? MainSavedValue.Exact)?.value ?: 0.0

        override fun text(key: String): String? = (values[key] as? MainSavedValue.Text)?.value

        override fun texts(key: String): List<String>? = (values[key] as? MainSavedValue.Texts)?.value

        override fun bytes(key: String): ByteArray? = (values[key] as? MainSavedValue.Bytes)?.value

        override fun wholes(key: String): IntArray? = (values[key] as? MainSavedValue.Wholes)?.value

        override fun fractions(key: String): FloatArray? = (values[key] as? MainSavedValue.Fractions)?.value
    }
}
