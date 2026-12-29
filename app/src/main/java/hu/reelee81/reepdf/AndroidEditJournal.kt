package hu.reelee81.reepdf

import android.content.Context
import hu.reelee81.reepdf.core.EditJournalFile
import hu.reelee81.reepdf.viewer.MainEditJournal
import hu.reelee81.reepdf.viewer.ViewerEditJournalFormat
import hu.reelee81.reepdf.viewer.ViewerEditJournalRead
import hu.reelee81.reepdf.viewer.ViewerEditRecord
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext

class AndroidEditJournal private constructor(private val file: EditJournalFile) : MainEditJournal {
    override suspend fun begin(path: String, fresh: Boolean) {
        val identity = identity(path)
        if (fresh) discard()
        file.begin(ViewerEditJournalFormat.header(identity))
    }

    override suspend fun read(path: String): ViewerEditJournalRead {
        val identity = identity(path)
        return file.read { input -> ViewerEditJournalFormat.read(input::read, identity) } ?: ViewerEditJournalRead.None
    }

    override fun append(record: ViewerEditRecord) = file.append { ViewerEditJournalFormat.encode(record) }

    override fun rewrite(records: List<ViewerEditRecord>) = file.rewrite { records.asSequence().map(ViewerEditJournalFormat::encode) }

    override fun discard() = file.discard()

    private suspend fun identity(path: String): String = withContext(Dispatchers.IO) {
        File(path).let { "${it.absolutePath}\n${it.length()}\n${it.lastModified()}" }
    }

    companion object {
        private const val NAME = "viewer_edits.journal"

        @Volatile
        private var instance: AndroidEditJournal? = null

        fun of(context: Context): AndroidEditJournal {
            val app = context.applicationContext
            return instance ?: synchronized(this) {
                instance ?: AndroidEditJournal(EditJournalFile(CoroutineScope(SupervisorJob() + Dispatchers.IO)) { File(PdfOperations.of(app).folder.create(), NAME) })
                    .also { instance = it }
            }
        }
    }
}
