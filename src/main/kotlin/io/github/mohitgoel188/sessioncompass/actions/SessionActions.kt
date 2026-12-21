package io.github.mohitgoel188.sessioncompass.actions

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import io.github.mohitgoel188.sessioncompass.model.AgentSession
import io.github.mohitgoel188.sessioncompass.tickets.ActiveTicket
import io.github.mohitgoel188.sessioncompass.ui.SessionLoader
import io.github.mohitgoel188.sessioncompass.ui.SessionPopup

/** Tools | Find Agent Session…: every session, searchable by ticket, title, repo, branch or prompt. */
class FindSessionAction : DumbAwareAction() {
    override fun getActionUpdateThread() = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = e.project != null
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        SessionLoader.load(project) { SessionPopup(project, it).show() }
    }
}

/** Editor / Project view: the agent sessions that edited the selected file. */
class SessionsForFileAction : DumbAwareAction() {
    override fun getActionUpdateThread() = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        val file = e.getData(CommonDataKeys.VIRTUAL_FILE)
        e.presentation.isEnabledAndVisible = e.project != null && file != null && !file.isDirectory && file.isInLocalFileSystem
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val file = e.getData(CommonDataKeys.VIRTUAL_FILE) ?: return
        val path = file.path
        SessionLoader.load(project) { sessions ->
            SessionPopup(
                project,
                sessions,
                title = "Agent Sessions That Edited ${file.name}",
                scope = SessionPopup.Scope("Edited ${file.name} (${sessions.count { it.touched(path) }})") { it.touched(path) },
            ).show()
        }
    }
}

/** The sessions linked to the active task's or current branch's ticket. */
class SessionsForCurrentTicketAction : DumbAwareAction() {
    override fun getActionUpdateThread() = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = e.project != null
    }

    override fun actionPerformed(e: AnActionEvent) {
        e.project?.let(::show)
    }

    companion object {
        fun show(project: Project) {
            val ticket = ActiveTicket.of(project)
            SessionLoader.load(project) { sessions ->
                val scope = ticket?.let { t -> SessionPopup.Scope("Ticket ${t.key}") { linked(it, t.key) } }
                SessionPopup(project, sessions, title = ticket?.let { "Agent Sessions for ${it.key}" } ?: "Agent Sessions", scope = scope).show()
            }
        }

        fun linked(session: AgentSession, key: String) = key in session.tickets || key in session.related
    }
}
