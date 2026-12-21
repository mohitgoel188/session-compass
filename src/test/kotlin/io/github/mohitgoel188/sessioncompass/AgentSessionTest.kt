package io.github.mohitgoel188.sessioncompass

import io.github.mohitgoel188.sessioncompass.index.AgentKind
import io.github.mohitgoel188.sessioncompass.index.SessionRecord
import io.github.mohitgoel188.sessioncompass.index.TicketEvidence
import io.github.mohitgoel188.sessioncompass.model.AgentSession
import io.github.mohitgoel188.sessioncompass.model.SessionOrdering
import io.github.mohitgoel188.sessioncompass.settings.SessionCompassSettings.GroupBy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class AgentSessionTest {
    private fun session(
        id: String,
        cwd: String? = "/work/shop",
        lastTs: String = "2026-11-01T00:00:00Z",
        title: String? = null,
        keys: Map<String, TicketEvidence> = emptyMap(),
        agent: AgentKind = AgentKind.CLAUDE,
    ) = AgentSession.from(
        SessionRecord(id = id, agent = agent, transcriptPath = "/t/$id.jsonl", cwd = cwd, lastTs = lastTs, customTitle = title, keys = keys),
        emptyMap(),
    )

    @Test
    fun `tags put a ticket in tier one even without evidence`() {
        val record = SessionRecord(id = "s", agent = AgentKind.CLAUDE, transcriptPath = "/t")
        assertEquals(listOf("ABC-5"), AgentSession.from(record, mapOf("ABC-5" to listOf("s"))).tickets)
    }

    @Test
    fun `worktree sessions belong to their main repo`() {
        val s = session("w", cwd = "/work/shop/.worktrees/ABC-7-fix/sub")
        assertEquals("/work/shop", s.repoRoot)
        assertEquals("shop", s.repoName)
        assertEquals("ABC-7-fix", s.worktree)
    }

    @Test
    fun `resume command quotes unusual folders and fits the agent`() {
        assertEquals("cd /work/shop && claude --resume a", session("a").resumeCommand)
        assertEquals("cd '/my work/x' && codex resume b", session("b", cwd = "/my work/x", agent = AgentKind.CODEX).resumeCommand)
        assertEquals("claude --resume c", session("c", cwd = null).resumeCommand)
    }

    @Test
    fun `archived prefix is configurable`() {
        val s = session("a", title = "[done] old work")
        assertFalse(s.isArchived())
        assertTrue(s.isArchived("[done]"))
        assertEquals("old work", s.displayTitle("[done]"))
        assertEquals("(untitled)", session("b").displayTitle())
    }

    @Test
    fun `every query word must match, in any order and case`() {
        val s = session("a", title = "Fix checkout", keys = mapOf("ABC-12" to TicketEvidence(prompt = 1)))
        assertTrue(s.matches("abc-12 SHOP"))
        assertTrue(s.matches("  checkout   fix "))
        assertFalse(s.matches("abc-12 payments"))
    }

    @Test
    fun `relative age buckets`() {
        val now = Instant.parse("2026-11-25T12:00:00Z")
        fun age(ts: String) = session("x", lastTs = ts).relativeAge(now, ZoneOffset.UTC)
        assertEquals("just now", age("2026-11-25T11:59:40Z"))
        assertEquals("5m ago", age("2026-11-25T11:55:00Z"))
        assertEquals("3h ago", age("2026-11-25T09:00:00Z"))
        assertEquals("yesterday", age("2026-11-24T23:00:00Z"))
        assertEquals("4d ago", age("2026-11-21T12:00:00Z"))
        assertEquals("2026-10-01", age("2026-10-01T12:00:00Z"))
        assertEquals("?", age("not a date"))
    }

    @Test
    fun `repo grouping puts the open project first, then repos by name, newest first`() {
        val sessions = listOf(
            session("zeta-new", cwd = "/work/zeta", lastTs = "2026-11-20"),
            session("alpha", cwd = "/work/Alpha", lastTs = "2026-11-01"),
            session("shop-old", lastTs = "2026-10-01"),
            session("shop-wt", cwd = "/work/shop/.worktrees/ABC-7", lastTs = "2026-11-10"),
            session("none", cwd = null, lastTs = "2026-11-25"),
            session("shop-arch", lastTs = "2026-11-30", title = "[archived] x"),
        )
        val order = SessionOrdering.sort(sessions, GroupBy.REPO, "/work/shop/").map { it.id }
        assertEquals(listOf("shop-wt", "shop-old", "shop-arch", "alpha", "zeta-new", "none"), order)
        assertEquals("shop · this project", SessionOrdering.groupLabel(sessions[3], GroupBy.REPO, "/work/shop"))
        assertEquals(SessionOrdering.NO_FOLDER, SessionOrdering.groupLabel(sessions[4], GroupBy.REPO, "/work/shop"))
    }

    @Test
    fun `ticket grouping lists ticketed sessions first`() {
        val a = session("a", keys = mapOf("ABC-2" to TicketEvidence(prompt = 1)))
        val b = session("b")
        assertEquals(listOf("a", "b"), SessionOrdering.sort(listOf(b, a), GroupBy.TICKET, null).map { it.id })
        assertEquals(SessionOrdering.NO_TICKET, SessionOrdering.groupLabel(b, GroupBy.TICKET, null))
    }
}
