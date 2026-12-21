package io.github.mohitgoel188.sessioncompass.open

import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.project.Project
import com.intellij.util.concurrency.AppExecutorUtil
import io.github.mohitgoel188.sessioncompass.model.AgentSession
import java.awt.datatransfer.StringSelection
import java.util.concurrent.TimeUnit

/** Opens a session in Air when possible, else in the IDE terminal, else hands over the command. */
object SessionOpener {
    private const val NOTIFICATION_GROUP = "Session Compass"
    private const val AIR_CONFIRM_SECONDS = 4L

    fun open(project: Project, session: AgentSession) {
        if (!AirBridge.supports(session)) return resumeInTerminal(project, session)
        val before = AirBridge.threadViews()
        if (!AirBridge.openThread(project, session)) {
            offerFallback(project, session, "Air could not open this session.")
            return
        }
        // Air can accept a request and still open nothing; confirm a session tab appeared.
        AppExecutorUtil.getAppScheduledExecutorService().schedule({
            ApplicationManager.getApplication().invokeLater({
                if (project.isDisposed) return@invokeLater
                val after = AirBridge.threadViews()
                val opened = after.keys.any { it !in before } || after.any { (file, selected) -> selected && before[file] != true }
                if (!opened) offerFallback(project, session, "Air did not show this session.")
            }, ModalityState.nonModal())
        }, AIR_CONFIRM_SECONDS, TimeUnit.SECONDS)
    }

    fun resumeInTerminal(project: Project, session: AgentSession) {
        val terminal = SessionTerminal.getOrNull()
        if (terminal == null) {
            copyResume(project, session, "The Terminal plugin is disabled")
            return
        }
        val tab = session.displayTitle().take(TAB_TITLE_LENGTH)
        terminal.run(project, session.cwd?.takeIf { session.cwdExists }, tab, session.resumeCommand)
    }

    fun copyResume(project: Project, session: AgentSession, reason: String = "Copied") {
        CopyPasteManager.getInstance().setContents(StringSelection(session.resumeCommand))
        notify(project, "$reason. Resume command copied:<br><code>${session.resumeCommand}</code>", NotificationType.INFORMATION)
    }

    private fun offerFallback(project: Project, session: AgentSession, why: String) {
        val notification = NotificationGroupManager.getInstance().getNotificationGroup(NOTIFICATION_GROUP)
            .createNotification(why, "Resume <b>${session.displayTitle()}</b> another way.", NotificationType.WARNING)
        if (SessionTerminal.getOrNull() != null) {
            notification.addAction(NotificationAction.createSimpleExpiring("Resume in terminal") { resumeInTerminal(project, session) })
        }
        notification.addAction(NotificationAction.createSimpleExpiring("Copy resume command") { copyResume(project, session) })
        notification.notify(project)
    }

    private const val TAB_TITLE_LENGTH = 30
}

internal fun notify(project: Project?, content: String, type: NotificationType) {
    NotificationGroupManager.getInstance().getNotificationGroup("Session Compass")
        .createNotification(content, type)
        .notify(project)
}
