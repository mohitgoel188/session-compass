package io.github.mohitgoel188.sessioncompass.index

import io.github.mohitgoel188.sessioncompass.tickets.TicketScheme
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.nio.file.Files
import java.nio.file.Path

/**
 * Reads a Codex CLI rollout (`~/.codex/sessions/YYYY/MM/DD/rollout-*.jsonl`): a
 * `session_meta` line (id, cwd, git branch, originator), then `response_item` messages and
 * function calls, and `event_msg` token counts. Experimental: off by default in Settings.
 */
object CodexTranscriptParser {
    private val INJECTED = Regex(
        "<(environment_context|user_instructions|permissions instructions)>.*?</\\1>",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val PATCH_FILE = Regex("""^\*\*\* (?:Update|Add|Delete) File: (.+)$""", RegexOption.MULTILINE)

    fun parse(path: Path, scheme: TicketScheme): SessionRecord? {
        val acc = TranscriptAccumulator(scheme)
        var id: String? = null
        Files.newBufferedReader(path).useLines { lines ->
            for (line in lines) {
                val rec = runCatching { Json.parseToJsonElement(line) as? JsonObject }.getOrNull() ?: continue
                acc.timestamp(rec.str("timestamp"))
                val payload = rec["payload"].obj() ?: continue
                when (rec.str("type")) {
                    "session_meta" -> {
                        id = payload.str("id")
                        acc.cwd = payload.str("cwd")
                        acc.branch(payload["git"].obj()?.str("branch"))
                        acc.entrypoint = if (payload.str("originator")?.contains("exec") == true) "exec" else "cli"
                    }
                    "turn_context" -> payload.str("model")?.let { acc.model = it }
                    "response_item" -> readItem(payload, acc)
                    "event_msg" -> if (payload.str("type") == "token_count") readTokens(payload, acc)
                }
            }
        }
        return id?.let { acc.build(it, AgentKind.CODEX, path.toString()) }
    }

    private fun readItem(item: JsonObject, acc: TranscriptAccumulator) {
        when (item.str("type")) {
            "message" -> {
                val text = (item["content"] as? JsonArray)?.mapNotNull { it.obj()?.str("text") }?.joinToString("\n").orEmpty()
                when (item.str("role")) {
                    "user" -> INJECTED.replace(text, "").trim().takeIf { it.isNotEmpty() }?.let { acc.prompt(it) }
                    "assistant" -> acc.reply(text)
                }
            }
            "function_call", "custom_tool_call" -> {
                val args = item.str("arguments") ?: item.str("input") ?: return
                PATCH_FILE.findAll(args).forEach { acc.file(it.groupValues[1].trim()) }
            }
        }
    }

    private fun readTokens(payload: JsonObject, acc: TranscriptAccumulator) {
        val total = payload["info"].obj()?.get("total_token_usage").obj() ?: return
        acc.usage = TokenUsage(
            input = total.long("input_tokens") - total.long("cached_input_tokens"),
            output = total.long("output_tokens"),
            cacheRead = total.long("cached_input_tokens"),
        )
    }
}
