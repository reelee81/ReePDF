package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfString
import java.util.Date
import java.util.Locale

internal object PdfTexts {
    fun of(text: String) = PdfString(text.toByteArray(Charsets.ISO_8859_1))

    fun now(): PdfString {
        val time = String.format(Locale.ROOT, $$"%1$tY%1$tm%1$td%1$tH%1$tM%1$tS%1$tz", Date())
        return of("D:${time.dropLast(2)}'${time.takeLast(2)}")
    }
}
