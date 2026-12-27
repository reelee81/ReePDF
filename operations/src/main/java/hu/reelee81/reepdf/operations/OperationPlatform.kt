package hu.reelee81.reepdf.operations

import hu.reelee81.reepdf.viewer.MainImageSize
import java.io.File

enum class OperationText {
    LAYOUT_MISSING,
    RENAME_FAILED,
    INPUT_MISSING,
    OUTPUT_MISSING,
    NO_PAGES,
    IMAGE_UNREADABLE,
    IMAGE_TOO_LARGE,
    OUT_OF_MEMORY
}

interface OperationPlatform {
    fun text(text: OperationText): String

    fun external(address: String): ExternalFile

    fun imageSize(image: File): MainImageSize

    fun pngToPdf(image: File, target: File, size: MainImageSize)

    suspend fun awaitWindow()

    fun print(file: File, done: () -> Unit)

    suspend fun share(file: File): Boolean

    fun askSaveLocation(name: String)
}
