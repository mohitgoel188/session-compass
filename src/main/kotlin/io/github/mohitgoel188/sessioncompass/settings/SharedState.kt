package io.github.mohitgoel188.sessioncompass.settings

import com.intellij.openapi.diagnostic.logger
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * State shared with the bundled Claude Code skill, in `$SESSION_COMPASS_HOME`, else
 * `$CLAUDE_CONFIG_DIR/session-compass`, else `~/.claude/session-compass`:
 * - `tags.json`: `{"KEY": [session ids]}`, manual ticket links;
 * - `config.json`: `{"projects": [...], "colors": {...}}`, which the plugin writes on Apply so
 *   the skill's `/session-compass` command matches the IDE.
 */
object SharedState {
    private val LOG = logger<SharedState>()
    private val JSON = Json { prettyPrint = true }

    fun home(): Path {
        System.getenv("SESSION_COMPASS_HOME")?.takeIf { it.isNotBlank() }?.let { return Path.of(it) }
        return claudeHome().resolve("session-compass")
    }

    fun claudeHome(): Path = System.getenv("CLAUDE_CONFIG_DIR")?.takeIf { it.isNotBlank() }?.let(Path::of)
        ?: Path.of(System.getProperty("user.home"), ".claude")

    fun tags(): Map<String, List<String>> {
        val root = read(home().resolve("tags.json")) ?: return emptyMap()
        return root.mapValues { (_, ids) -> (ids as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList() }
    }

    fun setTag(key: String, sessionId: String, add: Boolean) {
        val current = tags()
        val ids = current[key].orEmpty().filter { it != sessionId } + if (add) listOf(sessionId) else emptyList()
        val updated = if (ids.isEmpty()) current - key else current + (key to ids)
        write(home().resolve("tags.json"), buildJsonObject {
            updated.forEach { (k, v) -> putJsonArray(k) { v.forEach { add(JsonPrimitive(it)) } } }
        })
    }

    /** Colors and projects from the skill's config, for the first start of the plugin. */
    fun readSkillConfig(): Pair<Map<String, String>, List<String>> {
        val root = read(home().resolve("config.json"))
            ?: read(claudeHome().resolve("jira-sessions/config.json")) // pre-1.0 skill location
            ?: return emptyMap<String, String>() to emptyList()
        val colors = (root["colors"] as? JsonObject)?.mapNotNull { (k, v) ->
            (v as? JsonPrimitive)?.takeIf { it.isString }?.let { k.lowercase() to it.content }
        }?.toMap().orEmpty()
        val projects = (root["projects"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty()
        return colors to projects
    }

    fun writeSkillConfig(colors: Map<String, String>, projects: List<String>) {
        val path = home().resolve("config.json")
        val existing = read(path) ?: JsonObject(emptyMap())
        write(path, JsonObject(existing + buildJsonObject {
            putJsonArray("projects") { projects.forEach { add(JsonPrimitive(it)) } }
            putJsonObject("colors") { colors.forEach { (k, v) -> put(k, v) } }
        }))
    }

    private fun read(path: Path): JsonObject? = try {
        if (Files.isRegularFile(path)) Json.parseToJsonElement(Files.readString(path)) as? JsonObject else null
    } catch (e: Exception) {
        LOG.warn("Ignoring unreadable $path", e)
        null
    }

    private fun write(path: Path, json: JsonObject) {
        Files.createDirectories(path.parent)
        val tmp = path.resolveSibling(path.fileName.toString() + ".tmp")
        Files.writeString(tmp, JSON.encodeToString(JsonObject.serializer(), json) + "\n")
        Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}
