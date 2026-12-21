package io.github.mohitgoel188.sessioncompass.open

import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project

/**
 * Reads the active task of Tasks & Contexts. TaskManager lives in the platform module
 * `intellij.platform.tasks`, which a plugin can only reach through the Tasks plugin, so it is
 * called through that plugin's class loader, taken from one of its registered actions (public
 * API, unlike plugin lookup by id). Any failure (plugin disabled, API changed) means "no active
 * task" and the branch name is used instead.
 */
object TaskManagerTicket : ActiveTaskTicket {
    private val LOG = logger<TaskManagerTicket>()
    private const val TASKS_ACTION_ID = "tasks.switch"

    override fun activeKey(project: Project): String? = activeTask(project)?.let { task ->
        call(task, "getPresentableId") as? String
    }?.takeIf { it.isNotBlank() }

    override fun activeUrl(project: Project): String? = activeTask(project)?.let { task ->
        call(task, "getIssueUrl") as? String
    }?.takeIf { it.isNotBlank() }

    private fun activeTask(project: Project): Any? = try {
        val loader = ActionManager.getInstance().getAction(TASKS_ACTION_ID)?.javaClass?.classLoader
        if (loader == null) {
            null
        } else {
            val managerClass = loader.loadClass("com.intellij.tasks.TaskManager")
            val manager = managerClass.getMethod("getManager", Project::class.java).invoke(null, project)
            val task = manager?.let { managerClass.getMethod("getActiveTask").invoke(it) }
            task?.takeUnless { call(it, "isDefault") == true }
        }
    } catch (e: ReflectiveOperationException) {
        LOG.debug("Tasks & Contexts unavailable", e)
        null
    } catch (e: LinkageError) {
        LOG.debug("Tasks & Contexts unavailable", e)
        null
    }

    private fun call(target: Any, method: String): Any? = target.javaClass.getMethod(method).invoke(target)
}
