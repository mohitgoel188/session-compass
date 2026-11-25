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

    @Test(expected = IllegalArgumentException::class)
    fun `rejects non-array output`() {
        ClaudeSession.parseList("""{"error": "x"}""")
    }
}
