package hu.reelee81.reepdf.core

sealed interface IncomingFiles

data class SharedFiles(val addresses: List<String>, val single: String?) : IncomingFiles

data class ChosenFile(val address: String) : IncomingFiles
