package io.github.mohitgoel188.sessioncompass.ui

import com.intellij.ide.BrowserUtil
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.ui.components.JBScrollPane
import com.intellij.util.ui.HTMLEditorKitBuilder
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import io.github.mohitgoel188.sessioncompass.model.AgentSession
import io.github.mohitgoel188.sessioncompass.settings.SessionCompassSettings
import io.github.mohitgoel188.sessioncompass.tickets.ActiveTicket
import java.text.NumberFormat
import javax.swing.JEditorPane
import javax.swing.event.HyperlinkEvent

/**
 * Details of the selected session: tickets (linked when a ticket URL is set), color meaning,
 * where it ran, tokens, recent prompts and the files it edited (click to open).
 */
class SessionPreview(private val project: Project) {
    private val pane = JEditorPane().apply {
        editorKit = HTMLEditorKitBuilder.simple()
        isEditable = false
        border = JBUI.Borders.empty(8, 10)
        addHyperlinkListener { e ->
            if (e.eventType != HyperlinkEvent.EventType.ACTIVATED) return@addHyperlinkListener
            val target = e.description
            if (target.startsWith(FILE_LINK)) openFile(target.removePrefix(FILE_LINK)) else BrowserUtil.browse(target)
        }
    }
    val component = JBScrollPane(pane).apply { border = JBUI.Borders.empty() }

    fun show(session: AgentSession?) {
        pane.text = session?.let(::html) ?: "<html><body><p>Select a session.</p></body></html>"
        pane.caretPosition = 0
    }

    private fun html(s: AgentSession): String {
        val settings = SessionCompassSettings.get()
        val prefix = settings.state.archivedPrefix.orEmpty()
        val muted = UIUtil.colorToHex(SessionRenderer.MUTED)
        val out = StringBuilder("<html><body>")
        out.append("<h3 style='margin-top:0'>${esc(s.displayTitle(prefix))}</h3>")
        if (s.tickets.isNotEmpty()) out.append("<p><b>Tickets</b> ${s.tickets.joinToString(" ") { ticketLink(it) }}</p>")
        if (s.related.isNotEmpty()) out.append("<p style='color:#$muted'>Started on the branch of ${s.related.joinToString(" ") { ticketLink(it) }}</p>")
        settings.colorLabel(s.color)?.let { out.append("<p><b>Color</b> ${esc(it)}</p>") }
        out.append("<p><b>Where</b> ${esc(s.repoName)}${s.worktree?.let { " / ${esc(it)}" }.orEmpty()} @ ${esc(s.branches.joinToString(", ").ifEmpty { "?" })}</p>")
        out.append("<p><b>Agent</b> ${esc(s.agent.displayName)}${s.record.model?.let { " · ${esc(it)}" }.orEmpty()}</p>")
        out.append("<p><b>Activity</b> ${esc(s.lastActivity())} · ${s.prompts} prompts · ${tokens(s.usage.total)} tokens</p>")
        if (s.record.recentPrompts.isNotEmpty()) {
            out.append("<p><b>Recent prompts</b></p><ul>")
            s.record.recentPrompts.takeLast(RECENT).reversed().forEach {
                out.append("<li>${esc(StringUtil.shortenTextWithEllipsis(it.replace('\n', ' '), PROMPT_CHARS, 0))}</li>")
            }
            out.append("</ul>")
        }
        if (s.filesTouched.isNotEmpty()) {
            out.append("<p><b>Files edited</b> (${s.filesTouched.size})</p><ul>")
            s.filesTouched.take(MAX_FILES).forEach { path ->
                val shown = s.repoRoot?.let { root -> path.removePrefix("$root/") } ?: path
                out.append("<li><a href='$FILE_LINK${esc(path)}'>${esc(shown)}</a></li>")
            }
            if (s.filesTouched.size > MAX_FILES) out.append("<li>… ${s.filesTouched.size - MAX_FILES} more</li>")
            out.append("</ul>")
        }
        out.append("<p style='color:#$muted'><code>${esc(s.resumeCommand)}</code></p>")
        return out.append("</body></html>").toString()
    }

    private fun ticketLink(key: String): String =
        ActiveTicket.urlFor(key)?.let { "<a href='${esc(it)}'>${esc(key)}</a>" } ?: "<b>${esc(key)}</b>"

    private fun openFile(path: String) {
        val file = LocalFileSystem.getInstance().refreshAndFindFileByPath(path) ?: return
        OpenFileDescriptor(project, file).navigate(true)
    }

    private fun esc(text: String) = StringUtil.escapeXmlEntities(text)

    private fun tokens(count: Long) = NumberFormat.getIntegerInstance().format(count)

    private companion object {
        const val FILE_LINK = "file:"
        const val RECENT = 3
        const val PROMPT_CHARS = 220
        const val MAX_FILES = 40
    }
}
