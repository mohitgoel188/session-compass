package io.github.mohitgoel188.airjirasessions

import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.DumbAwareAction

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
            private var legend: Map<String, String> = emptyMap()

            override fun run(indicator: ProgressIndicator) {
                sessions = SessionIndex.load()
                legend = SessionLegend.load()
            }

            override fun onSuccess() {
                if (sessions.isEmpty()) {
                    notify(project, "No Claude Code sessions found.", NotificationType.INFORMATION)
                } else {
                    SessionPopup(project, sessions, legend).show()
                }
            }

            override fun onThrowable(error: Throwable) =
                notify(project, error.message ?: error.toString(), NotificationType.ERROR)
        }.queue()
    }
}
