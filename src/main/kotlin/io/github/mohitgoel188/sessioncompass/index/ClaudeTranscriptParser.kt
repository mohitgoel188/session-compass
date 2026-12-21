package io.github.mohitgoel188.sessioncompass.index

import io.github.mohitgoel188.sessioncompass.tickets.TicketScheme
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull
import java.nio.file.Files
import java.nio.file.Path

/**
 * Reads a Claude Code transcript (`~/.claude/projects/<encoded-cwd>/<session-id>.jsonl`).
 * Mirrors the skill's `sessions.py`: injected `<system-reminder>` text, meta messages, tool
 * results and subagent (sidechain) lines never count as ticket evidence.
 */
object ClaudeTranscriptParser {
    private val SKIP_LINE_TYPES = listOf("\"type\":\"api-request", "\"type\":\"file-history", "\"type\":\"attachment\"")
    private val REMINDER = Regex("<system-reminder>.*?</system-reminder>", RegexOption.DOT_MATCHES_ALL)
    private val COMMAND_NAME = Regex("<command-name>(.*?)</command-name>", RegexOption.DOT_MATCHES_ALL)
    private val COMMAND_ARGS = Regex("<command-args>(.*?)</command-args>", RegexOption.DOT_MATCHES_ALL)
    private val EDIT_TOOLS = setOf("Edit", "Write", "MultiEdit", "NotebookEdit")

    fun parse(path: Path, scheme: TicketScheme): SessionRecord {
        val acc = TranscriptAccumulator(scheme)
        val usageByMessage = HashMap<String, TokenUsage>()
        Files.newBufferedReader(path).useLines { lines ->
            for (line in lines) {
                val head = line.take(60)
                if (SKIP_LINE_TYPES.any { it in head }) continue
                val rec = runCatching { Json.parseToJsonElement(line) as? JsonObject }.getOrNull() ?: continue
                read(rec, acc, usageByMessage)
            }
        }
        acc.usage = usageByMessage.values.fold(TokenUsage(), TokenUsage::plus)
        return acc.build(path.fileName.toString().removeSuffix(".jsonl"), AgentKind.CLAUDE, path.toString())
    }

    private fun read(rec: JsonObject, acc: TranscriptAccumulator, usage: MutableMap<String, TokenUsage>) {
        when (rec.str("type")) {
            "custom-title" -> rec.str("customTitle")?.let { acc.customTitle = it }
            "ai-title" -> rec.str("aiTitle")?.let { acc.aiTitle = it }
            "agent-color" -> rec.str("agentColor")?.let { acc.color = it.takeUnless { c -> c == "default" } }
            "user", "assistant" -> if (rec.bool("isSidechain") != true) readMessage(rec, acc, usage)
        }
    }

    private fun readMessage(rec: JsonObject, acc: TranscriptAccumulator, usage: MutableMap<String, TokenUsage>) {
        acc.timestamp(rec.str("timestamp"))
        rec.str("cwd")?.let { acc.cwd = it }
        if (acc.entrypoint == null) acc.entrypoint = rec.str("entrypoint")
        acc.branch(rec.str("gitBranch"))
        val message = rec["message"] as? JsonObject ?: return
        if (rec.str("type") == "assistant") {
            message.str("model")?.let { acc.model = it }
            message.str("id")?.let { id -> (message["usage"] as? JsonObject)?.let { usage[id] = it.toUsage() } }
            blocks(message).forEach { block ->
                when (block.str("type")) {
                    "text" -> block.str("text")?.let(acc::reply)
                    "tool_use" -> if (block.str("name") in EDIT_TOOLS) {
                        val input = block["input"] as? JsonObject
                        acc.file(input?.str("file_path") ?: input?.str("notebook_path"))
                    }
                }
            }
            return
        }
        if (rec.bool("isMeta") == true) return
        val prompt = cleanPrompt(userText(message))
        if (prompt.isNotEmpty()) acc.prompt(prompt, isSummary = rec.bool("isCompactSummary") == true)
    }

    /** Drops injected reminders; renders slash commands as `/name args`. */
    fun cleanPrompt(text: String): String {
        COMMAND_NAME.find(text)?.let { name ->
            val args = COMMAND_ARGS.find(text)?.groupValues?.get(1)?.trim().orEmpty()
            return "${name.groupValues[1].trim()} $args".trim()
        }
        return REMINDER.replace(text, "").trim()
    }

    private fun userText(message: JsonObject): String = when (val content = message["content"]) {
        is JsonPrimitive -> content.content
        is JsonArray -> content.mapNotNull { (it as? JsonObject)?.takeIf { b -> b.str("type") == "text" }?.str("text") }
            .joinToString("\n")
        else -> ""
    }

    private fun blocks(message: JsonObject): List<JsonObject> =
        (message["content"] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()

    private fun JsonObject.toUsage() = TokenUsage(
        input = long("input_tokens"),
        output = long("output_tokens"),
        cacheRead = long("cache_read_input_tokens"),
        cacheWrite = long("cache_creation_input_tokens"),
    )
}

internal fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

internal fun JsonObject.long(key: String): Long = (this[key] as? JsonPrimitive)?.longOrNull ?: 0

internal fun JsonElement?.obj(): JsonObject? = this as? JsonObject
