package io.github.mohitgoel188.sessioncompass.ui

import com.intellij.ui.JBColor
import com.intellij.ui.SimpleColoredComponent
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.TitledSeparator
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import io.github.mohitgoel188.sessioncompass.index.AgentKind
import io.github.mohitgoel188.sessioncompass.model.AgentSession
import java.awt.BorderLayout
import java.awt.Component
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.ListCellRenderer

/**
 * One row per session: color dot, ticket keys (in the session color), title and related
 * tickets on the left; agent, worktree, branch and age right-aligned and dimmed. A group
 * header precedes the first row of each group.
 */
class SessionRenderer(
    private val archivedPrefix: () -> String,
    private val groupLabel: (AgentSession) -> String,
    private val isGroupStart: (Int) -> Boolean,
) : ListCellRenderer<AgentSession> {
    private val separator = TitledSeparator().apply { border = JBUI.Borders.empty(6, 8, 0, 8) }
    private val left = SimpleColoredComponent().apply { isOpaque = false }
    private val right = SimpleColoredComponent().apply { isOpaque = false }
    private val row = JPanel(BorderLayout()).apply {
        border = JBUI.Borders.empty(3, 8)
        add(left, BorderLayout.CENTER)
        add(right, BorderLayout.EAST)
    }
    private val root = JPanel(BorderLayout()).apply {
        add(separator, BorderLayout.NORTH)
        add(row, BorderLayout.CENTER)
    }

    override fun getListCellRendererComponent(
        list: JList<out AgentSession>,
        value: AgentSession,
        index: Int,
        selected: Boolean,
        hasFocus: Boolean,
    ): Component {
        separator.isVisible = isGroupStart(index)
        separator.text = groupLabel(value)
        root.background = list.background
        separator.background = list.background
        row.background = UIUtil.getListBackground(selected, true)
        append(left, right, value, selected, archivedPrefix())
        return root
    }

    companion object {
        val MUTED: JBColor = JBColor.namedColor("Label.infoForeground", JBColor(0x6E6E6E, 0x9A9A9A))

        /** Fills the two halves of a session row; shared with the tool window tree. */
        fun append(left: SimpleColoredComponent, right: SimpleColoredComponent?, value: AgentSession, selected: Boolean, prefix: String) {
            val foreground = UIUtil.getListForeground(selected, true)
            val muted = if (selected) foreground else MUTED
            val color = SessionColors.of(value.color)
            left.clear()
            right?.clear()

            // Uncolored sessions get a blank of the dot's width so titles stay aligned.
            left.append(if (color != null) "● " else "    ", SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, color))
            if (value.tickets.isNotEmpty()) {
                left.append(value.tickets.joinToString(" ") + "  ", SimpleTextAttributes(SimpleTextAttributes.STYLE_BOLD, color ?: foreground))
            }
            if (value.isArchived(prefix)) {
                left.append(value.displayTitle(prefix), SimpleTextAttributes(SimpleTextAttributes.STYLE_ITALIC, muted))
                left.append("  archived", SimpleTextAttributes(SimpleTextAttributes.STYLE_SMALLER, muted))
            } else {
                left.append(value.displayTitle(prefix), SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, foreground))
            }
            if (value.tickets.isEmpty() && value.related.isNotEmpty()) {
                left.append("  ~${value.related.joinToString(" ")}", SimpleTextAttributes(SimpleTextAttributes.STYLE_ITALIC, muted))
            }

            val target = right ?: left.also { it.append("   ") }
            val dim = SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, muted)
            if (value.agent != AgentKind.CLAUDE) target.append("${value.agent.displayName} · ", dim)
            value.worktree?.let { target.append("$it · ", dim) }
            target.append("${value.branches.lastOrNull() ?: "?"} · ${value.relativeAge()}", dim)
            if (value.cwd != null && !value.cwdExists) target.append("  dir removed", SimpleTextAttributes.ERROR_ATTRIBUTES)
        }
    }
}
