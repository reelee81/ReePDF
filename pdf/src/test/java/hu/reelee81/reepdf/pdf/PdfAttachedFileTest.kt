package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfArray
import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfNumber
import hu.reelee81.reepdf.pdf.AttachedPdf.Kind
import hu.reelee81.reepdf.pdf.AttachedPdf.Length
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfAttachedFileTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val file by lazy { File(temp.root, "attached.pdf") }

    @Test
    fun aRepairFindsThePageOfTheDocumentWhereverTheFileIsCut() {
        for (kind in Kind.entries) for (length in Length.entries) for (isFirst in listOf(false, true)) {
            val pdf = AttachedPdf()
            if (isFirst) pdf.attach(kind, length)
            pdf.addPage(WIDTH)
            if (!isFirst) pdf.attach(kind, length)
            val inside = pdf.attached
            val cuts = listOf(inside step 37, inside.last - 5..inside.last + 18).flatten()

            assertEquals("$kind $length $isFirst", WIDTH, widthIn(pdf.bytes))
            for (size in cuts) assertEquals("$kind $length $isFirst $size", WIDTH.takeUnless { isFirst }, widthIn(pdf.bytes.copyOf(size)))
        }
    }

    @Test
    fun aBrokenObjectThatHoldsAnAttachedFileDoesNotTakeThePageAlong() {
        for (kind in Kind.entries) for (length in listOf(Length.RIGHT, Length.MISSING)) for (isFirst in listOf(false, true)) {
            val pdf = AttachedPdf()
            if (isFirst) pdf.attach(kind, length)
            pdf.addPage(WIDTH)
            if (!isFirst) pdf.attach(kind, length)
            assertEveryHeadCanBeLost(pdf, pdf.attached.first, "$kind $length $isFirst")
        }
    }

    @Test
    fun aBrokenObjectBeforeAnOrdinaryStreamDoesNotTakeTheNextOneAlong() {
        val pdf = AttachedPdf().apply { addPage(WIDTH, "0 g") }
        assertEveryHeadCanBeLost(pdf, pdf.bytes.toString(Charsets.ISO_8859_1).indexOf("0 g"), "ordinary")
    }

    @Test
    fun aWordThatIsLostInAnAttachedFileDoesNotTakeThePageAlong() {
        for (isFirst in listOf(false, true)) forEachLostWord { kind, lose ->
            val pdf = AttachedPdf()
            if (isFirst) pdf.attach(kind, Length.MISSING)
            pdf.addPage(WIDTH)
            if (!isFirst) pdf.attach(kind, Length.MISSING)
            for ((name, damaged) in lose(pdf)) assertEquals("$kind $isFirst $name", WIDTH, widthIn(damaged))
        }
    }

    @Test
    fun aWordThatIsLostInAnAttachedFileDoesNotHideTheEndBehindIt() {
        forEachLostWord { kind, lose ->
            val pdf = AttachedPdf()
            pdf.addPage(WIDTH)
            pdf.attach(kind, Length.RIGHT)
            pdf.save()
            for ((name, damaged) in lose(pdf)) {
                file.writeBytes(damaged + "9 0 obj\n<<>>\n".toByteArray())
                assertEquals("$kind $name", pdf.ends.single().toLong(), PdfRevisionRecovery.lastWholeSaveBeforeACut(file) {})
            }
        }
    }

    @Test
    fun thePageBetweenTwoAttachedFilesIsFound() {
        for (first in Kind.entries) for (second in Kind.entries) {
            val pdf = AttachedPdf()
            pdf.attach(first, Length.MISSING)
            pdf.addPage(WIDTH)
            pdf.attach(second, Length.MISSING, number = 9)

            assertEquals("$first $second", WIDTH, widthIn(pdf.bytes))
        }
    }

    @Test
    fun theWordsOfAnAttachedFileAreFoundWhereverTheyFallAmongTheBlocks() {
        for (kind in listOf(Kind.NESTED, Kind.TWO_SAVES)) {
            val size = AttachedPdf().apply { attach(kind, Length.MISSING) }.attached.count()
            for (filling in 4096 - size - 10..4096 + 10) {
                val pdf = AttachedPdf()
                pdf.attach(kind, Length.MISSING, filling = filling)
                pdf.addPage(WIDTH)
                assertEquals("$kind $filling", WIDTH, widthIn(pdf.bytes))
            }
            for (filling in 64 * 1024 - size - 900..64 * 1024 + 10 step 3) {
                val pdf = AttachedPdf()
                pdf.addPage(WIDTH)
                pdf.save()
                pdf.attach(kind, Length.RIGHT, filling = filling)
                file.writeBytes(pdf.bytes)
                assertEquals("$kind $filling", pdf.ends.single().toLong(), PdfRevisionRecovery.lastWholeSaveBeforeACut(file) {})
            }
        }
    }

    @Test
    fun aCutInALaterSaveLeadsBackWhateverIsAttached() {
        for (kind in Kind.entries) for (isFirst in listOf(false, true)) {
            val pdf = AttachedPdf()
            pdf.attach(kind, Length.RIGHT)
            pdf.addPage(WIDTH)
            pdf.save()
            if (isFirst) pdf.attach(kind, Length.RIGHT)
            pdf.addPage(WIDTH + 1)
            if (!isFirst) pdf.attach(kind, Length.RIGHT)
            pdf.save()
            val (firstObject, lastTable) = listOf(pdf.firstLaterObject, pdf.tables.last())
            val sizes = listOf(0..pdf.size step 11, pdf.attached.last - 3..pdf.attached.last + 12, listOf(firstObject - 1, firstObject, lastTable - 1, lastTable, pdf.size)).flatten()

            for (size in sizes) {
                file.writeBytes(pdf.bytes.copyOf(size))
                val expected = pdf.ends.first().toLong().takeIf { size in firstObject until lastTable }
                assertEquals("$kind $isFirst $size", expected, PdfRevisionRecovery.lastWholeSaveBeforeACut(file) {})
            }
        }
    }

    private fun assertEveryHeadCanBeLost(pdf: AttachedPdf, data: Int, message: String) {
        val text = pdf.bytes.toString(Charsets.ISO_8859_1)
        val end = text.lastIndexOf("\nstream", data)
        val start = text.lastIndexOf('\n', text.lastIndexOf(" 0 obj", end)) + 1
        for (place in start until end) {
            assertEquals("$message $place", WIDTH, widthIn(pdf.bytes.also { it[place] = 'X'.code.toByte() }))
        }
    }

    private fun forEachLostWord(check: (kind: Kind, lose: (AttachedPdf) -> List<Pair<String, ByteArray>>) -> Unit) {
        val (open, close, both, end) = listOf(">>\nstream", "endstream", "\nendstream\nendobj", "%%EOF")
        val lost = mapOf(
            Kind.ONE_SAVE to listOf(open, close, both, end), Kind.TWO_SAVES to listOf(open, close, both, end), Kind.PADDED to listOf(open, close, both, end),
            Kind.FORM_TABLE to listOf(open, close, both, end), Kind.NESTED to listOf(end), Kind.FORM_DATA to listOf(close, end), Kind.TEXT to listOf(end)
        )
        for ((kind, words) in lost) for (word in words) check(kind) { pdf ->
            val text = pdf.bytes.toString(Charsets.ISO_8859_1)
            val places = Regex.fromLiteral(word).findAll(text).map { it.range }.filter { it.first >= pdf.attached.first && it.last <= pdf.attached.last }.toList()
            check(places.isNotEmpty()) { "No $word in $kind" }
            places.map { place -> "$word at ${place.first}" to text.replaceRange(place, " ".repeat(word.length)).toByteArray(Charsets.ISO_8859_1) }
        }
    }

    private fun widthIn(bytes: ByteArray): Int? {
        file.writeBytes(bytes)
        return PdfObjectSource.open(file).use { source ->
            if (source.pages.isEmpty()) return null
            val page = PdfObjectSource.Loaded().also { source.loadPage(0, it) }.toObject() as? PdfDictionary
            ((page?.get(PdfName("MediaBox")) as? PdfArray)?.elementAt(2) as? PdfNumber)?.intValue()
        }
    }

    private companion object {
        const val WIDTH = 300
    }
}
