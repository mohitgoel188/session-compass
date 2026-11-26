package io.github.mohitgoel188.airjirasessions

import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CustomShortcutSet
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.popup.JBPopup
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.ui.CollectionListModel
import com.intellij.ui.DocumentAdapter
import com.intellij.ui.DoubleClickListener
import com.intellij.ui.ScrollingUtil
import com.intellij.ui.SearchTextField
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBScrollPane
import com.intellij.util.ui.ColorIcon
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import com.intellij.util.ui.WrapLayout
import java.awt.BorderLayout
import java.awt.Cursor
import java.awt.FlowLayout
import java.awt.Font
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.JPanel
import javax.swing.KeyStroke
import javax.swing.ListSelectionModel
import javax.swing.event.DocumentEvent

/**
 * Session finder: search field, sessions grouped by repo, and a footer with the color
 * legend (click a color to filter by it), an archived toggle and the match count.
 */
class SessionPopup(
    private val project: Project,
    sessions: List<ClaudeSession>,
    private val legend: Map<String, String>,
) {
    private val all = ClaudeSession.sortForProject(sessions, project.basePath)
    private val model = CollectionListModel<ClaudeSession>()
    private val list = JBList(model)
    private val search = SearchTextField(false)
    private val showArchived = JBCheckBox("Show archived (${all.count { it.isArchived }})", false)
    private val count = JBLabel().apply { foreground = UIUtil.getContextHelpForeground() }
    private val chips = mutableMapOf<String, JBLabel>()
    /** Legend filter; single-select because a session has exactly one color. */
    private var activeColor: String? = null
    private var popup: JBPopup? = null

    fun show() {
        list.selectionMode = ListSelectionModel.SINGLE_SELECTION
        list.emptyText.text = "No matching sessions"
        list.cellRenderer = SessionRenderer(legend, ::groupOf, ::isGroupStart)
        search.textEditor.emptyText.text = "Ticket, title, repo or branch: words match in any order"
        search.addDocumentListener(object : DocumentAdapter() {
            override fun textChanged(e: DocumentEvent) = refilter()
        })
        showArchived.addActionListener { refilter() }
        ScrollingUtil.installActions(list, search.textEditor)
        object : DoubleClickListener() {
            override fun onDoubleClick(event: MouseEvent): Boolean {
                list.selectedValue?.let(::open)
                return true
            }
        }.installOn(list)

        val panel = JPanel(BorderLayout()).apply {
            add(search, BorderLayout.NORTH)
            add(JBScrollPane(list).apply { border = JBUI.Borders.empty() }, BorderLayout.CENTER)
            add(footer(), BorderLayout.SOUTH)
            preferredSize = JBUI.size(960, 560)
        }
        shortcut(panel, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0)) { open(it) }
        shortcut(panel, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.ALT_DOWN_MASK)) {
            popup?.cancel()
            SessionOpener.copyResume(project, it)
        }
        refilter()

        popup = JBPopupFactory.getInstance()
            .createComponentPopupBuilder(panel, search.textEditor)
            .setTitle("Claude Sessions")
            .setResizable(true)
            .setMovable(true)
            .setRequestFocus(true)
            .setFocusable(true)
            .setCancelOnClickOutside(true)
            .setDimensionServiceKey(project, "AirJiraSessions.Popup", true)
            .createPopup()
            .also { it.showCenteredInCurrentWindow(project) }
    }

    /** Two rows: the color legend (wraps onto as many lines as it needs), then the controls. */
    private fun footer(): JPanel {
        val legendPanel = JPanel(WrapLayout(FlowLayout.LEFT, JBUI.scale(12), JBUI.scale(2))).apply { isOpaque = false }
        val present = all.mapNotNull { it.color }.groupingBy { it }.eachCount()
        SessionColors.ORDER.filter { it in present }.forEach { name ->
            val swatch = SessionColors.of(name) ?: return@forEach
            val chip = JBLabel("${legend[name] ?: name} ${present[name]}", ColorIcon(JBUI.scale(9), swatch), JBLabel.LEFT)
            chip.cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            chip.toolTipText = "Show only $name sessions (click again to clear)"
            chip.addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(e: MouseEvent) = toggleColor(name)
            })
            chips[name] = chip
            legendPanel.add(chip)
        }
        val hints = JBLabel("Enter open in Air · ⌥Enter copy resume").apply {
            foreground = UIUtil.getContextHelpForeground()
        }
        val controls = JPanel(BorderLayout(JBUI.scale(12), 0)).apply {
            isOpaque = false
            border = JBUI.Borders.emptyTop(4)
            add(showArchived, BorderLayout.WEST)
            add(
                JPanel(FlowLayout(FlowLayout.RIGHT, JBUI.scale(12), 0)).apply {
                    isOpaque = false
                    add(count)
                    add(hints)
                },
                BorderLayout.EAST,
            )
        }
        return JPanel(BorderLayout()).apply {
            border = JBUI.Borders.compound(
                JBUI.Borders.customLineTop(JBUI.CurrentTheme.Popup.separatorColor()),
                JBUI.Borders.empty(6, 8),
            )
            add(legendPanel, BorderLayout.CENTER)
            add(controls, BorderLayout.SOUTH)
        }
    }

    private fun toggleColor(name: String) {
        activeColor = if (activeColor == name) null else name
        chips.forEach { (chipColor, chip) ->
            chip.font = chip.font.deriveFont(if (chipColor == activeColor) Font.BOLD else Font.PLAIN)
        }
        refilter()
    }

    private fun refilter() {
        val keep = list.selectedValue?.id
        val rows = all.filter {
            (showArchived.isSelected || !it.isArchived) &&
                (activeColor == null || it.color == activeColor) &&
                it.matches(search.text)
        }
        model.replaceAll(rows)
        val index = rows.indexOfFirst { it.id == keep }.takeIf { it >= 0 } ?: 0
        if (rows.isNotEmpty()) ScrollingUtil.selectItem(list, index)
        count.text = "${rows.size} of ${all.size}"
    }

    private fun groupOf(session: ClaudeSession) = ClaudeSession.groupLabel(session, project.basePath)

    private fun isGroupStart(index: Int): Boolean =
        index == 0 || index >= model.size || groupOf(model.getElementAt(index - 1)) != groupOf(model.getElementAt(index))

    private fun open(session: ClaudeSession) {
        popup?.cancel()
        SessionOpener.open(project, session)
    }

    private fun shortcut(panel: JPanel, key: KeyStroke, onSelected: (ClaudeSession) -> Unit) {
        object : DumbAwareAction() {
            override fun actionPerformed(e: AnActionEvent) {
                list.selectedValue?.let(onSelected)
            }
        }.registerCustomShortcutSet(CustomShortcutSet(key), panel)
    }
}
