package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.ChosenFile
import hu.reelee81.reepdf.core.ChosenSettings
import hu.reelee81.reepdf.core.ChosenSignature
import hu.reelee81.reepdf.core.CropperStart
import hu.reelee81.reepdf.core.IncomingFiles
import hu.reelee81.reepdf.core.MainSavedEntry
import hu.reelee81.reepdf.core.MainSavedReader
import hu.reelee81.reepdf.core.MainSavedValue
import hu.reelee81.reepdf.core.MainScreenSaved
import hu.reelee81.reepdf.core.SharedFiles

sealed interface MainOwnSaved {
    class Viewer(val request: MainViewerRequest, val edited: Boolean, val resume: ViewerResume) : MainOwnSaved

    class Cropper(val request: MainCropperRequest, val frame: FloatArray, val allPages: Boolean, val asking: Boolean, val spot: ViewerSpot?) :
        MainOwnSaved

    class Placer(val request: MainPlacerRequest, val xMm: Float, val yMm: Float, val asking: Boolean, val spot: ViewerSpot?) : MainOwnSaved
}

class MainWindowSaved(val main: MainScreenSaved, val own: MainOwnSaved?, val waiting: List<IncomingFiles>) {
    fun entries(): List<MainSavedEntry> = main.entries() + ownEntries() + waiting.mapIndexed { index, files ->
        when (files) {
            is SharedFiles -> MainSavedEntry(SHARED + index, MainSavedValue.Texts(listOf(files.single.orEmpty()) + files.addresses))
            is ChosenFile -> MainSavedEntry(CHOSEN + index, MainSavedValue.Text(files.address))
            is ChosenSignature -> MainSavedEntry(SIGNATURE + index, MainSavedValue.Text(files.address))
            is ChosenSettings -> MainSavedEntry((if (files.saves) SETTINGS_SAVE else SETTINGS_LOAD) + index, MainSavedValue.Text(files.address))
        }
    }

    private fun ownEntries(): List<MainSavedEntry> = buildList {
        when (own) {
            null -> Unit
            is MainOwnSaved.Viewer -> {
                text(SCREEN, VIEWER)
                text(PATH, own.request.path)
                text(TITLE, own.request.title)
                whole(PAGE, own.request.page)
                flag(EDITED, own.edited)
                spot(own.resume.spot)
                flag(EDITING, own.resume.editing)
                flag(PAUSED, own.resume.paused)
                own.resume.panel?.let { text(PANEL, it.name) }
                flag(ROW_OPEN, own.resume.rowOpen)
                own.resume.question?.let { text(QUESTION, it.name) }
                own.resume.deleting?.let { whole(DELETING, it) }
                flag(SAVING, own.resume.saving)
            }
            is MainOwnSaved.Cropper -> {
                val start = own.request.start
                text(SCREEN, CROPPER)
                whole(GROUP, own.request.group)
                whole(PAGE, start.firstPage)
                whole(TURNS, start.quarterTurns)
                fractions(START_FRAME, start.frame)
                flag(START_ALL_PAGES, start.allPages)
                fractions(FRAME, own.frame)
                flag(ALL_PAGES, own.allPages)
                flag(ASKING, own.asking)
                spot(own.spot)
            }
            is MainOwnSaved.Placer -> {
                val request = own.request
                text(SCREEN, PLACER)
                whole(GROUP, request.group)
                text(PATH, request.path)
                fractions(SIZES, request.sizes())
                whole(DPI, request.dpiIndex)
                flag(SCAN_EFFECT, request.scanEffect)
                flag(GRAYSCALE, request.grayscale)
                fractions(PLACE, floatArrayOf(own.xMm, own.yMm))
                flag(ASKING, own.asking)
                spot(own.spot)
            }
        }
    }

