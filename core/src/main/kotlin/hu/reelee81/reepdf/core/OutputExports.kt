package hu.reelee81.reepdf.core

import java.io.File

object OutputExports {
    fun removeOld(dir: File, keepRecent: Int = 0) {
        val pdfs = dir
            .listFiles { f -> f.isFile && f.extension.equals("pdf", true) }
            ?.toList()
            .orEmpty()

        val sorted = pdfs.sortedByDescending { it.lastModified() }

        if (sorted.size > keepRecent) {
            sorted.drop(keepRecent).forEach { it.delete() }
        }
    }
}
