package hu.reelee81.reepdf

import android.app.ActivityManager
import android.os.Build

internal class AndroidTask(private val screen: MainActivity) {
    val isCovered: Boolean
        get() = own { _, info -> info.numActivities > if (info.baseActivity == screen.componentName) 1 else 2 } == true

    fun close() {
        if (screen.isTaskRoot || own { task, _ -> task.finishAndRemoveTask() } == null) screen.finishAndRemoveTask()
    }

    private fun <T : Any> own(use: (ActivityManager.AppTask, ActivityManager.RecentTaskInfo) -> T): T? =
        screen.getSystemService(ActivityManager::class.java).appTasks.firstNotNullOfOrNull { task ->
            try {
                task.taskInfo?.takeIf(::isOwn)?.let { use(task, it) }
            } catch (_: IllegalArgumentException) {
                null
            }
        }

    private fun isOwn(info: ActivityManager.RecentTaskInfo): Boolean =
        info.numActivities > 0 && (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || info.taskId == screen.taskId)
}