    companion object {
        private const val SCREEN = "own_screen"
        private const val VIEWER = "viewer"
        private const val CROPPER = "cropper"
        private const val PLACER = "placer"
        private const val PATH = "own_path"
        private const val TITLE = "own_title"
        private const val PAGE = "own_page"
        private const val EDITED = "own_edited"
        private const val EDITING = "own_editing"
        private const val PAUSED = "own_edit_paused"
        private const val PANEL = "own_edit_panel"
        private const val ROW_OPEN = "own_edit_row_open"
        private const val QUESTION = "own_edit_question"
        private const val DELETING = "own_edit_deleting"
        private const val SAVING = "own_edit_saving"
        private const val GROUP = "own_group"
        private const val TURNS = "own_turns"
        private const val START_FRAME = "own_start_frame"
        private const val START_ALL_PAGES = "own_start_all_pages"
        private const val FRAME = "own_frame"
        private const val ALL_PAGES = "own_all_pages"
        private const val SIZES = "own_sizes"
        private const val DPI = "own_dpi"
        private const val SCAN_EFFECT = "own_scan_effect"
        private const val GRAYSCALE = "own_grayscale"
        private const val PLACE = "own_place"
        private const val ASKING = "own_asking"
        private const val SPOT_PAGE = "own_spot_page"
        private const val SPOT_TOP = "own_spot_top"
        private const val SPOT_LEFT = "own_spot_left"
        private const val SPOT_ZOOM = "own_spot_zoom"
        private const val SHARED = "waiting_shared_"
        private const val CHOSEN = "waiting_chosen_"
        private const val SIGNATURE = "waiting_signature_"
        private const val SETTINGS_SAVE = "waiting_settings_save_"
        private const val SETTINGS_LOAD = "waiting_settings_load_"
        private const val FRAME_VALUES = 4
        private const val PLACE_VALUES = 2
        private const val SIZE_VALUES = 8

        fun read(reader: MainSavedReader): MainWindowSaved = MainWindowSaved(
            MainScreenSaved.read(reader),
            when (reader.text(SCREEN)) {
                VIEWER -> viewer(reader)
                CROPPER -> cropper(reader)
                PLACER -> placer(reader)
                else -> null
            },
            waiting(reader)
        )

        private fun viewer(reader: MainSavedReader): MainOwnSaved.Viewer? {
            val path = reader.text(PATH) ?: return null
            val panel = reader.text(PANEL)
            val question = reader.text(QUESTION)
            return MainOwnSaved.Viewer(
                MainViewerRequest(path, reader.text(TITLE).orEmpty(), reader.whole(PAGE, 0)),
                reader.flag(EDITED),
                ViewerResume(
                    spot = spot(reader),
                    editing = reader.flag(EDITING),
                    paused = reader.flag(PAUSED),
                    panel = ViewerEditPanel.entries.firstOrNull { it.name == panel },
                    rowOpen = reader.flag(ROW_OPEN),
                    question = ViewerEditQuestion.entries.firstOrNull { it.name == question },
                    deleting = if (reader.has(DELETING)) reader.whole(DELETING, 0) else null,
                    saving = reader.flag(SAVING)
                )
            )
        }

        private fun cropper(reader: MainSavedReader): MainOwnSaved.Cropper? {
            val start = reader.values(START_FRAME, FRAME_VALUES) ?: return null
            return MainOwnSaved.Cropper(
                MainCropperRequest(
                    reader.whole(GROUP, 0),
                    CropperStart(reader.whole(PAGE, 0), reader.whole(TURNS, 0), start, reader.flag(START_ALL_PAGES))
                ),
                reader.values(FRAME, FRAME_VALUES) ?: start,
                reader.flag(ALL_PAGES),
                reader.flag(ASKING),
                spot(reader)
            )
        }

        private fun placer(reader: MainSavedReader): MainOwnSaved.Placer? {
            val path = reader.text(PATH) ?: return null
            val sizes = reader.values(SIZES, SIZE_VALUES) ?: return null
            val place = reader.values(PLACE, PLACE_VALUES) ?: return null
            return MainOwnSaved.Placer(
                MainPlacerRequest(
                    group = reader.whole(GROUP, 0),
                    path = path,
                    pageWidthMm = sizes[0],
                    pageHeightMm = sizes[1],
                    signatureWidthMm = sizes[2],
                    signatureHeightMm = sizes[3],
                    maxXMm = sizes[4],
                    maxYMm = sizes[5],
                    startXMm = sizes[6],
                    startYMm = sizes[7],
                    dpiIndex = reader.whole(DPI, 0),
                    scanEffect = reader.flag(SCAN_EFFECT),
                    grayscale = reader.flag(GRAYSCALE)
                ),
                place[0],
                place[1],
                reader.flag(ASKING),
                spot(reader)
            )
        }

        private fun spot(reader: MainSavedReader): ViewerSpot? {
            if (!reader.has(SPOT_PAGE)) return null
            return ViewerSpot(reader.whole(SPOT_PAGE, 0), reader.exact(SPOT_TOP), reader.exact(SPOT_LEFT), reader.fraction(SPOT_ZOOM))
        }

        private fun waiting(reader: MainSavedReader): List<IncomingFiles> = buildList {
            while (true) add(waiting(reader, size) ?: break)
        }

        private fun waiting(reader: MainSavedReader, index: Int): IncomingFiles? =
            reader.texts(SHARED + index)?.let { texts -> SharedFiles(texts.drop(1), texts.first().ifEmpty { null }) }
                ?: reader.text(CHOSEN + index)?.let(::ChosenFile)
                ?: reader.text(SIGNATURE + index)?.let { ChosenSignature(it, again = true) }
                ?: reader.text(SETTINGS_SAVE + index)?.let { ChosenSettings(it, saves = true) }
                ?: reader.text(SETTINGS_LOAD + index)?.let { ChosenSettings(it, saves = false) }

        private fun MainSavedReader.values(key: String, count: Int): FloatArray? = fractions(key)?.takeIf { it.size == count }

        private fun MainPlacerRequest.sizes(): FloatArray =
            floatArrayOf(pageWidthMm, pageHeightMm, signatureWidthMm, signatureHeightMm, maxXMm, maxYMm, startXMm, startYMm)

        private fun MutableList<MainSavedEntry>.spot(spot: ViewerSpot?) {
            if (spot == null) return
            whole(SPOT_PAGE, spot.page)
            add(MainSavedEntry(SPOT_TOP, MainSavedValue.Exact(spot.top)))
            add(MainSavedEntry(SPOT_LEFT, MainSavedValue.Exact(spot.left)))
            add(MainSavedEntry(SPOT_ZOOM, MainSavedValue.Fraction(spot.zoom)))
        }

        private fun MutableList<MainSavedEntry>.text(key: String, value: String) {
            add(MainSavedEntry(key, MainSavedValue.Text(value)))
        }

        private fun MutableList<MainSavedEntry>.whole(key: String, value: Int) {
            add(MainSavedEntry(key, MainSavedValue.Whole(value)))
        }

        private fun MutableList<MainSavedEntry>.flag(key: String, value: Boolean) {
            add(MainSavedEntry(key, MainSavedValue.Flag(value)))
        }

        private fun MutableList<MainSavedEntry>.fractions(key: String, value: FloatArray) {
            add(MainSavedEntry(key, MainSavedValue.Fractions(value)))
        }
    }
}
