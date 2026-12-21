package io.github.mohitgoel188.sessioncompass.ui

import com.intellij.openapi.actionSystem.ActionPlaces
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CustomShortcutSet
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.popup.JBPopup
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.ui.CollectionListModel
import com.intellij.ui.DocumentAdapter
import com.intellij.ui.DoubleClickListener
import com.intellij.ui.OnePixelSplitter
import com.intellij.ui.PopupHandler
import com.intellij.ui.ScrollingUtil
import com.intellij.ui.SearchTextField
import com.intellij.ui.dsl.listCellRenderer.textListCellRenderer
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBScrollPane
import com.intellij.util.ui.ColorIcon
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import com.intellij.util.ui.WrapLayout
import io.github.mohitgoel188.sessioncompass.model.AgentSession
import io.github.mohitgoel188.sessioncompass.model.SessionOrdering
import io.github.mohitgoel188.sessioncompass.open.AirBridge
import io.github.mohitgoel188.sessioncompass.open.SessionOpener
import io.github.mohitgoel188.sessioncompass.settings.SessionCompassSettings
import io.github.mohitgoel188.sessioncompass.settings.SessionCompassSettings.GroupBy
import io.github.mohitgoel188.sessioncompass.tickets.TicketTitles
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
 * Session finder: search field, grouped session list with a details pane, and a footer with
 * the color legend (click a color to filter by it), group-by, archived toggle and count.
 * [scope], when given, narrows the list (e.g. "sessions that edited Foo.kt") until cleared.
 */
