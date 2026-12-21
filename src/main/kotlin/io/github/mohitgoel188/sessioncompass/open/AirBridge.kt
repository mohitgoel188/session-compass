package io.github.mohitgoel188.sessioncompass.open

import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionPlaces
import com.intellij.openapi.actionSystem.ActionUiKind
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.DataKey
import com.intellij.openapi.actionSystem.ex.ActionUtil
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.vfs.VirtualFile
import io.github.mohitgoel188.sessioncompass.index.AgentKind
import io.github.mohitgoel188.sessioncompass.model.AgentSession

/**
 * The only place that knows about JetBrains Air. It talks to Air through its registered
 * action id and data-key names, never through Air classes, so Air updates independently and
 * the plugin loads without Air. If those names change, [openThread] reports false and the
 * caller falls back to the terminal.
 *
 * Two generations of Air's open-by-reference keys are sent together; Air reads the ones it knows:
 * - Air 263.9005+: agentId, localSessionId (`local:<uuid>`, from [AirSessionRegistry]) and
 *   projectDirectory (where Air registered the session);
 * - Air 263.7307: agentId="claude", threadId = Claude session id, launchTargetId="terminal.claude",
 *   projectPath = the main checkout.
 */
object AirBridge {
    private val LOG = logger<AirBridge>()

    const val OPEN_THREAD_ACTION_ID = "AgentThreads.OpenThreadByRef"
    private const val THREAD_VIEW_PROTOCOL = "agent-thread-view"
    private const val CLAUDE_LAUNCH_TARGET_ID = "terminal.claude"

    // DataKey.create returns the instance Air registered under the same name.
    private val AGENT_ID = DataKey.create<String>("AgentThreads.openThreadByRef.agentId")
    private val THREAD_ID = DataKey.create<String>("AgentThreads.openThreadByRef.threadId")
    private val PROJECT_PATH = DataKey.create<String>("AgentThreads.openThreadByRef.projectPath")
    private val LAUNCH_TARGET_ID = DataKey.create<String>("AgentThreads.openThreadByRef.launchTargetId")
    private val LOCAL_SESSION_ID = DataKey.create<String>("AgentThreads.openThreadByRef.localSessionId")
    private val PROJECT_DIRECTORY = DataKey.create<String>("AgentThreads.openThreadByRef.projectDirectory")

    fun isAvailable(): Boolean = ActionManager.getInstance().getAction(OPEN_THREAD_ACTION_ID) != null

    fun supports(session: AgentSession): Boolean = isAvailable() && session.agent == AgentKind.CLAUDE

    /**
     * Asks Air to open [session], trying each [projectPathCandidates] entry until Air accepts
     * one. True means Air accepted the request, not that a tab appeared: see [threadViews].
     * Call on EDT.
     */
    fun openThread(project: Project, session: AgentSession): Boolean {
        if (!supports(session)) return false
        val action = ActionManager.getInstance().getAction(OPEN_THREAD_ACTION_ID) ?: return false
        val registration = runCatching { AirSessionRegistry.find(session.id) }.getOrNull()
        val paths = listOfNotNull(registration?.projectDirectory) + projectPathCandidates(session, project.basePath)
        for (path in paths.distinct()) {
            val context = SimpleDataContext.builder()
                .add(CommonDataKeys.PROJECT, project)
                .add(AGENT_ID, session.agent.airAgentId)
                .add(THREAD_ID, session.id)
                .add(LAUNCH_TARGET_ID, CLAUDE_LAUNCH_TARGET_ID)
                .add(PROJECT_PATH, path)
                .add(PROJECT_DIRECTORY, path)
                .add(LOCAL_SESSION_ID, registration?.localSessionId)
                .build()
            val event = AnActionEvent.createEvent(
                context, action.templatePresentation.clone(), ActionPlaces.UNKNOWN, ActionUiKind.NONE, null,
            )
            try {
                ActionUtil.updateAction(action, event)
                if (!event.presentation.isEnabled) {
                    LOG.info("Air declined thread ${session.id} with projectPath=$path, localSessionId=${registration?.localSessionId}")
                    continue
                }
                ActionUtil.performAction(action, event)
                return true
            } catch (e: Exception) {
                LOG.warn("Air failed to open thread ${session.id} with projectPath=$path", e)
            }
        }
        return false
    }

    /** Air session tabs open in any IDE window, with whether each is selected. */
    fun threadViews(): Map<VirtualFile, Boolean> = ProjectManager.getInstance().openProjects
        .filterNot { it.isDisposed }
        .flatMap { p ->
            val editors = FileEditorManager.getInstance(p)
            val selected = editors.selectedFiles.toSet()
            editors.openFiles.filter { it.fileSystem.protocol == THREAD_VIEW_PROTOCOL }.map { it to (it in selected) }
        }
        .toMap()

    /**
     * Air files a thread under its project directory, which is the main checkout: a session
     * run in `<repo>/.worktrees/<name>/...` is listed under `<repo>`. So try the repo root
     * first, then the session's exact cwd, then the open project.
     */
    fun projectPathCandidates(session: AgentSession, projectBasePath: String?): List<String> =
        listOfNotNull(session.repoRoot, session.cwd?.trimEnd('/'), projectBasePath?.trimEnd('/')).distinct()
}
