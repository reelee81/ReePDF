package hu.reelee81.reepdf.pdf

internal class PdfPrivateText {
    val modified = "/LastModified${PdfTexts.now()}"

    fun of(entries: String): String = "/PieceInfo<</${PdfPrivateNames.APP}<<$modified/Private<<$entries>>>>>>"
}
