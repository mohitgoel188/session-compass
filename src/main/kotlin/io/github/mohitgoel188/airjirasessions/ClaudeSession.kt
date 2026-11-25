package io.github.mohitgoel188.airjirasessions

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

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

    /** Everything the popup's speed search should match against. */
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
        private const val WORKTREES = "/.worktrees/"

        fun repoRootOf(path: String): String = path.trimEnd('/').substringBefore(WORKTREES)

        /**
         * Popup order: sessions of the open project's repo (its worktrees included) first,
         * then other repos by name, then sessions with no known repo; within each repo the
         * most recently active session comes first. Speed search filters without reordering,
         * so matches keep this order.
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
