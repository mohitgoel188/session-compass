package io.github.mohitgoel188.sessioncompass.toolwindow

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionPlaces
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.openapi.wm.ex.ToolWindowManagerListener
import com.intellij.ui.ColoredTreeCellRenderer
import com.intellij.ui.DocumentAdapter
import com.intellij.ui.DoubleClickListener
import com.intellij.ui.OnePixelSplitter
import com.intellij.ui.PopupHandler
import com.intellij.ui.SearchTextField
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.content.ContentFactory
import com.intellij.ui.treeStructure.Tree
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.tree.TreeUtil
import io.github.mohitgoel188.sessioncompass.model.AgentSession
import io.github.mohitgoel188.sessioncompass.model.SessionOrdering
import io.github.mohitgoel188.sessioncompass.open.SessionOpener
import io.github.mohitgoel188.sessioncompass.settings.SessionCompassSettings
import io.github.mohitgoel188.sessioncompass.tickets.TicketTitles
import io.github.mohitgoel188.sessioncompass.ui.SessionLoader
import io.github.mohitgoel188.sessioncompass.ui.SessionMenu
import io.github.mohitgoel188.sessioncompass.ui.SessionPreview
import io.github.mohitgoel188.sessioncompass.ui.SessionRenderer
import java.awt.BorderLayout
import java.awt.event.MouseEvent
import java.text.NumberFormat
import javax.swing.JPanel
import javax.swing.JTree
import javax.swing.event.DocumentEvent
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.DefaultTreeModel

/** "Agent Sessions" tool window: tickets with their sessions and total tokens, plus details. */
class SessionsToolWindowFactory : ToolWindowFactory, DumbAware {
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val panel = SessionsPanel(project)
        toolWindow.contentManager.addContent(ContentFactory.getInstance().createContent(panel.component, "", false))
        project.messageBus.connect(toolWindow.disposable).subscribe(
            ToolWindowManagerListener.TOPIC,
            object : ToolWindowManagerListener {
                override fun toolWindowShown(shown: ToolWindow) {
                    if (shown.id == toolWindow.id) panel.reload()
                }
            },
        )
        panel.reload()
    }
}

/** A ticket group: key, its sessions and their summed tokens. */
private data class TicketGroup(val label: String, val sessions: List<AgentSession>, val title: String? = null) {
    val tokens: Long get() = sessions.sumOf { it.usage.total }
}

private class SessionsPanel(private val project: Project) {
    private val root = DefaultMutableTreeNode()
    private val tree = Tree(DefaultTreeModel(root)).apply {
        isRootVisible = false
        showsRootHandles = true
        cellRenderer = Renderer()
    }
    private val preview = SessionPreview(project)
    private val search = SearchTextField(false)
    private var sessions: List<AgentSession> = emptyList()
    val component = JPanel(BorderLayout())

    init {
        val toolbar = ActionManager.getInstance().createActionToolbar(
            "SessionCompass.ToolWindow",
            DefaultActionGroup(object : DumbAwareAction("Refresh", "Re-read agent sessions", AllIcons.Actions.Refresh) {
                override fun getActionUpdateThread() = ActionUpdateThread.EDT
                override fun actionPerformed(e: AnActionEvent) = reload()
            }),
            true,
        ).apply { targetComponent = tree }
        search.textEditor.emptyText.text = "Filter by ticket, title, repo, branch or prompt"
        search.addDocumentListener(object : DocumentAdapter() {
            override fun textChanged(e: DocumentEvent) = rebuild()
        })
        tree.addTreeSelectionListener { preview.show(selected()) }
        object : DoubleClickListener() {
            override fun onDoubleClick(event: MouseEvent): Boolean {
                selected()?.let { SessionOpener.open(project, it) }
                return selected() != null
            }
        }.installOn(tree)
        PopupHandler.installPopupMenu(tree, SessionMenu.group(project, ::selected, ::reload), ActionPlaces.TOOLWINDOW_POPUP)

        val top = JPanel(BorderLayout()).apply {
            add(toolbar.component, BorderLayout.WEST)
            add(search, BorderLayout.CENTER)
        }
        component.add(top, BorderLayout.NORTH)
        component.add(
            OnePixelSplitter(true, "SessionCompass.ToolWindow.Split", 0.55f).apply {
                firstComponent = JBScrollPane(tree).apply { border = JBUI.Borders.empty() }
                secondComponent = preview.component
            },
            BorderLayout.CENTER,
        )
    }

    fun reload() = SessionLoader.load(project, "Refreshing agent sessions") {
        sessions = it
        rebuild()
    }

    private fun rebuild() {
        val settings = SessionCompassSettings.get()
        val prefix = settings.state.archivedPrefix.orEmpty()
        val query = search.text
        val visible = sessions.filter { !it.isArchived(prefix) && it.matches(query) }
        val byTicket = LinkedHashMap<String, MutableList<AgentSession>>()
        visible.forEach { s ->
            val keys = s.tickets.ifEmpty { listOf(SessionOrdering.NO_TICKET) }
            keys.forEach { byTicket.getOrPut(it) { mutableListOf() } += s }
        }
        val titles = TicketTitles.of(project, sessions)
        val groups = byTicket.map { (k, v) -> TicketGroup(k, v.sortedByDescending { it.lastTs.orEmpty() }, titles[k]) }
            .sortedWith(compareBy<TicketGroup> { it.label == SessionOrdering.NO_TICKET }.thenByDescending { g -> g.sessions.first().lastTs.orEmpty() })
        root.removeAllChildren()
        groups.forEach { g ->
            val node = DefaultMutableTreeNode(g)
            g.sessions.forEach { node.add(DefaultMutableTreeNode(it)) }
            root.add(node)
        }
        (tree.model as DefaultTreeModel).reload()
        if (query.isNotBlank()) TreeUtil.expandAll(tree)
    }

    private fun selected(): AgentSession? =
        (tree.lastSelectedPathComponent as? DefaultMutableTreeNode)?.userObject as? AgentSession

    private inner class Renderer : ColoredTreeCellRenderer() {
        override fun customizeCellRenderer(
            tree: JTree, value: Any?, selected: Boolean, expanded: Boolean, leaf: Boolean, row: Int, hasFocus: Boolean,
        ) {
            when (val item = (value as? DefaultMutableTreeNode)?.userObject) {
                is TicketGroup -> {
                    icon = AllIcons.Nodes.Tag
                    append(item.label, SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES)
                    item.title?.let { append("  $it") }
                    append(
                        "  ${item.sessions.size} session${if (item.sessions.size == 1) "" else "s"} · ${NumberFormat.getIntegerInstance().format(item.tokens)} tokens",
                        SimpleTextAttributes.GRAYED_ATTRIBUTES,
                    )
                }
                is AgentSession -> SessionRenderer.append(this, null, item, selected, SessionCompassSettings.get().state.archivedPrefix.orEmpty())
            }
        }
    }
}
