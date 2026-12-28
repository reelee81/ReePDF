package hu.reelee81.reepdf.pdf

import com.artifex.mupdf.fitz.Image
import java.io.File

object MuPdfImageSize {
    fun of(file: File): Pair<Int, Int> = try {
        val image = Image(file.absolutePath)
        try {
            image.width to image.height
        } finally {
            image.destroy()
        }
    } catch (_: Exception) {
        0 to 0
    }
}
