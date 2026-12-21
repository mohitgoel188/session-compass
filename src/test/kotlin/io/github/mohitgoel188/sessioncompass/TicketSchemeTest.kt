package io.github.mohitgoel188.sessioncompass

import io.github.mohitgoel188.sessioncompass.tickets.TicketPreset
import io.github.mohitgoel188.sessioncompass.tickets.ticketUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TicketSchemeTest {
    @Test
    fun `jira keys in text are case sensitive and skip look-alikes`() {
        val scheme = TicketPreset.JIRA.scheme()
        assertEquals(listOf("ABC-12", "OPS-3"), scheme.keysInText("fix ABC-12 and OPS-3, not abc-1, UTF-8 or c5fb-4"))
    }

    @Test
    fun `jira branch names match in any case`() {
        assertEquals(listOf("ABC-7"), TicketPreset.JIRA.scheme().keysInBranch("feature/abc-7-login"))
    }

    @Test
    fun `allowed prefixes keep only those projects`() {
        assertEquals(listOf("ABC-1"), TicketPreset.JIRA.scheme(setOf("ABC")).keysInText("ABC-1 SHIP-2"))
    }

    @Test
    fun `github preset reads issue numbers from text and branches`() {
        val scheme = TicketPreset.GITHUB.scheme()
        assertEquals(listOf("#42"), scheme.keysInText("closes #42, not a#1 or &#39;"))
        assertEquals(listOf("#128"), scheme.keysInBranch("fix/128-null-check"))
    }

    @Test
    fun `plain preset links nothing`() {
        val scheme = TicketPreset.PLAIN.scheme()
        assertFalse(scheme.isEnabled)
        assertEquals(emptyList<String>(), scheme.keysInText("ABC-1 #2"))
    }

    @Test
    fun `invalid custom regex disables matching instead of failing`() {
        val scheme = TicketPreset.CUSTOM.scheme().copy(textPattern = "([unclosed")
        assertFalse(scheme.isEnabled)
    }

    @Test
    fun `fingerprint changes with the rules`() {
        assertNotEquals(TicketPreset.JIRA.scheme().fingerprint, TicketPreset.GITHUB.scheme().fingerprint)
        assertEquals(TicketPreset.JIRA.scheme().fingerprint, TicketPreset.JIRA.scheme().fingerprint)
    }

    @Test
    fun `ticket urls fill key or number`() {
        assertEquals("https://x.atlassian.net/browse/ABC-1", ticketUrl("https://x.atlassian.net/browse/{key}", "ABC-1"))
        assertEquals("https://github.com/o/r/issues/42", ticketUrl("https://github.com/o/r/issues/{number}", "#42"))
        assertNull(ticketUrl("", "ABC-1"))
    }
}
