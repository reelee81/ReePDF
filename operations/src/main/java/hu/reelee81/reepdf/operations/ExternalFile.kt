package hu.reelee81.reepdf.operations

import java.io.InputStream
import java.io.OutputStream

interface ExternalFile {
    fun name(): String

    fun type(): String?

    fun open(): InputStream?

    fun openEmptied(): OutputStream?

    fun delete()
}
