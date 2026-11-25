package io.github.mohitgoel188.airjirasessions

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.ui.ColoredListCellRenderer
import com.intellij.ui.SimpleTextAttributes
import java.awt.datatransfer.StringSelection
import javax.swing.JList

/** Search all Claude Code sessions by ticket key, title, repo or branch and open one in Air. */
class FindClaudeSessionAction : DumbAwareAction() {
    override fun getActionUpdateThread() = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = e.project != null
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        object : Task.Backgroundable(project, "Loading Claude sessions", false) {
            private var sessions: List<ClaudeSession> = emptyList()

            override fun run(indicator: ProgressIndicator) {
                sessions = SessionIndex.load()
            }

            override fun onSuccess() = showPopup(project, sessions)

            override fun onThrowable(error: Throwable) =
                notify(project, error.message ?: error.toString(), NotificationType.ERROR)
        }.queue()
    }

    private fun showPopup(project: Project, sessions: List<ClaudeSession>) {
        if (sessions.isEmpty()) {
            notify(project, "No Claude Code sessions found.", NotificationType.INFORMATION)
            return
        }
        val target = if (AirBridge.isAvailable()) "opens it in Air" else "copies its resume command"
        JBPopupFactory.getInstance()
            .createPopupChooserBuilder(ClaudeSession.sortForProject(sessions, project.basePath))
            .setTitle("Claude Sessions: type a ticket, title, repo or branch")
            .setNamerForFiltering { it.searchText }
            .setRenderer(SessionRenderer())
            .setVisibleRowCount(15)
            .setAdText("${sessions.size} sessions · Enter $target")
            .setItemChosenCallback { open(project, it) }
            .createPopup()
            .showCenteredInCurrentWindow(project)
    }

    private fun open(project: Project, session: ClaudeSession) {
        if (AirBridge.openThread(project, session)) return
        CopyPasteManager.getInstance().setContents(StringSelection(session.resumeCommand))
        val why = if (AirBridge.isAvailable()) "Air could not open this session" else "Air is not installed"
        notify(project, "$why. Resume command copied:<br><code>${session.resumeCommand}</code>", NotificationType.INFORMATION)
    }

    private class SessionRenderer : ColoredListCellRenderer<ClaudeSession>() {
        override fun customizeCellRenderer(
            list: JList<out ClaudeSession>,
            value: ClaudeSession,
            index: Int,
            selected: Boolean,
            hasFocus: Boolean,
        ) {
            val color = SessionColors.of(value.color)
            // Uncolored sessions get a blank of the same width so titles stay aligned.
            append(
                if (color != null) "● " else "   ",
                SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, color),
            )
            if (value.tickets.isNotEmpty()) {
                append(
                    value.tickets.joinToString(" ") + "  ",
                    SimpleTextAttributes(SimpleTextAttributes.STYLE_BOLD, color),
                )
            }
            append(value.title ?: "(untitled)")
            val repo = value.worktree?.let { "${value.repoName}/$it" } ?: value.repoName
            val branch = value.branches.lastOrNull() ?: "?"
            append("   $repo @ $branch · ${value.lastActivity()}", SimpleTextAttributes.GRAYED_ATTRIBUTES)
            if (value.tickets.isEmpty() && value.related.isNotEmpty()) {
                append("  ~${value.related.joinToString(" ")}", SimpleTextAttributes.GRAYED_ITALIC_ATTRIBUTES)
            }
            if (!value.cwdExists) append("  [dir removed]", SimpleTextAttributes.ERROR_ATTRIBUTES)
            toolTipText = value.firstPrompt
        }
    }
}

internal fun notify(project: Project?, content: String, type: NotificationType) {
    NotificationGroupManager.getInstance()
        .getNotificationGroup("Air Jira Sessions")
        .createNotification(content, type)
        .notify(project)
}
