package hu.reelee81.reepdf.pdf

import com.artifex.mupdf.fitz.ColorSpace
import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.Matrix
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MuPdfOpenDocumentsTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun whatIsWrittenInPlaceBelongsToItsOwnDocument() {
        val wrong = kinds("1 0 0").keys.filter { kind ->
            val (red, blue) = listOf("1 0 0", "0 0 1").map { color -> MuPdfStart.document(written(checkNotNull(kinds(color)[kind])).path) }
            val together = listOf(red, blue, red).map(::colorOf)
            red.destroy()
            val alone = colorOf(blue)
            blue.destroy()
            together + listOf(alone) != listOf(RED, BLUE, RED, BLUE)
        }
        assertEquals(emptyList<String>(), wrong)
    }

    private fun kinds(color: String): Map<String, List<String>> {
        val palette = RawPdf.stream("000000${color.split(" ").joinToString("") { if (it == "1") "FF" else "00" }}>", "/Filter/ASCIIHexDecode")
        val function = "<</FunctionType 2/Domain[0 1]/C0[$color]/C1[$color]/N 1>>"
        val painter = RawPdf.stream("{pop pop $color}", "/FunctionType 4/Domain[0 1 0 1]/Range[0 1 0 1 0 1]")
        val shading = "<</ShadingType 1/ColorSpace/DeviceRGB/Matrix[9 0 0 9 0 0]/Function 5 0 R>>"
        val font = "<</Type/Font/Subtype/Type3/FontBBox[0 0 9 9]/FontMatrix[1 0 0 1 0 0]/FirstChar 97/LastChar 97/Widths[1]/Encoding<</Differences[97/a]>>/CharProcs<</a 5 0 R>>/Resources<<>>>>"
        return mapOf(
            "a palette" to listOf("/ColorSpace<</C[/Indexed/DeviceRGB 1 5 0 R]>>", "/C cs 1 sc 0 0 9 9 re f", palette), "an ink" to listOf("/ColorSpace<</C[/Separation/Ink/DeviceRGB 5 0 R]>>", "/C cs 1 scn 0 0 9 9 re f", function),
            "two inks" to listOf("/ColorSpace<</C[/DeviceN[/A]/DeviceRGB 5 0 R]>>", "/C cs 1 scn 0 0 9 9 re f", function), "a font" to listOf("/Font<</F$font>>", "BT /F 1 Tf (a) Tj ET", RawPdf.stream("1 0 d0 $color rg 0 0 9 9 re f")),
            "a shading" to listOf("/Shading<</S$shading>>", "/S sh", painter), "a pattern" to listOf("/Pattern<</P<</PatternType 2/Shading$shading>>>>", "/Pattern cs /P scn 0 0 9 9 re f", painter),
            "a function" to listOf("/ColorSpace<</C 6 0 R>>", "/C cs 1 scn 0 0 9 9 re f", function, "[/Separation/Ink/DeviceRGB<</FunctionType 3/Domain[0 1]/Functions[5 0 R]/Bounds[]/Encode[0 1]>>]"),
            "a picture" to listOf("/XObject<</X 5 0 R>>", "9 0 0 9 0 0 cm /X Do", RawPdf.stream("80>", "/Type/XObject/Subtype/Image/Width 1/Height 1/BitsPerComponent 1/ColorSpace[/Indexed/DeviceRGB 1 6 0 R]/Filter/ASCIIHexDecode"), palette)
        )
    }

    private fun written(parts: List<String>): File = RawPdf.write(
        temp.newFile(), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", "<</Type/Page/Parent 2 0 R/MediaBox[0 0 9 9]/Contents 4 0 R/Resources<<${parts[0]}>>>>", RawPdf.stream(parts[1]), *parts.drop(2).toTypedArray()
    )

    private fun colorOf(document: Document): List<Int> {
        val page = document.loadPage(0)
        val picture = page.toPixmap(Matrix(1f), ColorSpace.DeviceRGB, false)
        val middle = picture.width * 4 * 3 + 4 * 3
        return List(3) { picture.samples[middle + it].toInt() and 255 }.also {
            picture.destroy()
            page.destroy()
        }
    }

    private companion object {
        val RED = listOf(255, 0, 0)
        val BLUE = listOf(0, 0, 255)
    }
}
