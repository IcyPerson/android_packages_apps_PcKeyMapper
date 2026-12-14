package org.lineageos.pckeymapper

import android.app.ActivityManager
import android.app.ActivityTaskManager
import android.app.WindowConfiguration
import android.graphics.PointF
import android.graphics.Rect
import android.view.Display

/** The app window that has the focus: who it is and where it is on the screen. */
data class GameWindow(val packageName: String, val taskId: Int, val displayId: Int, val bounds: Rect) {
    /** A place given as fractions of the window, as a point on the screen. */
    fun place(fx: Float, fy: Float) = PointF(bounds.left + fx * bounds.width(), bounds.top + fy * bounds.height())
}

class GameWindowTracker(private val ownPackage: String) {
    /** The focused app window, or null when the focus is on the desktop, the launcher or this app. */
    fun findFocused(): GameWindow? {
        val tasks = runCatching { ActivityTaskManager.getInstance().getTasks(MAX_TASKS) }.getOrNull()
        return tasks?.firstOrNull(::isCandidate)?.let(::buildWindow)
    }

    private fun isCandidate(task: ActivityManager.RunningTaskInfo): Boolean {
        val packageName = task.topActivity?.packageName ?: return false
        return task.isFocused &&
            task.isVisible &&
            task.displayId == Display.DEFAULT_DISPLAY &&
            task.topActivityType == WindowConfiguration.ACTIVITY_TYPE_STANDARD &&
            packageName != ownPackage &&
            packageName !in IGNORED_PACKAGES
    }

    private fun buildWindow(task: ActivityManager.RunningTaskInfo): GameWindow {
        val frame = task.topActivityMainWindowFrame?.takeUnless { it.isEmpty }
        val bounds = frame ?: task.configuration.windowConfiguration.bounds
        return GameWindow(task.topActivity!!.packageName, task.taskId, task.displayId, Rect(bounds))
    }

    private companion object {
        const val MAX_TASKS = 12
        val IGNORED_PACKAGES = setOf("com.android.systemui", "com.android.settings", "com.android.launcher3")
    }
}
