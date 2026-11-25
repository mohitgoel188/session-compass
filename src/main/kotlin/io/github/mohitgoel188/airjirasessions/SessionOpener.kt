package io.github.mohitgoel188.airjirasessions

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.project.Project
import java.awt.datatransfer.StringSelection

/** Opens a session in Air, or hands the user its resume command. */
object SessionOpener {
    fun open(project: Project, session: ClaudeSession) {
        if (AirBridge.openThread(project, session)) return
        val why = if (AirBridge.isAvailable()) "Air could not open this session" else "Air is not installed"
        copyResume(project, session, why)
    }

    fun copyResume(project: Project, session: ClaudeSession, reason: String = "Copied") {
        CopyPasteManager.getInstance().setContents(StringSelection(session.resumeCommand))
        notify(project, "$reason. Resume command copied:<br><code>${session.resumeCommand}</code>", NotificationType.INFORMATION)
    }
}

internal fun notify(project: Project?, content: String, type: NotificationType) {
    NotificationGroupManager.getInstance()
        .getNotificationGroup("Air Jira Sessions")
        .createNotification(content, type)
        .notify(project)
}
