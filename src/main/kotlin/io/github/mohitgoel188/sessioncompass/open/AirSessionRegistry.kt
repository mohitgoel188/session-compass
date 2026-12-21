package io.github.mohitgoel188.sessioncompass.open

import com.intellij.openapi.application.PathManager
import com.intellij.openapi.diagnostic.logger
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isDirectory

/**
 * Air's own record of the sessions it knows: `<IDE config>/air/session-identities/<hash>/
 * session-identities.json`, one file per project directory, mapping Air's `localSessionId`
 * (`local:<uuid>`) to the agent's session id. Air 263.9005+ opens a session by
 * localSessionId + projectDirectory, so a session Air never registered cannot be opened there.
 */
object AirSessionRegistry {
    private val LOG = logger<AirSessionRegistry>()

    data class Registration(val localSessionId: String, val projectDirectory: String, val agent: String)

    /** The registration of [agentSessionId] (e.g. a Claude session id), newest first. */
    fun find(agentSessionId: String, root: Path = defaultRoot()): Registration? =
        all(root)[agentSessionId]

    fun all(root: Path = defaultRoot()): Map<String, Registration> {
        if (!root.isDirectory()) return emptyMap()
        val result = HashMap<String, Pair<Long, Registration>>()
        Files.list(root).use { dirs -> dirs.toList() }.forEach { dir ->
            val file = dir.resolve("session-identities.json")
            if (!Files.isRegularFile(file)) return@forEach
            try {
                parse(Files.readString(file)).forEach { (sessionId, updatedAt, reg) ->
                    val known = result[sessionId]
                    if (known == null || known.first < updatedAt) result[sessionId] = updatedAt to reg
                }
            } catch (e: Exception) {
                LOG.debug("Unreadable Air registry $file", e)
            }
        }
        return result.mapValues { it.value.second }
    }

    /** (agent session id, updatedAt, registration) for each entry of one registry file. */
    fun parse(json: String): List<Triple<String, Long, Registration>> {
        val root = Json.parseToJsonElement(json) as? JsonObject ?: return emptyList()
        val directory = (root["projectDirectory"] as? JsonPrimitive)?.content ?: return emptyList()
        return (root["registrations"] as? JsonArray).orEmpty().mapNotNull { element ->
            val reg = element as? JsonObject ?: return@mapNotNull null
            val local = (reg["localSessionId"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            val identity = reg["currentAgentIdentity"] as? JsonObject ?: return@mapNotNull null
            val sessionId = (identity["sessionId"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            val agent = (identity["namespaceId"] as? JsonPrimitive)?.content.orEmpty()
            val updatedAt = (reg["updatedAt"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L
            Triple(sessionId, updatedAt, Registration(local, directory, agent))
        }
    }

    private fun defaultRoot(): Path = Path.of(PathManager.getConfigPath(), "air", "session-identities")
}
