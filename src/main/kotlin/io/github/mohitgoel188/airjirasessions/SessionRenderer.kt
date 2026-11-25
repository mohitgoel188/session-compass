package io.github.mohitgoel188.airjirasessions

import com.intellij.openapi.util.text.StringUtil
import com.intellij.ui.JBColor
import com.intellij.ui.SimpleColoredComponent
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.TitledSeparator
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import java.awt.BorderLayout
import java.awt.Component
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.ListCellRenderer

/**
 * One row per session: color dot, ticket keys (in the session color), title, related tickets
 * on the left; worktree, branch and age right-aligned and dimmed. A repo header precedes the
 * first row of each group.
 */
class SessionRenderer(
    private val legend: Map<String, String>,
    private val groupLabel: (ClaudeSession) -> String,
    private val isGroupStart: (Int) -> Boolean,
) : ListCellRenderer<ClaudeSession> {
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
        list: JList<out ClaudeSession>,
        value: ClaudeSession,
        index: Int,
        selected: Boolean,
        hasFocus: Boolean,
    ): Component {
        separator.isVisible = isGroupStart(index)
        separator.text = groupLabel(value)
        root.background = list.background
        separator.background = list.background
        row.background = UIUtil.getListBackground(selected, true)

        val foreground = UIUtil.getListForeground(selected, true)
        val muted = if (selected) foreground else MUTED
        val color = SessionColors.of(value.color)
        left.clear()
        right.clear()

        // Uncolored sessions get a blank of the dot's width so titles stay aligned.
        left.append(if (color != null) "● " else "    ", SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, color))
        if (value.tickets.isNotEmpty()) {
            left.append(
                value.tickets.joinToString(" ") + "  ",
                SimpleTextAttributes(SimpleTextAttributes.STYLE_BOLD, color ?: foreground),
            )
        }
        if (value.isArchived) {
            left.append(value.displayTitle, SimpleTextAttributes(SimpleTextAttributes.STYLE_ITALIC, muted))
            left.append("  archived", SimpleTextAttributes(SimpleTextAttributes.STYLE_SMALLER, muted))
        } else {
            left.append(value.displayTitle, SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, foreground))
        }
        if (value.tickets.isEmpty() && value.related.isNotEmpty()) {
            left.append("  ~${value.related.joinToString(" ")}", SimpleTextAttributes(SimpleTextAttributes.STYLE_ITALIC, muted))
        }

        val dim = SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, muted)
        value.worktree?.let { right.append("$it · ", dim) }
        right.append("${value.branches.lastOrNull() ?: "?"} · ${value.relativeAge()}", dim)
        if (!value.cwdExists) right.append("  dir removed", SimpleTextAttributes.ERROR_ATTRIBUTES)

        root.toolTipText = tooltip(value)
        return root
    }

    private fun tooltip(session: ClaudeSession): String {
        val lines = listOfNotNull(
            session.color?.let { "<b>${legend[it] ?: it}</b>" },
            session.firstPrompt?.let { StringUtil.escapeXmlEntities(StringUtil.shortenTextWithEllipsis(it, 200, 0)) },
            "${session.lastActivity()} · ${session.prompts} prompts",
            "<code>${session.id}</code>",
        )
        return lines.joinToString("<br>", prefix = "<html>", postfix = "</html>")
    }

    private companion object {
        val MUTED = JBColor.namedColor("Label.infoForeground", JBColor(0x6E6E6E, 0x9A9A9A))
    }
}
