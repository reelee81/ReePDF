package hu.reelee81.reepdf.operations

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
    val producer: String

    fun text(text: OperationText): String

    fun external(address: String): ExternalFile

    suspend fun awaitWindow()

    fun print(file: File, done: () -> Unit)

    suspend fun share(file: File): Boolean

    fun askSaveLocation(name: String)
}
