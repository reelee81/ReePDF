package hu.reelee81.reepdf.operations

import hu.reelee81.reepdf.pdf.PdfIo
import java.io.IOException

inline fun <T> errorsAsFailures(outOfMemory: () -> String, block: () -> T): T = try {
    PdfIo.failingOnDeepNesting(block)
} catch (e: OutOfMemoryError) {
    throw IOException(outOfMemory(), e)
}
