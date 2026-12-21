package io.github.mohitgoel188.sessioncompass.index

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/**
 * Appends the same lines Claude Code writes for `/color` and `/rename`, so the agent, Air
 * and this plugin all see the change. Only Claude Code transcripts support this.
 */
object TranscriptWriter {
    fun setColor(record: SessionRecord, color: String?) =
        append(record, buildJsonObject {
            put("type", "agent-color")
            put("agentColor", color ?: "default")
            put("sessionId", record.id)
        }.toString())

    fun setTitle(record: SessionRecord, title: String) =
        append(record, buildJsonObject {
            put("type", "custom-title")
            put("customTitle", title)
            put("sessionId", record.id)
        }.toString())

    fun supports(record: SessionRecord): Boolean = record.agent == AgentKind.CLAUDE

    private fun append(record: SessionRecord, line: String) {
        require(supports(record)) { "${record.agent.displayName} transcripts cannot be edited" }
        val path = Path.of(record.transcriptPath)
        val needsNewline = Files.size(path) > 0 && Files.newByteChannel(path).use { ch ->
            ch.position(ch.size() - 1)
            val last = java.nio.ByteBuffer.allocate(1)
            ch.read(last)
            last.get(0) != '\n'.code.toByte()
        }
        Files.writeString(path, (if (needsNewline) "\n" else "") + line + "\n", StandardOpenOption.APPEND)
    }
}
