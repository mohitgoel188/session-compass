package io.github.mohitgoel188.sessioncompass.tickets

import com.intellij.openapi.project.Project
import io.github.mohitgoel188.sessioncompass.model.AgentSession
import io.github.mohitgoel188.sessioncompass.open.TaskManagerTicket

/**
 * Short titles for ticket keys, without network calls: the issue summary from Tasks & Contexts
 * when the tracker is connected there, else what the sessions themselves say about the ticket
 * (the agent's title of the first session, its custom title, then its first prompt).
 */
object TicketTitles {
    const val MAX_LENGTH = 48

    fun of(project: Project?, sessions: List<AgentSession>): Map<String, String> {
        val fromTasks = project?.let(TaskManagerTicket::summaries).orEmpty()
        return fromSessions(sessions) + fromTasks.mapValues { (_, v) -> shorten(v) }
    }

    /** Title per ticket from its earliest tier-1 session with something meaningful to say. */
    fun fromSessions(sessions: List<AgentSession>): Map<String, String> {
        val byTicket = HashMap<String, MutableList<AgentSession>>()
        sessions.forEach { s -> s.tickets.forEach { byTicket.getOrPut(it) { mutableListOf() } += s } }
        return byTicket.mapNotNull { (key, list) ->
            list.sortedBy { it.record.firstTs ?: it.lastTs.orEmpty() }
                .firstNotNullOfOrNull { s ->
                    listOf(s.record.aiTitle, s.record.customTitle, s.firstPrompt)
                        .firstNotNullOfOrNull { candidate -> clean(candidate, key) }
                }
                ?.let { key to it }
        }.toMap()
    }

    /** Drops the key, archive prefix and id-like noise ("pr-ABC-12-623"); null if nothing is left. */
    fun clean(text: String?, key: String): String? {
        if (text.isNullOrBlank()) return null
        val stripped = text
            .replace(Regex("""^\[[^]]*]\s*"""), "")
            .replace(key, " ", ignoreCase = true)
            .replace(Regex("""(?i)\b(pr|mr)\b"""), " ")
            .replace(Regex("""[_/#:]+|(?<![A-Za-z])-+|-+(?![A-Za-z])"""), " ")
            .replace(Regex("""\b\d+\b"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        val words = stripped.split(' ').count { w -> w.count(Char::isLetter) >= 2 }
        return if (words >= 2) shorten(stripped.replaceFirstChar { it.uppercase() }) else null
    }

    fun shorten(text: String): String {
        val oneLine = text.replace('\n', ' ').trim()
        return if (oneLine.length <= MAX_LENGTH) oneLine else oneLine.take(MAX_LENGTH - 1).trimEnd() + "…"
    }
}
