package io.github.mohitgoel188.sessioncompass.tickets

import com.intellij.openapi.project.Project
import io.github.mohitgoel188.sessioncompass.open.ActiveTaskTicket
import io.github.mohitgoel188.sessioncompass.settings.SessionCompassSettings
import java.nio.file.Files
import java.nio.file.Path

/**
 * The ticket the open project is working on: the active task of Tasks & Contexts when that
 * is enabled and set, otherwise the key in the checked-out branch name.
 */
object ActiveTicket {
    data class Ticket(val key: String, val url: String?)

    fun of(project: Project): Ticket? {
        val settings = SessionCompassSettings.get()
        if (settings.state.useTaskManager) {
            val tasks = ActiveTaskTicket.getOrNull(project)
            tasks.activeKey(project)?.let { return Ticket(it, tasks.activeUrl(project) ?: urlFor(it)) }
        }
        val branch = project.basePath?.let { currentBranch(Path.of(it)) } ?: return null
        return settings.scheme().keysInBranch(branch).firstOrNull()?.let { Ticket(it, urlFor(it)) }
    }

    fun urlFor(key: String): String? = ticketUrl(SessionCompassSettings.get().state.ticketUrlTemplate.orEmpty(), key)

    /** Branch checked out in [root]; follows a worktree's `.git` file. Null when detached. */
    fun currentBranch(root: Path): String? {
        val git = root.resolve(".git")
        val gitDir = when {
            Files.isDirectory(git) -> git
            Files.isRegularFile(git) -> Files.readString(git).trim().removePrefix("gitdir:").trim()
                .let { root.resolve(it).normalize() }
            else -> return null
        }
        val head = gitDir.resolve("HEAD").takeIf(Files::isRegularFile)?.let(Files::readString)?.trim() ?: return null
        return head.removePrefix("ref: refs/heads/").takeIf { it != head }
    }
}
