package io.github.mohitgoel188.sessioncompass.index

import kotlinx.serialization.Serializable

/** Which agent wrote a transcript; decides how a session is resumed. */
@Serializable
enum class AgentKind(val displayName: String, val airAgentId: String?) {
    CLAUDE("Claude Code", "claude"),
    CODEX("Codex", "codex"),
}

/**
 * Where a ticket key showed up in one session. [branch]: 0 never on its branch, 1 the session
 * started on it, 2 the session switched to it.
 */
@Serializable
data class TicketEvidence(
    val branch: Int = 0,
    val cwd: Boolean = false,
    val title: Boolean = false,
    val prompt: Int = 0,
    val reply: Int = 0,
)

@Serializable
data class TokenUsage(
    val input: Long = 0,
    val output: Long = 0,
    val cacheRead: Long = 0,
    val cacheWrite: Long = 0,
) {
    val total: Long get() = input + output + cacheRead + cacheWrite

    operator fun plus(other: TokenUsage) = TokenUsage(
        input + other.input, output + other.output, cacheRead + other.cacheRead, cacheWrite + other.cacheWrite,
    )
}

/** Everything parsed from one transcript file; cached per file and ticket scheme. */
@Serializable
data class SessionRecord(
    val id: String,
    val agent: AgentKind,
    val transcriptPath: String,
    val cwd: String? = null,
    val branches: List<String> = emptyList(),
    val customTitle: String? = null,
    val aiTitle: String? = null,
    val firstPrompt: String? = null,
    val recentPrompts: List<String> = emptyList(),
    val firstTs: String? = null,
    val lastTs: String? = null,
    val prompts: Int = 0,
    val entrypoint: String? = null,
    val color: String? = null,
    val model: String? = null,
    val filesTouched: List<String> = emptyList(),
    val usage: TokenUsage = TokenUsage(),
    val keys: Map<String, TicketEvidence> = emptyMap(),
) {
    val title: String? get() = customTitle ?: aiTitle

    /** `claude -p` / Agent SDK and `codex exec` runs: scripted, not sessions to resume. */
    val isHeadless: Boolean get() = entrypoint?.startsWith("sdk") == true || entrypoint == "exec"
}
