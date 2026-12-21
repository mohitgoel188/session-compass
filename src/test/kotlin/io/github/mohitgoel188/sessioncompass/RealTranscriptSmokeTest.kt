package io.github.mohitgoel188.sessioncompass

import io.github.mohitgoel188.sessioncompass.index.ClaudeTranscriptParser
import io.github.mohitgoel188.sessioncompass.model.AgentSession
import io.github.mohitgoel188.sessioncompass.tickets.TicketPreset
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension

/** Opt-in (-PrealSmoke=~/.claude/projects): parses every real transcript and prints a summary. */
class RealTranscriptSmokeTest {
    @Test
    fun `parses real transcripts`() {
        val root = System.getProperty("sessioncompass.realSmoke")?.takeIf { it.isNotBlank() }
        assumeTrue("set -PrealSmoke to run", root != null)
        val files = Files.list(Path.of(root!!)).use { dirs ->
            dirs.toList().filter(Files::isDirectory).flatMap { d -> Files.list(d).use { it.toList() }.filter { it.extension == "jsonl" && Files.isRegularFile(it) } }
        }
        val start = System.nanoTime()
        val scheme = TicketPreset.JIRA.scheme(setOf("DEL"))
        val sessions = files.map { AgentSession.from(ClaudeTranscriptParser.parse(it, scheme), emptyMap()) }
        val ms = (System.nanoTime() - start) / 1_000_000
        val interactive = sessions.filterNot { it.record.isHeadless }
        println("SMOKE files=${files.size} ms=$ms interactive=${interactive.size} withTickets=${interactive.count { it.tickets.isNotEmpty() }}")
        interactive.filter { it.tickets.isNotEmpty() }.sortedBy { it.id }.forEach { println("SMOKE ${it.id} ${it.tickets}") }
    }
}
