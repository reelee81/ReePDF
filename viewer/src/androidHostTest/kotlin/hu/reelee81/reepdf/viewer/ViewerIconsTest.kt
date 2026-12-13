package hu.reelee81.reepdf.viewer

import androidx.compose.ui.graphics.vector.addPathNodes
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class ViewerIconsTest {
    @Test
    fun arrowBackMatchesItsDesign() = assertMatchesDesign("ic_arrow_back_24", ViewerIcons.ARROW_BACK_PATH)

    @Test
    fun editMatchesItsDesign() = assertMatchesDesign("ic_edit_24", ViewerIcons.EDIT_PATH)

    @Test
    fun visibilityOffMatchesItsDesign() = assertMatchesDesign("ic_visibility_off_24", ViewerIcons.VISIBILITY_OFF_PATH)

    @Test
    fun visibilityOnMatchesItsDesign() = assertMatchesDesign("ic_visibility_on_24", ViewerIcons.VISIBILITY_ON_PATH)

    @Test
    fun checkOnMatchesItsDesign() = assertMatchesDesign("ic_check_on_24", ViewerIcons.CHECK_ON_PATH)

    @Test
    fun theCheckedBoxIsDrawnFromItsFrameAndItsMark() {
        assertEquals(ViewerIcons.CHECK_ON_PATH, ViewerIcons.CHECK_BOX_PATH + ViewerIcons.CHECK_MARK_PATH)
        for (part in listOf(ViewerIcons.CHECK_BOX_PATH, ViewerIcons.CHECK_MARK_PATH)) {
            assertEquals(1, part.count { it == 'M' })
            assertTrue(part.startsWith('M') && part.endsWith('Z'))
        }
    }

    @Test
    fun checkOffMatchesItsDesign() = assertMatchesDesign("ic_check_off_24", ViewerIcons.CHECK_OFF_PATH)

    @Test
    fun addMatchesItsDesign() = assertMatchesDesign("ic_add_24", ViewerIcons.ADD_PATH)

    @Test
    fun positionsMatchTheirDesigns() {
        assertEquals(11, ViewerIcons.POSITION_PATHS.size)
        ViewerIcons.POSITION_PATHS.forEachIndexed { mark, path ->
            assertMatchesDesign("ic_position_%02d_24".format(mark), path)
        }
    }

    @Test
    fun rotateLeftMatchesItsDesign() = assertMatchesDesign("ic_rotate_left_24", ViewerIcons.ROTATE_LEFT_PATH)

    @Test
    fun closeMatchesItsDesign() = assertMatchesDesign("ic_close_24", ViewerIcons.CLOSE_PATH)

    @Test
    fun cropMatchesItsDesign() = assertMatchesDesign("ic_crop_24", ViewerIcons.CROP_PATH)

    @Test
    fun listStartMatchesItsDesign() = assertMatchesDesign("ic_start_24", ViewerIcons.LIST_START_PATH)

    @Test
    fun listEndMatchesItsDesign() = assertMatchesDesign("ic_end_24", ViewerIcons.LIST_END_PATH)

    @Test
    fun deleteMatchesItsDesign() = assertMatchesDesign("ic_delete_24", ViewerIcons.DELETE_PATH)

    @Test
    fun scrollButtonMatchesItsDesign() =
        assertMatches(
            File("src/androidHostTest/resources/icons/ic_scroll_button_24.xml"),
            ViewerIcons.SCROLL_BUTTON_PATH,
            listOf("16dp", "24dp", "${ViewerIcons.SCROLL_BUTTON_WIDTH.toInt()}", "${ViewerIcons.VIEWPORT.toInt()}")
        )

    @Test
    fun checkMatchesItsDesign() = assertMatchesDesign("ic_check_24", ViewerIcons.CHECK_PATH)

    @Test
    fun removeMatchesItsDesign() = assertMatchesDesign("ic_remove_24", ViewerIcons.REMOVE_PATH)

    @Test
    fun radioOnMatchesItsDesign() = assertMatchesDesign("radio_button_checked_24", ViewerIcons.RADIO_ON_PATH)

    @Test
    fun radioOffMatchesItsDesign() = assertMatchesDesign("radio_button_unchecked_24", ViewerIcons.RADIO_OFF_PATH)

    @Test
    fun searchMatchesItsDesign() = assertMatchesDesign("ic_search_24", ViewerIcons.SEARCH_PATH)

    @Test
    fun previousMatchesItsDesign() = assertMatchesDesign("ic_previous_24", ViewerIcons.PREVIOUS_PATH)

    @Test
    fun nextMatchesItsDesign() = assertMatchesDesign("ic_next_24", ViewerIcons.NEXT_PATH)

    @Test
    fun saveMatchesItsDesign() = assertMatchesDesign("ic_save_24", ViewerIcons.SAVE_PATH)

    @Test
    fun allPagesOffMatchesItsDesign() =
        assertMatchesDesign("ic_use_all_pages_off_24", ViewerIcons.ALL_PAGES_OFF_PATH)

    @Test
    fun allPagesOnMatchesItsDesign() =
        assertMatchesDesign("ic_use_all_pages_on_24", ViewerIcons.ALL_PAGES_ON_PATH)

    @Test
    fun restoreCropMatchesItsDesign() =
        assertMatchesDesign("ic_restore_cut_24", ViewerIcons.RESTORE_CROP_PATH)

    @Test
    fun textEditMatchesItsDesign() =
        assertMatchesDesign("ic_text_edit_24", ViewerIcons.TEXT_EDIT_PATH)

    @Test
    fun underlineMatchesItsDesign() =
        assertMatchesDesign("ic_underline_24", ViewerIcons.UNDERLINE_PATH)

    @Test
    fun strikethroughMatchesItsDesign() =
        assertMatchesDesign("ic_strikethrough_24", ViewerIcons.STRIKETHROUGH_PATH)

    @Test
    fun drawEditMatchesItsDesign() =
        assertMatchesDesign("ic_draw_edit_24", ViewerIcons.DRAW_EDIT_PATH)

    @Test
    fun inkEditMatchesItsDesign() =
        assertMatchesDesign("ic_ink_edit_24", ViewerIcons.INK_EDIT_PATH)

    @Test
    fun vectorSignMatchesItsDesign() =
        assertMatchesDesign("ic_vector_sign_24", ViewerIcons.VECTOR_SIGN_PATH)

    @Test
    fun eraserEditMatchesItsDesign() =
        assertMatchesDesign("ic_eraser_edit_24", ViewerIcons.ERASER_EDIT_PATH)

    @Test
    fun eraseOnePageMatchesItsDesign() =
        assertMatchesDesign("ic_erase_one_page_24", ViewerIcons.ERASE_ONE_PAGE_PATH)

    @Test
    fun eraseAllPagesMatchesItsDesign() =
        assertMatchesDesign("ic_erase_all_pages_24", ViewerIcons.ERASE_ALL_PAGES_PATH)

    @Test
    fun undoMatchesItsDesign() =
        assertMatchesDesign("ic_undo_24", ViewerIcons.UNDO_PATH)

    @Test
    fun redoMatchesItsDesign() =
        assertMatchesDesign("ic_redo_24", ViewerIcons.REDO_PATH)

    @Test
    fun popupAddMatchesItsDesign() = assertMatchesDesign("ic_popup_add_24", ViewerIcons.POPUP_ADD_PATH)

    @Test
    fun popupDeleteMatchesItsDesign() = assertMatchesDesign("ic_popup_delete_24", ViewerIcons.POPUP_DELETE_PATH)

    @Test
    fun popupCancelMatchesItsDesign() = assertMatchesDesign("ic_popup_cancel_24", ViewerIcons.POPUP_CANCEL_PATH)

    @Test
    fun popupOkMatchesItsDesign() = assertMatchesDesign("ic_popup_ok_24", ViewerIcons.POPUP_OK_PATH)

    @Test
    fun popupBackMatchesItsDesign() = assertMatchesDesign("ic_popup_back_24", ViewerIcons.POPUP_BACK_PATH)

    @Test
    fun errorMatchesItsDesign() = assertMatchesDesign("ic_error_24", ViewerIcons.ERROR_PATH)

    @Test
    fun profileButtonsMatchTheirDesigns() {
        assertMatchesWideDesign("ic_profile_1_save_56x24", ViewerIcons.PROFILE_1_SAVE_PATH, ViewerIcons.PROFILE_WIDTH)
        assertMatchesWideDesign("ic_profile_1_load_56x24", ViewerIcons.PROFILE_1_LOAD_PATH, ViewerIcons.PROFILE_WIDTH)
        assertMatchesWideDesign("ic_profile_2_save_56x24", ViewerIcons.PROFILE_2_SAVE_PATH, ViewerIcons.PROFILE_WIDTH)
        assertMatchesWideDesign("ic_profile_2_load_56x24", ViewerIcons.PROFILE_2_LOAD_PATH, ViewerIcons.PROFILE_WIDTH)
    }

    @Test
    fun signatureSealMatchesItsDesign() =
        assertMatchesWideDesign("ic_signature_seal_48x24", ViewerIcons.SIGNATURE_SEAL_PATH, ViewerIcons.SIGNATURE_SEAL_WIDTH)

    @Test
    fun addEmptyPageMatchesItsDesign() =
        assertMatchesWideDesign("ic_add_empty_page_48x24", ViewerIcons.ADD_EMPTY_PAGE_PATH, ViewerIcons.ADD_EMPTY_PAGE_WIDTH)

    @Test
    fun addPdfImageMatchesItsDesign() =
        assertMatchesWideDesign("ic_add_pdf_image_64x24", ViewerIcons.ADD_PDF_IMAGE_PATH, ViewerIcons.ADD_PDF_IMAGE_WIDTH)

    @Test
    fun rowMatchesItsDesign() = assertMatchesDesign("ic_row_24", ViewerIcons.ROW_PATH)

    @Test
    fun columnMatchesItsDesign() = assertMatchesDesign("ic_column_24", ViewerIcons.COLUMN_PATH)

    @Test
    fun marginMatchesItsDesign() = assertMatchesDesign("ic_margin_24", ViewerIcons.MARGIN_PATH)

    @Test
    fun landscapeMatchesItsDesign() = assertMatchesDesign("ic_landscape_24", ViewerIcons.LANDSCAPE_PATH)

    @Test
    fun frameMatchesItsDesign() = assertMatchesDesign("ic_frame", ViewerIcons.FRAME_PATH)

    @Test
    fun scaleMatchesItsDesign() = assertMatchesDesign("ic_scale_24", ViewerIcons.SCALE_PATH)

    @Test
    fun passwordMatchesItsDesign() = assertMatchesDesign("ic_password_24", ViewerIcons.PASSWORD_PATH)

    @Test
    fun printMatchesItsDesign() = assertMatchesDesign("ic_print_24", ViewerIcons.PRINT_PATH)

    @Test
    fun downloadMatchesItsDesign() = assertMatchesDesign("ic_download_24", ViewerIcons.DOWNLOAD_PATH)

    @Test
    fun shareMatchesItsDesign() = assertMatchesDesign("ic_share_24", ViewerIcons.SHARE_PATH)

    @Test
    fun menuMatchesItsDesign() = assertMatchesDesign("ic_menu_screen_24", ViewerIcons.MENU_PATH)

    @Test
    fun exclamationMatchesItsDesign() = assertMatchesDesign("ic_exclamation_24", ViewerIcons.EXCLAMATION_PATH)

    @Test
    fun everyPathParses() {
        for (path in paths) {
            assertTrue(addPathNodes(path).isNotEmpty())
        }
    }

    @Test
    fun everyIconPathIsAbsolute() {
        val design = drawnPaths(File("src/androidHostTest/resources/icons"))
        val app = drawnPaths(File("../app/src/main/res/drawable"))
        val absolute = setOf('M', 'L', 'H', 'V', 'C', 'Q', 'A', 'Z')
        assertTrue(design.isNotEmpty() && app.isNotEmpty())
        for (path in paths + design + app) {
            assertTrue(path, path.none { it.isLetter() && it !in absolute })
        }
    }

    private val paths = listOf(
        ViewerIcons.ARROW_BACK_PATH,
        ViewerIcons.EDIT_PATH,
        ViewerIcons.FAST_SCROLL_PATH,
        ViewerIcons.SEARCH_PATH,
        ViewerIcons.PREVIOUS_PATH,
        ViewerIcons.NEXT_PATH,
        ViewerIcons.SAVE_PATH,
        ViewerIcons.ALL_PAGES_OFF_PATH,
        ViewerIcons.ALL_PAGES_ON_PATH,
        ViewerIcons.RESTORE_CROP_PATH,
        ViewerIcons.TEXT_EDIT_PATH,
        ViewerIcons.UNDERLINE_PATH,
        ViewerIcons.STRIKETHROUGH_PATH,
        ViewerIcons.DRAW_EDIT_PATH,
        ViewerIcons.INK_EDIT_PATH,
        ViewerIcons.VECTOR_SIGN_PATH,
        ViewerIcons.ERASER_EDIT_PATH,
        ViewerIcons.ERASE_ONE_PAGE_PATH,
        ViewerIcons.ERASE_ALL_PAGES_PATH,
        ViewerIcons.VISIBILITY_OFF_PATH,
        ViewerIcons.VISIBILITY_ON_PATH,
        ViewerIcons.UNDO_PATH,
        ViewerIcons.REDO_PATH,
        ViewerIcons.CHECK_ON_PATH,
        ViewerIcons.CHECK_OFF_PATH,
        ViewerIcons.ADD_PATH,
        ViewerIcons.CHECK_PATH,
        ViewerIcons.REMOVE_PATH,
        ViewerIcons.RADIO_ON_PATH,
        ViewerIcons.RADIO_OFF_PATH,
        ViewerIcons.POPUP_ADD_PATH,
        ViewerIcons.POPUP_DELETE_PATH,
        ViewerIcons.POPUP_CANCEL_PATH,
        ViewerIcons.POPUP_OK_PATH,
        ViewerIcons.POPUP_BACK_PATH,
        ViewerIcons.ERROR_PATH,
        ViewerIcons.ROTATE_LEFT_PATH,
        ViewerIcons.CLOSE_PATH,
        ViewerIcons.CROP_PATH,
        ViewerIcons.LIST_START_PATH,
        ViewerIcons.LIST_END_PATH,
        ViewerIcons.DELETE_PATH,
        ViewerIcons.SCROLL_BUTTON_PATH,
        ViewerIcons.PROFILE_1_SAVE_PATH,
        ViewerIcons.PROFILE_1_LOAD_PATH,
        ViewerIcons.PROFILE_2_SAVE_PATH,
        ViewerIcons.PROFILE_2_LOAD_PATH,
        ViewerIcons.SIGNATURE_SEAL_PATH,
        ViewerIcons.ROW_PATH,
        ViewerIcons.COLUMN_PATH,
        ViewerIcons.MARGIN_PATH,
        ViewerIcons.LANDSCAPE_PATH,
        ViewerIcons.FRAME_PATH,
        ViewerIcons.SCALE_PATH,
        ViewerIcons.ADD_EMPTY_PAGE_PATH,
        ViewerIcons.ADD_PDF_IMAGE_PATH,
        ViewerIcons.PASSWORD_PATH,
        ViewerIcons.PRINT_PATH,
        ViewerIcons.DOWNLOAD_PATH,
        ViewerIcons.SHARE_PATH,
        ViewerIcons.MENU_PATH,
        ViewerIcons.EXCLAMATION_PATH
    ) + ViewerIcons.POSITION_PATHS

    private fun drawnPaths(folder: File): List<String> =
        folder.listFiles { file -> file.extension == "xml" }.orEmpty().flatMap { file ->
            val elements = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(file)
                .getElementsByTagName("path")
            (0 until elements.length).map { (elements.item(it) as Element).getAttribute("android:pathData") }
        }

    private fun assertMatchesWideDesign(name: String, path: String, width: Int) =
        assertMatches(
            File("src/androidHostTest/resources/icons/$name.xml"),
            path,
            listOf("${width}dp", "24dp", "${(ViewerIcons.VIEWPORT * width / 24).toInt()}", "${ViewerIcons.VIEWPORT.toInt()}")
        )

    private fun assertMatchesDesign(name: String, path: String) =
        assertMatches(File("src/androidHostTest/resources/icons/$name.xml"), path)

    private fun assertMatches(file: File, path: String, frame: List<String> = SQUARE_FRAME) {
        val vector = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(file)
            .documentElement
        val paths = vector.getElementsByTagName("path")
        assertEquals(
            frame + listOf("1", path),
            listOf(
                vector.getAttribute("android:width"),
                vector.getAttribute("android:height"),
                vector.getAttribute("android:viewportWidth"),
                vector.getAttribute("android:viewportHeight"),
                paths.length.toString(),
                (paths.item(0) as Element).getAttribute("android:pathData")
            )
        )
    }

    private companion object {
        val SQUARE_FRAME = listOf("24dp", "24dp", "${ViewerIcons.VIEWPORT.toInt()}", "${ViewerIcons.VIEWPORT.toInt()}")
    }
}
