package io.github.mohitgoel188.sessioncompass.index

import io.github.mohitgoel188.sessioncompass.tickets.TicketScheme

/**
 * Collects what the agent-specific parsers read, then applies the ticket rules shared by all
 * agents: prompts and replies are counted as they arrive; branch, folder and title evidence is
 * added once at the end.
 */
internal class TranscriptAccumulator(private val scheme: TicketScheme) {
    var cwd: String? = null
    var customTitle: String? = null
    var aiTitle: String? = null
    var firstTs: String? = null
    var lastTs: String? = null
    var entrypoint: String? = null
    var color: String? = null
    var model: String? = null
    var usage = TokenUsage()
    private var firstPrompt: String? = null
    private var prompts = 0
    private val recent = ArrayDeque<String>()
    private val branches = LinkedHashSet<String>()
    private val files = LinkedHashSet<String>()
    private val keys = HashMap<String, TicketEvidence>()

    fun timestamp(ts: String?) {
        if (ts.isNullOrEmpty()) return
        if (firstTs == null) firstTs = ts
        lastTs = ts
    }

    fun branch(name: String?) {
        if (!name.isNullOrEmpty() && name != "HEAD") branches += name
    }

    fun file(path: String?) {
        if (!path.isNullOrBlank() && files.size < MAX_FILES) files += path
    }

    fun prompt(text: String, isSummary: Boolean = false) {
        if (isSummary) return reply(text)
        prompts++
        if (firstPrompt == null) firstPrompt = text.take(SNIPPET)
        recent.addLast(text.take(PROMPT_PREVIEW))
        if (recent.size > RECENT) recent.removeFirst()
        scheme.keysInText(text).forEach { bump(it) { e -> e.copy(prompt = e.prompt + 1) } }
    }

    fun reply(text: String) {
        scheme.keysInText(text).forEach { bump(it) { e -> e.copy(reply = e.reply + 1) } }
    }

    fun build(id: String, agent: AgentKind, path: String): SessionRecord {
        branches.forEachIndexed { position, name ->
            scheme.keysInBranch(name).toSet().forEach { key ->
                bump(key) { e -> e.copy(branch = maxOf(e.branch, if (position == 0) 1 else 2)) }
            }
        }
        scheme.keysInText(cwd).toSet().forEach { bump(it) { e -> e.copy(cwd = true) } }
        scheme.keysInText(customTitle ?: aiTitle).toSet().forEach { bump(it) { e -> e.copy(title = true) } }
        return SessionRecord(
            id = id, agent = agent, transcriptPath = path, cwd = cwd, branches = branches.toList(),
            customTitle = customTitle, aiTitle = aiTitle, firstPrompt = firstPrompt,
            recentPrompts = recent.toList(), firstTs = firstTs, lastTs = lastTs, prompts = prompts,
            entrypoint = entrypoint, color = color, model = model, filesTouched = files.toList(),
            usage = usage, keys = keys.toMap(),
        )
    }

    private fun bump(key: String, change: (TicketEvidence) -> TicketEvidence) {
        keys[key] = change(keys[key] ?: TicketEvidence())
    }

    private companion object {
        const val SNIPPET = 140
        const val PROMPT_PREVIEW = 400
        const val RECENT = 5
        const val MAX_FILES = 500
    }
}
