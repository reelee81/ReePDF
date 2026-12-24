package hu.reelee81.reepdf

import android.app.Activity
import android.os.Bundle

class FileEntry : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val files = intent.sharedFiles()
        files?.let(AndroidInstances.of(this)::receive)
        if (files != null || intent.action == ACTION_RECEIVED) AndroidInstances.openFiles(this) else AndroidInstances.openBack(this)
        finish()
    }

    companion object {
        const val ACTION_RECEIVED = "hu.reelee81.reepdf.action.RECEIVED"
    }
}
