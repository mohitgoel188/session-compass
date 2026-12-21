package io.github.mohitgoel188.sessioncompass.settings

import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.options.BoundConfigurable
import com.intellij.openapi.ui.DialogPanel
import com.intellij.openapi.wm.WindowManager
import com.intellij.openapi.project.ProjectManager
import com.intellij.ui.DocumentAdapter
import com.intellij.ui.dsl.listCellRenderer.textListCellRenderer
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTextField
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.COLUMNS_LARGE
import com.intellij.ui.dsl.builder.bindItem
import com.intellij.ui.dsl.builder.bindSelected
import com.intellij.ui.dsl.builder.bindText
import com.intellij.ui.dsl.builder.columns
import com.intellij.ui.dsl.builder.panel
import com.intellij.util.ui.ColorIcon
import com.intellij.util.ui.JBUI
import io.github.mohitgoel188.sessioncompass.actions.BundledSkill
import io.github.mohitgoel188.sessioncompass.statusbar.TicketSessionsWidgetFactory
import io.github.mohitgoel188.sessioncompass.tickets.TicketPreset
import io.github.mohitgoel188.sessioncompass.tickets.TicketScheme
import io.github.mohitgoel188.sessioncompass.ui.SessionColors
import javax.swing.event.DocumentEvent

/** Settings | Tools | Session Compass. */
class SessionCompassConfigurable : BoundConfigurable("Session Compass") {
    private val settings = SessionCompassSettings.get()
    private val o get() = settings.state

