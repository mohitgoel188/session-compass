package io.github.mohitgoel188.sessioncompass

import io.github.mohitgoel188.sessioncompass.index.ClaudeTranscriptParser
import io.github.mohitgoel188.sessioncompass.model.AgentSession
import io.github.mohitgoel188.sessioncompass.tickets.TicketPreset
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path

/**
 * The plugin and the skill's sessions.py must link sessions to tickets identically: both
 * parse skill/session-compass/tests/fixtures and compare against expected.json.
 */
class FixtureParityTest {
    private val fixtures = Path.of(System.getProperty("sessioncompass.fixtures"))
    private val expected = Json.parseToJsonElement(Files.readString(fixtures.resolve("expected.json"))) as JsonObject

    @Test
    fun `every fixture transcript parses to the expected tickets, title, color, files and tokens`() {
        val dir = fixtures.resolve("projects/-work-shop")
        val scheme = TicketPreset.JIRA.scheme()
        expected.forEach { (id, value) ->
            val want = value as JsonObject
            val record = ClaudeTranscriptParser.parse(dir.resolve("$id.jsonl"), scheme)
            val session = AgentSession.from(record, emptyMap())
            assertEquals("$id tickets", want.strings("tickets"), session.tickets)
            assertEquals("$id related", want.strings("related"), session.related)
            assertEquals("$id mentions", want.strings("mentions"), session.mentions)
            assertEquals("$id title", want.text("title"), session.title)
            assertEquals("$id color", want.text("color"), session.color)
            assertEquals("$id headless", (want["headless"] as JsonPrimitive).booleanOrNull, record.isHeadless)
            assertEquals("$id files", want.strings("files"), session.filesTouched)
            assertEquals("$id tokens", (want["tokens"] as JsonPrimitive).longOrNull, session.usage.total)
            assertEquals("$id first prompt", want.text("first_prompt"), session.firstPrompt)
        }
    }

    private fun JsonObject.strings(key: String) = (this[key] as JsonArray).map { (it as JsonPrimitive).content }

    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
}
