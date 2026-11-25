package io.github.mohitgoel188.airjirasessions

import com.intellij.openapi.diagnostic.logger
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.nio.file.Files
import java.nio.file.Path

/**
 * What each session color means, from the `"colors"` map in the skill's config.json
 * (`$JIRA_SESSIONS_HOME`, else `$CLAUDE_CONFIG_DIR/jira-sessions`, else ~/.claude/jira-sessions).
 */
object SessionLegend {
    private val LOG = logger<SessionLegend>()

    fun load(): Map<String, String> {
        val path = configPath()
        if (!Files.isRegularFile(path)) return emptyMap()
        return try {
            parse(Files.readString(path))
        } catch (e: Exception) {
            LOG.warn("Ignoring unreadable $path", e)
            emptyMap()
        }
    }

    /** `{"colors": {"purple": "PR review"}}` -> {purple=PR review}; anything else -> empty. */
    fun parse(json: String): Map<String, String> {
        val colors = (Json.parseToJsonElement(json) as? JsonObject)?.get("colors") as? JsonObject ?: return emptyMap()
        return colors.mapNotNull { (name, label) ->
            (label as? JsonPrimitive)?.takeIf { it.isString }?.let { name.lowercase() to it.content }
        }.toMap()
    }

    private fun configPath(): Path {
        System.getenv("JIRA_SESSIONS_HOME")?.takeIf { it.isNotBlank() }?.let { return Path.of(it, "config.json") }
        val claudeHome = System.getenv("CLAUDE_CONFIG_DIR")?.takeIf { it.isNotBlank() }
            ?: Path.of(System.getProperty("user.home"), ".claude").toString()
        return Path.of(claudeHome, "jira-sessions", "config.json")
    }
}
