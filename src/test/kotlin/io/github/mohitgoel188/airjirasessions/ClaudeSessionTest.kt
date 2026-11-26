package io.github.mohitgoel188.airjirasessions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class ClaudeSessionTest {
    private val json = """
        [
          {"session_id": "s1", "cwd": "/work/shop-api/", "branches": ["main", "ABC-12-fix"],
           "title": "Fix checkout", "first_prompt": "please fix ABC-12", "last_ts": "2026-11-19T17:12:00.000Z",
           "prompts": 4, "tickets": ["ABC-12"], "related": ["ABC-9"], "cwd_exists": true,
           "resume": "cd /work/shop-api && claude --resume s1", "entrypoint": "cli"},
          {"session_id": "s2", "cwd": null, "branches": [], "title": null, "first_prompt": null,
           "last_ts": null, "prompts": 0, "tickets": [], "related": [], "cwd_exists": false},
          {"cwd": "/no/id"}
        ]
    """.trimIndent()

    @Test
    fun `parses rows and skips rows without a session id`() {
        val sessions = ClaudeSession.parseList(json)
        assertEquals(listOf("s1", "s2"), sessions.map { it.id })
        val s1 = sessions[0]
        assertEquals(listOf("ABC-12"), s1.tickets)
        assertEquals(listOf("ABC-9"), s1.related)
        assertEquals("shop-api", s1.repoName)
        assertEquals(4, s1.prompts)
        assertTrue(s1.cwdExists)
    }

    @Test
    fun `missing fields fall back to safe defaults`() {
        val s2 = ClaudeSession.parseList(json)[1]
        assertEquals("?", s2.repoName)
        assertEquals("?", s2.lastActivity())
        assertEquals("claude --resume s2", s2.resumeCommand)
        assertFalse(s2.cwdExists)
    }

    @Test
    fun `search text covers ticket, title, repo, branch and prompt`() {
        val text = ClaudeSession.parseList(json)[0].searchText
        listOf("ABC-12", "Fix checkout", "shop-api", "ABC-12-fix", "ABC-9", "please fix").forEach {
            assertTrue("missing '$it' in '$text'", it in text)
        }
    }

    @Test
    fun `last activity renders in the given zone`() {
        assertEquals("2026-11-19 17:12", ClaudeSession.parseList(json)[0].lastActivity(ZoneOffset.UTC))
    }

    private fun session(id: String, cwd: String?, lastTs: String) = ClaudeSession(
        id = id, cwd = cwd, branches = emptyList(), title = null, firstPrompt = null, lastTs = lastTs,
        prompts = 0, tickets = emptyList(), related = emptyList(), cwdExists = true, resumeCommand = "",
    )

    @Test
    fun `worktree sessions belong to their main repo`() {
        val s = session("w", "/work/shop-api/.worktrees/ABC-7-fix/sub", "t")
        assertEquals("/work/shop-api", s.repoRoot)
        assertEquals("shop-api", s.repoName)
        assertEquals("ABC-7-fix", s.worktree)
    }

    @Test
    fun `open project's repo first, then repos by name, newest first within a repo`() {
        val sessions = listOf(
            session("zeta-new", "/work/zeta", "2026-11-20"),
            session("alpha", "/work/Alpha", "2026-11-01"),
            session("shop-old", "/work/shop-api", "2026-10-01"),
            session("shop-wt", "/work/shop-api/.worktrees/ABC-7", "2026-11-10"),
            session("none", null, "2026-11-25"),
            session("zeta-old", "/work/zeta", "2026-09-01"),
        )
        val order = ClaudeSession.sortForProject(sessions, "/work/shop-api/").map { it.id }
        assertEquals(listOf("shop-wt", "shop-old", "alpha", "zeta-new", "zeta-old", "none"), order)
    }

    @Test
    fun `reset color is treated as no color`() {
        val parsed = ClaudeSession.parseList(
            """[{"session_id": "a", "color": "cyan"}, {"session_id": "b", "color": "default"}]""",
        )
        assertEquals(listOf("cyan", null), parsed.map { it.color })
    }

    @Test
    fun `archived sessions sort after active ones in the same repo and drop the prefix`() {
        val archived = session("arch", "/work/shop-api", "2026-11-25").copy(title = "[archived] old work")
        val active = session("live", "/work/shop-api", "2026-11-01").copy(title = "new work")
        assertTrue(archived.isArchived)
        assertEquals("old work", archived.displayTitle)
        assertEquals(listOf("live", "arch"), ClaudeSession.sortForProject(listOf(archived, active), null).map { it.id })
    }

    @Test
    fun `every query word must match, in any order and case`() {
        val s = ClaudeSession.parseList(json)[0]
        assertTrue(s.matches("abc-12 SHOP"))
        assertTrue(s.matches("  checkout   fix "))
        assertFalse(s.matches("abc-12 payments"))
        assertTrue(s.matches(""))
    }

    @Test
    fun `relative age buckets`() {
        val now = java.time.Instant.parse("2026-11-25T12:00:00Z")
        fun age(ts: String) = session("x", null, ts).relativeAge(now, ZoneOffset.UTC)
        assertEquals("just now", age("2026-11-25T11:59:40Z"))
        assertEquals("5m ago", age("2026-11-25T11:55:00Z"))
        assertEquals("3h ago", age("2026-11-25T09:00:00Z"))
        assertEquals("yesterday", age("2026-11-24T23:00:00Z"))
        assertEquals("4d ago", age("2026-11-21T12:00:00Z"))
        assertEquals("2026-10-01", age("2026-10-01T12:00:00Z"))
        assertEquals("?", age("not a date"))
    }

    @Test
    fun `group labels mark the open project`() {
        assertEquals("shop-api · this project", ClaudeSession.groupLabel(session("a", "/work/shop-api/.worktrees/x", "t"), "/work/shop-api"))
        assertEquals("zeta", ClaudeSession.groupLabel(session("b", "/work/zeta", "t"), "/work/shop-api"))
        assertEquals("No folder recorded", ClaudeSession.groupLabel(session("c", null, "t"), "/work/shop-api"))
    }

    @Test
    fun `legend reads the colors map and ignores the rest`() {
        assertEquals(
            mapOf("purple" to "PR review", "cyan" to "Tooling"),
            SessionLegend.parse("""{"projects": ["ABC"], "colors": {"Purple": "PR review", "cyan": "Tooling", "red": 3}}"""),
        )
        assertEquals(emptyMap<String, String>(), SessionLegend.parse("""{"projects": []}"""))
    }

    @Test
    fun `Air project path tries the repo root before the worktree cwd`() {
        val worktree = session("w", "/work/dsv2/.worktrees/ABC-9-auth/dsv2", "t")
        assertEquals(
            listOf("/work/dsv2", "/work/dsv2/.worktrees/ABC-9-auth/dsv2", "/work/other"),
            AirBridge.projectPathCandidates(worktree, "/work/other/"),
        )
        val plain = session("p", "/work/dsv2", "t")
        assertEquals(listOf("/work/dsv2"), AirBridge.projectPathCandidates(plain, "/work/dsv2"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects non-array output`() {
        ClaudeSession.parseList("""{"error": "x"}""")
    }
}
