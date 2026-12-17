package hu.reelee81.reepdf.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileNameRulesTest {
    @Test
    fun theWindowsCharactersTheControlCharactersAndDeleteAreForbidden() {
        for (char in listOf('"', '<', '>', '|', ':', '*', '?', '/', '\\', Char(0), '\t', '\n', '\r', Char(0x1F), Char(0x7F))) {
            assertTrue("${char.code}", FileNameRules.forbidden(char))
        }
        for (char in listOf(' ', '.', '_', '-', '[', ']', '\'', 'a', 'Z', '0', 'ő', '¹', Char(0x80), Char(0xA0))) {
            assertFalse("${char.code}", FileNameRules.forbidden(char))
        }
    }

    @Test
    fun theValidNameLeavesOutTheOuterSpacesAndOnePdfEnding() {
        assertValid("Label", "  Label  ")
        assertValid("Invoice", "Invoice.pdf")
        assertValid("Invoice", " Invoice.PDF ")
        assertValid("Invoice.pdf", "Invoice.pdf.pdf")
        assertValid("Invoice ", "Invoice .pdf")
        assertValid("", " .pdf ")
        assertValid("Invoice.", "Invoice.")
        assertValid("Invoice.pdf_2", "Invoice.pdf_2")
        assertValid("", "")
    }

    @Test
    fun aDeviceNameIsReservedBeforeTheFirstDotWithoutTrailingSpacesInAnyCase() {
        for (name in listOf("CON", "prn", "Aux", "nul", "COM1", "com9", "LPT1", "lpt9", "COM¹", "com²", "LPT³", "NUL.txt", "nul.tar.gz", "AUX .x", "CON  ", "con.")) {
            assertTrue(name, FileNameRules.reserved(name))
        }
        for (name in listOf("CONTRACT", "Console.txt", "COM10", "COM0", "LPT0", "COM", "LPT", "COM⁴", " NUL", "NUL_1", "my.CON", "")) {
            assertFalse(name, FileNameRules.reserved(name))
        }
    }

    @Test
    fun onlyANameStartingWithADotIsHidden() {
        assertTrue(FileNameRules.hidden(".hidden"))
        assertTrue(FileNameRules.hidden("..pdf"))
        assertFalse(FileNameRules.hidden("Label.hidden"))
        assertFalse(FileNameRules.hidden(" .hidden"))
        assertFalse(FileNameRules.hidden(""))
    }

    @Test
    fun forbiddenCharactersAreReplacedByUnderscores() {
        assertEquals("a_b_c_d_e_f_g_h_i_j", FileNameRules.replaced("a\"b<c>d|e:f*g?h/i\\j"))
        assertEquals("Own_Label_Sheet_", FileNameRules.replaced("Own\tLabel${Char(0x7F)}Sheet${Char(1)}"))
        assertEquals("Label [YYYY] ő.pdf", FileNameRules.replaced("Label [YYYY] ő.pdf"))
    }

    @Test
    fun theBubbleNamesEveryVisibleCharacterOnceInItsOrder() {
        assertEquals("/", FileNameRules.shown("/"))
        assertEquals(": / ?", FileNameRules.shown(":/:?/"))
        assertEquals("\" \\", FileNameRules.shown("\"${Char(1)}\\\""))
        assertEquals("", FileNameRules.shown("${Char(1)}${Char(0x7F)}"))
    }

    private fun assertValid(expected: String, typed: String) = assertEquals(typed, expected, FileNameRules.valid(typed))
}
