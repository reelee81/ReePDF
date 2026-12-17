package hu.reelee81.reepdf.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MainFieldsTest {
    private val templates = FileNameTemplates("First_[YYYY]", "Second_[YYYY]")

    @Test
    fun typingKeepsTheExistingFilterDecisions() {
        assertTyped(MainField.ROWS, "1", 1, 1, "2", FieldEdit.Kept)
        assertTyped(MainField.ROWS, "10", 2, 2, "0", FieldEdit.Kept)
        assertTyped(MainField.ROWS, "100", 3, 3, "5", FieldEdit.Cut(0))
        assertTyped(MainField.ROWS, "10", 0, 1, "", FieldEdit.Refused)
        assertTyped(MainField.ROWS, "", 0, 0, "0", FieldEdit.Refused)
        assertTyped(MainField.ROWS, "1", 1, 1, "01", FieldEdit.Refused)
        assertTyped(MainField.ROWS, "1", 1, 1, "50", FieldEdit.Refused)
        assertTyped(MainField.ROWS, "", 0, 0, "abc", FieldEdit.Refused)
        assertTyped(MainField.ROWS, "", 0, 0, "1000", FieldEdit.Cut(3))
        assertTyped(MainField.ROWS, "", 0, 0, "1500", FieldEdit.Refused)
        assertTyped(MainField.ROWS, "5", 0, 1, "", FieldEdit.Kept)
        assertTyped(MainField.COLUMNS, "", 0, 0, "0", FieldEdit.Refused)
        assertTyped(MainField.COLUMNS, "9", 0, 1, "100", FieldEdit.Kept)
        assertTyped(MainField.MARGIN, "", 0, 0, "0", FieldEdit.Kept)
        assertTyped(MainField.MARGIN, "10", 2, 2, "1", FieldEdit.Refused)
        assertTyped(MainField.MARGIN, "", 0, 0, "101", FieldEdit.Refused)
        assertTyped(MainField.X, "", 0, 0, "999", FieldEdit.Kept)
        assertTyped(MainField.Y, "12", 2, 2, "34", FieldEdit.Cut(1))
        assertTyped(MainField.Y, "123", 0, 3, "9876", FieldEdit.Cut(3))
        assertTyped(MainField.NAME, "Label", 5, 5, "_[YYYY]_[MM]_[DD]", FieldEdit.Kept)
    }

    @Test
    fun aLineBreakNeverEntersTheFileName() {
        assertTyped(MainField.NAME, "Label", 5, 5, "\n", FieldEdit.Filtered(""))
        assertTyped(MainField.NAME, "", 0, 0, "Own\r\nLabel\n", FieldEdit.Filtered("OwnLabel"))
        assertTyped(MainField.NAME, "Label", 0, 5, "Sheet ő", FieldEdit.Kept)
        assertTyping(MainField.NAME, "Sheet", 5, 5, "\n_1", "Sheet_1", 7)
        assertTyping(MainField.NAME, "Label", 5, 5, "\r\n", "Label", 5)
        assertSet(MainField.NAME, "Own\nLabel_[YYYY]\r\n", "OwnLabel_[YYYY]")
    }

    @Test
    fun forbiddenCharactersAreRefusedAndReportedWhileTabsAndLineBreaksDropSilently() {
        assertTyped(MainField.NAME, "Label", 5, 5, "/", FieldEdit.Filtered("", "/"))
        assertTyped(MainField.NAME, "", 0, 0, "1\"2<3>4|5:6*7?8/9\\0", FieldEdit.Filtered("1234567890", "\"<>|:*?/\\"))
        assertTyped(MainField.NAME, "Label", 5, 5, "\t", FieldEdit.Filtered(""))
        assertTyped(MainField.NAME, "", 0, 0, "Own\tLabel", FieldEdit.Filtered("OwnLabel"))
        assertTyped(MainField.NAME, "", 0, 0, "Own${Char(1)}Label${Char(0x7F)}", FieldEdit.Filtered("OwnLabel", "${Char(1)}${Char(0x7F)}"))
        assertTyped(MainField.NAME, "", 0, 0, "Own/\nLabel", FieldEdit.Filtered("OwnLabel", "/"))
        assertTyped(MainField.NAME, "", 0, 0, " Own Label_[YYYY] ő.pdf. ", FieldEdit.Kept)
    }

    @Test
    fun aFileNameSetByCodeShowsForbiddenCharactersAsUnderscores() {
        assertSet(MainField.NAME, "Own/Label:Sheet\tBand", "Own_Label_Sheet_Band")
        assertSet(MainField.NAME, "Own?\nLabel", "Own_Label")
        assertSet(MainField.NAME, "Own${Char(1)}Label${Char(0x7F)}", "Own_Label_")
        assertSet(MainField.NAME, "CON", "CON")
    }

    @Test
    fun theLengthLimitNeverSplitsASurrogatePair() {
        assertTyped(MainField.X, "", 0, 0, "12😀", FieldEdit.Cut(2))
        assertTyped(MainField.X, "12", 2, 2, "😀", FieldEdit.Cut(0))
        assertTyped(MainField.X, "", 0, 0, "1😀2", FieldEdit.Filtered("1"))
    }

    @Test
    fun onlyDigitsEnterANumberFieldAfterTheLengthAndRangeRules() {
        assertTyped(MainField.X, "", 0, 0, "abc", FieldEdit.Filtered(""))
        assertTyped(MainField.X, "", 0, 0, "a1b", FieldEdit.Filtered("1"))
        assertTyped(MainField.X, "", 0, 0, "a1b2", FieldEdit.Filtered("1"))
        assertTyped(MainField.X, "12", 2, 2, "a3", FieldEdit.Filtered(""))
        assertTyped(MainField.Y, "1", 1, 1, "\n2", FieldEdit.Filtered("2"))
        assertTyped(MainField.Y, "12", 0, 2, "3 4", FieldEdit.Filtered("34"))
        assertTyped(MainField.ROWS, "", 0, 0, "a1b", FieldEdit.Refused)
        assertTyped(MainField.ROWS, "", 0, 0, "+5", FieldEdit.Filtered("5"))
        assertTyped(MainField.ROWS, "5", 0, 0, "+", FieldEdit.Filtered(""))
        assertTyped(MainField.MARGIN, "", 0, 0, "-0", FieldEdit.Filtered("0"))
        assertTyped(MainField.COLUMNS, "", 0, 0, "\u0661\u0662", FieldEdit.Filtered(""))
        assertTyping(MainField.X, "12", 1, 1, "a", "12", 1)
        assertTyping(MainField.Y, "", 0, 0, "0a7", "7", 1)
        assertTyping(MainField.Y, "245", 0, 3, " 1 ", "1", 1)
    }

    @Test
    fun valuesSetByCodeKeepTheirNonDigitsAsBefore() {
        assertSet(MainField.X, "a1", "a1")
        assertSet(MainField.ROWS, "+5", "+5")
    }

    @Test
    fun theFilterItselfStillAcceptsALeadingZero() {
        assertTyped(MainField.MARGIN, "0", 1, 1, "5", FieldEdit.Kept)
        assertTyped(MainField.MARGIN, "100", 0, 1, "", FieldEdit.Kept)
        assertTyped(MainField.ROWS, "5", 0, 0, "0", FieldEdit.Kept)
        assertTyped(MainField.X, "0", 1, 1, "7", FieldEdit.Kept)
        assertTyped(MainField.MARGIN, "", 0, 0, "05", FieldEdit.Kept)
    }

    @Test
    fun typingDropsALeadingZeroAndKeepsTheCursorAfterTheTypedDigit() {
        assertTyping(MainField.MARGIN, "0", 1, 1, "5", "5", 1)
        assertTyping(MainField.MARGIN, "100", 0, 1, "", "0", 0)
        assertTyping(MainField.MARGIN, "", 0, 0, "0", "0", 1)
        assertTyping(MainField.MARGIN, "0", 1, 1, "0", "0", 1)
        assertTyping(MainField.MARGIN, "50", 0, 0, "0", "50", 0)
        assertTyping(MainField.ROWS, "5", 0, 0, "0", "5", 0)
        assertTyping(MainField.COLUMNS, "12", 0, 0, "0", "12", 0)
        assertTyping(MainField.X, "12", 0, 0, "0", "12", 0)
        assertTyping(MainField.X, "0", 1, 1, "7", "7", 1)
        assertTyping(MainField.Y, "0", 1, 1, "0", "0", 1)
        assertTyping(MainField.Y, "105", 0, 1, "", "5", 0)
    }

    @Test
    fun typingWithoutALeadingZeroIsUnchanged() {
        assertTyping(MainField.ROWS, "10", 0, 1, "", "10", 1)
        assertTyping(MainField.ROWS, "", 0, 0, "0", "", 0)
        assertTyping(MainField.ROWS, "100", 3, 3, "5", "100", 3)
        assertTyping(MainField.ROWS, "1", 1, 1, "2", "12", 2)
        assertTyping(MainField.Y, "245", 3, 3, "1", "245", 3)
        assertTyping(MainField.MARGIN, "10", 1, 2, "", "1", 1)
        assertTyping(MainField.NAME, "0", 1, 1, "07", "007", 3)
    }

    @Test
    fun valuesSetByCodePassTheSameRulesAsAnEmptyField() {
        assertSet(MainField.ROWS, "1", "1")
        assertSet(MainField.ROWS, "100", "100")
        assertSet(MainField.ROWS, "0", "")
        assertSet(MainField.ROWS, "101", "")
        assertSet(MainField.ROWS, "150", "")
        assertSet(MainField.ROWS, "1000", "100")
        assertSet(MainField.ROWS, "", "")
        assertSet(MainField.ROWS, "abc", "")
        assertSet(MainField.COLUMNS, "0", "")
        assertSet(MainField.COLUMNS, "1000", "100")
        assertSet(MainField.MARGIN, "", "")
        assertSet(MainField.MARGIN, "0", "0")
        assertSet(MainField.MARGIN, "100", "100")
        assertSet(MainField.MARGIN, "101", "")
        assertSet(MainField.MARGIN, "1000", "100")
        assertSet(MainField.X, "", "")
        assertSet(MainField.X, "0", "0")
        assertSet(MainField.X, "1234", "123")
        assertSet(MainField.X, "155", "155")
        assertSet(MainField.Y, "999", "999")
        assertSet(MainField.NAME, "", "")
        assertSet(MainField.NAME, "Label_[YYYY]_[MM]_[DD]_[hh]", "Label_[YYYY]_[MM]_[DD]_[hh]")
    }

    @Test
    fun aLeadingZeroSetByCodeDrops() {
        assertSet(MainField.ROWS, "05", "5")
        assertSet(MainField.COLUMNS, "010", "10")
        assertSet(MainField.MARGIN, "00", "0")
        assertSet(MainField.MARGIN, "05", "5")
        assertSet(MainField.X, "007", "7")
        assertSet(MainField.X, "000", "0")
        assertSet(MainField.Y, "0050", "5")
        assertSet(MainField.NAME, "007", "007")
    }

    @Test
    fun onlyZerosBeforeADigitAreLeading() {
        assertZeros(MainField.MARGIN, "", 0)
        assertZeros(MainField.MARGIN, "0", 0)
        assertZeros(MainField.MARGIN, "00", 1)
        assertZeros(MainField.X, "000", 2)
        assertZeros(MainField.X, "007", 2)
        assertZeros(MainField.ROWS, "05", 1)
        assertZeros(MainField.ROWS, "100", 0)
        assertZeros(MainField.X, "0a", 0)
        assertZeros(MainField.NAME, "007", 0)
    }

    @Test
    fun theLayoutFieldsShowTheirRangeWhenEmptyOrOutOfRange() {
        listOf(MainField.ROWS, MainField.COLUMNS).forEach { field ->
            assertError(field, "", false, MainFieldError.RANGE_1_100)
            assertError(field, "0", false, MainFieldError.RANGE_1_100)
            assertError(field, "1", false, null)
            assertError(field, "100", true, null)
            assertError(field, "101", false, MainFieldError.RANGE_1_100)
            assertError(field, "abc", false, MainFieldError.RANGE_1_100)
        }
        assertError(MainField.MARGIN, "", false, MainFieldError.RANGE_0_100)
        assertError(MainField.MARGIN, "0", false, null)
        assertError(MainField.MARGIN, "100", true, null)
        assertError(MainField.MARGIN, "101", false, MainFieldError.RANGE_0_100)
    }

    @Test
    fun theSignaturePositionOnlyReportsAnEmptyFieldWithTheOrientationsLimit() {
        assertError(MainField.X, "", false, MainFieldError.RANGE_0_209)
        assertError(MainField.X, " ", true, MainFieldError.RANGE_0_296)
        assertError(MainField.Y, "", false, MainFieldError.RANGE_0_296)
        assertError(MainField.Y, "", true, MainFieldError.RANGE_0_209)
        assertError(MainField.X, "0", false, null)
        assertError(MainField.X, "999", false, null)
        assertError(MainField.Y, "abc", true, null)
    }

    @Test
    fun anEmptyFileNameShowsTheOptionalNote() {
        assertError(MainField.NAME, "", false, MainFieldError.NO_FILE_NAME)
        assertError(MainField.NAME, "  ", true, MainFieldError.NO_FILE_NAME)
        assertError(MainField.NAME, "Label", false, null)
    }

    @Test
    fun aReservedOrHiddenFileNameIsReportedAndAPdfEndingAloneCountsAsEmpty() {
        assertError(MainField.NAME, "CON", false, MainFieldError.RESERVED_NAME)
        assertError(MainField.NAME, "nul.txt", true, MainFieldError.RESERVED_NAME)
        assertError(MainField.NAME, " com¹ .pdf ", false, MainFieldError.RESERVED_NAME)
        assertError(MainField.NAME, "CONTRACT", false, null)
        assertError(MainField.NAME, "COM10", true, null)
        assertError(MainField.NAME, ".hidden", false, MainFieldError.HIDDEN_NAME)
        assertError(MainField.NAME, " .hidden.PDF", true, MainFieldError.HIDDEN_NAME)
        assertError(MainField.NAME, ".pdf", true, MainFieldError.NO_FILE_NAME)
        assertError(MainField.NAME, " .PDF ", false, MainFieldError.NO_FILE_NAME)
        assertError(MainField.NAME, "Label.", false, null)
    }

    @Test
    fun theHintNamesTheFirstTemplateOnlyForOneByOne() {
        assertHint("1", "1", templates.first)
        assertHint("2", "1", templates.second)
        assertHint("", "1", templates.first)
        assertHint("", "", templates.first)
        assertHint("1", "", templates.first)
        assertHint("1", "2", templates.second)
        assertHint(" 1 ", "1", templates.first)
        assertHint("0", "1", templates.second)
        assertHint("abc", "1", templates.second)
    }

    @Test
    fun theOutputUsesTheTypedNameElseTheTemplateOfTheLayout() {
        assertOutput("Label_[YYYY]", "2", "2", "Label_[YYYY]")
        assertOutput("  Label  ", "1", "1", "Label")
        assertOutput("", "1", "1", templates.first)
        assertOutput("  ", "", "", templates.first)
        assertOutput("", "2", "1", templates.second)
        assertOutput("", "1", "2", templates.second)
        assertOutput("", "0", "1", templates.first)
        assertOutput("", "abc", "1", templates.first)
    }

    @Test
    fun theOutputDropsOneTypedPdfEnding() {
        assertOutput("Invoice.pdf", "1", "1", "Invoice")
        assertOutput("Invoice.PDF.pdf", "2", "2", "Invoice.PDF")
        assertOutput(" Invoice .pdf ", "1", "1", "Invoice ")
        assertOutput(" .pdf ", "2", "1", templates.second)
        assertOutput("Invoice.", "1", "1", "Invoice.")
    }

    @Test
    fun theLayoutReadsTheFieldsWithTheirMinimumAsDefault() {
        assertLayout(
            "2", "3", "5", landscape = false, frame = true, ScaleMode.SCALE,
            NupConfig(2, 3, 5, isLandscape = false, drawFrame = true, scaleIndividually = true, fitIndividually = false)
        )
        assertLayout(
            "", "", "", landscape = true, frame = false, ScaleMode.OFF,
            NupConfig(1, 1, 0, isLandscape = true, drawFrame = false, scaleIndividually = false, fitIndividually = false)
        )
        assertLayout(
            " 4 ", "abc", " 7", landscape = false, frame = false, ScaleMode.FIT,
            NupConfig(4, 1, 7, isLandscape = false, drawFrame = false, scaleIndividually = true, fitIndividually = true)
        )
        assertLayout(
            "0", "150", "1000", landscape = false, frame = false, ScaleMode.OFF,
            NupConfig(1, 100, 1, isLandscape = false, drawFrame = false, scaleIndividually = false, fitIndividually = false)
        )
    }

    @Test
    fun theMarginIsCappedSoEveryCellKeepsOneMillimeter() {
        val config = MainFields.layout("100", "100", "100", landscape = true, frame = false, mode = ScaleMode.OFF)
        val cap = NupGeometry.maxMarginMm(100, 100, true)
        assertEquals(cap, config.marginMm)
        assertTrue(cap < 100)
    }

    @Test
    fun leavingALayoutFieldComparesTheTextWithEmptyAsItsMinimum() {
        assertLeave(MainField.ROWS, "2", "2", false)
        assertLeave(MainField.ROWS, "1", "2", true)
        assertLeave(MainField.ROWS, "", "1", false)
        assertLeave(MainField.ROWS, null, "1", false)
        assertLeave(MainField.COLUMNS, "1", "", false)
        assertLeave(MainField.COLUMNS, "2", "", true)
        assertLeave(MainField.MARGIN, "", "0", false)
        assertLeave(MainField.MARGIN, "0", null, false)
        assertLeave(MainField.MARGIN, "5", "", true)
        assertLeave(MainField.ROWS, "05", "5", true)
        assertLeave(MainField.X, "12", "12", false)
        assertLeave(MainField.X, "", null, true)
    }

    private fun assertTyped(field: MainField, text: String, start: Int, end: Int, inserted: String, expected: FieldEdit) {
        assertEquals("$field: $text [$start, $end) <- $inserted", expected, MainFields.typed(field, text, start, end, inserted))
    }

    private fun assertTyping(field: MainField, text: String, start: Int, end: Int, inserted: String, shown: String, cursor: Int) {
        val replacement = when (val edit = MainFields.typed(field, text, start, end, inserted)) {
            FieldEdit.Kept -> inserted
            is FieldEdit.Cut -> inserted.substring(0, edit.length)
            FieldEdit.Refused -> text.substring(start, end)
            is FieldEdit.Filtered -> edit.text
        }
        val typed = text.substring(0, start) + replacement + text.substring(end)
        val zeros = MainFields.leadingZeros(field, typed)
        val message = "$field: $text [$start, $end) <- $inserted"
        assertEquals(message, shown, typed.substring(zeros))
        assertEquals(message, cursor, maxOf(0, start + replacement.length - zeros))
    }

    private fun assertSet(field: MainField, value: String, expected: String) {
        assertEquals("$field: $value", expected, MainFields.set(field, value))
    }

    private fun assertZeros(field: MainField, text: String, expected: Int) {
        assertEquals("$field: $text", expected, MainFields.leadingZeros(field, text))
    }

    private fun assertError(field: MainField, text: String, landscape: Boolean, expected: MainFieldError?) {
        assertEquals("$field: $text, landscape $landscape", expected, MainFields.error(field, text, landscape))
    }

    private fun assertHint(rows: String, columns: String, expected: String) {
        assertEquals("$rows x $columns", expected, MainFields.fileNameHint(rows, columns, templates))
    }

    private fun assertOutput(name: String, rows: String, columns: String, expected: String) {
        assertEquals("$name, $rows x $columns", expected, MainFields.outputTemplate(name, rows, columns, templates))
    }

    private fun assertLayout(
        rows: String,
        columns: String,
        margin: String,
        landscape: Boolean,
        frame: Boolean,
        mode: ScaleMode,
        expected: NupConfig
    ) {
        assertEquals(expected, MainFields.layout(rows, columns, margin, landscape, frame, mode))
    }

    private fun assertLeave(field: MainField, entered: String?, left: String?, expected: Boolean) {
        assertEquals("$field: $entered -> $left", expected, MainFields.changedOnLeave(field, entered, left))
    }
}
