package io.github.mohitgoel188.sessioncompass.ui

import com.intellij.notification.NotificationType
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import io.github.mohitgoel188.sessioncompass.index.SessionIndexService
import io.github.mohitgoel188.sessioncompass.model.AgentSession
import io.github.mohitgoel188.sessioncompass.open.notify

/** Loads sessions in the background with a progress indicator, then calls [onLoaded] on the EDT. */
object SessionLoader {
    fun load(project: Project, title: String = "Loading agent sessions", onLoaded: (List<AgentSession>) -> Unit) {
        object : Task.Backgroundable(project, title, true) {
            private var sessions: List<AgentSession> = emptyList()

            override fun run(indicator: ProgressIndicator) {
                sessions = SessionIndexService.get().sessions()
            }

            override fun onSuccess() = onLoaded(sessions)

            override fun onThrowable(error: Throwable) =
                notify(project, "Could not read agent sessions: ${error.message ?: error}", NotificationType.ERROR)
        }.queue()
    }
}
