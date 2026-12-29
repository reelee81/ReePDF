package hu.reelee81.reepdf.pdf

import java.io.File

object MuPdfImageSize {
    fun of(file: File): Pair<Int, Int> = try {
        val image = MuPdfStart.image(file.absolutePath)
        try {
            image.width to image.height
        } finally {
            image.destroy()
        }
    } catch (_: Exception) {
        0 to 0
    }
}
