package io.github.mohitgoel188.sessioncompass.model

import io.github.mohitgoel188.sessioncompass.index.AgentKind
import io.github.mohitgoel188.sessioncompass.index.SessionRecord
import io.github.mohitgoel188.sessioncompass.index.TicketEvidence
import io.github.mohitgoel188.sessioncompass.index.TokenUsage
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * One agent session with its tickets sorted into tiers:
 * - [tickets] (tier 1): worked on it: tag, title, worktree folder, a prompt, or switching to its branch;
 * - [related] (tier 2): the session only started while the ticket's branch was checked out;
 * - [mentions] (tier 3): only the agent's replies mention it.
 */
data class AgentSession(
    val record: SessionRecord,
    val tickets: List<String>,
    val related: List<String>,
    val mentions: List<String>,
) {
    val id: String get() = record.id
    val agent: AgentKind get() = record.agent
    val cwd: String? get() = record.cwd
    val branches: List<String> get() = record.branches
    val title: String? get() = record.title
    val firstPrompt: String? get() = record.firstPrompt
    val lastTs: String? get() = record.lastTs
    val prompts: Int get() = record.prompts
    val color: String? get() = record.color
    val usage: TokenUsage get() = record.usage
    val filesTouched: List<String> get() = record.filesTouched

    val cwdExists: Boolean by lazy { cwd?.let { File(it).isDirectory } == true }

    /** Main checkout of the session's repo; a `.worktrees/<name>` cwd maps to its parent repo. */
    val repoRoot: String? get() = cwd?.let(::repoRootOf)

    val repoName: String get() = repoRoot?.substringAfterLast('/')?.ifEmpty { null } ?: "?"

    /** Worktree name when the session ran inside `<repo>/.worktrees/<name>`. */
    val worktree: String? get() = cwd?.substringAfter(WORKTREES, "")?.substringBefore('/')?.ifEmpty { null }

    /** Shell command that resumes the session from its folder. */
    val resumeCommand: String
        get() {
            val resume = when (agent) {
                AgentKind.CLAUDE -> "claude --resume $id"
                AgentKind.CODEX -> "codex resume $id"
            }
            return cwd?.let { "cd ${shellQuote(it)} && $resume" } ?: resume
        }

    /** Sessions marked done by giving them a title that starts with [prefix]. */
    fun isArchived(prefix: String = DEFAULT_ARCHIVED_PREFIX): Boolean =
        prefix.isNotBlank() && title?.startsWith(prefix, ignoreCase = true) == true

    fun displayTitle(prefix: String = DEFAULT_ARCHIVED_PREFIX): String =
        title?.let { if (isArchived(prefix)) it.substring(prefix.length).trim() else it }?.ifEmpty { null } ?: "(untitled)"

    fun touched(path: String): Boolean = filesTouched.any { it == path }

    /** True when every whitespace-separated word of [query] occurs in [searchText] (any case). */
    fun matches(query: String): Boolean {
        val haystack = searchText.lowercase()
        return query.lowercase().split(' ', '\t').filter { it.isNotEmpty() }.all { it in haystack }
    }

    /** Everything the search should match against. */
    val searchText: String by lazy {
        listOfNotNull(
            tickets.joinToString(" "), title, repoName, worktree, branches.joinToString(" "),
            related.joinToString(" "), firstPrompt, agent.displayName, id,
        ).joinToString(" ")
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

    fun lastActivity(zone: ZoneId = ZoneId.systemDefault()): String =
        lastTs?.let { runCatching { DATE_FORMAT.withZone(zone).format(Instant.parse(it)) }.getOrNull() } ?: "?"

    fun day(zone: ZoneId = ZoneId.systemDefault()): String =
        lastTs?.let { runCatching { DAY_FORMAT.withZone(zone).format(Instant.parse(it)) }.getOrNull() } ?: "?"

    companion object {
        const val DEFAULT_ARCHIVED_PREFIX = "[archived]"
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        private val DAY_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        private const val WORKTREES = "/.worktrees/"
        private val SAFE_PATH = Regex("""^[\w./~-]+$""")

        fun repoRootOf(path: String): String = path.trimEnd('/').substringBefore(WORKTREES)

        /** Sorts the session's ticket keys into tiers; [tags] are manual links (always tier 1). */
        fun from(record: SessionRecord, tags: Map<String, List<String>>): AgentSession {
            val tagged = tags.filterValues { record.id in it }.keys
            val tiers = (record.keys.keys + tagged).associateWith { key -> tier(record.keys[key], key in tagged) }
            fun keysOf(tier: Int) = tiers.filterValues { it == tier }.keys.sorted()
            return AgentSession(record, keysOf(1), keysOf(2), keysOf(3))
        }

        fun tier(evidence: TicketEvidence?, tagged: Boolean): Int {
            val e = evidence ?: TicketEvidence()
            return when {
                tagged || e.cwd || e.title || e.prompt > 0 || e.branch == 2 -> 1
                e.branch == 1 -> 2
                else -> 3
            }
        }

        private fun shellQuote(path: String): String =
            if (SAFE_PATH.matches(path)) path else "'" + path.replace("'", "'\\''") + "'"
    }
}
