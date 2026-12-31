package hu.reelee81.reepdf.pdf

import com.itextpdf.io.font.constants.StandardFonts
import com.itextpdf.kernel.font.PdfFontFactory
import com.itextpdf.kernel.geom.PageSize
import com.itextpdf.kernel.geom.Rectangle
import com.itextpdf.kernel.pdf.CompressionConstants
import com.itextpdf.kernel.pdf.PdfArray
import com.itextpdf.kernel.pdf.PdfBoolean
import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfNull
import com.itextpdf.kernel.pdf.PdfNumber
import com.itextpdf.kernel.pdf.PdfObject
import com.itextpdf.kernel.pdf.PdfReader
import com.itextpdf.kernel.pdf.PdfStream
import com.itextpdf.kernel.pdf.PdfString
import com.itextpdf.kernel.pdf.PdfWriter
import com.itextpdf.kernel.pdf.annot.PdfAnnotation
import com.itextpdf.kernel.pdf.canvas.PdfCanvas
import com.itextpdf.kernel.pdf.canvas.parser.PdfTextExtractor
import com.itextpdf.kernel.pdf.canvas.parser.PdfCanvasProcessor
import com.itextpdf.kernel.pdf.canvas.parser.EventType
import com.itextpdf.kernel.pdf.canvas.parser.data.IEventData
import com.itextpdf.kernel.pdf.canvas.parser.data.TextRenderInfo
import com.itextpdf.kernel.pdf.canvas.parser.listener.IEventListener
import com.itextpdf.kernel.pdf.xobject.PdfFormXObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfVisibleAppearanceCopierTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun normalPageContentBoxesAndRotationAreUnchanged() {
        val original = makePdf { pdf ->
            pdf.getPage(1).setCropBox(Rectangle(10f, 20f, 300f, 400f)).setRotation(90)
        }
        PdfDocument(PdfReader(ByteArrayInputStream(original))).use { source ->
            PdfDocument(PdfReader(ByteArrayInputStream(import(original)))).use { result ->
                assertArrayEquals(source.getPage(1).contentBytes, result.getPage(1).contentBytes)
                assertEquals(source.getPage(1).cropBox.toString(), result.getPage(1).cropBox.toString())
                assertEquals(90, result.getPage(1).rotation)
            }
        }
    }

    @Test
    fun theRestoreAfterTheOriginalContentIsNotGluedToItsLastOperator() {
        val original = makePdf { pdf ->
            pdf.getPage(1).getContentStream(0).apply {
                setData("0 0 m 100 100 l S".toByteArray(Charsets.ISO_8859_1))
                setCompressionLevel(CompressionConstants.NO_COMPRESSION)
            }
            addWidget(pdf, PdfName.Tx, "FORM VALUE")
        }
        PdfDocument(PdfReader(ByteArrayInputStream(import(original)))).use { result ->
            val page = result.getPage(1)
            val scan = PdfCopySupport.scanContent(page.contentBytes, page.resources.pdfObject)
            assertFalse(scan.broken)
            assertEquals(0, scan.unclosed)
            assertTrue(PdfTextExtractor.getTextFromPage(page).contains("FORM VALUE"))
        }
    }

    @Test
    fun aTextLeftOpenByThePageEndsBeforeTheAnnotation() {
        val original = makePdf { pdf ->
            pdf.getPage(1).getContentStream(0).setData("BT 7 Tr".toByteArray(Charsets.ISO_8859_1))
            addWidget(pdf, PdfName.Tx, "FORM VALUE")
        }
        PdfDocument(PdfReader(ByteArrayInputStream(import(original)))).use { result ->
            val content = String(result.getPage(1).contentBytes, Charsets.ISO_8859_1)
            assertTrue(content, Regex("^q\\s+BT 7 Tr\\s+BT\\s+ET\\s+Q\\s+q\\s").containsMatchIn(content))
        }
    }

    @Test
    fun existingFormAndSignatureAppearancesSurviveXObjectCopyWithoutRasterization() {
        val original = makePdf { pdf ->
            addWidget(pdf, PdfName.Tx, "FORM VALUE")
            addWidget(pdf, PdfName.Sig, "SIGNATURE BADGE", 100f)
        }
        PdfDocument(PdfReader(ByteArrayInputStream(import(original, asXObject = true)))).use { result ->
            val text = PdfTextExtractor.getTextFromPage(result.getPage(1))
            assertTrue(text.contains("FORM VALUE"))
            assertTrue(text.contains("SIGNATURE BADGE"))
            assertTrue(result.getPage(1).annotations.isEmpty())
            assertFalse(result.catalog.pdfObject.containsKey(PdfName.AcroForm))
            assertOnlyFormXObjects(result.getPage(1).resources.pdfObject)
        }
    }

    @Test
    fun aFieldInheritsItsValueAndTheStyleOfTheForm() {
        val original = makePdf { pdf ->
            val form = putForm(pdf)
            val parent = PdfDictionary().apply {
                put(PdfName.FT, PdfName.Tx)
                put(PdfName.V, PdfString("INHERITED VALUE"))
                put(PdfName.T, PdfString("parent"))
                put(PdfName.Kids, PdfArray())
                makeIndirect(pdf)
            }
            val widget = baseWidget(40f).apply {
                put(PdfName.Parent, parent)
                put(PdfName.F, PdfNumber(FLAG_PRINT))
            }
            pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(widget))
            parent.getAsArray(PdfName.Kids).add(widget)
            form.getAsArray(PdfName.Fields).add(parent)
        }
        val field = givenToMuPdf(original).single()
        assertEquals("INHERITED VALUE", field.shown())
        assertEquals("/$PLAIN 12.0 Tf 0.0 g", field.getAsString(PdfName.DA).value)
        val result = import(original, asXObject = true, copier = copier(drawingGenerator()))
        PdfDocument(PdfReader(ByteArrayInputStream(result))).use { pdf -> assertOnlyFormXObjects(pdf.getPage(1).resources.pdfObject) }
        assertTrue(temporary.root.listFiles().orEmpty().none { it.name.startsWith("pdf_annotation_appearance_") })
    }

    @Test
    fun checkboxOffDoesNotUseAnAvailableOnAppearance() {
        val original = makePdf { pdf ->
            val widget = baseWidget(40f).apply {
                put(PdfName.F, PdfNumber(FLAG_PRINT))
                put(PdfName.FT, PdfName.Btn)
                put(PdfName.V, PdfName("Off"))
                put(PdfName.AS, PdfName("Off"))
                put(PdfName.T, PdfString("checkbox"))
                put(PdfName.AP, PdfDictionary().apply {
                    put(PdfName.N, PdfDictionary().apply { put(PdfName("Yes"), appearance(pdf, "MUST NOT APPEAR")) })
                })
            }
            pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(widget))
        }
        PdfDocument(PdfReader(ByteArrayInputStream(import(original)))).use { pdf ->
            assertFalse(PdfTextExtractor.getTextFromPage(pdf.getPage(1)).contains("MUST NOT APPEAR"))
        }
    }

    @Test
    fun explicitEmptyAppearanceIsNotRegenerated() {
        val original = makePdf { pdf ->
            val widget = baseWidget(40f).apply {
                put(PdfName.FT, PdfName.Tx)
                put(PdfName.V, PdfString("INTENTIONALLY INVISIBLE"))
                put(PdfName.AP, PdfDictionary().apply {
                    put(PdfName.N, PdfFormXObject(Rectangle(0f, 0f)).pdfObject)
                })
            }
            pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(widget))
        }
        PdfDocument(PdfReader(ByteArrayInputStream(import(original)))).use { pdf ->
            assertFalse(PdfTextExtractor.getTextFromPage(pdf.getPage(1)).contains("INTENTIONALLY INVISIBLE"))
        }
    }

    @Test
    fun needAppearancesDoesNotReplaceAnExistingFormattedAppearance() {
        val original = makePdf { pdf ->
            addWidget(pdf, PdfName.Tx, "FORMATTED VALUE")
            pdf.getPage(1).annotations.single().pdfObject.put(PdfName.V, PdfString("RAW VALUE"))
            pdf.catalog.pdfObject.put(PdfName.AcroForm, PdfDictionary().apply {
                put(PdfName.NeedAppearances, PdfBoolean.TRUE)
            })
        }
        PdfDocument(PdfReader(ByteArrayInputStream(import(original)))).use { pdf ->
            val text = PdfTextExtractor.getTextFromPage(pdf.getPage(1))
            assertTrue(text.contains("FORMATTED VALUE"))
            assertFalse(text.contains("RAW VALUE"))
        }
    }

    @Test
    fun explicitlyNamedEmptyButtonStateIsNotRegenerated() {
        val original = makePdf { pdf ->
            val widget = baseWidget(40f).apply {
                put(PdfName.FT, PdfName.Btn)
                put(PdfName.AS, PdfName("Off"))
                put(PdfName.AP, PdfDictionary().apply {
                    put(PdfName.N, PdfDictionary().apply { put(PdfName("Off"), PdfName("Off")) })
                })
            }
            pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(widget))
        }
        PdfDocument(PdfReader(ByteArrayInputStream(import(original)))).use { pdf ->
            assertFalse(pdf.getPage(1).resources.pdfObject.containsKey(PdfName.XObject))
        }
    }

    @Test
    fun widgetAppearanceWithMissingBoxUsesWidgetDimensionsWithoutChangingTheSource() {
        val original = makePdf { pdf ->
            val stream = appearance(pdf, "MISSING BOX")
            stream.remove(PdfName.BBox)
            val widget = baseWidget(40f).apply {
                put(PdfName.FT, PdfName.Tx)
                put(PdfName.MK, style(PdfName.BC to PdfArray(floatArrayOf(1f, 0f, 0f))))
                put(PdfName.AP, PdfDictionary().apply { put(PdfName.N, stream) })
            }
            pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(widget))
        }
        PdfDocument(PdfReader(ByteArrayInputStream(import(original)))).use { pdf ->
            assertTrue(PdfTextExtractor.getTextFromPage(pdf.getPage(1)).contains("MISSING BOX"))
            assertOnlyFormXObjects(pdf.getPage(1).resources.pdfObject)
        }
        PdfDocument(PdfReader(ByteArrayInputStream(original))).use { pdf ->
            val stream = pdf.getPage(1).annotations.single().pdfObject.getAsDictionary(PdfName.AP).getAsStream(PdfName.N)
            assertFalse(stream.containsKey(PdfName.BBox))
        }
    }

    @Test
    fun popupsAndHiddenWithoutPrintAreNotPainted() {
        val original = makePdf { pdf ->
            for ((subtype, flags) in listOf(PdfName.Popup to FLAG_PRINT, PdfName.Widget to FLAG_HIDDEN, PdfName.Text to FLAG_HIDDEN)) {
                val annotation = baseWidget(40f).apply {
                    put(PdfName.Subtype, subtype)
                    put(PdfName.F, PdfNumber(flags))
                    put(PdfName.AP, PdfDictionary().apply { put(PdfName.N, appearance(pdf, "HIDDEN")) })
                }
                pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(annotation))
            }
        }
        PdfDocument(PdfReader(ByteArrayInputStream(import(original)))).use { pdf ->
            assertEquals("BODY", PdfTextExtractor.getTextFromPage(pdf.getPage(1)).trim())
            assertTrue(pdf.getPage(1).annotations.isEmpty())
        }
    }

    @Test
    fun invisibleFlagHidesOnlyNonStandardAnnotations() {
        val original = makePdf { pdf ->
            for ((index, entry) in listOf(
                PdfName.Widget to "INVISIBLE SIGNATURE",
                PdfName.Stamp to "INVISIBLE STAMP",
                PdfName("CustomMark") to "CUSTOM MARK"
            ).withIndex()) {
                val annotation = baseWidget(40f + index * 40f).apply {
                    put(PdfName.Subtype, entry.first)
                    put(PdfName.F, PdfNumber(FLAG_INVISIBLE or FLAG_PRINT or FLAG_LOCKED))
                    put(PdfName.AP, PdfDictionary().apply { put(PdfName.N, appearance(pdf, entry.second)) })
                }
                pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(annotation))
            }
        }
        PdfDocument(PdfReader(ByteArrayInputStream(import(original)))).use { pdf ->
            val text = PdfTextExtractor.getTextFromPage(pdf.getPage(1))
            assertTrue(text.contains("INVISIBLE SIGNATURE"))
            assertTrue(text.contains("INVISIBLE STAMP"))
            assertFalse(text.contains("CUSTOM MARK"))
            assertTrue(pdf.getPage(1).annotations.isEmpty())
        }
    }

    @Test
    fun aPushButtonIsDrawnOnlyIfItHasACaptionOrAFrame() {
        val frame = PdfArray(floatArrayOf(1f, 0f, 0f))
        val seenKeys = ArrayList<Set<String>>()
        fun drawn(style: PdfDictionary?, more: PdfDictionary.(PdfDocument) -> Unit = {}): List<String> {
            val original = makePdf { pdf ->
                putForm(pdf)
                pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(baseWidget(40f).apply {
                    put(PdfName.FT, PdfName.Btn)
                    put(PdfName.Ff, PdfNumber(1 shl 16))
                    put(PdfName.A, PdfDictionary().apply { put(PdfName.D, PdfArray(listOf(pdf.getPage(1).pdfObject, PdfName.Fit))) })
                    style?.let { put(PdfName.MK, it) }
                    more(pdf)
                }))
            }
            return lines(import(original, copier = copier(drawingGenerator(seenKeys = seenKeys))))
        }
        for (style in listOf(style(PdfName.CA to PdfString("RESET")), style(PdfName.BC to frame), style(PdfName.BG to frame))) {
            assertEquals(listOf("BODY", "GENERATED Widget"), drawn(style))
        }
        assertEquals(3, seenKeys.size)
        for (keys in seenKeys) {
            assertTrue(keys.containsAll(listOf("FT", "Ff", "MK", "DA")))
            assertFalse("A" in keys)
        }
        for (style in listOf(null, style(PdfName.CA to PdfString(" ")), style(PdfName.BC to PdfArray()))) {
            assertEquals(listOf("BODY"), drawn(style))
        }
        val stored = drawn(style(PdfName.CA to PdfString("RESET"))) { pdf -> put(PdfName.AP, pictures(appearance(pdf, "STORED"))) }
        assertEquals(listOf("BODY", "STORED"), stored)
        assertEquals(3, seenKeys.size)
        assertEquals(0, missing)
    }

    @Test
    fun aButtonStateWithoutAUsablePictureIsDrawnFromItsFrame() {
        val frame = style(PdfName.BC to PdfArray(floatArrayOf(1f, 0f, 0f)))
        fun drawn(state: String, style: PdfDictionary?, flags: Int = 0, picture: (PdfDocument) -> PdfObject): List<String> {
            val original = makePdf { pdf ->
                pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(baseWidget(40f).apply {
                    put(PdfName.FT, PdfName.Btn)
                    put(PdfName.Ff, PdfNumber(flags))
                    put(PdfName.V, PdfName(state))
                    put(PdfName.AS, PdfName(state))
                    put(PdfName.AP, pictures(PdfDictionary().apply { put(PdfName(state), picture(pdf)) }))
                    style?.let { put(PdfName.MK, it) }
                }))
            }
            return givenToMuPdf(original).map { it.shown() } + lines(import(original, copier = copier(drawingGenerator()))).drop(1)
        }
        fun withoutBox(pdf: PdfDocument) = appearance(pdf, "STORED").apply { remove(PdfName.BBox) }
        for (flags in listOf(0, 1 shl 15)) {
            assertEquals(listOf("Off", "GENERATED Widget"), drawn("Off", frame, flags) { PdfName("Off") })
            assertEquals(emptyList<String>(), drawn("Off", null, flags) { PdfName("Off") })
            for (state in listOf("Off", "Yes")) {
                assertEquals(listOf(state, "GENERATED Widget"), drawn(state, frame, flags, ::withoutBox))
                assertEquals(listOf("STORED"), drawn(state, null, flags, ::withoutBox))
                assertEquals(listOf("STORED"), drawn(state, frame, flags) { appearance(it, "STORED") })
            }
        }
        assertEquals(0, missing)
    }

    @Test
    fun aStateWithAnEmptyNameCountsOnlyIfItHasAPicture() {
        fun drawn(state: String?, value: String, picture: Boolean = false): List<String> {
            val original = makePdf { pdf ->
                val parent = PdfDictionary().apply {
                    put(PdfName.FT, PdfName.Btn)
                    put(PdfName.V, PdfName(value))
                    makeIndirect(pdf)
                }
                pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(baseWidget(40f).apply {
                    put(PdfName.Parent, parent)
                    state?.let { put(PdfName.AS, PdfName(it)) }
                    put(PdfName.AP, pictures(PdfDictionary().apply { if (picture) put(PdfName(""), appearance(pdf, "UNNAMED")) }))
                }))
            }
            return lines(import(original, copier = copier(drawingGenerator())))
        }
        assertEquals(listOf("BODY"), drawn(state = "", value = ""))
        assertEquals(listOf("BODY"), drawn(state = null, value = ""))
        assertEquals(listOf("BODY", "GENERATED Widget"), drawn(state = "", value = "Yes"))
        assertEquals(listOf("BODY", "UNNAMED"), drawn(state = "", value = "Yes", picture = true))
        assertEquals(listOf("BODY", "UNNAMED"), drawn(state = null, value = "", picture = true))
        assertEquals(0, missing)
    }

    @Test
    fun aValueMissingFromItsStoredPictureIsAddedIfTheFormAsksForIt() {
        fun drawn(content: String, asks: Boolean = true, type: PdfName = PdfName.Tx, field: PdfDictionary.() -> Unit): List<String> {
            val original = makePdf { pdf ->
                putForm(pdf).put(PdfName.NeedAppearances, PdfBoolean.valueOf(asks))
                val picture = PdfFormXObject(Rectangle(0f, 0f, 200f, 30f)).pdfObject.apply { setData(content.toByteArray()) }
                pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(baseWidget(40f).apply {
                    put(PdfName.FT, type)
                    put(PdfName.AP, pictures(picture))
                    field()
                }))
            }
            return drawnForms(import(original, copier = copier(drawingGenerator()))).map { form -> if ("GENERATED" in form) "ADDED" else form.trim() }.sorted()
        }
        fun PdfDictionary.value(text: String) = put(PdfName.V, PdfString(text))
        val empty = "/Tx BMC EMC"
        val white = "1 1 1 rg 0 0 200 30 re f"
        assertEquals(listOf(empty, "ADDED"), drawn(empty) { value("150") })
        assertEquals(listOf(white, "ADDED"), drawn(white) { value("150") })
        assertEquals(2, drawn("BT ( ) Tj [( ) 5 ()] TJ ET") { value("150") }.size)
        assertEquals(listOf(empty), drawn(empty, asks = false) { value("150") })
        assertEquals(listOf(empty), drawn(empty) { value("") })
        for (content in listOf("BT (x) Tj ET", "BT [(x)] TJ ET", "/Fm Do", "BI /W 1 /H 1 /BPC 8 /CS /G ID a EI")) {
            assertEquals(listOf(content), drawn(content) { value("150") })
        }
        val options = PdfArray(listOf(PdfString("150"), PdfString("SECOND")))
        assertEquals(listOf(empty, "ADDED"), drawn(empty, type = PdfName.Ch) { put(PdfName.Opt, options) })
        assertEquals(0, missing)
    }

    @Test
    fun aFieldKeepsEveryLetterOfItsValue() {
        fun shown(text: String, flags: Int = 0): String = fieldGivenToMuPdf {
            put(PdfName.FT, PdfName.Tx)
            put(PdfName.Ff, PdfNumber(flags))
            put(PdfName.V, unicode(text))
        }.shown()
        for (text in listOf("A ő 10 € – „ű”", "1á2í", "\u05D0", "1\u4E2D", "a\u200Bb")) assertEquals(text, shown(text))
        assertEquals("****", shown("1ő2ű", flags = 1 shl 13))
        assertEquals(0, missing)
    }

    @Test
    fun aComboBoxShowsTheLabelOfItsValueAndAListAllOfThem() {
        fun options(vararg labels: PdfObject) = PdfArray(labels.toList())
        val pairs = options(options(PdfString("1"), unicode("1ő")), options(PdfString("2"), unicode("2é")), PdfString("3"), options())
        fun choice(value: String, isCombo: Boolean, hasOptions: Boolean = true): PdfDictionary = fieldGivenToMuPdf {
            put(PdfName.FT, PdfName.Ch)
            put(PdfName.V, PdfString(value))
            if (isCombo) put(PdfName.Ff, PdfNumber(1 shl 17))
            if (hasOptions) put(PdfName.Opt, pairs)
            put(PdfName.TI, PdfNumber(1))
        }
        for ((value, label) in listOf("1" to "1ő", "2" to "2é", "3" to "3")) assertEquals(label, choice(value, isCombo = true).shown())
        assertEquals("NO OPTIONS", choice("NO OPTIONS", isCombo = true, hasOptions = false).shown())
        val list = choice("2", isCombo = false)
        assertEquals("1ő|2é|3|", list.shown())
        assertEquals(1, list.getAsNumber(PdfName.TI).intValue())
        assertEquals(0, missing)
    }

    @Test
    fun aListShowsEveryRowEvenIfTwoLabelsAreTheSame() {
        val separator = PdfString("---")
        val pairs = listOf("1", "2", "3", "4").map { PdfArray(listOf(PdfString(it), if (it.toInt() % 2 == 0) separator else PdfString("ROW $it"))) }
        for (options in listOf(pairs, listOf(PdfString("ROW 1"), separator, PdfString("ROW 3"), separator))) {
            assertEquals("ROW 1|---|ROW 3|---", fieldGivenToMuPdf {
                put(PdfName.FT, PdfName.Ch)
                put(PdfName.Opt, PdfArray(options))
            }.shown())
        }
        assertEquals(0, missing)
    }

    @Test
    fun aValueStoredAsAStreamIsReadLikeAString() {
        val stored = mapOf(
            "1ő2" to unicode("1ő2").valueBytes,
            "3á4" to byteArrayOf('3'.code.toByte(), 0xE1.toByte(), '4'.code.toByte()),
            "5ű6" to byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "5ű6".toByteArray(),
            "PLAIN" to "PLAIN".toByteArray()
        )
        for (flags in listOf(null, 1 shl 17)) {
            for ((text, bytes) in stored) {
                assertEquals(text, fieldGivenToMuPdf {
                    put(PdfName.FT, if (flags == null) PdfName.Tx else PdfName.Ch)
                    flags?.let { put(PdfName.Ff, PdfNumber(it)) }
                    put(PdfName.V, PdfStream(bytes))
                }.shown())
            }
        }
        assertEquals(0, missing)
    }

    @Test
    fun aPictureThatIsNotThereIsMadeAnew() {
        val nothings: List<(PdfDocument) -> PdfObject> = listOf(
            { PdfNull.PDF_NULL },
            { pdf -> PdfDictionary().makeIndirect(pdf).indirectReference.also { it.setFree() } }
        )
        for (nothing in nothings) {
            val original = makePdf { pdf ->
                for ((index, subtype) in listOf(PdfName.Highlight, PdfName.Stamp).withIndex()) {
                    pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(baseWidget(40f + index * 40f).apply {
                        put(PdfName.Subtype, subtype)
                        put(PdfName.AP, pictures(nothing(pdf)))
                    }))
                }
            }
            assertEquals(listOf("BODY", "GENERATED Highlight", "GENERATED Stamp"), lines(import(original, copier = copier(drawingGenerator()))))
        }
        assertEquals(0, missing)
    }

    @Test
    fun anAnnotationWithoutAnAreaIsPlacedByMuPdf() {
        fun drawn(rect: Rectangle, made: Rectangle?): List<String> {
            val original = makePdf { pdf ->
                pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(PdfDictionary().apply {
                    put(PdfName.Subtype, PdfName.Text)
                    put(PdfName.Rect, PdfArray(rect))
                }))
            }
            return lines(import(original, copier = copier(drawingGenerator(place = made))))
        }
        assertEquals(listOf("BODY", "GENERATED Text"), drawn(Rectangle(50f, 50f, 0f, 0f), Rectangle(41f, 41f, 18f, 18f)))
        assertEquals(listOf("BODY", "GENERATED Text"), drawn(Rectangle(50f, 50f, 100f, 0f), Rectangle(41f, 41f, 18f, 18f)))
        assertEquals(listOf("BODY"), drawn(Rectangle(50f, 50f, 0f, 0f), made = null))
        assertEquals(0, missing)
    }

    @Test
    fun oneAnnotationWithABrokenBoxDoesNotStopTheImport() {
        val original = makePdf { pdf ->
            val broken = listOf(
                PdfArray(floatArrayOf(1f, 2f)), PdfArray(), PdfArray(listOf(PdfNumber(1), PdfNumber(2), PdfString("a"), PdfNumber(4))),
                PdfArray(listOf(PdfNumber(1), PdfNumber(2), PdfNumber("1".padEnd(60, '0').toByteArray()), PdfNumber(4)))
            )
            for (rect in broken) {
                for (more in listOf(style(PdfName.AP to pictures(appearance(pdf, "NOWHERE"))), style(PdfName.V to PdfString("NOWHERE")))) {
                    pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(baseWidget(40f).apply {
                        put(PdfName.FT, PdfName.Tx)
                        put(PdfName.Rect, rect)
                        putAll(more)
                    }))
                }
            }
            for ((index, box) in listOf(PdfName.Stamp to broken[0], PdfName.Widget to broken[0], PdfName.Widget to broken[3]).withIndex()) {
                pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(baseWidget(40f + index * 40f).apply {
                    put(PdfName.Subtype, box.first)
                    put(PdfName.AP, pictures(appearance(pdf, "BROKEN BOX $index").apply { put(PdfName.BBox, box.second) }))
                }))
            }
            addWidget(pdf, PdfName.Tx, "STILL VISIBLE", 160f)
        }
        val imported = import(original, copier = copier())
        assertEquals(listOf("BODY", "BROKEN BOX 1", "BROKEN BOX 2", "STILL VISIBLE"), lines(imported))
        PdfDocument(PdfReader(ByteArrayInputStream(imported))).use { pdf ->
            val forms = pdf.getPage(1).resources.pdfObject.getAsDictionary(PdfName.XObject)
            assertEquals(setOf(200f), forms.keySet().map { forms.getAsStream(it).getAsArray(PdfName.BBox).toRectangle().width }.toSet())
        }
        assertEquals(0, missing)
    }

    @Test
    fun annotationsShownOnTheScreenArePaintedEvenIfTheyAreNotPrinted() {
        val original = makePdf { pdf ->
            for ((index, entry) in listOf(
                Triple(PdfName.Ink, 0, "NO PRINT INK"),
                Triple(PdfName.Stamp, FLAG_NO_VIEW, "NOWHERE STAMP"),
                Triple(PdfName.Square, FLAG_HIDDEN, "HIDDEN SQUARE"),
                Triple(PdfName.Widget, 0, "NO PRINT FIELD")
            ).withIndex()) {
                val annotation = baseWidget(40f + index * 40f).apply {
                    put(PdfName.Subtype, entry.first)
                    if (entry.second != 0) put(PdfName.F, PdfNumber(entry.second))
                    put(PdfName.AP, PdfDictionary().apply { put(PdfName.N, appearance(pdf, entry.third)) })
                }
                pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(annotation))
            }
        }
        PdfDocument(PdfReader(ByteArrayInputStream(import(original)))).use { pdf ->
            val text = PdfTextExtractor.getTextFromPage(pdf.getPage(1))
            assertTrue(text.contains("NO PRINT INK"))
            assertFalse(text.contains("NOWHERE STAMP"))
            assertFalse(text.contains("HIDDEN SQUARE"))
            assertTrue(text.contains("NO PRINT FIELD"))
            assertTrue(pdf.getPage(1).annotations.isEmpty())
        }
    }

    @Test
    fun existingAppearanceIsPaintedForNoViewHiddenPrintAndTextAnnotations() {
        val original = makePdf { pdf ->
            for ((subtype, flags, text) in listOf(
                Triple(PdfName.Widget, FLAG_NO_VIEW, "NO VIEW FIELD"),
                Triple(PdfName.Ink, FLAG_HIDDEN or FLAG_PRINT, "HIDDEN PRINT INK"),
                Triple(PdfName.Text, FLAG_PRINT, "NOTE ICON")
            )) {
                val annotation = baseWidget(40f + flags * 10f).apply {
                    put(PdfName.Subtype, subtype)
                    put(PdfName.F, PdfNumber(flags))
                    put(PdfName.AP, PdfDictionary().apply { put(PdfName.N, appearance(pdf, text)) })
                }
                pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(annotation))
            }
        }
        PdfDocument(PdfReader(ByteArrayInputStream(import(original)))).use { pdf ->
            val text = PdfTextExtractor.getTextFromPage(pdf.getPage(1))
            assertTrue(text.contains("NO VIEW FIELD"))
            assertTrue(text.contains("HIDDEN PRINT INK"))
            assertTrue(text.contains("NOTE ICON"))
            assertTrue(pdf.getPage(1).annotations.isEmpty())
        }
    }

    @Test
    fun markupWithoutAppearanceIsDrawnFromTheGeneratedAppearanceUnlessItIsShownNowhere() {
        val original = markupPdf(FLAG_PRINT, 0, FLAG_NO_VIEW, FLAG_HIDDEN)
        val seenKeys = ArrayList<Set<String>>()
        var missing = 0
        val copier = PdfVisibleAppearanceCopier(temporary.root, { missing++ }, drawingGenerator(seenKeys = seenKeys))

        PdfDocument(PdfReader(ByteArrayInputStream(import(original, copier = copier)))).use { result ->
            val text = PdfTextExtractor.getTextFromPage(result.getPage(1))
            for (subtype in markupSubtypes) assertTrue(text.contains("GENERATED ${subtype.value}"))
            assertTrue(result.getPage(1).annotations.isEmpty())
        }
        assertEquals(0, missing)
        assertEquals(2 * markupSubtypes.size, seenKeys.size)
        for (keys in seenKeys) {
            assertTrue("P" in keys && "QuadPoints" in keys && "C" in keys)
            assertFalse("A" in keys || "Popup" in keys || "AP" in keys)
        }
        assertTrue(temporary.root.listFiles().orEmpty().none { it.name.startsWith("pdf_annotation_appearance_") })
    }

    @Test
    fun markupWhoseAppearanceCannotBeGeneratedIsReportedAndLeavesThePageAlone() {
        val original = markupPdf(FLAG_PRINT, 0, FLAG_NO_VIEW)
        var missing = 0
        val copier = PdfVisibleAppearanceCopier(temporary.root, { missing++ }, noMuPdf)

        PdfDocument(PdfReader(ByteArrayInputStream(original))).use { source ->
            PdfDocument(PdfReader(ByteArrayInputStream(import(original, copier = copier)))).use { result ->
                assertArrayEquals(source.getPage(1).contentBytes, result.getPage(1).contentBytes)
                assertTrue(result.getPage(1).annotations.isEmpty())
            }
        }
        assertEquals(2 * markupSubtypes.size, missing)
        assertTrue(temporary.root.listFiles().orEmpty().none { it.name.startsWith("pdf_annotation_appearance_") })
    }

    @Test
    fun onlyTheMarkupLeftWithoutAGeneratedAppearanceIsReported() {
        val original = markupPdf(FLAG_PRINT)
        var missing = 0
        val copier = PdfVisibleAppearanceCopier(temporary.root, { missing++ }, drawingGenerator(skip = setOf("Squiggly")))

        PdfDocument(PdfReader(ByteArrayInputStream(import(original, copier = copier)))).use { result ->
            val text = PdfTextExtractor.getTextFromPage(result.getPage(1))
            assertTrue(text.contains("GENERATED Highlight"))
            assertTrue(text.contains("GENERATED Underline"))
            assertTrue(text.contains("GENERATED StrikeOut"))
            assertFalse(text.contains("GENERATED Squiggly"))
        }
        assertEquals(1, missing)
    }

    @Test
    fun anAnnotationNobodyDrawsIsNeitherGeneratedNorReported() {
        val original = makePdf { pdf ->
            for ((index, subtype) in listOf(null, PdfName("Screen"), PdfName("CustomMark")).withIndex()) {
                val annotation = baseWidget(40f + index * 40f).apply {
                    remove(PdfName.Subtype)
                    subtype?.let { put(PdfName.Subtype, it) }
                    if (index > 0) put(PdfName.F, PdfNumber(FLAG_PRINT))
                }
                pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(annotation))
            }
        }
        var missing = 0
        val copier = PdfVisibleAppearanceCopier(temporary.root, { missing++ }, noMuPdf)
        PdfDocument(PdfReader(ByteArrayInputStream(original))).use { source ->
            PdfDocument(PdfReader(ByteArrayInputStream(import(original, copier = copier)))).use { result ->
                assertArrayEquals(source.getPage(1).contentBytes, result.getPage(1).contentBytes)
            }
        }
        assertEquals(0, missing)
    }

    @Test
    fun aButtonWhosePictureIsALargeImageComesInAsBefore() {
        for (size in listOf(100, 300_000)) {
            val pixels = ByteArray(size) { (it * 7 % 251).toByte() }
            val original = makePdf { pdf ->
                val image = PdfStream(pixels, CompressionConstants.NO_COMPRESSION).apply {
                    put(PdfName.Subtype, PdfName.Image)
                    makeIndirect(pdf)
                }
                pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(baseWidget(40f).apply { put(PdfName.AP, pictures(image)) }))
            }
            val bytes = File(temporary.root, "imported.pdf")
            PdfDocument(PdfReader(ByteArrayInputStream(original))).use { source ->
                PdfDocument(PdfIo.sharingWorkFileWriter(bytes.absolutePath)).use { destination ->
                    source.copyPagesTo(1, 1, destination, PdfVisibleAppearanceCopier(temporary.root, generateAppearances = noMuPdf, textWidth = halfEm))
                    PdfCopySupport.flushCopiedObjects(destination, source)
                }
            }
            PdfDocument(PdfReader(bytes)).use { result ->
                val xObjects = result.getPage(1).resources.pdfObject.getAsDictionary(PdfName.XObject)
                val drawn = xObjects.getAsStream(xObjects.keySet().single())
                assertArrayEquals(pixels, drawn.bytes)
                assertEquals(4, drawn.getAsArray(PdfName.BBox).size())
            }
        }
    }

    private val markupSubtypes = listOf(PdfName.Highlight, PdfName.Underline, PdfName.Squiggly, PdfName.StrikeOut)

    private fun markupPdf(vararg flags: Int): ByteArray = makePdf { pdf ->
        for ((group, flag) in flags.withIndex()) {
            for ((index, subtype) in markupSubtypes.withIndex()) {
                val y = 40f + (group * markupSubtypes.size + index) * 40f
                val annotation = baseWidget(y).apply {
                    put(PdfName.Subtype, subtype)
                    put(PdfName.F, PdfNumber(flag))
                    put(PdfName.C, PdfArray(floatArrayOf(1f, 1f, 0f)))
                    put(PdfName.QuadPoints, PdfArray(floatArrayOf(30f, y + 30f, 230f, y + 30f, 30f, y, 230f, y)))
                    put(PdfName.A, PdfDictionary().apply {
                        put(PdfName.S, PdfName.GoTo)
                        put(PdfName.D, PdfArray(listOf(pdf.getPage(1).pdfObject, PdfName.Fit)))
                    })
                }
                pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(annotation))
            }
        }
    }

    private var missing = 0

    private fun copier(generateAppearances: (File, File) -> Unit = { _, _ -> error("nothing to generate") }) =
        PdfVisibleAppearanceCopier(temporary.root, { missing++ }, generateAppearances, halfEm)

    private val halfEm: (String) -> Float = { it.length / 2f }

    private fun style(vararg entries: Pair<PdfName, PdfObject>) = PdfDictionary().apply { for ((key, value) in entries) put(key, value) }

    private fun pictures(normal: PdfObject) = style(PdfName.N to normal)

    private fun unicode(text: String) = PdfString(byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + text.toByteArray(Charsets.UTF_16BE))

    private fun givenToMuPdf(original: ByteArray): List<PdfDictionary> {
        val given = ArrayList<PdfDictionary>()
        val draw = drawingGenerator()
        import(original, copier = copier { input, output ->
            PdfDocument(PdfReader(input)).use { pdf -> pdf.getPage(1).annotations.forEach { given += it.pdfObject.clone() as PdfDictionary } }
            draw(input, output)
        })
        return given
    }

    private fun fieldsGivenToMuPdf(field: PdfDictionary.() -> Unit): List<PdfDictionary> = givenToMuPdf(makePdf { pdf ->
        putForm(pdf)
        pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(baseWidget(40f).apply(field)))
    })

    private fun fieldGivenToMuPdf(field: PdfDictionary.() -> Unit): PdfDictionary = fieldsGivenToMuPdf(field).single()

    private fun PdfDictionary.shown(): String = when (getAsName(PdfName.FT)) {
        PdfName.Tx -> getAsString(PdfName.V).toUnicodeString()
        PdfName.Ch -> getAsArray(PdfName.Opt).joinToString("|") { (it as PdfString).toUnicodeString() }
        else -> getAsDictionary(PdfName.MK).getAsString(PdfName.CA)?.toUnicodeString() ?: getAsName(PdfName.AS)?.value.orEmpty()
    }

    private fun lines(imported: ByteArray): List<String> = PdfDocument(PdfReader(ByteArrayInputStream(imported))).use { pdf ->
        val shown = ArrayList<String>()
        PdfCanvasProcessor(object : IEventListener {
            override fun eventOccurred(data: IEventData?, type: EventType?) {
                if (data is TextRenderInfo && data.text.isNotBlank()) shown += data.text
            }

            override fun getSupportedEvents(): Set<EventType> = setOf(EventType.RENDER_TEXT)
        }).processPageContent(pdf.getPage(1))
        shown
    }

    private fun putForm(pdf: PdfDocument): PdfDictionary {
        val font = style(PdfName.Type to PdfName.Font, PdfName.Subtype to PdfName.Type1, PdfName.BaseFont to PdfName("Helvetica"))
        val form = style(
            PdfName.Fields to PdfArray(),
            PdfName.DA to PdfString("/Sans 12 Tf 0 g"),
            PdfName.DR to style(PdfName.Font to style(PdfName("Sans") to font.makeIndirect(pdf)))
        )
        pdf.catalog.pdfObject.put(PdfName.AcroForm, form)
        return form
    }

    @Test
    fun aLinkShowsTheFrameThePdfGivesIt() {
        fun frame(vararg entries: Pair<PdfName, PdfObject>): String {
            val original = makePdf { pdf ->
                val link = style(PdfName.Subtype to PdfName.Link, PdfName.Rect to PdfArray(Rectangle(10f, 20f, 100f, 30f)), *entries)
                pdf.getPage(1).pdfObject.put(PdfName.Annots, PdfArray(listOf(link)))
            }
            val content = PdfDocument(PdfReader(ByteArrayInputStream(import(original, copier = copier())))).use { String(it.getPage(1).contentBytes) }
            return content.substringAfter("ET\nQ\n", "").trim().lines().filterNot { it in setOf("q", "Q") }.joinToString(" ")
        }
        fun line(vararg entries: Pair<PdfName, PdfObject>) = PdfName.BS to style(*entries)
        fun numbers(vararg values: Float) = PdfArray(values)
        val solid = "10.5 20.5 99 29 re S"
        assertEquals(solid, frame(line()))
        assertEquals(solid, frame(PdfName.Border to numbers(0f, 0f, 1f)))
        assertEquals("1 0 0 RG 3 w 11.5 21.5 97 27 re S", frame(line(PdfName.W to PdfNumber(3), PdfName.S to PdfName.S), PdfName.C to numbers(1f, 0f, 0f)))
        assertEquals("9 w 10 24.5 m 110 24.5 l S", frame(line(PdfName.S to PdfName.U), PdfName.Border to numbers(0f, 0f, 9f)))
        assertEquals("2 w 11 21 98 28 re S", frame(line(PdfName.W to PdfNumber(2)), PdfName.Border to numbers(0f, 0f, 9f)))
        assertEquals("[3] 0 d 10.5 20.5 99 29 re S", frame(line(PdfName.S to PdfName.D)))
        assertEquals("[4 2] 0 d 10.5 20.5 99 29 re S", frame(line(PdfName.S to PdfName.D, PdfName.D to numbers(4f, 2f))))
        assertEquals("2 w [5] 0 d 11 21 98 28 re S", frame(PdfName.Border to numbers(0f, 0f, 2f).apply { add(numbers(5f)) }))
        assertEquals(solid, frame(line(PdfName.W to PdfNumber(40)), PdfName.C to numbers(0f)))
        assertEquals(solid, frame(line(), PdfName.Border to numbers(0f, 0f, 1f)))
        assertEquals(solid, frame(PdfName.Border to numbers(0f, 0f, 1f).apply { add(PdfArray()) }))
        assertEquals(solid, frame(line(PdfName.S to PdfName.D, PdfName.D to PdfArray())))
        val nothing = PdfNull.PDF_NULL
        assertEquals(solid, frame(line(PdfName.W to nothing)))
        assertEquals("2 w 11 21 98 28 re S", frame(line(PdfName.W to nothing), PdfName.Border to numbers(0f, 0f, 2f)))
        assertEquals("[3] 0 d 10.5 20.5 99 29 re S", frame(line(PdfName.S to PdfName.D, PdfName.D to nothing)))
        val none = listOf(
            arrayOf(), arrayOf(PdfName.Border to numbers(0f, 0f, 0f)), arrayOf(line(PdfName.W to PdfNumber(0)), PdfName.Border to numbers(0f, 0f, 1f)),
            arrayOf(line(), PdfName.C to PdfArray()), arrayOf(line(), PdfName.F to PdfNumber(FLAG_HIDDEN)),
            arrayOf(line(PdfName.W to PdfName("1")), PdfName.Border to numbers(0f, 0f, 1f)), arrayOf(line(), PdfName.Border to numbers(0f, 0f, 0f)),
            arrayOf(line(PdfName.S to PdfName.D, PdfName.D to numbers(0f, 0f))), arrayOf(line(PdfName.S to PdfName.D, PdfName.D to PdfNumber(3)))
        ) + listOf(
            PdfArray(), numbers(0f, 0f), PdfArray(listOf(PdfNumber(0), PdfNumber(0), PdfName("1"))), numbers(0f, 0f, 1f, 3f),
            numbers(0f, 0f, 1f).apply { add(numbers(0f)) }, numbers(0f, 0f, 1f).apply { add(numbers(-1f, 2f)) }, numbers(0f, 0f, 1f).apply { add(numbers(3f)); add(PdfNumber(1)) }
        ).map { arrayOf(PdfName.Border to it) }
        for (entries in none) assertEquals("", frame(*entries))
        val pictured = makePdf { pdf ->
            val picture = PdfName.AP to pictures(appearance(pdf, "PICTURE"))
            val links = listOf(style(line(), picture), style(picture)).onEach {
                it.put(PdfName.Subtype, PdfName.Link)
                it.put(PdfName.Rect, PdfArray(Rectangle(10f, 20f, 200f, 30f)))
            }
            pdf.getPage(1).pdfObject.put(PdfName.Annots, PdfArray(links))
        }
        val imported = import(pictured, copier = copier())
        assertEquals(listOf("BODY", "PICTURE", "PICTURE"), lines(imported))
        val content = PdfDocument(PdfReader(ByteArrayInputStream(imported))).use { String(it.getPage(1).contentBytes) }
        assertEquals(1, content.split("10.5 20.5 199 29 re").size - 1)
        assertEquals(0, missing)
    }

    @Test
    fun whatCannotBeReadForAFieldNeverStopsTheImport() {
        fun imported(draw: (PdfDocument, PdfDictionary) -> Unit): List<String> {
            val original = makePdf { pdf ->
                val unreadable = style(PdfName("Unreadable") to PdfNumber(1)).apply { makeIndirect(pdf) }
                draw(pdf, unreadable)
                addWidget(pdf, PdfName.Tx, "NEXT", 120f)
            }
            val damaged = String(original, Charsets.ISO_8859_1).replace("/Unreadable", "xUnreadable").toByteArray(Charsets.ISO_8859_1)
            return lines(import(damaged, copier = copier(drawingGenerator())))
        }
        fun field(pdf: PdfDocument) {
            pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(baseWidget(40f).apply {
                put(PdfName.FT, PdfName.Tx)
                put(PdfName.V, PdfString("VALUE"))
            }))
        }
        assertEquals(listOf("BODY", "GENERATED Widget", "NEXT"), imported { pdf, unreadable ->
            pdf.catalog.pdfObject.put(PdfName.AcroForm, unreadable)
            field(pdf)
        })
        assertEquals(listOf("BODY", "GENERATED Widget", "NEXT"), imported { pdf, unreadable ->
            putForm(pdf).getAsDictionary(PdfName.DR).getAsDictionary(PdfName.Font).put(PdfName("Sans"), unreadable)
            field(pdf)
        })
        assertEquals(0, missing)
        assertEquals(listOf("BODY", "GENERATED Widget", "NEXT"), imported { pdf, unreadable ->
            putForm(pdf).put(PdfName.NeedAppearances, unreadable)
            field(pdf)
        })
        assertEquals(1, missing)
    }

    @Test
    fun aCaptionMuPdfCannotWriteIsGivenToItAsAText() {
        fun caption(text: String, isFramed: Boolean): List<PdfDictionary> = fieldsGivenToMuPdf {
            put(PdfName.FT, PdfName.Btn)
            put(PdfName.Ff, PdfNumber(1 shl 16))
            put(PdfName.MK, style(PdfName.CA to unicode(text)).apply { if (isFramed) put(PdfName.BC, PdfArray(floatArrayOf(1f, 0f, 0f))) })
        }
        for (isFramed in listOf(true, false)) {
            val whole = caption("Back", isFramed).single()
            assertEquals(PdfName.Btn, whole.getAsName(PdfName.FT))
            assertEquals("Back", whole.shown())
            for (text in listOf("1ő", "\u05D0")) {
                val parts = caption(text, isFramed)
                assertEquals(if (isFramed) listOf(PdfName.Btn, PdfName.Tx) else listOf(PdfName.Tx), parts.map { it.getAsName(PdfName.FT) })
                assertFalse(parts.first().getAsDictionary(PdfName.MK).containsKey(PdfName.CA))
                assertEquals(text, parts.last().shown())
                assertEquals(1, parts.last().getAsNumber(PdfName.Q).intValue())
                assertFalse(parts.last().getAsDictionary(PdfName.MK).containsKey(PdfName.BC))
            }
        }
        assertEquals(0, missing)
    }

    @Test
    fun aCombIsGivenWithItsCellsAndItsTextInTheRightOnes() {
        fun comb(text: String, alignment: Int): PdfDictionary = fieldGivenToMuPdf {
            put(PdfName.Rect, PdfArray(Rectangle(30f, 40f, 106f, 34f)))
            put(PdfName.FT, PdfName.Tx)
            put(PdfName.Ff, PdfNumber(1 shl 24))
            put(PdfName.MaxLen, PdfNumber(10))
            put(PdfName.DA, PdfString("/Sans 0 Tf 0 g"))
            put(PdfName.V, PdfString(text))
            put(PdfName.Q, PdfNumber(alignment))
            put(PdfName.MK, style(PdfName.BC to PdfArray(floatArrayOf(1f, 0f, 0f))))
        }
        assertEquals(listOf("123", "   123", "       123"), listOf(0, 1, 2).map { comb("123", it).shown() })
        assertEquals("1".repeat(12), comb("1".repeat(12), alignment = 2).shown())
        val given = comb("123", alignment = 0)
        assertEquals(1 shl 24, given.getAsNumber(PdfName.Ff).intValue())
        assertEquals(10, given.getAsNumber(PdfName.MaxLen).intValue())
        assertEquals("/$PLAIN ${(106f / 10 - 3) / 0.6f} Tf 0.0 g", given.getAsString(PdfName.DA).value)
        assertEquals(0, missing)
    }

    @Test
    fun onlyASymbolFontIsPassedOn() {
        fun font(described: String, base: String?): String = givenToMuPdf(makePdf { pdf ->
            val fonts = putForm(pdf).getAsDictionary(PdfName.DR).getAsDictionary(PdfName.Font)
            base?.let { fonts.getAsDictionary(PdfName("Sans")).put(PdfName.BaseFont, PdfName(it)) } ?: fonts.clear()
            pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(baseWidget(40f).apply {
                put(PdfName.FT, PdfName.Tx)
                put(PdfName.DA, PdfString("/$described 12 Tf 0 g"))
                put(PdfName.V, PdfString("4"))
            }))
        }).single().getAsString(PdfName.DA).value.substringBefore(" ").drop(1)
        assertEquals(PLAIN, font("Sans", base = "Helvetica"))
        assertEquals(PLAIN, font("Sans", base = "Times-Roman"))
        assertEquals(DINGBATS, font("Sans", base = StandardFonts.ZAPFDINGBATS))
        assertEquals(DINGBATS, font("Sans", base = "OWN+${StandardFonts.ZAPFDINGBATS}"))
        assertEquals("Symbol".take(4), font("Sans", base = "Symbol"))
        assertEquals(DINGBATS, font(DINGBATS, base = null))
        assertEquals(PLAIN, font("Other", base = null))
    }

    @Test
    fun muPdfGetsACleanFieldWithAFittingSize() {
        val field = fieldGivenToMuPdf {
            put(PdfName.FT, PdfName.Tx)
            put(PdfName.DA, PdfString("0.5 g /Sans 0 Tf"))
            put(PdfName.V, unicode("\u05D0\u05D0\u05D0\u05D0\u05D0\u05D0\u05D0\u05D0\u05D0\u05D0\u05D0\u05D0\u05D0\u05D0\u05D0\u05D0\u05D0\u05D0\u05D0\u05D0"))
            put(PdfName.A, PdfDictionary().apply { put(PdfName.S, PdfName.GoTo) })
            put(PdfName.RV, PdfString("<p>old</p>"))
            put(PdfName.MK, style(PdfName.BC to PdfArray(listOf(PdfString("x"))), PdfName.R to PdfNumber(45)))
        }
        assertEquals(setOf("Type", "Subtype", "F", "Rect", "DA", "Q", "MK", "BS", "FT", "V", "Ff", "P"), field.keySet().map { it.value }.toSet())
        assertEquals("/$PLAIN ${(200f - 6f) * 0.98f / 10f} Tf 0.5 g", field.getAsString(PdfName.DA).value)
        assertEquals(0, field.getAsDictionary(PdfName.MK).size())
    }

    private fun drawingGenerator(
        skip: Set<String> = emptySet(),
        seenKeys: MutableList<Set<String>>? = null,
        place: Rectangle? = null
    ): (File, File) -> Unit = { input, output ->
        PdfDocument(PdfReader(input.absolutePath), PdfWriter(output.absolutePath)).use { pdf ->
            val annotations = pdf.getPage(1).pdfObject.getAsArray(PdfName.Annots)
            for (index in 0 until annotations.size()) {
                val annotation = annotations.getAsDictionary(index)
                seenKeys?.add(annotation.keySet().map { it.value }.toSet())
                val subtype = annotation.getAsName(PdfName.Subtype).value
                if (subtype in skip) continue
                annotation.put(PdfName.AP, PdfDictionary().apply { put(PdfName.N, appearance(pdf, "GENERATED $subtype")) })
                place?.let { annotation.put(PdfName.Rect, PdfArray(it)) }
            }
        }
    }

    private val noMuPdf: (File, File) -> Unit = { _, _ -> throw IOException("MuPDF is not available in JVM tests") }

    @Test
    fun missingFieldAppearanceIsGeneratedUnlessTheFieldIsHidden() {
        val original = makePdf { pdf ->
            val font = pdf.addFont(PdfFontFactory.createFont())
            pdf.catalog.pdfObject.put(PdfName.AcroForm, PdfDictionary().apply {
                put(PdfName.Fields, PdfArray())
                put(PdfName.DA, PdfString("/Sans 12 Tf 0 g"))
                put(PdfName.DR, PdfDictionary().apply {
                    put(PdfName.Font, PdfDictionary().apply { put(PdfName("Sans"), font.pdfObject) })
                })
            })
            for ((index, pair) in listOf(
                0 to "SCREEN VALUE",
                (FLAG_HIDDEN or FLAG_PRINT) to "HIDDEN VALUE",
                FLAG_NO_VIEW to "NOWHERE VALUE",
                FLAG_PRINT to "PRINTED VALUE"
            ).withIndex()) {
                val widget = baseWidget(40f + index * 40f).apply {
                    put(PdfName.F, PdfNumber(pair.first))
                    put(PdfName.FT, PdfName.Tx)
                    put(PdfName.T, PdfString("field$index"))
                    put(PdfName.V, PdfString(pair.second))
                }
                pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(widget))
                pdf.catalog.pdfObject.getAsDictionary(PdfName.AcroForm).getAsArray(PdfName.Fields).add(widget)
            }
        }
        assertEquals(listOf("SCREEN VALUE", "PRINTED VALUE"), givenToMuPdf(original).map { it.shown() })
    }

    @Test
    fun aFieldIsDrawnOnlyIfItHasAValueAFrameOrAList() {
        val frame = PdfArray(floatArrayOf(1f, 0f, 0f))
        val combo = PdfNumber(1 shl 17)
        val copier = copier(drawingGenerator())
        fun drawn(type: PdfName, more: PdfDictionary.() -> Unit): Boolean {
            val original = makePdf { pdf ->
                val field = baseWidget(40f).apply {
                    put(PdfName.FT, type)
                    put(PdfName.T, PdfString("field"))
                    more()
                }
                pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(field))
            }
            return PdfDocument(PdfReader(ByteArrayInputStream(import(original, copier = copier)))).use { pdf ->
                pdf.getPage(1).resources.pdfObject.containsKey(PdfName.XObject)
            }
        }
        assertFalse(drawn(PdfName.Tx) {})
        assertFalse(drawn(PdfName.Tx) { put(PdfName.V, PdfString("")) })
        assertFalse(drawn(PdfName.Tx) { put(PdfName.MK, PdfDictionary().apply { put(PdfName.BC, PdfArray()) }) })
        for (nothing in listOf(PdfNull.PDF_NULL, PdfString(" "), unicode(""), PdfNumber(5))) {
            assertFalse(drawn(PdfName.Tx) { put(PdfName.V, nothing) })
        }
        assertTrue(drawn(PdfName.Tx) {
            put(PdfName.V, PdfNull.PDF_NULL)
            put(PdfName.Parent, style(PdfName.V to PdfString("INHERITED")))
        })
        assertFalse(drawn(PdfName.Ch) {})
        assertFalse(drawn(PdfName.Btn) { put(PdfName.V, PdfName("Off")) })
        assertFalse(drawn(PdfName.Ch) { put(PdfName.Ff, combo) })
        assertTrue(drawn(PdfName.Tx) { put(PdfName.V, PdfString("VALUE")) })
        assertTrue(drawn(PdfName.Tx) { put(PdfName.MK, PdfDictionary().apply { put(PdfName.BC, frame) }) })
        assertTrue(drawn(PdfName.Tx) { put(PdfName.MK, PdfDictionary().apply { put(PdfName.BG, frame) }) })
        assertTrue(drawn(PdfName.Ch) { put(PdfName.Opt, PdfArray(listOf(PdfString("FIRST"), PdfString("SECOND")))) })
        assertEquals(0, missing)
    }

    @Test
    fun aBoxOrACircleIsGivenWithItsStateAndNothingElse() {
        val frame = PdfArray(floatArrayOf(1f, 0f, 0f))
        for (flags in listOf(0, 1 shl 15)) {
            for (state in listOf("Yes", "Off", "On")) {
                val given = fieldGivenToMuPdf {
                    put(PdfName.FT, PdfName.Btn)
                    put(PdfName.Ff, PdfNumber(flags))
                    put(PdfName.V, PdfName(state))
                    put(PdfName.AS, PdfName(state))
                    put(PdfName.MK, style(PdfName.CA to PdfString("8"), PdfName.BC to frame))
                }
                assertEquals(if (state == "Off") "Off" else "Yes", given.getAsName(PdfName.AS).value)
                assertEquals(flags, given.getAsNumber(PdfName.Ff).intValue())
                assertEquals(setOf(PdfName.BC), given.getAsDictionary(PdfName.MK).keySet())
                assertFalse(given.containsKey(PdfName.AP))
            }
        }
        assertEquals(0, missing)
    }

    @Test
    fun aMarkIsGivenTheSquareInTheMiddleOfItsField() {
        fun given(rect: Rectangle, type: PdfName, flags: Int): Rectangle = fieldGivenToMuPdf {
            put(PdfName.Rect, PdfArray(rect))
            put(PdfName.FT, type)
            put(PdfName.Ff, PdfNumber(flags))
            put(PdfName.MK, style(PdfName.BC to PdfArray(floatArrayOf(1f, 0f, 0f))))
        }.getAsArray(PdfName.Rect).toRectangle()
        val lying = Rectangle(30f, 40f, 80f, 20f)
        val standing = Rectangle(30f, 40f, 20f, 80f)
        for (flags in listOf(0, 1 shl 15)) {
            assertTrue(Rectangle(60f, 40f, 20f, 20f).equalsWithEpsilon(given(lying, PdfName.Btn, flags)))
            assertTrue(Rectangle(30f, 70f, 20f, 20f).equalsWithEpsilon(given(standing, PdfName.Btn, flags)))
        }
        assertTrue(lying.equalsWithEpsilon(given(lying, PdfName.Btn, 1 shl 16)))
        assertTrue(standing.equalsWithEpsilon(given(standing, PdfName.Tx, 0)))
        assertEquals(0, missing)
    }

    @Test
    fun theCaptionOfAButtonGetsAFittingSizeWhereThePdfLeavesItOpen() {
        fun size(described: String, height: Float): Float = fieldGivenToMuPdf {
            put(PdfName.Rect, PdfArray(Rectangle(30f, 40f, 106f, height)))
            put(PdfName.FT, PdfName.Btn)
            put(PdfName.Ff, PdfNumber(1 shl 16))
            put(PdfName.DA, PdfString("/Sans $described Tf 0 g"))
            put(PdfName.MK, style(PdfName.CA to PdfString("SEND")))
        }.getAsString(PdfName.DA).value.split(" ")[1].toFloat()
        assertEquals(listOf(4f, 4f, 8f / 1.2f, 10f), listOf(6f, 8f, 12f, 16f).map { size("0", it) })
        assertEquals(9f, size("9", height = 8f))
        assertEquals(0, missing)
    }

    @Test
    fun aFieldThatCannotBeDrawnIsReportedAndLeavesTheOthersAlone() {
        val original = makePdf { pdf ->
            putForm(pdf)
            pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(baseWidget(40f).apply {
                put(PdfName.FT, PdfName.Tx)
                put(PdfName.V, PdfString("NOT DRAWN"))
            }))
            addWidget(pdf, PdfName.Tx, "STILL VISIBLE", 120f)
        }
        val withoutFolder = PdfVisibleAppearanceCopier(File(temporary.root, "missing"), { missing++ })
        assertEquals(listOf("BODY", "STILL VISIBLE"), lines(import(original, copier = withoutFolder)))
        assertEquals(1, missing)
    }

    @Test
    fun aFieldWithABrokenDescriptionOfItsLookStillShowsItsValue() {
        val unreadable = { pdf: PdfDocument -> PdfStream(byteArrayOf(1, 2)).apply { put(PdfName.Filter, PdfName("Unknown")) }.makeIndirect(pdf) }
        for (look in listOf("/Sans big Tf", "/Sans 12 Tf 0 g (", "/Sans 12 Tf 1 2 rg", "/Other 12 Tf", "")) {
            val original = makePdf { pdf ->
                putForm(pdf)
                for ((index, value) in listOf(PdfString("SHOWN"), unreadable(pdf)).withIndex()) {
                    pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(baseWidget(40f + index * 40f).apply {
                        put(PdfName.FT, PdfName.Tx)
                        put(PdfName.DA, PdfString(look))
                        put(PdfName.V, value)
                    }))
                }
            }
            val given = givenToMuPdf(original).single()
            assertEquals("SHOWN", given.shown())
            assertEquals("/$PLAIN 12.0", given.getAsString(PdfName.DA).value.substringBefore(" Tf"))
        }
        assertEquals(0, missing)
    }

    @Test
    fun theKeysTheRepairCarriesOverAreEnoughToDrawEveryField() {
        fun fields(reduced: Boolean) = makePdf { pdf ->
            val widgets = everyKindOfField(pdf).map { widget -> if (reduced) reducedToItsKeys(widget) else widget }
            pdf.getPage(1).pdfObject.put(PdfName.Annots, PdfArray(widgets.map { it.makeIndirect(pdf) }))
        }
        fun given(reduced: Boolean): List<String> = givenToMuPdf(fields(reduced)).onEach { it.remove(PdfName.P) }.map { "$it" }
        val whole = given(reduced = false)

        assertEquals(6, whole.toSet().size)
        assertEquals(whole, given(reduced = true))
        val stored = listOf(false, true).map { lines(import(fields(it), copier = copier(drawingGenerator()))).filterNot { line -> "GENERATED" in line } }
        assertEquals(List(2) { listOf("BODY", "EMPTY") }, stored)
    }

    private fun everyKindOfField(pdf: PdfDocument): List<PdfDictionary> {
        fun field(y: Float, type: PdfName, value: PdfObject, more: PdfDictionary.() -> Unit) = baseWidget(y).apply {
            put(PdfName.F, PdfNumber(FLAG_PRINT))
            put(PdfName.FT, type)
            put(PdfName.T, PdfString("field$y"))
            put(PdfName.V, value)
            put(PdfName.DA, PdfString("/Sans 11 Tf 0 0 1 rg"))
            put(PdfName.H, PdfName.N)
            more()
        }
        val look = PdfDictionary().apply {
            put(PdfName.BG, PdfArray(floatArrayOf(0.9f, 0.95f, 1f)))
            put(PdfName.BC, PdfArray(floatArrayOf(1f, 0f, 0f)))
        }
        val dashed = PdfDictionary().apply {
            put(PdfName.W, PdfNumber(3))
            put(PdfName.S, PdfName.D)
        }
        val choices = PdfArray(listOf("First", "Second", "Third").map(::PdfString))
        return listOf(
            field(40f, PdfName.Tx, PdfString("PLAIN")) {},
            field(80f, PdfName.Tx, PdfString("FRAMED")) {
                put(PdfName.MK, look)
                put(PdfName.BS, dashed)
                put(PdfName.Q, PdfNumber(2))
            },
            field(120f, PdfName.Tx, PdfString("COMB")) {
                put(PdfName.Ff, PdfNumber(1 shl 24))
                put(PdfName.MaxLen, PdfNumber(8))
            },
            field(160f, PdfName.Ch, PdfString("Second")) {
                put(PdfName.Opt, choices)
                put(PdfName.I, PdfArray(PdfNumber(1)))
                put(PdfName.TI, PdfNumber(1))
            },
            field(200f, PdfName.Ch, PdfString("Third")) {
                put(PdfName.Ff, PdfNumber(1 shl 17))
                put(PdfName.Opt, choices)
            },
            field(240f, PdfName.Btn, PdfName("Yes")) {
                put(PdfName.AS, PdfName("Yes"))
                put(PdfName.MK, PdfDictionary().apply { put(PdfName.CA, PdfString("8")) })
            },
            field(280f, PdfName.Btn, PdfName("Yes")) {
                put(PdfName.AS, PdfName("Off"))
                put(PdfName.AP, PdfDictionary().apply {
                    put(PdfName.N, PdfDictionary().apply {
                        put(PdfName("Yes"), appearance(pdf, "CHECKED"))
                        put(PdfName("Off"), appearance(pdf, "EMPTY"))
                    })
                })
            }
        )
    }

    private fun reducedToItsKeys(widget: PdfDictionary) = PdfDictionary().apply {
        for (key in (PdfAnnotationKeys.drawn + PdfAnnotationKeys.field).map(::PdfName)) widget.get(key)?.let { put(key, it) }
    }

    private fun drawnForms(imported: ByteArray): List<String> =
        PdfDocument(PdfReader(ByteArrayInputStream(imported))).use { pdf ->
            val forms = pdf.getPage(1).resources.pdfObject.getAsDictionary(PdfName.XObject) ?: PdfDictionary()
            forms.keySet().map { String(forms.getAsStream(it).bytes, Charsets.ISO_8859_1) }
        }

    @Test
    fun cropBoxOutsideMediaBoxGivesABlankPageWithoutAnnotations() {
        val original = makePdf { pdf ->
            pdf.getPage(1).setCropBox(Rectangle(700f, 900f, 100f, 100f))
            addWidget(pdf, PdfName.Tx, "OUTSIDE")
        }
        PdfDocument(PdfReader(ByteArrayInputStream(original))).use { source ->
            PdfDocument(PdfReader(ByteArrayInputStream(import(original)))).use { result ->
                val page = result.getPage(1)
                assertEquals(source.getPage(1).pageSize.toString(), page.pageSize.toString())
                assertEquals(page.pageSize.toString(), TestSheets.visibleBox(page).toString())
                assertEquals("", PdfTextExtractor.getTextFromPage(page).trim())
                assertTrue(page.annotations.isEmpty())
            }
        }
    }

    @Test
    fun importingStaticWorkingCopyDoesNotAddAnotherAppearanceLayer() {
        val original = makePdf { pdf -> addWidget(pdf, PdfName.Tx, "ONLY ONCE") }
        val first = import(original)
        val second = import(first)
        PdfDocument(PdfReader(ByteArrayInputStream(first))).use { a ->
            PdfDocument(PdfReader(ByteArrayInputStream(second))).use { b ->
                assertArrayEquals(a.getPage(1).contentBytes, b.getPage(1).contentBytes)
            }
        }
    }

    @Test
    fun radioOnStateIsGeneratedWhenItHasNoAppearance() {
        val original = makePdf { pdf ->
            val widget = baseWidget(40f).apply {
                put(PdfName.F, PdfNumber(FLAG_PRINT))
                put(PdfName.FT, PdfName.Btn)
                put(PdfName.Ff, PdfNumber(1 shl 15))
                put(PdfName.V, PdfName("Selected"))
                put(PdfName.AS, PdfName("Selected"))
            }
            pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(widget))
        }
        PdfDocument(PdfReader(ByteArrayInputStream(import(original, copier = copier(drawingGenerator()))))).use { pdf ->
            assertNotNull(pdf.getPage(1).resources.pdfObject.getAsDictionary(PdfName.XObject))
        }
    }

    @Test
    fun appearanceMatrixAndOffsetBoundsKeepNativeCoordinatesOnRotatedPages() {
        val original = makePdf { pdf ->
            pdf.getPage(1).setRotation(270).setCropBox(Rectangle(10f, 20f, 400f, 500f))
            val form = PdfFormXObject(Rectangle(10f, 20f, 200f, 30f))
            form.put(PdfName.Matrix, PdfArray(floatArrayOf(1f, 0f, 0f, 1f, 7f, 11f)))
            PdfCanvas(form, pdf).beginText().setFontAndSize(PdfFontFactory.createFont(), 10f)
                .moveText(13.0, 30.0).showText("POSITION").endText()
            val widget = baseWidget(40f).apply {
                put(PdfName.FT, PdfName.Tx)
                put(PdfName.AP, PdfDictionary().apply { put(PdfName.N, form.pdfObject) })
            }
            pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(widget))
        }
        PdfDocument(PdfReader(ByteArrayInputStream(import(original)))).use { pdf ->
            var found = false
            val listener = object : IEventListener {
                override fun eventOccurred(data: IEventData?, type: EventType?) {
                    if (data is TextRenderInfo && data.text == "POSITION") {
                        val position = data.baseline.startPoint
                        assertEquals(33f, position.get(0), 0.001f)
                        assertEquals(50f, position.get(1), 0.001f)
                        found = true
                    }
                }
                override fun getSupportedEvents(): Set<EventType> = setOf(EventType.RENDER_TEXT)
            }
            PdfCanvasProcessor(listener).processPageContent(pdf.getPage(1))
            assertTrue(found)
            assertEquals(270, pdf.getPage(1).rotation)
        }
    }

    @Test
    fun stressMixedPagesKeepTheExistingReopenAndFlushPattern() {
        val count = System.getProperty("reepdf.stressPages")?.toIntOrNull() ?: 0
        assumeTrue("Enabled explicitly for bounded-heap stress verification", count > 0)
        val sourceFile = temporary.newFile("many-pages.pdf")
        PdfDocument(PdfWriter(sourceFile.absolutePath)).use { pdf ->
            val font = pdf.addFont(PdfFontFactory.createFont())
            val shared = appearance(pdf, "VISIBLE BADGE")
            val defaults = PdfDictionary().apply {
                put(PdfName.Fields, PdfArray())
                put(PdfName.DA, PdfString("/Sans 12 Tf 0 g"))
                put(PdfName.DR, PdfDictionary().apply {
                    put(PdfName.Font, PdfDictionary().apply { put(PdfName("Sans"), font.pdfObject) })
                })
            }
            pdf.catalog.pdfObject.put(PdfName.AcroForm, defaults)
            for (index in 1..count) {
                val page = pdf.addNewPage()
                PdfCanvas(page).beginText().setFontAndSize(font, 12f)
                    .moveText(20.0, 700.0).showText("PAGE $index").endText()
                when (index % 10) {
                    0 -> {
                        val widget = baseWidget(40f).apply {
                            put(PdfName.F, PdfNumber(FLAG_PRINT))
                            put(PdfName.FT, PdfName.Tx)
                            put(PdfName.T, PdfString("value$index"))
                            put(PdfName.V, PdfString("VALUE $index"))
                        }
                        page.addAnnotation(PdfAnnotation.makeAnnotation(widget))
                        defaults.getAsArray(PdfName.Fields).add(widget)
                    }
                    1 -> {
                        val widget = baseWidget(40f).apply {
                            put(PdfName.FT, PdfName.Sig)
                            put(PdfName.AP, PdfDictionary().apply { put(PdfName.N, shared) })
                        }
                        page.addAnnotation(PdfAnnotation.makeAnnotation(widget))
                    }
                    2 -> {
                        val markup = baseWidget(40f).apply { put(PdfName.Subtype, PdfName.Highlight) }
                        page.addAnnotation(PdfAnnotation.makeAnnotation(markup))
                    }
                }
                page.flush()
            }
        }
        val destinationFile = temporary.newFile("imported.pdf")
        var peakHeap = 0L
        PdfDocument(PdfWriter(destinationFile.absolutePath)).use { destination ->
            destination.setFlushUnusedObjects(true)
            val batch = (System.getProperty("reepdf.stressBatch")?.toIntOrNull() ?: 10).coerceAtLeast(1)
            for (start in 1..count step batch) {
                val end = minOf(count, start + batch - 1)
                PdfDocument(PdfReader(sourceFile.absolutePath).setMemorySavingMode(true)).use { source ->
                    source.copyPagesTo(start, end, destination, copier(drawingGenerator()))
                    PdfCopySupport.flushCopiedObjects(destination, source)
                }
                for (page in start..end) destination.getPage(page).flush()
                val runtime = Runtime.getRuntime()
                peakHeap = maxOf(peakHeap, runtime.totalMemory() - runtime.freeMemory())
            }
        }
        PdfDocument(PdfReader(destinationFile.absolutePath).setMemorySavingMode(true)).use { result ->
            assertEquals(count, result.numberOfPages)
            assertTrue(PdfTextExtractor.getTextFromPage(result.getPage(count)).contains("GENERATED Widget"))
            assertTrue(result.getPage(count).annotations.isEmpty())
        }
        val chunk = temporary.newFile("xobject-chunk.pdf")
        val batch = (System.getProperty("reepdf.stressBatch")?.toIntOrNull() ?: 10).coerceAtLeast(1)
        for (start in 1..count step batch) {
            val end = minOf(count, start + batch - 1)
            PdfDocument(PdfReader(destinationFile.absolutePath).setMemorySavingMode(true)).use { source ->
                PdfDocument(PdfWriter(chunk.absolutePath)).use { output ->
                    output.setFlushUnusedObjects(true)
                    for (index in start..end) {
                        val target = output.addNewPage()
                        val sourcePage = source.getPage(index)
                        val form = sourcePage.copyAsFormXObject(output)
                        form.bBox = PdfArray(TestSheets.visibleBox(sourcePage))
                        PdfCanvas(target).addXObjectWithTransformationMatrix(form, 1f, 0f, 0f, 1f, 0f, 0f)
                        form.flush()
                        target.flush()
                    }
                }
            }
            PdfDocument(PdfReader(chunk.absolutePath).setMemorySavingMode(true)).use { result ->
                val text = PdfTextExtractor.getTextFromPage(result.lastPage)
                assertTrue(text.contains("PAGE $end"))
                if (end % 10 == 0) assertTrue(text.contains("GENERATED Widget"))
            }
            val runtime = Runtime.getRuntime()
            peakHeap = maxOf(peakHeap, runtime.totalMemory() - runtime.freeMemory())
        }
        println("Mixed PDF stress: pages=$count, peak sampled heap=$peakHeap, heap limit=${Runtime.getRuntime().maxMemory()}")
    }

    @Test
    fun suppliedMixedPdfsCanBeImportedWithReopenedSinglePageBatches() {
        val folder = TestPdfs.folder("Forms_and_annotations")
        val files = folder.walkTopDown().filter { it.isFile && it.extension.equals("pdf", true) }.sortedBy { it.path }.toList()
        assumeTrue("The Forms_and_annotations folder contains no PDF", files.isNotEmpty())
        val outputFolder = TestPdfs.outputFolder("Appearance_review")
        val combined = ByteArrayOutputStream()
        var totalPages = 0
        PdfDocument(PdfWriter(combined)).use { destination ->
            destination.setFlushUnusedObjects(true)
            for (file in files) {
                val pageCount = PdfDocument(PdfReader(file.absolutePath)).use { it.numberOfPages }
                val perFile = ByteArrayOutputStream()
                PdfDocument(PdfWriter(perFile)).use { document ->
                    document.setFlushUnusedObjects(true)
                    for (page in 1..pageCount) {
                        PdfDocument(PdfReader(file.absolutePath).setMemorySavingMode(true)).use { source ->
                            source.copyPagesTo(page, page, destination, PdfVisibleAppearanceCopier(temporary.root, generateAppearances = noMuPdf))
                            source.copyPagesTo(page, page, document, PdfVisibleAppearanceCopier(temporary.root, generateAppearances = noMuPdf))
                            destination.flushCopiedObjects(source)
                            document.flushCopiedObjects(source)
                        }
                        destination.lastPage.flush()
                        document.lastPage.flush()
                    }
                }
                val result = import(perFile.toByteArray(), asXObject = true)
                val outputName = file.relativeTo(folder).path.replace(File.separatorChar, '_')
                Files.write(File(outputFolder, outputName).toPath(), result)
                totalPages += pageCount
            }
        }
        PdfDocument(PdfReader(ByteArrayInputStream(combined.toByteArray()))).use { result ->
            assertEquals(totalPages, result.numberOfPages)
            for (page in 1..result.numberOfPages) assertTrue(result.getPage(page).annotations.isEmpty())
        }
    }

    private fun import(
        original: ByteArray,
        asXObject: Boolean = false,
        copier: PdfVisibleAppearanceCopier = PdfVisibleAppearanceCopier(temporary.root, generateAppearances = noMuPdf, textWidth = halfEm)
    ): ByteArray {
        val bytes = ByteArrayOutputStream()
        PdfDocument(PdfReader(ByteArrayInputStream(original)).setMemorySavingMode(true)).use { source ->
            PdfDocument(PdfWriter(bytes)).use { destination ->
                source.copyPagesTo(1, source.numberOfPages, destination, copier)
                PdfCopySupport.flushCopiedObjects(destination, source)
            }
        }
        if (!asXObject) return bytes.toByteArray()
        val output = ByteArrayOutputStream()
        PdfDocument(PdfReader(ByteArrayInputStream(bytes.toByteArray()))).use { source ->
            PdfDocument(PdfWriter(output)).use { destination ->
                for (index in 1..source.numberOfPages) {
                    val page = source.getPage(index)
                    val target = destination.addNewPage(PageSize(page.pageSize))
                    PdfCanvas(target).addXObjectAt(page.copyAsFormXObject(destination), 0f, 0f)
                }
            }
        }
        return output.toByteArray()
    }

    private fun makePdf(block: (PdfDocument) -> Unit): ByteArray {
        val bytes = ByteArrayOutputStream()
        PdfDocument(PdfWriter(bytes)).use { pdf ->
            val page = pdf.addNewPage()
            PdfCanvas(page).beginText().setFontAndSize(PdfFontFactory.createFont(), 12f)
                .moveText(20.0, 700.0).showText("BODY").endText()
            block(pdf)
        }
        return bytes.toByteArray()
    }

    private fun baseWidget(y: Float): PdfDictionary = PdfDictionary().apply {
        put(PdfName.Type, PdfName.Annot)
        put(PdfName.Subtype, PdfName.Widget)
        put(PdfName.Rect, PdfArray(Rectangle(30f, y, 200f, 30f)))
    }

    private fun addWidget(pdf: PdfDocument, type: PdfName, text: String, y: Float = 40f) {
        val widget = baseWidget(y).apply {
            put(PdfName.FT, type)
            put(PdfName.T, PdfString(text))
            put(PdfName.AP, PdfDictionary().apply { put(PdfName.N, appearance(pdf, text)) })
        }
        pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(widget))
    }

    private fun appearance(pdf: PdfDocument, text: String): PdfStream {
        val form = PdfFormXObject(Rectangle(0f, 0f, 200f, 30f))
        PdfCanvas(form, pdf).beginText().setFontAndSize(PdfFontFactory.createFont(), 10f)
            .moveText(3.0, 10.0).showText(text).endText()
        return form.pdfObject
    }

    private companion object {
        const val FLAG_INVISIBLE = 1
        const val FLAG_HIDDEN = 2
        const val FLAG_PRINT = 4
        const val FLAG_NO_VIEW = 32
        const val FLAG_LOCKED = 128
        val PLAIN = "Helvetica".take(4)
        const val DINGBATS = "ZaDb"
    }

    private fun assertOnlyFormXObjects(resources: PdfDictionary) {
        val objects = resources.getAsDictionary(PdfName.XObject)
        assertNotNull(objects)
        for (key in objects.keySet()) {
            val stream = objects.getAsStream(key)
            assertEquals(PdfName.Form, stream.getAsName(PdfName.Subtype))
            stream.getAsDictionary(PdfName.Resources)?.let {
                if (it.containsKey(PdfName.XObject)) assertOnlyFormXObjects(it)
            }
        }
    }
}
