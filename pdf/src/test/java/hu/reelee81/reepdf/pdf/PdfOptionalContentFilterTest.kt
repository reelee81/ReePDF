package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.font.PdfFontFactory
import com.itextpdf.kernel.geom.Rectangle
import com.itextpdf.kernel.pdf.PdfArray
import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfNumber
import com.itextpdf.kernel.pdf.PdfObject
import com.itextpdf.kernel.pdf.PdfReader
import com.itextpdf.kernel.pdf.PdfString
import com.itextpdf.kernel.pdf.PdfWriter
import com.itextpdf.kernel.pdf.annot.PdfAnnotation
import com.itextpdf.kernel.pdf.canvas.PdfCanvas
import com.itextpdf.kernel.pdf.canvas.parser.EventType
import com.itextpdf.kernel.pdf.canvas.parser.PdfCanvasProcessor
import com.itextpdf.kernel.pdf.canvas.parser.data.IEventData
import com.itextpdf.kernel.pdf.canvas.parser.data.TextRenderInfo
import com.itextpdf.kernel.pdf.canvas.parser.listener.IEventListener
import com.itextpdf.kernel.pdf.layer.IPdfOCG
import com.itextpdf.kernel.pdf.layer.PdfLayer
import com.itextpdf.kernel.pdf.layer.PdfLayerMembership
import com.itextpdf.kernel.pdf.layer.PdfVisibilityExpression
import com.itextpdf.kernel.pdf.xobject.PdfFormXObject
import hu.reelee81.reepdf.core.SourcePartPlan
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class PdfOptionalContentFilterTest(private val importsAlone: Boolean) {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun contentOnHiddenLayersIsRemovedAndTheRestIsKept() {
        val original = makePdf { pdf, canvas ->
            val shown = PdfLayer("Shown", pdf)
            val hidden = PdfLayer("Hidden", pdf).apply { isOn = false }
            text(canvas, "BODY", 700f)
            canvas.beginLayer(shown)
            text(canvas, "SHOWN LAYER", 660f)
            canvas.endLayer()
            canvas.beginLayer(hidden)
            text(canvas, "HIDDEN LAYER", 620f)
            canvas.rectangle(20.0, 500.0, 100.0, 50.0).fill()
            canvas.endLayer()
            text(canvas, "AFTER", 580f)
        }
        val text = visibleText(import(original))
        assertTrue(text.contains("BODY"))
        assertTrue(text.contains("SHOWN LAYER"))
        assertTrue(text.contains("AFTER"))
        assertFalse(text.contains("HIDDEN LAYER"))
    }

    @Test
    fun hiddenFormsAndHiddenSectionsInsideFormsAreRemoved() {
        val original = makePdf { pdf, canvas ->
            val hidden = PdfLayer("Hidden", pdf).apply { isOn = false }
            val hiddenForm = PdfFormXObject(Rectangle(0f, 0f, 200f, 30f))
            text(PdfCanvas(hiddenForm, pdf), "HIDDEN FORM", 10f)
            hiddenForm.setLayer(hidden)
            val mixedForm = PdfFormXObject(Rectangle(0f, 0f, 200f, 60f))
            PdfCanvas(mixedForm, pdf).also {
                it.beginLayer(hidden)
                text(it, "NESTED HIDDEN", 40f)
                it.endLayer()
                text(it, "NESTED SHOWN", 10f)
            }
            canvas.addXObjectAt(hiddenForm, 20f, 400f)
            canvas.addXObjectAt(mixedForm, 20f, 300f)
        }
        val text = visibleText(import(original))
        assertFalse(text.contains("HIDDEN FORM"))
        assertFalse(text.contains("NESTED HIDDEN"))
        assertTrue(text.contains("NESTED SHOWN"))
    }

    @Test
    fun visibilityExpressionsAndPoliciesAreEvaluated() {
        val original = makePdf { pdf, canvas ->
            val a = PdfLayer("A", pdf)
            val c = PdfLayer("C", pdf).apply { isOn = false }
            val aAndNotC = PdfLayerMembership(pdf).apply {
                setVisibilityExpression(PdfVisibilityExpression(PdfName("And")).apply {
                    addOperand(a)
                    addOperand(PdfVisibilityExpression(PdfName("Not")).apply { addOperand(c) })
                })
            }
            val notA = PdfLayerMembership(pdf).apply {
                setVisibilityExpression(PdfVisibilityExpression(PdfName("Not")).apply { addOperand(a) })
            }
            val allOff = PdfLayerMembership(pdf).apply {
                addLayer(a)
                setVisibilityPolicy(PdfName("AllOff"))
            }
            canvas.beginLayer(aAndNotC)
            text(canvas, "A AND NOT C", 700f)
            canvas.endLayer()
            canvas.beginLayer(notA)
            text(canvas, "NOT A", 660f)
            canvas.endLayer()
            canvas.beginLayer(allOff)
            text(canvas, "ALL OFF", 620f)
            canvas.endLayer()
        }
        assertEquals(listOf("A AND NOT C"), visibleLines(import(original)))
    }

    @Test
    fun whatALayerShowsOnTheScreenIsKept() {
        val original = makePdf { pdf, canvas ->
            text(canvas, "BODY", 700f)
            onLayer(canvas, layer(pdf, on = true, view = true, print = true), "ORDINARY LAYER", 660f)
            onLayer(canvas, layer(pdf, on = true, print = false), "NOT PRINTED", 620f)
            onLayer(canvas, layer(pdf, on = false, view = true, print = false), "SHOWN BY ITS VIEW STATE", 580f)
            onLayer(canvas, layer(pdf, on = true, view = false, print = false), "HIDDEN BY ITS VIEW STATE", 540f)
            onLayer(canvas, layer(pdf, on = false, view = false, print = false), "HIDDEN EVERYWHERE", 500f)
        }
        assertEquals(
            listOf("BODY", "ORDINARY LAYER", "NOT PRINTED", "SHOWN BY ITS VIEW STATE"),
            visibleLines(import(original))
        )
    }

    @Test
    fun whatALayerShowsOnPaperIsKeptNextToTheScreenVersion() {
        val original = makePdf { pdf, canvas ->
            text(canvas, "BODY", 700f)
            val printed = layer(pdf, on = false, view = false, print = true)
            onLayer(canvas, printed, "PRINTED VERSION", 660f)
            onLayer(canvas, layer(pdf, on = true, print = false), "SCREEN VERSION", 620f)
            onLayer(canvas, layer(pdf, on = false), "HIDDEN EVERYWHERE", 580f)
            annotate(pdf, PdfName.Stamp, 40f, form(pdf, "PRINTED STAMP"), printed)
        }
        assertEquals(
            listOf("BODY", "PRINTED VERSION", "SCREEN VERSION", "PRINTED STAMP"),
            visibleLines(import(original))
        )
    }

    @Test
    fun membershipsAreShownIfTheirLayersShowThemOnTheScreenOrOnPaper() {
        fun shown(makeLayer: (PdfDocument) -> PdfLayer): List<String> = visibleLines(import(makePdf { pdf, canvas ->
            val layer = makeLayer(pdf)
            fun expression(vararg operators: String) = PdfLayerMembership(pdf).apply {
                setVisibilityExpression(
                    operators.map { PdfVisibilityExpression(PdfName(it)) }.also { nested ->
                        nested.last().addOperand(layer)
                        nested.zipWithNext { outer, inner -> outer.addOperand(inner) }
                    }.first()
                )
            }
            fun policy(name: String) = PdfLayerMembership(pdf).apply {
                addLayer(layer)
                setVisibilityPolicy(PdfName(name))
            }
            onLayer(canvas, policy("AllOn"), "ALL ON", 700f)
            onLayer(canvas, policy("AllOff"), "ALL OFF", 660f)
            onLayer(canvas, expression("And"), "AND", 620f)
            onLayer(canvas, expression("Not"), "NOT", 580f)
            onLayer(canvas, expression("Not", "Not"), "NOT NOT", 540f)
        }))
        assertEquals(listOf("ALL ON", "AND", "NOT NOT"), shown { layer(it, on = true) })
        assertEquals(listOf("ALL OFF", "NOT"), shown { layer(it, on = false, view = false, print = false) })
        val everything = listOf("ALL ON", "ALL OFF", "AND", "NOT", "NOT NOT")
        assertEquals(everything, shown { layer(it, on = true, print = false) })
        assertEquals(everything, shown { layer(it, on = false, print = true) })
    }

    @Test
    fun aLayerMissingFromTheListOfLayersIsShown() {
        val original = makePdf { pdf, canvas ->
            onLayer(canvas, layer(pdf, on = false), "HIDDEN", 700f)
            val unlisted = PdfDictionary().apply {
                put(PdfName.Type, PdfName.OCG)
                put(PdfName.Name, PdfString("Unlisted"))
                makeIndirect(pdf)
            }
            canvas.beginMarkedContent(PdfName.OC, unlisted)
            text(canvas, "UNLISTED", 660f)
            canvas.endMarkedContent()
        }
        assertEquals(listOf("UNLISTED"), visibleLines(import(original)))
        val offByDefault = changed(original) {
            it.getAsDictionary(PdfName.OCProperties).getAsDictionary(PdfName.D).put(PdfName("BaseState"), PdfName.OFF)
        }
        assertEquals(listOf("UNLISTED"), visibleLines(import(offByDefault)))
    }

    @Test
    fun theAutomationOfTheDocumentDecidesOnlyAboutItsOwnLayers() {
        for (event in listOf("View", "Print")) {
            val original = makePdf { pdf, canvas ->
                val automatic = if (event == "View") layer(pdf, on = false, view = true) else layer(pdf, on = false, print = true)
                val left = if (event == "View") layer(pdf, on = true, view = false) else layer(pdf, on = true, print = false)
                val both = PdfLayerMembership(pdf).apply {
                    setVisibilityExpression(PdfVisibilityExpression(PdfName("And")).apply {
                        addOperand(automatic)
                        addOperand(left)
                    })
                }
                onLayer(canvas, both, "BOTH", 700f)
            }
            fun automated(layers: Int) = changed(original) { catalog ->
                val automation = catalog.getAsDictionary(PdfName.OCProperties).getAsDictionary(PdfName.D).getAsArray(PdfName("AS")).getAsDictionary(0)
                assertEquals(event, automation.getAsName(PdfName("Event")).value)
                val listed = automation.getAsArray(PdfName.OCGs)
                while (listed.size() > layers) listed.remove(listed.size() - 1)
            }
            assertEquals(listOf("BOTH"), visibleLines(import(automated(layers = 1))))
            assertEquals(emptyList<String>(), visibleLines(import(automated(layers = 2))))
        }
    }

    @Test
    fun whatIsKeptNoLongerDependsOnItsLayers() {
        val offSomewhere: List<(PdfDocument) -> PdfLayer> = listOf(
            { layer(it, on = true, print = false) },
            { layer(it, on = true, view = false) },
            { layer(it, on = false, print = true) },
            { PdfLayer("Not exported", it).apply { setExport(false) } },
            { PdfLayer("Design", it).apply { setIntents(listOf(PdfName.Design)) } }
        )
        for (make in offSomewhere) {
            val original = makePdf { pdf, canvas ->
                val layer = make(pdf)
                val member = PdfLayerMembership(pdf).apply { addLayer(layer) }
                val expression = PdfLayerMembership(pdf).apply {
                    setVisibilityExpression(PdfVisibilityExpression(PdfName("And")).apply { addOperand(layer) })
                }
                onLayer(canvas, layer, "DRAWING", 700f)
                onLayer(canvas, member, "MEMBER", 660f)
                onLayer(canvas, expression, "EXPRESSION", 620f)
                canvas.addXObjectAt(formOn(pdf, layer, "FORM"), 20f, 400f)
                annotate(pdf, PdfName.Stamp, 40f, formOn(pdf, layer, "STAMP"))
            }
            val result = import(original)
            assertEquals(listOf("DRAWING", "MEMBER", "EXPRESSION", "FORM", "STAMP"), visibleLines(result))
            assertEquals(emptyList<String>(), conditions(result))
        }
    }

    @Test
    fun aDocumentWithoutItsListOfLayersIsShownWhole() {
        val original = makePdf { pdf, canvas ->
            val nowhere = layer(pdf, on = true, view = false, print = false)
            val hidden = PdfLayerMembership(pdf).apply {
                addLayer(nowhere)
                setVisibilityPolicy(PdfName("AllOff"))
            }
            onLayer(canvas, layer(pdf, on = true, print = false), "NOT PRINTED", 700f)
            onLayer(canvas, nowhere, "SHOWN NOWHERE", 660f)
            onLayer(canvas, hidden, "MEMBER", 620f)
            annotate(pdf, PdfName.Stamp, 40f, formOn(pdf, layer(pdf, on = true, print = false), "STAMP"))
        }
        val result = import(changed(original) { it.remove(PdfName.OCProperties) })
        assertEquals(listOf("NOT PRINTED", "SHOWN NOWHERE", "MEMBER", "STAMP"), visibleLines(result))
        assertEquals(emptyList<String>(), conditions(result))
    }

    @Test
    fun aLayerThatDoesNotSayWhatItIsDecidesNothing() {
        val original = makePdf { pdf, canvas ->
            val layer = layer(pdf, on = true, print = false)
            val hidden = layer(pdf, on = false)
            onLayer(canvas, layer, "LAYER", 700f)
            onLayer(canvas, PdfLayerMembership(pdf).apply { addLayer(hidden) }.apply { pdfObject.remove(PdfName.Type) }, "MEMBER", 660f)
            layer.pdfObject.remove(PdfName.Type)
        }
        val result = import(original)
        assertEquals(listOf("LAYER", "MEMBER"), visibleLines(result))
        PdfDocument(PdfReader(ByteArrayInputStream(result))).use { pdf ->
            val dictionaries = (1 until pdf.numberOfPdfObjects).mapNotNull { pdf.getPdfObject(it) as? PdfDictionary }
            assertTrue(dictionaries.none { it.containsKey(PdfName.Usage) })
        }
    }

    @Test
    fun whatIsHiddenInsideTheAppearanceOfAnAnnotationIsRemoved() {
        val original = makePdf { pdf, canvas ->
            text(canvas, "BODY", 700f)
            val hidden = layer(pdf, on = false)
            val appearance = PdfFormXObject(Rectangle(0f, 0f, 200f, 60f))
            PdfCanvas(appearance, pdf).also {
                text(it, "STAMP", 40f)
                onLayer(it, hidden, "HIDDEN PART", 20f)
                it.addXObjectAt(formOn(pdf, hidden, "HIDDEN FORM"), 0f, 0f)
            }
            annotate(pdf, PdfName.Stamp, 40f, appearance)
            annotate(pdf, PdfName.Widget, 120f, appearance)
        }
        assertEquals(listOf("BODY", "STAMP", "STAMP"), visibleLines(import(original)))
    }

    @Test
    fun aLayerThatIsNotMeantForViewingHidesNothing() {
        fun shown(intents: PdfObject): List<String> = visibleLines(import(makePdf { pdf, canvas ->
            text(canvas, "BODY", 700f)
            val layer = layer(pdf, on = false)
            layer.pdfObject.put(PdfName.Intent, intents)
            onLayer(canvas, layer, "LAYER", 660f)
        }))
        fun names(vararg intents: PdfName) = PdfArray(intents.toList())
        for (intents in listOf(PdfName.Design, names(PdfName.Design), names())) assertEquals(listOf("BODY", "LAYER"), shown(intents))
        for (intents in listOf(PdfName.View, PdfName.All, names(PdfName.Design, PdfName.View), names(PdfName.All))) {
            assertEquals(listOf("BODY"), shown(intents))
        }
    }

    @Test
    fun aLayerIsShownIfItsOwnStateTurnsItOnWithoutTheAutomationOfTheDocument() {
        fun shown(draw: (PdfDocument, PdfCanvas) -> Unit): List<String> =
            visibleLines(import(changed(makePdf(draw)) { it.getAsDictionary(PdfName.OCProperties).getAsDictionary(PdfName.D).remove(PdfName("AS")) }))
        assertEquals(listOf("ON THE SCREEN", "ON PAPER"), shown { pdf, canvas ->
            onLayer(canvas, layer(pdf, on = false, view = true, print = false), "ON THE SCREEN", 700f)
            onLayer(canvas, layer(pdf, on = false, print = true), "ON PAPER", 660f)
            onLayer(canvas, layer(pdf, on = false, view = false, print = false), "NOWHERE", 620f)
        })
        assertEquals(listOf("ON PAPER ONLY"), shown { pdf, canvas ->
            val printed = layer(pdf, on = false, print = true)
            val notViewed = layer(pdf, on = true, view = false)
            val both = PdfLayerMembership(pdf).apply {
                setVisibilityExpression(PdfVisibilityExpression(PdfName("And")).apply {
                    addOperand(printed)
                    addOperand(PdfVisibilityExpression(PdfName("Not")).apply { addOperand(notViewed) })
                })
            }
            onLayer(canvas, both, "ON PAPER ONLY", 700f)
        })
    }

    @Test
    fun annotationsOnHiddenLayersAreNotPainted() {
        val original = makePdf { pdf, canvas ->
            text(canvas, "BODY", 700f)
            annotate(pdf, PdfName.Stamp, 40f, form(pdf, "LAYER NOTE"), layer(pdf, on = false))
        }
        assertEquals(listOf("BODY"), visibleLines(import(original)))
    }

    @Test
    fun buttonsAndNotesOnALayerForTheScreenArePainted() {
        val original = makePdf { pdf, canvas ->
            val notPrinted = layer(pdf, on = true, view = true, print = false)
            val membership = PdfLayerMembership(pdf).apply { addLayer(notPrinted) }
            onLayer(canvas, notPrinted, "FRAME", 700f)
            annotate(pdf, PdfName.Widget, 40f, form(pdf, "PRINT BUTTON"), notPrinted)
            annotate(pdf, PdfName.Stamp, 80f, form(pdf, "SCREEN NOTE"), membership)
            annotate(pdf, PdfName.Stamp, 120f, form(pdf, "PRINTED NOTE"), layer(pdf, on = true, print = true))
        }
        assertEquals(listOf("FRAME", "PRINT BUTTON", "SCREEN NOTE", "PRINTED NOTE"), visibleLines(import(original)))
    }

    @Test
    fun visibleInlineImagesAreCopiedByteForByte() {
        val image = "q 20 0 0 10 100 100 cm BI /W 2 /H 1 /CS /G /BPC 8 ID ".toByteArray(Charsets.ISO_8859_1) +
            byteArrayOf(0, 0xFF.toByte()) + " EI Q\n".toByteArray(Charsets.ISO_8859_1)
        val original = makePdf { pdf, canvas ->
            val hidden = PdfLayer("Hidden", pdf).apply { isOn = false }
            canvas.beginLayer(hidden)
            text(canvas, "HIDDEN LAYER", 620f)
            canvas.endLayer()
            canvas.contentStream.outputStream.writeBytes(image)
        }
        val result = import(original)
        assertFalse(visibleText(result).contains("HIDDEN LAYER"))
        PdfDocument(PdfReader(ByteArrayInputStream(result))).use { pdf ->
            assertTrue(indexOf(pdf.getPage(1).contentBytes, image) >= 0)
        }
    }

    @Test
    fun pagesWithoutHiddenContentKeepTheirContentUnchanged() {
        val original = makePdf { pdf, canvas ->
            val notPrinted = layer(pdf, on = true, print = false)
            onLayer(canvas, layer(pdf, on = true), "SHOWN LAYER", 660f)
            onLayer(canvas, notPrinted, "NOT PRINTED", 620f)
            onLayer(canvas, layer(pdf, on = false, print = true), "PRINTED", 580f)
            onLayer(canvas, PdfLayerMembership(pdf).apply { addLayer(notPrinted) }, "MEMBER", 540f)
        }
        PdfDocument(PdfReader(ByteArrayInputStream(original))).use { source ->
            PdfDocument(PdfReader(ByteArrayInputStream(import(original)))).use { result ->
                assertArrayEquals(source.getPage(1).contentBytes, result.getPage(1).contentBytes)
            }
        }
    }

    private fun makePdf(block: (PdfDocument, PdfCanvas) -> Unit): ByteArray {
        val bytes = ByteArrayOutputStream()
        PdfDocument(PdfWriter(bytes)).use { pdf ->
            val canvas = PdfCanvas(pdf.addNewPage())
            block(pdf, canvas)
        }
        return bytes.toByteArray()
    }

    private fun text(canvas: PdfCanvas, value: String, y: Float) {
        canvas.beginText().setFontAndSize(PdfFontFactory.createFont(), 12f)
            .moveText(20.0, y.toDouble()).showText(value).endText()
    }

    private fun layer(pdf: PdfDocument, on: Boolean, view: Boolean? = null, print: Boolean? = null) =
        PdfLayer("Layer", pdf).apply {
            isOn = on
            view?.let { setView(it) }
            print?.let { setPrint("Print", it) }
        }

    private fun onLayer(canvas: PdfCanvas, layer: IPdfOCG, value: String, y: Float) {
        canvas.beginLayer(layer)
        text(canvas, value, y)
        canvas.endLayer()
    }

    private fun form(pdf: PdfDocument, value: String) =
        PdfFormXObject(Rectangle(0f, 0f, 200f, 30f)).also { text(PdfCanvas(it, pdf), value, 10f) }

    private fun formOn(pdf: PdfDocument, layer: PdfLayer, value: String) =
        PdfFormXObject(Rectangle(0f, 0f, 200f, 30f)).also {
            onLayer(PdfCanvas(it, pdf), layer, value, 10f)
            it.setLayer(layer)
        }

    private fun annotate(pdf: PdfDocument, subtype: PdfName, y: Float, appearance: PdfFormXObject, layer: IPdfOCG? = null) {
        assumeFalse("the new way does not draw annotations yet", importsAlone)
        val annotation = PdfDictionary().apply {
            put(PdfName.Type, PdfName.Annot)
            put(PdfName.Subtype, subtype)
            put(PdfName.Rect, PdfArray(Rectangle(30f, y, 200f, 30f)))
            put(PdfName.F, PdfNumber(4))
            put(PdfName.AP, PdfDictionary().apply { put(PdfName.N, appearance.pdfObject) })
        }
        pdf.getPage(1).addAnnotation(PdfAnnotation.makeAnnotation(annotation).apply { if (layer != null) setLayer(layer) })
    }

    private fun changed(original: ByteArray, change: (PdfDictionary) -> Unit): ByteArray {
        val bytes = ByteArrayOutputStream()
        PdfDocument(PdfReader(ByteArrayInputStream(original)), PdfWriter(bytes)).use { change(it.catalog.pdfObject) }
        return bytes.toByteArray()
    }

    private fun conditions(pdfBytes: ByteArray): List<String> = PdfDocument(PdfReader(ByteArrayInputStream(pdfBytes))).use { pdf ->
        val dictionaries = (1 until pdf.numberOfPdfObjects).mapNotNull { pdf.getPdfObject(it) as? PdfDictionary }
        val layers = dictionaries.filter { it.getAsName(PdfName.Type) in setOf(PdfName.OCG, PdfName.OCMD) }
        assertTrue(layers.isNotEmpty())
        val config = pdf.catalog.pdfObject.getAsDictionary(PdfName.OCProperties)?.getAsDictionary(PdfName.D)
        layers.flatMap { layer -> layer.keySet() - setOf(PdfName.Type, PdfName.Name) }.map { it.value } +
            listOf("OFF", "AS").filter { config?.containsKey(PdfName(it)) == true }
    }

    private fun import(original: ByteArray): ByteArray {
        val folder = temporary.newFolder()
        val incoming = File(folder, "incoming.pdf").apply { writeBytes(original) }
        val parts = PdfSourceParts.empty(File(folder, "source_temp"))
        val plan = SourcePartPlan.append(parts.layout, listOf(SourcePartPlan.Piece.Incoming(0, 0, 0)))
        if (importsAlone) return PdfImportSource.open(incoming, null, "no pages").use { parts.add(plan, it, NoProgress) }.file(0).readBytes()
        val inputs = PdfSourceParts.Inputs(incoming = listOf(PdfSourceParts.Incoming(incoming, null)), copierDir = folder)
        return parts.write(plan, 1, NoProgress, inputs).file(0).readBytes()
    }

    private object NoProgress : PdfProgress {
        override fun advance(units: Int) = Unit
        override fun idle() = Unit
    }

    private fun visibleLines(pdfBytes: ByteArray): List<String> = visibleText(pdfBytes).lines().filter { it.isNotEmpty() }

    private fun visibleText(pdfBytes: ByteArray): String {
        if (importsAlone) return drawnText(File(temporary.root, "drawn.pdf").apply { writeBytes(pdfBytes) })
        val builder = StringBuilder()
        PdfDocument(PdfReader(ByteArrayInputStream(pdfBytes))).use { pdf ->
            val listener = object : IEventListener {
                override fun eventOccurred(data: IEventData?, type: EventType?) {
                    if (data is TextRenderInfo && data.textRenderMode != 3) builder.append(data.text).append('\n')
                }

                override fun getSupportedEvents(): Set<EventType> = setOf(EventType.RENDER_TEXT)
            }
            PdfCanvasProcessor(listener).processPageContent(pdf.getPage(1))
        }
        return builder.toString()
    }

    private fun drawnText(file: File): String {
        val document = MuPdfStart.document(file.path)
        val page = document.loadPage(0)
        val text = page.toStructuredText()
        return text.asText().also {
            text.destroy()
            page.destroy()
            document.destroy()
        }
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (start in 0..haystack.size - needle.size) {
            for (index in needle.indices) if (haystack[start + index] != needle[index]) continue@outer
            return start
        }
        return -1
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "alone: {0}")
        fun ways() = listOf(false, true)
    }
}
