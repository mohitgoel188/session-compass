package io.github.mohitgoel188.airjirasessions

import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.ui.Messages
import java.nio.file.Files
import java.nio.file.Path

/** Installs the bundled `jira-sessions` Claude Code skill into ~/.claude/skills. */
class InstallSkillAction : DumbAwareAction() {
    override fun getActionUpdateThread() = ActionUpdateThread.BGT

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project
        try {
            val files = BundledSkill.files()
            val target = BundledSkill.installDir()
            val changed = files.filter { (rel, bytes) -> !BundledSkill.sameContent(target.resolve(rel), bytes) }
            if (changed.isEmpty()) {
                notify(project, "jira-sessions skill is already up to date in $target", NotificationType.INFORMATION)
                return
            }
            val overwriting = changed.keys.count { Files.exists(target.resolve(it)) }
            if (overwriting > 0) {
                val answer = Messages.showYesNoDialog(
                    project,
                    "Overwrite $overwriting file(s) of the installed skill in $target?\n\n" +
                        changed.keys.joinToString("\n"),
                    "Update jira-sessions Skill",
                    Messages.getQuestionIcon(),
                )
                if (answer != Messages.YES) return
            }
            changed.forEach { (rel, bytes) ->
                val path = target.resolve(rel)
                Files.createDirectories(path.parent)
                Files.write(path, bytes)
            }
            notify(
                project,
                "Installed jira-sessions skill (${changed.size} file(s)) in $target. Start a new Claude session to use /jira-sessions.",
                NotificationType.INFORMATION,
            )
        } catch (ex: Exception) {
            notify(project, "Skill install failed: ${ex.message}", NotificationType.ERROR)
        }
    }
}

internal object BundledSkill {
    private const val ROOT = "/skill/jira-sessions"
    private const val MANIFEST = "/skill/jira-sessions.manifest"

    fun installDir(): Path {
        val claudeHome = System.getenv("CLAUDE_CONFIG_DIR")?.takeIf { it.isNotBlank() }
            ?: Path.of(System.getProperty("user.home"), ".claude").toString()
        return Path.of(claudeHome, "skills", "jira-sessions")
    }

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
