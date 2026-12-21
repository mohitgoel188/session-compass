package io.github.mohitgoel188.sessioncompass.actions

import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import io.github.mohitgoel188.sessioncompass.open.notify
import io.github.mohitgoel188.sessioncompass.settings.SharedState
import java.nio.file.Files
import java.nio.file.Path

/**
 * Installs the bundled `session-compass` Claude Code skill into `~/.claude/skills`, asking
 * before it overwrites files that differ. Nothing is written until the user runs this.
 */
class InstallSkillAction : DumbAwareAction() {
    override fun getActionUpdateThread() = ActionUpdateThread.BGT

    override fun actionPerformed(e: AnActionEvent) = BundledSkill.install(e.project)
}

object BundledSkill {
    fun install(project: Project?) {
        try {
            val files = files()
            val target = installDir()
            val changed = files.filter { (rel, bytes) -> !sameContent(target.resolve(rel), bytes) }
            if (changed.isEmpty()) {
                notify(project, "The session-compass skill is already up to date in $target.", NotificationType.INFORMATION)
                return
            }
            val overwriting = changed.keys.count { Files.exists(target.resolve(it)) }
            val question = if (overwriting > 0) {
                "Overwrite $overwriting file(s) of the installed skill in $target?\n\n" + changed.keys.joinToString("\n")
            } else {
                "Install the session-compass skill into $target?\n\nClaude Code can then answer " +
                    "\"/session-compass ABC-123\" with the sessions linked to that ticket."
            }
            if (Messages.showYesNoDialog(project, question, "Session Compass Skill", Messages.getQuestionIcon()) != Messages.YES) return
            changed.forEach { (rel, bytes) ->
                val path = target.resolve(rel)
                Files.createDirectories(path.parent)
                Files.write(path, bytes)
            }
            notify(
                project,
                "Installed the session-compass skill (${changed.size} file(s)) in $target. Start a new Claude Code session to use /session-compass.",
                NotificationType.INFORMATION,
            )
        } catch (ex: Exception) {
            notify(project, "Skill install failed: ${ex.message}", NotificationType.ERROR)
        }
    }

    private const val ROOT = "/skill/session-compass"
    private const val MANIFEST = "/skill/session-compass.manifest"

    fun installDir(): Path = SharedState.claudeHome().resolve("skills/session-compass")

    /** Relative path -> content for every file listed in the build-generated manifest. */
    fun files(): Map<String, ByteArray> {
        val manifest = resource(MANIFEST).toString(Charsets.UTF_8).lines().filter { it.isNotBlank() }
        require(manifest.none { it.startsWith("/") || ".." in it }) { "unsafe path in skill manifest" }
        return manifest.associateWith { resource("$ROOT/$it") }
    }

    fun sameContent(path: Path, bytes: ByteArray): Boolean =
        Files.exists(path) && Files.readAllBytes(path).contentEquals(bytes)

    private fun resource(name: String): ByteArray =
        BundledSkill::class.java.getResourceAsStream(name)?.use { it.readBytes() }
            ?: error("missing bundled resource $name")
}
