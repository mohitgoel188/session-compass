package io.github.mohitgoel188.sessioncompass.settings

import com.intellij.openapi.components.BaseState
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.SimplePersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service
import io.github.mohitgoel188.sessioncompass.tickets.TicketPreset
import io.github.mohitgoel188.sessioncompass.tickets.TicketScheme

/** Application-wide settings (Settings | Tools | Session Compass). */
@Service(Service.Level.APP)
@State(name = "SessionCompassSettings", storages = [Storage("session-compass.xml")])
class SessionCompassSettings : SimplePersistentStateComponent<SessionCompassSettings.Options>(Options()) {

    class Options : BaseState() {
        var preset by string(TicketPreset.JIRA.name)
        var textPattern by string(TicketPreset.JIRA.textPattern)
        var branchPattern by string(TicketPreset.JIRA.branchPattern)
        var keyTemplate by string(TicketPreset.JIRA.keyTemplate)
        /** Comma-separated project prefixes to keep (empty keeps all), e.g. "ABC, OPS". */
        var allowedPrefixes by string("")
        var ticketUrlTemplate by string("")
        var archivedPrefix by string("[archived]")
        var projectFirst by property(true)
        var groupBy by enum(GroupBy.REPO)
        var includeHeadless by property(false)
        var claudeRoot by string("")
        var codexEnabled by property(false)
        var codexRoot by string("")
        var useTaskManager by property(true)
        var showStatusBarWidget by property(true)
        /** Meaning of each session color: "purple" -> "PR review". */
        var colorLabels by map<String, String>()
        /** True once the skill's config.json was imported on first start. */
        var importedSkillConfig by property(false)
    }

    enum class GroupBy(val displayName: String) {
        REPO("Repository"),
        TICKET("Ticket"),
        COLOR("Color"),
        DATE("Day"),
    }

    fun scheme(): TicketScheme {
        val o = state
        if (TicketPreset.byName(o.preset) == TicketPreset.PLAIN) return TicketPreset.PLAIN.scheme()
        val prefixes = o.allowedPrefixes.orEmpty().split(',').map { it.trim().uppercase() }.filter { it.isNotEmpty() }.toSet()
        return TicketScheme(o.textPattern.orEmpty(), o.branchPattern.orEmpty(), o.keyTemplate.orEmpty(), prefixes)
    }

    fun colorLabel(color: String?): String? = color?.let { state.colorLabels[it] ?: it }

    companion object {
        fun get(): SessionCompassSettings = service()
    }
}