class SessionPopup(
    private val project: Project,
    sessions: List<AgentSession>,
    private val title: String = "Agent Sessions",
    private val scope: Scope? = null,
) {
    data class Scope(val label: String, val test: (AgentSession) -> Boolean)

    private val settings = SessionCompassSettings.get()
    private var all: List<AgentSession> = sessions
    private val model = CollectionListModel<AgentSession>()
    private val list = JBList(model)
    private val preview = SessionPreview(project)
    private val search = SearchTextField(false)
    private val showArchived = JBCheckBox("Show archived", false)
    private val groupBy = ComboBox(GroupBy.entries.toTypedArray()).apply {
        selectedItem = settings.state.groupBy
        renderer = textListCellRenderer("") { "Group: ${it.displayName}" }
    }
    private val count = JBLabel().apply { foreground = UIUtil.getContextHelpForeground() }
    private val scopeChip = JBLabel()
    private val legendPanel = JPanel(WrapLayout(FlowLayout.LEFT, JBUI.scale(12), JBUI.scale(2))).apply { isOpaque = false }
    private val chips = mutableMapOf<String, JBLabel>()
    private var scopeActive = scope != null
    /** Legend filter; single-select because a session has exactly one color. */
    private var activeColor: String? = null
    private var popup: JBPopup? = null
    private var ticketTitles: Map<String, String> = emptyMap()

    fun show() {
        list.selectionMode = ListSelectionModel.SINGLE_SELECTION
        list.emptyText.text = "No matching sessions"
        list.cellRenderer = SessionRenderer({ archivedPrefix() }, ::groupOf, ::isGroupStart)
        list.addListSelectionListener { if (!it.valueIsAdjusting) preview.show(list.selectedValue) }
        search.textEditor.emptyText.text = "Ticket, title, repo, branch or prompt: words match in any order"
        search.addDocumentListener(object : DocumentAdapter() {
            override fun textChanged(e: DocumentEvent) = refilter()
        })
        showArchived.addActionListener { refilter() }
        groupBy.addActionListener {
            settings.state.groupBy = groupBy.selectedItem as GroupBy
            resort()
        }
        ScrollingUtil.installActions(list, search.textEditor)
        object : DoubleClickListener() {
            override fun onDoubleClick(event: MouseEvent): Boolean {
                list.selectedValue?.let(::open)
                return true
            }
        }.installOn(list)
        PopupHandler.installPopupMenu(list, SessionMenu.group(project, { list.selectedValue }, ::reload), ActionPlaces.POPUP)

        val split = OnePixelSplitter(false, "SessionCompass.Popup.Split", 0.62f).apply {
            firstComponent = JBScrollPane(list).apply { border = JBUI.Borders.empty() }
            secondComponent = preview.component
        }
        val panel = JPanel(BorderLayout()).apply {
            add(search, BorderLayout.NORTH)
            add(split, BorderLayout.CENTER)
            add(footer(), BorderLayout.SOUTH)
            preferredSize = JBUI.size(1100, 600)
        }
        shortcut(panel, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0)) { open(it) }
        shortcut(panel, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.ALT_DOWN_MASK)) {
            popup?.cancel()
            SessionOpener.copyResume(project, it)
        }
        resort()

        popup = JBPopupFactory.getInstance()
            .createComponentPopupBuilder(panel, search.textEditor)
            .setTitle(title)
            .setResizable(true)
            .setMovable(true)
            .setRequestFocus(true)
            .setFocusable(true)
            .setCancelOnClickOutside(true)
            .setDimensionServiceKey(project, "SessionCompass.Popup", true)
            .createPopup()
            .also { it.showCenteredInCurrentWindow(project) }
    }

    /** Re-reads sessions after a transcript edit (color, title, archive). */
    private fun reload() {
        SessionLoader.load(project, "Refreshing sessions") { fresh ->
            all = fresh
            resort()
        }
    }

    private fun footer(): JPanel {
        val hints = JBLabel(
            (if (AirBridge.isAvailable()) "Enter open in Air" else "Enter resume") + " · ⌥Enter copy command · right-click for more",
        ).apply { foreground = UIUtil.getContextHelpForeground() }
        scopeChip.cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        scopeChip.toolTipText = "Click to show all sessions"
        scopeChip.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                scopeActive = false
                scopeChip.isVisible = false
                refilter()
            }
        })
        scopeChip.text = scope?.let { "${it.label}  ✕" }.orEmpty()
        scopeChip.isVisible = scope != null
        val controls = JPanel(BorderLayout(JBUI.scale(12), 0)).apply {
            isOpaque = false
            border = JBUI.Borders.emptyTop(4)
            add(JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(10), 0)).apply {
                isOpaque = false
                add(groupBy)
                add(showArchived)
                add(scopeChip)
            }, BorderLayout.WEST)
            add(JPanel(FlowLayout(FlowLayout.RIGHT, JBUI.scale(12), 0)).apply {
                isOpaque = false
                add(count)
                add(hints)
            }, BorderLayout.EAST)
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

    private fun rebuildLegend() {
        legendPanel.removeAll()
        chips.clear()
        val present = all.mapNotNull { it.color }.groupingBy { it }.eachCount()
        SessionColors.NAMES.filter { it in present }.forEach { name ->
            val swatch = SessionColors.of(name) ?: return@forEach
            val chip = JBLabel("${settings.colorLabel(name)} ${present[name]}", ColorIcon(JBUI.scale(9), swatch), JBLabel.LEFT)
            chip.cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            chip.toolTipText = "Show only $name sessions (click again to clear)"
            chip.font = chip.font.deriveFont(if (name == activeColor) Font.BOLD else Font.PLAIN)
            chip.addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(e: MouseEvent) = toggleColor(name)
            })
            chips[name] = chip
            legendPanel.add(chip)
        }
        legendPanel.revalidate()
        legendPanel.repaint()
    }

    private fun toggleColor(name: String) {
        activeColor = if (activeColor == name) null else name
        chips.forEach { (chipColor, chip) -> chip.font = chip.font.deriveFont(if (chipColor == activeColor) Font.BOLD else Font.PLAIN) }
        refilter()
    }

    private fun resort() {
        ticketTitles = TicketTitles.of(project, all)
        all = SessionOrdering.sort(all, currentGroupBy(), project.basePath, settings.state.projectFirst, archivedPrefix())
        showArchived.text = "Show archived (${all.count { it.isArchived(archivedPrefix()) }})"
        rebuildLegend()
        refilter()
    }

    private fun refilter() {
        val keep = list.selectedValue?.id
        val prefix = archivedPrefix()
        val rows = all.filter {
            (showArchived.isSelected || !it.isArchived(prefix)) &&
                (activeColor == null || it.color == activeColor) &&
                (!scopeActive || scope?.test?.invoke(it) != false) &&
                it.matches(search.text)
        }
        model.replaceAll(rows)
        val index = rows.indexOfFirst { it.id == keep }.takeIf { it >= 0 } ?: 0
        if (rows.isNotEmpty()) ScrollingUtil.selectItem(list, index) else preview.show(null)
        count.text = "${rows.size} of ${all.size}"
    }

    private fun currentGroupBy() = groupBy.selectedItem as? GroupBy ?: GroupBy.REPO

    private fun groupOf(session: AgentSession) =
        SessionOrdering.groupLabel(session, currentGroupBy(), project.basePath, { settings.colorLabel(it) ?: it }, ticketTitles::get)

    private fun isGroupStart(index: Int): Boolean =
        index == 0 || index >= model.size || groupOf(model.getElementAt(index - 1)) != groupOf(model.getElementAt(index))

    private fun archivedPrefix() = settings.state.archivedPrefix.orEmpty()

    private fun open(session: AgentSession) {
        popup?.cancel()
        SessionOpener.open(project, session)
    }

    private fun shortcut(panel: JPanel, key: KeyStroke, onSelected: (AgentSession) -> Unit) {
        object : DumbAwareAction() {
            override fun actionPerformed(e: AnActionEvent) {
                list.selectedValue?.let(onSelected)
            }
        }.registerCustomShortcutSet(CustomShortcutSet(key), panel)
    }
}
