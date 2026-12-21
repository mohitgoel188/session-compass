package io.github.mohitgoel188.sessioncompass.statusbar

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.StatusBar
import com.intellij.openapi.wm.StatusBarWidget
import com.intellij.openapi.wm.StatusBarWidgetFactory
import com.intellij.util.Consumer
import com.intellij.util.concurrency.AppExecutorUtil
import io.github.mohitgoel188.sessioncompass.actions.SessionsForCurrentTicketAction
import io.github.mohitgoel188.sessioncompass.index.SessionIndexService
import io.github.mohitgoel188.sessioncompass.settings.SessionCompassSettings
import io.github.mohitgoel188.sessioncompass.tickets.ActiveTicket
import java.awt.Component
import java.awt.event.MouseEvent
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Status bar: "ABC-123 · 3 sessions" for the current ticket; click to list them. */
class TicketSessionsWidgetFactory : StatusBarWidgetFactory {
    override fun getId() = ID

    override fun getDisplayName() = "Session Compass: Current Ticket Sessions"

    override fun isAvailable(project: Project) = SessionCompassSettings.get().state.showStatusBarWidget

    override fun createWidget(project: Project): StatusBarWidget = TicketSessionsWidget(project)

    companion object {
        const val ID = "SessionCompass.TicketSessions"
    }
}

private class TicketSessionsWidget(private val project: Project) : StatusBarWidget, StatusBarWidget.TextPresentation {
    @Volatile private var text = ""
    @Volatile private var tooltip = ""
    private var statusBar: StatusBar? = null
    private var refresh: ScheduledFuture<*>? = null

    override fun ID() = TicketSessionsWidgetFactory.ID

    override fun getPresentation() = this

    override fun install(statusBar: StatusBar) {
        this.statusBar = statusBar
        refresh = AppExecutorUtil.getAppScheduledExecutorService()
            .scheduleWithFixedDelay(::recompute, 0, REFRESH_SECONDS, TimeUnit.SECONDS)
    }

    override fun dispose() {
        refresh?.cancel(false)
        statusBar = null
    }

    override fun getText() = text

    override fun getTooltipText() = tooltip

    override fun getAlignment() = Component.LEFT_ALIGNMENT

    override fun getClickConsumer(): Consumer<MouseEvent> = Consumer { SessionsForCurrentTicketAction.show(project) }

    private fun recompute() {
        if (project.isDisposed) return
        val ticket = ActiveTicket.of(project)
        val (newText, newTip) = if (ticket == null) {
            "" to ""
        } else {
            val count = runCatching {
                SessionIndexService.get().sessions().count { SessionsForCurrentTicketAction.linked(it, ticket.key) }
            }.getOrDefault(0)
            "${ticket.key} · $count session${if (count == 1) "" else "s"}" to "Agent sessions linked to ${ticket.key}. Click to list them."
        }
        if (newText == text) return
        text = newText
        tooltip = newTip
        ApplicationManager.getApplication().invokeLater { statusBar?.updateWidget(ID()) }
    }

    private companion object {
        const val REFRESH_SECONDS = 30L
    }
}
