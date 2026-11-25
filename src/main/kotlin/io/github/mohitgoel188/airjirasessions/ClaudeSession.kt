package io.github.mohitgoel188.airjirasessions

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** One Claude Code session as reported by `jira_sessions.py sessions`. */
data class ClaudeSession(
    val id: String,
    val cwd: String?,
    val branches: List<String>,
    val title: String?,
    val firstPrompt: String?,
    val lastTs: String?,
    val prompts: Int,
    /** Tickets the session worked on (tier 1). */
    val tickets: List<String>,
    /** Tickets whose branch was merely checked out when the session started (tier 2). */
    val related: List<String>,
    val cwdExists: Boolean,
    val resumeCommand: String,
    /** Session color set with `/color` (red, blue, green, ...); null when unset or reset. */
    val color: String? = null,
) {
    /** Main checkout of the session's repo; a `.worktrees/<name>` cwd maps to its parent repo. */
    val repoRoot: String? get() = cwd?.let(::repoRootOf)

    val repoName: String get() = repoRoot?.substringAfterLast('/')?.ifEmpty { null } ?: "?"

    /** Worktree name when the session ran inside `<repo>/.worktrees/<name>`. */
    val worktree: String? get() = cwd?.substringAfter(WORKTREES, "")?.substringBefore('/')?.ifEmpty { null }

    /** Sessions marked done by giving them an `[archived] ` title prefix. */
    val isArchived: Boolean get() = title?.startsWith(ARCHIVED_PREFIX, ignoreCase = true) == true

    val displayTitle: String
        get() = title?.let { if (isArchived) it.substring(ARCHIVED_PREFIX.length).trim() else it }
            ?.ifEmpty { null } ?: "(untitled)"

    /** True when every whitespace-separated word of [query] occurs in [searchText] (any case). */
    fun matches(query: String): Boolean {
        val haystack = searchText.lowercase()
        return query.lowercase().split(' ', '\t').filter { it.isNotEmpty() }.all { it in haystack }
    }

    /** Short age of the last activity: "just now", "5m ago", "3h ago", "yesterday", "4d ago", or the date. */
    fun relativeAge(now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String {
        val last = lastTs?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return "?"
        val minutes = Duration.between(last, now).toMinutes()
        val days = ChronoUnit.DAYS.between(last.atZone(zone).toLocalDate(), now.atZone(zone).toLocalDate())
        return when {
            minutes < 1 -> "just now"
            minutes < 60 -> "${minutes}m ago"
            days == 0L -> "${minutes / 60}h ago"
            days == 1L -> "yesterday"
            days < 7 -> "${days}d ago"
            else -> DAY_FORMAT.withZone(zone).format(last)
        }
    }

    /** Everything the popup's search should match against. */
    val searchText: String
        get() = listOfNotNull(
            tickets.joinToString(" "),
            title,
            repoName,
            worktree,
            branches.joinToString(" "),
            related.joinToString(" "),
            firstPrompt,
            id,
        ).joinToString(" ")

    fun lastActivity(zone: ZoneId = ZoneId.systemDefault()): String =
        lastTs?.let { runCatching { DATE_FORMAT.withZone(zone).format(Instant.parse(it)) }.getOrNull() } ?: "?"

    companion object {
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        private val DAY_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        private const val WORKTREES = "/.worktrees/"
        private const val ARCHIVED_PREFIX = "[archived]"

        fun repoRootOf(path: String): String = path.trimEnd('/').substringBefore(WORKTREES)

        /** Header of the popup group [session] belongs to. */
        fun groupLabel(session: ClaudeSession, projectPath: String?): String = when {
            session.repoRoot == null -> "No folder recorded"
            projectPath != null && session.repoRoot == repoRootOf(projectPath) -> "${session.repoName} · this project"
            else -> session.repoName
        }

        /**
         * Popup order: sessions of the open project's repo (its worktrees included) first,
         * then other repos by name, then sessions with no known repo. Within a repo, active
         * sessions come before archived ones, most recently active first. Filtering keeps
         * this order.
         */
        fun sortForProject(sessions: List<ClaudeSession>, projectPath: String?): List<ClaudeSession> {
            val projectRepo = projectPath?.let(::repoRootOf)
            return sessions.sortedWith(
                compareBy<ClaudeSession> {
                    when {
                        projectRepo != null && it.repoRoot == projectRepo -> 0
                        it.repoRoot != null -> 1
                        else -> 2
                    }
                }
                    .thenBy { it.repoName.lowercase() }
                    .thenBy { it.isArchived }
                    .thenByDescending { it.lastTs ?: "" },
            )
        }

        /** Parses the script's JSON array; rows without a session id are skipped. */
        fun parseList(json: String): List<ClaudeSession> {
            val root = Json.parseToJsonElement(json)
            require(root is JsonArray) { "expected a JSON array, got ${root::class.simpleName}" }
            return root.mapNotNull { (it as? JsonObject)?.toSession() }
        }

        private fun JsonObject.toSession(): ClaudeSession? {
            val id = string("session_id") ?: return null
            return ClaudeSession(
                id = id,
                cwd = string("cwd"),
                branches = strings("branches"),
                title = string("title"),
                firstPrompt = string("first_prompt"),
                lastTs = string("last_ts"),
                prompts = (this["prompts"] as? JsonPrimitive)?.intOrNull ?: 0,
                tickets = strings("tickets"),
                related = strings("related"),
                cwdExists = (this["cwd_exists"] as? JsonPrimitive)?.booleanOrNull ?: false,
                resumeCommand = string("resume") ?: "claude --resume $id",
                color = string("color")?.takeUnless { it == "default" },
            )
        }

        private fun JsonObject.string(key: String): String? =
            (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

        private fun JsonObject.strings(key: String): List<String> =
            (this[key] as? JsonArray)?.mapNotNull { it.stringOrNull() } ?: emptyList()

        private fun JsonElement.stringOrNull(): String? =
            (this as? JsonPrimitive)?.takeIf { it.isString && it !is JsonNull }?.content
    }
}
