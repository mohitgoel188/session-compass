package io.github.mohitgoel188.sessioncompass.ui

import com.intellij.icons.AllIcons
import com.intellij.ide.BrowserUtil
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.ActionGroup
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.Separator
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.util.ui.ColorIcon
import com.intellij.util.ui.JBUI
import io.github.mohitgoel188.sessioncompass.index.TranscriptWriter
import io.github.mohitgoel188.sessioncompass.model.AgentSession
import io.github.mohitgoel188.sessioncompass.open.AirBridge
import io.github.mohitgoel188.sessioncompass.open.SessionOpener
import io.github.mohitgoel188.sessioncompass.open.SessionTerminal
import io.github.mohitgoel188.sessioncompass.open.notify
import io.github.mohitgoel188.sessioncompass.settings.SessionCompassSettings
import io.github.mohitgoel188.sessioncompass.tickets.ActiveTicket

/**
 * Right-click actions on a session, shared by the popup and the tool window. [selected]
 * reads the current selection; [changed] runs after a transcript edit so the view reloads.
 */
object SessionMenu {
    fun group(project: Project, selected: () -> AgentSession?, changed: () -> Unit): ActionGroup {
        fun action(text: String, icon: javax.swing.Icon? = null, run: (AgentSession) -> Unit) =
            object : DumbAwareAction(text, null, icon) {
                override fun getActionUpdateThread() = com.intellij.openapi.actionSystem.ActionUpdateThread.EDT
                override fun update(e: AnActionEvent) {
                    e.presentation.isEnabled = selected() != null
                }
                override fun actionPerformed(e: AnActionEvent) {
                    selected()?.let(run)
                }
            }

        val colors = DefaultActionGroup("Set Color", true).apply {
            SessionColors.NAMES.forEach { name ->
                val label = SessionCompassSettings.get().colorLabel(name) ?: name
                val icon = SessionColors.of(name)?.let { ColorIcon(JBUI.scale(10), it) }
                add(editAction(project, selected, changed, "$label ($name)", icon) { TranscriptWriter.setColor(it.record, name) })
            }
            add(Separator.getInstance())
            add(editAction(project, selected, changed, "No Color", null) { TranscriptWriter.setColor(it.record, null) })
        }

        return DefaultActionGroup().apply {
            add(action(if (AirBridge.isAvailable()) "Open in Air" else "Resume", AllIcons.Actions.Execute) { SessionOpener.open(project, it) })
            if (SessionTerminal.getOrNull() != null) {
                add(action("Resume in Terminal", AllIcons.Nodes.Console) { SessionOpener.resumeInTerminal(project, it) })
            }
            add(action("Copy Resume Command", AllIcons.Actions.Copy) { SessionOpener.copyResume(project, it) })
            add(object : DumbAwareAction("Open Ticket in Browser", null, AllIcons.General.Web) {
                override fun getActionUpdateThread() = com.intellij.openapi.actionSystem.ActionUpdateThread.EDT
                override fun update(e: AnActionEvent) {
                    e.presentation.isEnabled = selected()?.tickets?.firstOrNull()?.let(ActiveTicket::urlFor) != null
                }
                override fun actionPerformed(e: AnActionEvent) {
                    selected()?.tickets?.forEach { key -> ActiveTicket.urlFor(key)?.let(BrowserUtil::browse) }
                }
            })
            add(Separator.getInstance())
            add(colors)
            add(editAction(project, selected, changed, "Archive / Unarchive", AllIcons.Actions.MoveToButton) { s ->
                val prefix = archivedPrefix()
                val title = s.displayTitle(prefix)
                TranscriptWriter.setTitle(s.record, if (s.isArchived(prefix)) title else "$prefix $title")
            })
            add(editAction(project, selected, changed, "Rename…", AllIcons.Actions.Edit) { s ->
                val name = Messages.showInputDialog(project, "New session name:", "Rename Session", null, s.displayTitle(archivedPrefix()), null)
                if (!name.isNullOrBlank()) TranscriptWriter.setTitle(s.record, name.trim())
            })
        }
    }

    private fun editAction(
        project: Project,
        selected: () -> AgentSession?,
        changed: () -> Unit,
        text: String,
        icon: javax.swing.Icon?,
        edit: (AgentSession) -> Unit,
    ): AnAction = object : DumbAwareAction(text, null, icon) {
        override fun getActionUpdateThread() = com.intellij.openapi.actionSystem.ActionUpdateThread.EDT
        override fun update(e: AnActionEvent) {
            e.presentation.isEnabled = selected()?.let { TranscriptWriter.supports(it.record) } == true
        }
        override fun actionPerformed(e: AnActionEvent) {
            val session = selected() ?: return
            try {
                edit(session)
                ApplicationManager.getApplication().invokeLater(changed)
            } catch (ex: Exception) {
                notify(project, "Could not update the session: ${ex.message}", NotificationType.ERROR)
            }
        }
    }

    private fun archivedPrefix() = SessionCompassSettings.get().state.archivedPrefix.orEmpty()
}
