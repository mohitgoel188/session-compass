package io.github.mohitgoel188.sessioncompass

import io.github.mohitgoel188.sessioncompass.index.AgentKind
import io.github.mohitgoel188.sessioncompass.index.ClaudeTranscriptParser
import io.github.mohitgoel188.sessioncompass.index.SessionRecord
import io.github.mohitgoel188.sessioncompass.index.TranscriptWriter
import io.github.mohitgoel188.sessioncompass.model.AgentSession
import io.github.mohitgoel188.sessioncompass.open.AirBridge
import io.github.mohitgoel188.sessioncompass.tickets.ActiveTicket
import io.github.mohitgoel188.sessioncompass.tickets.TicketPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files

class IntegrationPiecesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun session(cwd: String?) = AgentSession.from(
        SessionRecord(id = "s", agent = AgentKind.CLAUDE, transcriptPath = "/t", cwd = cwd),
        emptyMap(),
    )

    @Test
    fun `Air project path tries the repo root before the worktree cwd`() {
        assertEquals(
            listOf("/work/dsv2", "/work/dsv2/.worktrees/ABC-9-auth/dsv2", "/work/other"),
            AirBridge.projectPathCandidates(session("/work/dsv2/.worktrees/ABC-9-auth/dsv2"), "/work/other/"),
        )
        assertEquals(listOf("/work/dsv2"), AirBridge.projectPathCandidates(session("/work/dsv2"), "/work/dsv2"))
    }

    @Test
    fun `current branch comes from HEAD, also through a worktree's git file`() {
        val repo = tmp.newFolder("repo").toPath()
        Files.createDirectories(repo.resolve(".git/worktrees/wt"))
        Files.writeString(repo.resolve(".git/HEAD"), "ref: refs/heads/main\n")
        assertEquals("main", ActiveTicket.currentBranch(repo))

        Files.writeString(repo.resolve(".git/worktrees/wt/HEAD"), "ref: refs/heads/ABC-7-fix\n")
        val worktree = Files.createDirectories(repo.resolve(".worktrees/wt"))
        Files.writeString(worktree.resolve(".git"), "gitdir: ${repo.resolve(".git/worktrees/wt")}\n")
        assertEquals("ABC-7-fix", ActiveTicket.currentBranch(worktree))

        Files.writeString(repo.resolve(".git/HEAD"), "3f2a9c\n")
        assertNull("detached HEAD has no branch", ActiveTicket.currentBranch(repo))
    }

    @Test
    fun `color and title edits append lines the parser reads back`() {
        val transcript = tmp.newFile("s.jsonl").toPath()
        Files.writeString(transcript, """{"type":"user","cwd":"/w","message":{"content":"hi"}}""") // no trailing newline
        val record = SessionRecord(id = "s", agent = AgentKind.CLAUDE, transcriptPath = transcript.toString())
        TranscriptWriter.setColor(record, "purple")
        TranscriptWriter.setTitle(record, "[archived] ABC-3 done")
        val parsed = ClaudeTranscriptParser.parse(transcript, TicketPreset.JIRA.scheme())
        assertEquals("purple", parsed.color)
        assertEquals("[archived] ABC-3 done", parsed.title)
        assertEquals(listOf("ABC-3"), AgentSession.from(parsed, emptyMap()).tickets)

        TranscriptWriter.setColor(record, null)
        assertNull(ClaudeTranscriptParser.parse(transcript, TicketPreset.JIRA.scheme()).color)
    }
}