    override fun createPanel(): DialogPanel = panel {
        lateinit var textField: JBTextField
        lateinit var branchField: JBTextField
        lateinit var templateField: JBTextField
        lateinit var urlField: JBTextField
        val tryResult = JBLabel()

        fun refreshTry(sample: String) {
            val scheme = TicketScheme(textField.text, branchField.text, templateField.text)
            tryResult.text = when {
                !scheme.isEnabled -> "Ticket linking is off."
                sample.isBlank() -> ""
                else -> "Text: ${scheme.keysInText(sample).ifEmpty { listOf("none") }.joinToString()} · " +
                    "as a branch: ${scheme.keysInBranch(sample).ifEmpty { listOf("none") }.joinToString()}"
            }
        }

        group("Tickets") {
            row("Tracker:") {
                comboBox(TicketPreset.entries, textListCellRenderer("") { it.displayName })
                    .bindItem({ TicketPreset.byName(o.preset) }, { o.preset = (it ?: TicketPreset.JIRA).name })
                    .onChanged { box ->
                        val preset = box.selectedItem as TicketPreset
                        if (preset != TicketPreset.CUSTOM) {
                            textField.text = preset.textPattern
                            branchField.text = preset.branchPattern
                            templateField.text = preset.keyTemplate
                            if (urlField.text.isBlank()) urlField.text = preset.urlTemplateHint
                        }
                    }
                    .comment("Jira is one preset: pick the tracker your sessions mention, or None for a plain session browser.")
            }
            row("Key pattern:") {
                textField = textField().bindText({ o.textPattern.orEmpty() }, { o.textPattern = it })
                    .columns(COLUMNS_LARGE).comment("Regex matched in prompts, titles and folder names (case sensitive).").component
            }
            row("Branch pattern:") {
                branchField = textField().bindText({ o.branchPattern.orEmpty() }, { o.branchPattern = it })
                    .columns(COLUMNS_LARGE).comment("Regex matched against the upper-cased branch name.").component
            }
            row("Key template:") {
                templateField = textField().bindText({ o.keyTemplate.orEmpty() }, { o.keyTemplate = it })
                    .comment("Builds the key from regex groups, e.g. \$1-\$2 or #\$1.").component
            }
            row("Project prefixes:") {
                textField().bindText({ o.allowedPrefixes.orEmpty() }, { o.allowedPrefixes = it })
                    .comment("Comma-separated, e.g. ABC, OPS. Empty keeps every prefix.")
            }
            row("Ticket URL:") {
                urlField = textField().bindText({ o.ticketUrlTemplate.orEmpty() }, { o.ticketUrlTemplate = it })
                    .columns(COLUMNS_LARGE).comment("{key} or {number} is replaced; enables Open Ticket in Browser.").component
            }
            row("Try it:") {
                textField().columns(COLUMNS_LARGE).applyToComponent {
                    emptyText.text = "Paste a prompt or branch name"
                    document.addDocumentListener(object : DocumentAdapter() {
                        override fun textChanged(e: DocumentEvent) = refreshTry(text)
                    })
                }
            }
            row("") { cell(tryResult) }
            row {
                checkBox("Use the active task of Tasks & Contexts as the current ticket").bindSelected(o::useTaskManager)
            }
        }

        group("Session Colors") {
            row { comment("What each /color means to you. The list's legend and the skill show these names.") }
            SessionColors.NAMES.forEach { name ->
                row(name) {
                    icon(ColorIcon(JBUI.scale(12), SessionColors.of(name)!!))
                    textField().bindText(
                        { o.colorLabels[name].orEmpty() },
                        { value ->
                            o.colorLabels = LinkedHashMap(o.colorLabels).apply {
                                if (value.isBlank()) remove(name) else put(name, value.trim())
                            }
                        },
                    ).align(AlignX.FILL)
                }
            }
        }

        group("List") {
            row("Group by:") {
                comboBox(SessionCompassSettings.GroupBy.entries, textListCellRenderer("") { it.displayName })
                    .bindItem({ o.groupBy }, { o.groupBy = it ?: SessionCompassSettings.GroupBy.REPO })
            }
            row { checkBox("Put the open project's repository first").bindSelected(o::projectFirst) }
            row("Archived title prefix:") {
                textField().bindText({ o.archivedPrefix.orEmpty() }, { o.archivedPrefix = it })
                    .comment("Sessions whose title starts with this are dimmed and hidden until shown.")
            }
            row { checkBox("Include headless runs (claude -p, Agent SDK, codex exec)").bindSelected(o::includeHeadless) }
            row { checkBox("Show the current ticket's session count in the status bar").bindSelected(o::showStatusBarWidget) }
        }

        group("Transcripts") {
            row("Claude Code projects folder:") {
                textFieldWithBrowseButton(FileChooserDescriptorFactory.createSingleFolderDescriptor())
                    .bindText({ o.claudeRoot.orEmpty() }, { o.claudeRoot = it }).align(AlignX.FILL)
                    .comment("Empty uses \$CLAUDE_CONFIG_DIR/projects or ~/.claude/projects.")
            }
            row { checkBox("Codex CLI sessions (experimental)").bindSelected(o::codexEnabled) }
            row("Codex sessions folder:") {
                textFieldWithBrowseButton(FileChooserDescriptorFactory.createSingleFolderDescriptor())
                    .bindText({ o.codexRoot.orEmpty() }, { o.codexRoot = it }).align(AlignX.FILL)
                    .comment("Empty uses ~/.codex/sessions.")
            }
            row {
                comment(
                    "Transcripts are read on this machine only. Session Compass makes no network calls; it writes " +
                        "to a transcript only when you set a color, rename or archive a session.",
                )
            }
        }

        group("Claude Code Skill") {
            row {
                comment("Apply also writes ~/.claude/session-compass/config.json, so the /session-compass skill uses these settings.")
            }
            row {
                button("Install or Update Skill…") { BundledSkill.install(null) }
            }
        }
    }

    override fun apply() {
        super.apply()
        runCatching { SharedState.writeSkillConfig(o.colorLabels, settings.prefixes()) }
        ProjectManager.getInstance().openProjects.forEach { project ->
            WindowManager.getInstance().getStatusBar(project)?.updateWidget(TicketSessionsWidgetFactory.ID)
        }
    }
}
