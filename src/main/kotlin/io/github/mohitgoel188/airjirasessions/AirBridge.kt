package io.github.mohitgoel188.airjirasessions

import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionPlaces
import com.intellij.openapi.actionSystem.ActionUiKind
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.DataKey
import com.intellij.openapi.actionSystem.ex.ActionUtil
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project

/**
 * The only place that knows about Air. It talks to Air through its registered action id
 * and data-key names, never through Air classes, so Air can update independently: if
 * those names ever change, [openThread] returns false and the caller falls back.
 *
 * Values verified against Air 263.7307.330: Air persists Claude threads with
 * agentId="claude", launchTargetId="terminal.claude" and threadId = Claude session id.
 */
object AirBridge {
    private val LOG = logger<AirBridge>()

    const val OPEN_THREAD_ACTION_ID = "AgentThreads.OpenThreadByRef"
    private const val CLAUDE_AGENT_ID = "claude"
    private const val CLAUDE_LAUNCH_TARGET_ID = "terminal.claude"

    // DataKey.create returns the instance Air registered under the same name.
    private val AGENT_ID = DataKey.create<String>("AgentThreads.openThreadByRef.agentId")
    private val THREAD_ID = DataKey.create<String>("AgentThreads.openThreadByRef.threadId")
    private val PROJECT_PATH = DataKey.create<String>("AgentThreads.openThreadByRef.projectPath")
    private val LAUNCH_TARGET_ID = DataKey.create<String>("AgentThreads.openThreadByRef.launchTargetId")

    fun isAvailable(): Boolean = ActionManager.getInstance().getAction(OPEN_THREAD_ACTION_ID) != null

    /** Asks Air to open [session]; returns false when Air is absent or declines. Call on EDT. */
    fun openThread(project: Project, session: ClaudeSession): Boolean {
        val action = ActionManager.getInstance().getAction(OPEN_THREAD_ACTION_ID) ?: return false
        val context = SimpleDataContext.builder()
            .add(CommonDataKeys.PROJECT, project)
            .add(AGENT_ID, CLAUDE_AGENT_ID)
            .add(THREAD_ID, session.id)
            .add(LAUNCH_TARGET_ID, CLAUDE_LAUNCH_TARGET_ID)
            .add(PROJECT_PATH, session.cwd ?: project.basePath)
            .build()
        val event = AnActionEvent.createEvent(
            context, action.templatePresentation.clone(), ActionPlaces.UNKNOWN, ActionUiKind.NONE, null,
        )
        return try {
            ActionUtil.updateAction(action, event)
            if (!event.presentation.isEnabled) {
                LOG.info("Air declined to open thread ${session.id}")
                return false
            }
            ActionUtil.performAction(action, event)
            true
        } catch (e: Exception) {
            LOG.warn("Air failed to open thread ${session.id}", e)
            false
        }
    }
}
