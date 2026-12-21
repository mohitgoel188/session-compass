package io.github.mohitgoel188.sessioncompass.search

import com.intellij.ide.actions.searcheverywhere.SearchEverywhereContributor
import com.intellij.ide.actions.searcheverywhere.SearchEverywhereContributorFactory
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.project.Project
import com.intellij.ui.SimpleColoredComponent
import com.intellij.util.Processor
import io.github.mohitgoel188.sessioncompass.index.SessionIndexService
import io.github.mohitgoel188.sessioncompass.model.AgentSession
import io.github.mohitgoel188.sessioncompass.open.SessionOpener
import io.github.mohitgoel188.sessioncompass.settings.SessionCompassSettings
import io.github.mohitgoel188.sessioncompass.ui.SessionRenderer
import java.awt.Component
import javax.swing.JList
import javax.swing.ListCellRenderer

/**
 * A "Sessions" tab in Search Everywhere (Shift Shift). The contributor API is @Deprecated but
 * not scheduled for removal; its successor (SeItemsProvider) is still @ApiStatus.Experimental.
 */
@Suppress("DEPRECATION")
class SessionsSearchContributor(private val project: Project) : SearchEverywhereContributor<AgentSession> {
    override fun getSearchProviderId() = "SessionCompass.Sessions"

    override fun getGroupName() = "Sessions"

    override fun getSortWeight() = SORT_WEIGHT

    override fun showInFindResults() = false

    override fun isShownInSeparateTab() = true

    override fun fetchElements(pattern: String, progressIndicator: ProgressIndicator, consumer: Processor<in AgentSession>) {
        if (pattern.isBlank()) return
        val prefix = SessionCompassSettings.get().state.archivedPrefix.orEmpty()
        SessionIndexService.get().sessions()
            .asSequence()
            .filter { !it.isArchived(prefix) && it.matches(pattern) }
            .take(MAX_RESULTS)
            .forEach { if (progressIndicator.isCanceled || !consumer.process(it)) return }
    }

    override fun processSelectedItem(selected: AgentSession, modifiers: Int, searchText: String): Boolean {
        SessionOpener.open(project, selected)
        return true
    }

    override fun getElementsRenderer(): ListCellRenderer<in AgentSession> = Renderer()

    private class Renderer : ListCellRenderer<AgentSession> {
        private val label = SimpleColoredComponent()

        override fun getListCellRendererComponent(
            list: JList<out AgentSession>, value: AgentSession, index: Int, selected: Boolean, focused: Boolean,
        ): Component {
            SessionRenderer.append(label, null, value, selected, SessionCompassSettings.get().state.archivedPrefix.orEmpty())
            label.background = if (selected) list.selectionBackground else list.background
            label.isOpaque = true
            return label
        }
    }

    @Suppress("DEPRECATION")
    class Factory : SearchEverywhereContributorFactory<AgentSession> {
        override fun createContributor(initEvent: AnActionEvent): SearchEverywhereContributor<AgentSession> =
            SessionsSearchContributor(initEvent.project ?: error("Search Everywhere without a project"))
    }

    private companion object {
        const val SORT_WEIGHT = 450
        const val MAX_RESULTS = 50
    }
}
