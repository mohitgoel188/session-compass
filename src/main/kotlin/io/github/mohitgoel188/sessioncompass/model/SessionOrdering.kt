package io.github.mohitgoel188.sessioncompass.model

import io.github.mohitgoel188.sessioncompass.settings.SessionCompassSettings.GroupBy

/** Grouping and order of session lists (popup, tool window, Search Everywhere). */
object SessionOrdering {
    const val NO_FOLDER = "No folder recorded"
    const val NO_TICKET = "No ticket"
    const val NO_COLOR = "No color"

    /** Header of the group [session] belongs to under [groupBy]. */
    fun groupLabel(
        session: AgentSession,
        groupBy: GroupBy,
        projectPath: String?,
        colorLabel: (String) -> String = { it },
    ): String = when (groupBy) {
        GroupBy.REPO -> when {
            session.repoRoot == null -> NO_FOLDER
            isProjectRepo(session, projectPath) -> "${session.repoName} · this project"
            else -> session.repoName
        }
        GroupBy.TICKET -> session.tickets.firstOrNull() ?: NO_TICKET
        GroupBy.COLOR -> session.color?.let(colorLabel) ?: NO_COLOR
        GroupBy.DATE -> session.day()
    }

    /**
     * Sessions of the open project's repo first (when [projectFirst]), then groups in a stable
     * order; within a group, active sessions before archived ones, most recent first.
     * Filtering keeps this order.
     */
    fun sort(
        sessions: List<AgentSession>,
        groupBy: GroupBy,
        projectPath: String?,
        projectFirst: Boolean = true,
        archivedPrefix: String = AgentSession.DEFAULT_ARCHIVED_PREFIX,
    ): List<AgentSession> {
        val byGroup: Comparator<AgentSession> = when (groupBy) {
            GroupBy.REPO -> compareBy<AgentSession> { if (it.repoRoot == null) 1 else 0 }.thenBy { it.repoName.lowercase() }
            GroupBy.TICKET -> compareBy<AgentSession> { if (it.tickets.isEmpty()) 1 else 0 }
                .thenByDescending { it.tickets.firstOrNull().orEmpty() }
            GroupBy.COLOR -> compareBy<AgentSession> { if (it.color == null) 1 else 0 }.thenBy { it.color.orEmpty() }
            GroupBy.DATE -> compareByDescending { it.day() }
        }
        val projectRank = compareBy<AgentSession> { if (projectFirst && isProjectRepo(it, projectPath)) 0 else 1 }
        val order = if (groupBy == GroupBy.REPO) projectRank.then(byGroup) else byGroup
        return sessions.sortedWith(
            order.thenBy { it.isArchived(archivedPrefix) }.thenByDescending { it.lastTs.orEmpty() },
        )
    }

    fun isProjectRepo(session: AgentSession, projectPath: String?): Boolean =
        projectPath != null && session.repoRoot != null && session.repoRoot == AgentSession.repoRootOf(projectPath)
}
