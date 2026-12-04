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
    fun arrowBackMatchesTheAppIcon() = assertMatchesApp("ic_arrow_back_24", ViewerIcons.ARROW_BACK_PATH, ViewerIcons.VIEWPORT)

    @Test
    fun editMatchesItsDesign() = assertMatchesDesign("ic_edit_24", ViewerIcons.EDIT_PATH, ViewerIcons.VIEWPORT)

    @Test
    fun visibilityOffMatchesItsDesign() = assertMatchesDesign("ic_visibility_off_24", ViewerIcons.VISIBILITY_OFF_PATH, ViewerIcons.VIEWPORT)

    @Test
    fun visibilityOnMatchesItsDesign() = assertMatchesDesign("ic_visibility_on_24", ViewerIcons.VISIBILITY_ON_PATH, ViewerIcons.VIEWPORT)

    @Test
    fun checkOnMatchesTheAppIcon() = assertMatchesApp("ic_check_on_24", ViewerIcons.CHECK_ON_PATH, ViewerIcons.VIEWPORT)

    @Test
    fun checkOffMatchesTheAppIcon() = assertMatchesApp("ic_check_off_24", ViewerIcons.CHECK_OFF_PATH, ViewerIcons.VIEWPORT)

    @Test
    fun addMatchesTheAppIcon() = assertMatchesApp("ic_add_24", ViewerIcons.ADD_PATH, ViewerIcons.VIEWPORT)

    @Test
    fun positionsMatchTheAppIcons() {
        assertEquals(11, ViewerIcons.POSITION_PATHS.size)
        ViewerIcons.POSITION_PATHS.forEachIndexed { mark, path ->
            assertMatchesApp("ic_position_%02d_24".format(mark), path, ViewerIcons.POSITION_VIEWPORT)
        }
    }

    @Test
    fun checkMatchesItsDesign() = assertMatchesDesign("ic_check_24", ViewerIcons.CHECK_PATH, ViewerIcons.STEP_VIEWPORT)

    @Test
    fun removeMatchesItsDesign() = assertMatchesDesign("ic_remove_24", ViewerIcons.REMOVE_PATH, ViewerIcons.SMALL_VIEWPORT)

    @Test
    fun radioOnMatchesItsDesign() = assertMatchesDesign("radio_button_checked_24", ViewerIcons.RADIO_ON_PATH, ViewerIcons.STEP_VIEWPORT)

    @Test
    fun radioOffMatchesItsDesign() = assertMatchesDesign("radio_button_unchecked_24", ViewerIcons.RADIO_OFF_PATH, ViewerIcons.STEP_VIEWPORT)

    @Test
    fun searchMatchesItsDesign() = assertMatchesDesign("ic_search_24", ViewerIcons.SEARCH_PATH, ViewerIcons.VIEWPORT)

    @Test
    fun previousMatchesItsDesign() = assertMatchesDesign("ic_previous_24", ViewerIcons.PREVIOUS_PATH, ViewerIcons.STEP_VIEWPORT)

    @Test
    fun nextMatchesItsDesign() = assertMatchesDesign("ic_next_24", ViewerIcons.NEXT_PATH, ViewerIcons.STEP_VIEWPORT)

    @Test
    fun saveMatchesItsDesign() = assertMatchesDesign("ic_save_24", ViewerIcons.SAVE_PATH, ViewerIcons.LARGE_VIEWPORT)

    @Test
    fun allPagesOffMatchesItsDesign() =
        assertMatchesDesign("ic_use_all_pages_off_24", ViewerIcons.ALL_PAGES_OFF_PATH, ViewerIcons.LARGE_VIEWPORT)

    @Test
    fun allPagesOnMatchesItsDesign() =
        assertMatchesDesign("ic_use_all_pages_on_24", ViewerIcons.ALL_PAGES_ON_PATH, ViewerIcons.LARGE_VIEWPORT)

    @Test
    fun restoreCropMatchesItsDesign() =
        assertMatchesDesign("ic_restore_cut_24", ViewerIcons.RESTORE_CROP_PATH, ViewerIcons.LARGE_VIEWPORT)

    @Test
    fun textEditMatchesItsDesign() =
        assertMatchesDesign("ic_text_edit_24", ViewerIcons.TEXT_EDIT_PATH, ViewerIcons.LARGE_VIEWPORT)

    @Test
    fun underlineMatchesItsDesign() =
        assertMatchesDesign("ic_underline_24", ViewerIcons.UNDERLINE_PATH, ViewerIcons.LARGE_VIEWPORT)

    @Test
    fun strikethroughMatchesItsDesign() =
        assertMatchesDesign("ic_strikethrough_24", ViewerIcons.STRIKETHROUGH_PATH, ViewerIcons.LARGE_VIEWPORT)

    @Test
    fun drawEditMatchesItsDesign() =
        assertMatchesDesign("ic_draw_edit_24", ViewerIcons.DRAW_EDIT_PATH, ViewerIcons.LARGE_VIEWPORT)

    @Test
    fun inkEditMatchesItsDesign() =
        assertMatchesDesign("ic_ink_edit_24", ViewerIcons.INK_EDIT_PATH, ViewerIcons.LARGE_VIEWPORT)

    @Test
    fun vectorSignMatchesItsDesign() =
        assertMatchesDesign("ic_vector_sign_24", ViewerIcons.VECTOR_SIGN_PATH, ViewerIcons.LARGE_VIEWPORT)

    @Test
    fun eraserEditMatchesItsDesign() =
        assertMatchesDesign("ic_eraser_edit_24", ViewerIcons.ERASER_EDIT_PATH, ViewerIcons.LARGE_VIEWPORT)

    @Test
    fun eraseOnePageMatchesItsDesign() =
        assertMatchesDesign("ic_erase_one_page_24", ViewerIcons.ERASE_ONE_PAGE_PATH, ViewerIcons.VIEWPORT)

    @Test
    fun eraseAllPagesMatchesItsDesign() =
        assertMatchesDesign("ic_erase_all_pages_24", ViewerIcons.ERASE_ALL_PAGES_PATH, ViewerIcons.VIEWPORT)

    @Test
    fun undoMatchesItsDesign() =
        assertMatchesDesign("ic_undo_24", ViewerIcons.UNDO_PATH, ViewerIcons.LARGE_VIEWPORT)

    @Test
    fun redoMatchesItsDesign() =
        assertMatchesDesign("ic_redo_24", ViewerIcons.REDO_PATH, ViewerIcons.LARGE_VIEWPORT)

    @Test
    fun everyPathParses() {
        val paths = listOf(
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
            ViewerIcons.RADIO_OFF_PATH
        ) + ViewerIcons.POSITION_PATHS
        for (path in paths) {
            assertTrue(addPathNodes(path).isNotEmpty())
        }
    }

    private fun assertMatchesApp(name: String, path: String, viewport: Float) =
        assertMatches(File("../app/src/main/res/drawable/$name.xml"), path, viewport)

    private fun assertMatchesDesign(name: String, path: String, viewport: Float) =
        assertMatches(File("src/androidHostTest/resources/icons/$name.xml"), path, viewport)

    private fun assertMatches(file: File, path: String, viewport: Float) {
        val vector = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(file)
            .documentElement
        val paths = vector.getElementsByTagName("path")
        assertEquals(
            listOf("24dp", "24dp", "${viewport.toInt()}", "${viewport.toInt()}", "1", path),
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
}
