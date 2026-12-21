package io.github.mohitgoel188.sessioncompass

import io.github.mohitgoel188.sessioncompass.open.AirSessionRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files

class AirSessionRegistryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun registry(dir: String, project: String, vararg entries: Triple<String, String, Long>) {
        val regs = entries.joinToString(",") { (local, session, at) ->
            """{"localSessionId":"$local","currentAgentIdentity":{"namespaceId":"claude","sessionId":"$session"},"updatedAt":$at,"launchedByAir":true}"""
        }
        val folder = Files.createDirectories(tmp.root.toPath().resolve(dir))
        Files.writeString(folder.resolve("session-identities.json"), """{"schemaVersion":1,"projectDirectory":"$project","registrations":[$regs]}""")
    }

    @Test
    fun `maps a Claude session id to Air's local id and project directory`() {
        registry("a1", "/work/shop", Triple("local:1", "claude-a", 10))
        registry("b2", "/work/api", Triple("local:2", "claude-b", 10), Triple("local:9", "claude-a", 5))
        val reg = AirSessionRegistry.find("claude-a", tmp.root.toPath())
        assertEquals(AirSessionRegistry.Registration("local:1", "/work/shop", "claude"), reg) // newest wins
        assertEquals("/work/api", AirSessionRegistry.find("claude-b", tmp.root.toPath())?.projectDirectory)
        assertNull(AirSessionRegistry.find("never-in-air", tmp.root.toPath()))
    }

    @Test
    fun `unreadable or missing registries mean no registration`() {
        Files.createDirectories(tmp.root.toPath().resolve("bad")).resolve("session-identities.json").let { Files.writeString(it, "{oops") }
        assertNull(AirSessionRegistry.find("x", tmp.root.toPath()))
        assertNull(AirSessionRegistry.find("x", tmp.root.toPath().resolve("absent")))
    }
}
