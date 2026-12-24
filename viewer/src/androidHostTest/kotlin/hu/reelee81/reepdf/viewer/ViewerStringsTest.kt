package hu.reelee81.reepdf.viewer

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class ViewerStringsTest {
    @Test
    fun englishStringsMatchTheApp() = assertMatchesApp("values")

    @Test
    fun hungarianStringsMatchTheApp() = assertMatchesApp("values-hu")

    @Test
    fun viewerOnlyStringsAreTranslatedAndNotInTheApp() {
        for (folder in listOf("values", "values-hu")) {
            val viewer = viewerStrings(folder)
            val app = appStrings(folder)
            val present = if (folder == "values") VIEWER_ONLY else VIEWER_ONLY - UNTRANSLATED
            assertEquals(present, VIEWER_ONLY.filter { it in viewer }.toSet())
            assertEquals(emptySet<String>(), VIEWER_ONLY.filter { it in app }.toSet())
        }
    }

    @Test
    fun viewerPluralsAreTranslatedAndNotInTheApp() {
        for (folder in listOf("values", "values-hu")) {
            val viewer = entries(viewerFile(folder), "plurals")
            assertEquals(VIEWER_PLURALS, viewer.keys)
            assertEquals(emptySet<String>(), VIEWER_PLURALS.filter { it in entries(appFile(folder), "plurals") }.toSet())
        }
    }

    private fun assertMatchesApp(folder: String) {
        val viewer = viewerStrings(folder) - VIEWER_ONLY
        val app = appStrings(folder)
        assertTrue(viewer.isNotEmpty())
        assertEquals(viewer.keys.associateWith { app[it]?.let(::asComposeText) }, viewer)
    }

    private fun asComposeText(androidText: String): String =
        if (FORMAT_ARGUMENT.containsMatchIn(androidText)) androidText.replace("%%", "%") else androidText

    private fun viewerStrings(folder: String): Map<String, String> = entries(viewerFile(folder), "string")

    private fun appStrings(folder: String): Map<String, String> = entries(appFile(folder), "string")

    private fun viewerFile(folder: String) = File("src/commonMain/composeResources/$folder/strings.xml")

    private fun appFile(folder: String) = File("../app/src/main/res/$folder/strings.xml")

    private fun entries(file: File, tag: String): Map<String, String> {
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(file)
            .getElementsByTagName(tag)
        return (0 until nodes.length).associate { index ->
            val element = nodes.item(index) as Element
            element.getAttribute("name") to element.textContent
        }
    }

    private companion object {
        val FORMAT_ARGUMENT = Regex("""%\d+\$[ds]""")
        val VIEWER_ONLY = setOf(
            "cancel_text",
            "work_reading_file",
            "work_reading_signature_image",
            "work_saving_profile",
            "work_loading_profile",
            "work_saving_profile_settings",
            "work_loading_profile_settings",
            "crop_title",
            "selection_select_all",
            "selection_partial",
            "position_selected_pages",
            "rotate_left",
            "delete",
            "select",
            "position",
            "go_to_list_start",
            "go_to_list_end",
            "rotate_selected_pages_left",
            "delete_selected_pages",
            "page_size_cm_by_cm",
            "pdf_edits_restore_incomplete",
            "pdf_edits_save_interrupted",
            "shared_file_after_viewer",
            "shared_file_after_crop",
            "shared_file_after_signature_position",
            "edit_scroll",
            "edit_text_weight",
            "edit_signature_1",
            "edit_signature_2",
            "edit_signature_add",
            "edit_signature_edit",
            "edit_signature_delete",
            "edit_signature_empty",
            "edit_signature_1_delete_question",
            "edit_signature_2_delete_question",
            "clear_drawing",
            "decimal_separator",
            "signature_store_failed",
            "edit_pdf",
            "no_text",
            "yes_text",
            "back_to_main_screen",
            "no_pdf_edits_to_save",
            "pdf_edits_erase_failed",
            "fast_scroller_thumb",
            "page_indicator_single",
            "page_indicator_range",
            "page_render_failed",
            "viewer_search",
            "search_match_count",
            "search_no_match",
            "search_previous",
            "search_next",
            "selection_too_large",
            "page_description_text",
            "page_description",
            "viewer_save",
            "signature_position_question",
            "crop_all_pages",
            "crop_reset",
            "crop_question",
            "edit_color_picker",
            "edit_text",
            "edit_underline",
            "edit_strikethrough",
            "edit_underline_straight",
            "edit_underline_wavy",
            "edit_pen",
            "edit_highlighter",
            "edit_form_marks",
            "edit_form_x",
            "edit_form_check",
            "edit_form_dash",
            "edit_form_dot",
            "edit_form_square",
            "edit_vector_signature",
            "edit_eraser",
            "edit_erase_visible",
            "edit_erase_all",
            "edit_erase_all_question",
            "edit_undo",
            "edit_redo",
            "edit_line_width",
            "edit_question",
            "mark_color_black",
            "mark_color_white",
            "mark_color_red",
            "mark_color_dark_blue",
            "mark_color_dark_green",
            "mark_color_mustard",
            "mark_color_light_olive",
            "mark_color_brown",
            "mark_color_gray",
            "mark_color_blue",
            "mark_color_rose_red",
            "mark_color_green",
            "mark_color_yellow",
            "mark_color_pale_lime",
            "mark_color_light_brown",
            "mark_color_light_gray",
            "mark_color_purple",
            "mark_color_pink",
            "mark_color_mint",
            "mark_color_amber",
            "mark_color_steel_blue",
            "mark_color_brick_red",
            "mark_color_lavender",
            "mark_color_pale_pink",
            "mark_color_pale_green",
            "mark_color_peach",
            "mark_color_pale_blue",
            "mark_color_salmon",
            "mark_color_bright_green",
            "mark_color_orange",
            "mark_color_light_blue",
            "mark_color_light_green",
            "mark_color_lemon_yellow",
            "mark_color_coral",
            "mark_color_olive",
            "mark_color_crimson",
            "mark_color_slate_blue",
            "mark_color_dark_olive_green",
            "mark_color_tan",
            "signature_image_too_large",
            "max_coordinates_x_y_mm",
            "import_warnings_title",
            "import_warning_missing_content",
            "import_warning_earlier_revision",
            "exit_app_question",
            "exit_text",
            "close_text",
            "allow_text",
            "position_text",
            "add_text",
            "theme_light",
            "theme_dark",
            "theme_phone",
            "battery_optimization",
            "allow_notifications",
            "allow_notifications_turned_off",
            "save_settings_to_storage",
            "load_settings_from_storage",
            "about_app",
            "menu",
            "viewer_back",
            "battery_optimization_text",
            "allow_notifications_text",
            "about_readme",
            "about_privacy",
            "about_license",
            "about_third_party",
            "about_source",
            "about_contact",
            "position_top_left",
            "position_top_center",
            "position_top_right",
            "position_middle_left",
            "position_center",
            "position_middle_right",
            "position_bottom_left",
            "position_bottom_center",
            "position_bottom_right",
            "opt_year_yyyy",
            "opt_year_yy",
            "opt_month_mm",
            "opt_day_dd",
            "opt_hour_hh",
            "opt_minute_mm",
            "opt_second_ss",
            "enter_pdf_password",
            "password_again",
            "password_hint",
            "toggle_password_visibility",
            "wrong_password",
            "password_empty",
            "password_do_not_match",
            "password_unsupported",
            "signature_position",
            "position_on_page",
            "choose_text",
            "dpi_144",
            "dpi_300",
            "scan_effect",
            "print_page_grayscale",
            "add_signature_image",
            "delete_signature_image",
            "sign_text",
            "ok_text",
            "add_timestamp",
            "position_x",
            "position_y",
            "save_reeprofile1",
            "select_signature",
            "load_reeprofile1",
            "save_reeprofile2",
            "load_reeprofile2",
            "margin_xy_hint_text",
            "row_column_hint_text",
            "row",
            "column",
            "landscape",
            "print_page_scale",
            "print_page_scale_off",
            "print_page_scale_cell",
            "print_page_scale_content",
            "print_page_border",
            "margin",
            "empty_page",
            "select_file",
            "password_out_text",
            "file_type_text",
            "print",
            "save_pdf_file",
            "share",
            "enter_value_1_100",
            "enter_value_0_209",
            "enter_value_0_296",
            "file_name_optional",
            "file_name_reserved",
            "file_name_hidden",
            "file_name_refused",
            "file_name_refused_control"
        )
        val UNTRANSLATED = setOf("position_x", "position_y")
        val VIEWER_PLURALS = setOf("import_warning_skipped_pages")
    }
}
