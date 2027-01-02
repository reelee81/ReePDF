package hu.reelee81.reepdf.pdf

internal class AttachedPdf(private val before: String = "") {
    enum class Kind { ONE_SAVE, TWO_SAVES, NESTED, NESTED_HEADER, HEADER, SPACED, PADDED, FORM_DATA, FORM_TABLE, TEXT }

    enum class Length { RIGHT, REFERRED, SMALL, LARGE, MISSING }

    private val text = StringBuilder(before).append("%PDF-1.7\n")
    private val places = sortedMapOf<Int, Int>()
    private var numbers = sortedSetOf<Int>()
    private var previous: Int? = null

    val bytes: ByteArray get() = text.toString().toByteArray(Charsets.ISO_8859_1)
    val size: Int get() = text.length
    val ends = ArrayList<Int>()
    val tables = ArrayList<Int>()
    var firstLaterObject = 0
        private set
    var attached = 0..0
        private set

    fun add(number: Int, body: String) {
        places[number] = text.length - before.length
        numbers += number
        text.append("$number 0 obj\n")
        if (numbers.size == 1) firstLaterObject = text.length - 1
        text.append("$body\nendobj\n")
    }

    fun addPage(width: Int, drawing: String = "0 g 5 5 20 20 re f") {
        add(4, RawPdf.stream(drawing))
        add(1, "<</Type/Catalog/Pages 2 0 R>>")
        add(2, "<</Type/Pages/Kids[3 0 R]/Count 1>>")
        add(3, "<</Type/Page/Parent 2 0 R/MediaBox[0 0 $width 90]/Contents 4 0 R/Resources<<>>>>")
        add(5, RawPdf.stream("1 g"))
    }

    fun attach(kind: Kind, length: Length, number: Int = 7, filling: Int = 0) {
        val content = contentOf(kind, filling)
        val written = when (length) {
            Length.RIGHT -> "/Length ${content.length}"
            Length.REFERRED -> "/Length ${number + 1} 0 R"
            Length.SMALL -> "/Length ${content.length / 3}"
            Length.LARGE -> "/Length ${content.length + 5000}"
            Length.MISSING -> ""
        }
        add(number, "<</Type/EmbeddedFile$written>>\nstream\n$content\nendstream")
        val start = text.lastIndexOf(content)
        attached = start until start + content.length
        if (length == Length.REFERRED) add(number + 1, "${content.length}")
    }

    fun save() {
        val table = text.length - before.length
        text.append("xref\n")
        tables += text.length - 1
        for (number in numbers) text.append("$number 1\n${"${places[number]}".padStart(10, '0')} 00000 n \n")
        text.append("trailer\n<</Size ${places.lastKey() + 1}/Root 1 0 R${previous?.let { "/Prev $it" }.orEmpty()}>>\nstartxref\n$table\n%%EOF")
        ends += text.length
        text.append("\n")
        previous = table
        numbers = sortedSetOf()
    }

    companion object {
        private const val ATTACHED_WIDTH = 50

        private fun contentOf(kind: Kind, filling: Int): String {
            if (kind == Kind.TEXT) return "12 dict begin\nend\n%%EndResource\n%%EOF"
            if (kind == Kind.HEADER) return "%PDF-1.7\n"
            if (kind == Kind.FORM_DATA || kind == Kind.FORM_TABLE) {
                val objects = listOf("<</Type/Catalog/FDF<<>>/Pages 2 0 R>>", RawPdf.stream("0 g"), "<</Type/Page>>")
                val table = if (kind == Kind.FORM_TABLE) "xref\n0 1\n0000000000 65535 f \n" to "startxref\n9\n" else "" to ""
                val written = objects.withIndex().joinToString("") { (at, body) -> "${at + 1} 0 obj\n$body\nendobj\n" }
                return "%FDF-1.2\n$written${table.first}trailer\n<</Root 1 0 R>>\n${table.second}%%EOF"
            }
            val pdf = AttachedPdf()
            if (kind == Kind.NESTED) pdf.attach(Kind.ONE_SAVE, Length.RIGHT)
            if (kind == Kind.NESTED_HEADER) pdf.attach(Kind.HEADER, Length.RIGHT)
            pdf.addPage(ATTACHED_WIDTH, " ".repeat(filling) + "0 g 5 5 20 20 re f")
            pdf.save()
            if (kind == Kind.TWO_SAVES) {
                pdf.addPage(ATTACHED_WIDTH, "1 g 5 5 20 20 re f")
                pdf.save()
            }
            val spaces = if (kind == Kind.SPACED) "\r\n\t " else ""
            return spaces + pdf.text + if (kind == Kind.PADDED) "\u0000".repeat(200) + "% the end, no stream\n" else ""
        }
    }
}
