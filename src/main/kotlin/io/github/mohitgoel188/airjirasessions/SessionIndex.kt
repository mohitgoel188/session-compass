package io.github.mohitgoel188.airjirasessions

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.util.ExecUtil
import com.intellij.openapi.application.PathManager
import com.intellij.openapi.diagnostic.logger
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

class SessionIndexException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Loads sessions by running the bundled `jira_sessions.py`, so the skill and the plugin
 * share one implementation and one cache (~/.claude/jira-sessions/index.json).
 */
object SessionIndex {
    private val LOG = logger<SessionIndex>()
    private const val SCRIPT_RESOURCE = "/skill/jira-sessions/scripts/jira_sessions.py"
    private const val TIMEOUT_MS = 120_000
    private const val PYTHON_OVERRIDE_ENV = "AIR_JIRA_SESSIONS_PYTHON"

    // A Dock-launched IDE has a minimal PATH, so probe the usual install locations first.
    private val PYTHON_CANDIDATES = listOf(
        "/opt/homebrew/bin/python3",
        "/usr/local/bin/python3",
        "/usr/bin/python3",
    )

    /** Blocking; call from a background thread. */
    fun load(): List<ClaudeSession> {
        val cmd = GeneralCommandLine(python(), extractScript().toString(), "sessions")
            .withCharset(StandardCharsets.UTF_8)
        val output = try {
            ExecUtil.execAndGetOutput(cmd, TIMEOUT_MS)
        } catch (e: Exception) {
            throw SessionIndexException("Could not run ${cmd.commandLineString}: ${e.message}", e)
        }
        if (output.isTimeout) throw SessionIndexException("Session indexing timed out after ${TIMEOUT_MS / 1000}s")
        if (output.exitCode != 0) {
            LOG.warn("jira_sessions.py failed (${output.exitCode}): ${output.stderr}")
            throw SessionIndexException("Session indexing failed: ${output.stderr.lines().lastOrNull { it.isNotBlank() } ?: "exit ${output.exitCode}"}")
        }
        return try {
            ClaudeSession.parseList(output.stdout)
        } catch (e: Exception) {
            throw SessionIndexException("Unreadable session index output: ${e.message}", e)
        }
    }

    private fun python(): String {
        System.getenv(PYTHON_OVERRIDE_ENV)?.takeIf { it.isNotBlank() }?.let { return it }
        return PYTHON_CANDIDATES.firstOrNull { File(it).canExecute() } ?: "python3"
    }

    /** Copies the bundled script out of the plugin jar, rewriting it only when it changed. */
    private fun extractScript(): Path {
        val bytes = SessionIndex::class.java.getResourceAsStream(SCRIPT_RESOURCE)?.use { it.readBytes() }
            ?: throw SessionIndexException("Bundled script $SCRIPT_RESOURCE is missing from the plugin")
        val target = Path.of(PathManager.getSystemPath(), "air-jira-sessions", "jira_sessions.py")
        if (!Files.exists(target) || !Files.readAllBytes(target).contentEquals(bytes)) {
            Files.createDirectories(target.parent)
            Files.write(target, bytes)
        }
        return target
    }
}
