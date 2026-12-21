package io.github.mohitgoel188.sessioncompass

import io.github.mohitgoel188.sessioncompass.index.AgentKind
import io.github.mohitgoel188.sessioncompass.index.SessionRecord
import io.github.mohitgoel188.sessioncompass.index.TicketEvidence
import io.github.mohitgoel188.sessioncompass.model.AgentSession
import io.github.mohitgoel188.sessioncompass.model.SessionOrdering
import io.github.mohitgoel188.sessioncompass.settings.SessionCompassSettings.GroupBy
import io.github.mohitgoel188.sessioncompass.tickets.TicketTitles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class GroupLabelTest {
    private val today = LocalDate.parse("2026-12-21") // a Monday

    @Test
    fun `day groups read as weekday and date`() {
        assertEquals("Today · Monday, Dec 21", SessionOrdering.dayLabel("2026-12-21", today))
        assertEquals("Yesterday · Sunday, Dec 20", SessionOrdering.dayLabel("2026-12-20", today))
        assertEquals("Saturday, Dec 12", SessionOrdering.dayLabel("2026-12-12", today))
        assertEquals("Friday, Dec 12, 2025", SessionOrdering.dayLabel("2025-12-12", today))
        assertEquals("?", SessionOrdering.dayLabel("?", today))
    }

    @Test
    fun `ticket titles drop the key and id noise`() {
        assertNull(TicketTitles.clean("pr-ABC-12-623", "ABC-12"))
        assertNull(TicketTitles.clean("ABC-12", "ABC-12"))
        assertEquals("Checkout total rounding", TicketTitles.clean("ABC-12 checkout total rounding", "ABC-12"))
        assertEquals("Old export bug", TicketTitles.clean("[archived] old export bug", "ABC-9"))
        assertEquals("Total rounds half-cents wrong", TicketTitles.clean("ABC-12: total rounds half-cents wrong", "ABC-12"))
        assertEquals(TicketTitles.MAX_LENGTH, TicketTitles.shorten("x".repeat(80)).length)
    }

    @Test
    fun `ticket title comes from the earliest session that says something`() {
        fun session(id: String, firstTs: String, ai: String?, custom: String?, prompt: String?) = AgentSession.from(
            SessionRecord(
                id = id, agent = AgentKind.CLAUDE, transcriptPath = "/t", firstTs = firstTs, aiTitle = ai,
                customTitle = custom, firstPrompt = prompt, keys = mapOf("ABC-7" to TicketEvidence(prompt = 1)),
            ),
            emptyMap(),
        )
        val sessions = listOf(
            session("late", "2026-12-10", "Retry flaky payment poll", null, null),
            session("early", "2026-12-01", null, "pr-ABC-7-610", "fix ABC-7: payment status stuck"),
        )
        assertEquals(mapOf("ABC-7" to "Fix payment status stuck"), TicketTitles.fromSessions(sessions))
        val label = SessionOrdering.groupLabel(sessions[0], GroupBy.TICKET, null, ticketTitle = { "Payment poll" })
        assertEquals("ABC-7 · Payment poll", label)
    }
}
