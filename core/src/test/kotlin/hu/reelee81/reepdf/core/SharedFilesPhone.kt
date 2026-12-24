package hu.reelee81.reepdf.core

import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler

internal class SharedFilesPhone(val file: File, val keepsEarlier: Boolean = true) {
    val readable = mutableSetOf<String>()

    private var scheduler = TestCoroutineScheduler()
    private var job = Job()

    lateinit var waiting: WaitingFiles
        private set
    lateinit var instances: AppInstances
        private set
    var suspended = 0
    var looked = 0
        private set

    init {
        startProcess()
    }

    fun settle() = scheduler.runCurrent()

    fun stored(): List<SharedFiles>? = if (file.exists()) WaitingFilesFormat.decode(file.readBytes()) else emptyList()

    fun kill() {
        job.cancel()
        startProcess()
    }

    private fun startProcess() {
        scheduler = TestCoroutineScheduler()
        job = Job()
        val access = object : SharedFileAccess {
            override fun keep(address: String) {
                readable += address
            }

            override fun giveBack(address: String) {
                readable -= address
            }
        }
        waiting = WaitingFiles(CoroutineScope(StandardTestDispatcher(scheduler) + job), file, access)
        instances = AppInstances(waiting)
    }

    inner class Screen(val name: String) : AppInstances.Window {
        override var isClosing = false

        override fun seesEarlier(): Boolean {
            looked++
            return keepsEarlier && suspended > 0
        }

        fun opens(restored: Boolean = false): Boolean = instances.begin(this, restored)

        fun ends(): Boolean = instances.end(this)

        fun takes(): SharedFiles? = instances.take(this)

        override fun toString(): String = name
    }
}
