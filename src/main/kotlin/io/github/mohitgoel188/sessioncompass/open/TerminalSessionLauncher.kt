package io.github.mohitgoel188.sessioncompass.open

import com.intellij.openapi.project.Project
import org.jetbrains.plugins.terminal.TerminalToolWindowManager

/** [SessionTerminal] backed by the bundled Terminal plugin (see session-compass-terminal.xml). */
class TerminalSessionLauncher : SessionTerminal {
    // createShellWidget is @Deprecated but not scheduled for removal; its successor
    // (TerminalToolWindowTabsManager) is still @ApiStatus.Experimental/Internal in 2026.3.
    @Suppress("DEPRECATION")
    override fun run(project: Project, workingDirectory: String?, tabName: String, command: String) {
        val widget = TerminalToolWindowManager.getInstance(project)
            .createShellWidget(workingDirectory ?: project.basePath, tabName, true, true)
        widget.sendCommandToExecute(command)
    }
}
