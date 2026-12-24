package hu.reelee81.reepdf

import android.app.Activity
import android.app.ActivityManager
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.core.net.toUri
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import hu.reelee81.reepdf.core.AppInstances
import hu.reelee81.reepdf.core.SharedFileAccess
import hu.reelee81.reepdf.core.WaitingFiles
import hu.reelee81.reepdf.viewer.WaitingFilesNotice
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object AndroidInstances {
    private const val NAME = "waiting_files.bin"
    private const val CLEARED = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK

    @Volatile
    private var instance: AppInstances? = null

    private val screens = mutableListOf<ComponentActivity>()

    fun of(context: Context): AppInstances {
        val app = context.applicationContext
        return instance ?: synchronized(this) {
            instance ?: AppInstances(
                WaitingFiles(
                    CoroutineScope(SupervisorJob() + Dispatchers.IO),
                    File(File(app.applicationInfo.dataDir, "files"), NAME),
                    ReadPermission(app)
                )
            ).also { instance = it }
        }
    }

    fun launchIntent(context: Context): Intent =
        Intent.makeMainActivity(ComponentName(context, MainActivity::class.java))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

    fun follow(screen: ComponentActivity, notice: WaitingFilesNotice) {
        screens += screen
        screen.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                screens -= screen
            }
        })
        screen.lifecycleScope.launch { notice.follow(of(screen).waiting.count, screen::finish) }
    }

    fun entryIntent(context: Context): Intent =
        Intent(FileEntry.ACTION_RECEIVED, null, context, FileEntry::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)

    fun openFiles(entry: FileEntry) =
        open(entry) { tasks -> FileTarget.of(screens.lastOrNull { !it.isFinishing }, of(entry).hasOpen, tasks) }

    fun openBack(screen: Activity) = open(screen) { tasks -> FileTarget.back(of(screen).hasOpen, tasks) }

    fun raiseOwn(screen: Activity) {
        val tasks = tasks(screen)
        FileTarget.ownTask(leftOf(tasks, screen))?.let { reaches(tasks[it].first, ActivityManager.AppTask::moveToFront) }
    }

    private fun open(from: Activity, targetOf: (List<FileTarget.Left>) -> FileTarget<Activity>) {
        val tasks = tasks(from)
        val left = leftOf(tasks, from)
        val target = targetOf(left)
        val start = intentOf(from, target)
        val own = FileTarget.taskOf(target, left)?.let { tasks[it].first }
        if (own == null || !reaches(own) { it.startActivity(from, start, null) }) from.startActivity(start)
    }

    private fun reaches(task: ActivityManager.AppTask, start: (ActivityManager.AppTask) -> Unit): Boolean =
        try {
            start(task)
            true
        } catch (_: IllegalArgumentException) {
            false
        }

    fun isCleared(start: Intent): Boolean = start.flags and CLEARED == CLEARED

    private fun intentOf(context: Context, target: FileTarget<Activity>): Intent = when (target) {
        is FileTarget.Open -> Intent(context, target.screen.javaClass)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        FileTarget.Main -> launchIntent(context).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        FileTarget.AsLeft -> launchIntent(context)
        FileTarget.Cleared -> launchIntent(context).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
        FileTarget.Entry -> entryIntent(context)
    }

    private fun leftOf(tasks: List<Pair<ActivityManager.AppTask, ActivityManager.RecentTaskInfo>>, screen: Activity): List<FileTarget.Left> =
        tasks.map { (_, info) -> FileTarget.Left(info.numActivities, windowOf(info.baseActivity, screen), windowOf(info.topActivity, screen)) }

    private fun windowOf(name: ComponentName?, screen: Activity): FileTarget.Window = when {
        name?.packageName != screen.packageName -> FileTarget.Window.FOREIGN
        isMain(name) -> FileTarget.Window.MAIN
        screen is FileEntry && name == screen.componentName && !screen.isTaskRoot -> FileTarget.Window.ENTRY
        else -> FileTarget.Window.OWN
    }

    fun otherTasks(screen: MainActivity): List<ActivityManager.AppTask> =
        mainTasks(screen).filter { (_, info) -> Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || info.taskId != screen.taskId }.map { (task) -> task }

    private fun mainTasks(context: Context): List<Pair<ActivityManager.AppTask, ActivityManager.RecentTaskInfo>> =
        tasks(context).filter { (_, info) -> isMain(info.baseActivity) }

    private fun isMain(name: ComponentName?): Boolean = name?.className == MainActivity::class.java.name

    private fun tasks(context: Context): List<Pair<ActivityManager.AppTask, ActivityManager.RecentTaskInfo>> =
        context.getSystemService(ActivityManager::class.java).appTasks.mapNotNull { task ->
            infoOf(task)?.takeIf { it.numActivities > 0 }?.let { task to it }
        }

    private fun infoOf(task: ActivityManager.AppTask): ActivityManager.RecentTaskInfo? =
        try {
            task.taskInfo
        } catch (_: IllegalArgumentException) {
            null
        }

    fun isCovered(screen: MainActivity): Boolean = mainTasks(screen).any { (_, info) ->
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || info.taskId == screen.taskId) && info.numActivities > 1
    }

    fun hasOtherTask(screen: MainActivity): Boolean =
        otherTasks(screen).size > if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) 1 else 0

    private class ReadPermission(private val context: Context) : SharedFileAccess {
        override fun keep(address: String) = change(address) {
            context.grantUriPermission(context.packageName, it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        override fun giveBack(address: String) = change(address) {
            context.revokeUriPermission(context.packageName, it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        private fun change(address: String, block: (Uri) -> Unit) {
            val uri = address.toUri()
            if (uri.scheme != ContentResolver.SCHEME_CONTENT) return
            try {
                block(uri)
            } catch (_: SecurityException) {
            }
        }
    }
}
