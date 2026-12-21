package io.github.mohitgoel188.sessioncompass.open

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project

/** Runs a command in the IDE terminal. Registered only when the Terminal plugin is enabled. */
interface SessionTerminal {
    fun run(project: Project, workingDirectory: String?, tabName: String, command: String)

    companion object {
        fun getOrNull(): SessionTerminal? =
            ApplicationManager.getApplication().getService(SessionTerminal::class.java)
    }
}

/** The active task's ticket key from Tasks & Contexts; null when there is none. */
interface ActiveTaskTicket {
    fun activeKey(project: Project): String?

    fun activeUrl(project: Project): String?

    companion object {
        fun getOrNull(@Suppress("UNUSED_PARAMETER") project: Project): ActiveTaskTicket = TaskManagerTicket
    }
}
