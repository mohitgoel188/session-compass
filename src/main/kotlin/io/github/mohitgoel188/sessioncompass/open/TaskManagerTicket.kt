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

    /** Issue summaries of the tasks Tasks & Contexts knows locally: "ABC-12" -> "Fix checkout". */
    fun summaries(project: Project): Map<String, String> = try {
        val manager = manager(project)
        @Suppress("UNCHECKED_CAST")
        val tasks = manager?.let { it.javaClass.getMethod("getLocalTasks").invoke(it) as? List<Any> }.orEmpty()
        tasks.filterNot { call(it, "isDefault") == true }.mapNotNull { task ->
            val key = call(task, "getPresentableId") as? String
            val summary = call(task, "getSummary") as? String
            if (key.isNullOrBlank() || summary.isNullOrBlank() || summary == key) null else key to summary
        }.toMap()
    } catch (e: ReflectiveOperationException) {
        LOG.debug("Tasks & Contexts unavailable", e)
        emptyMap()
    } catch (e: LinkageError) {
        LOG.debug("Tasks & Contexts unavailable", e)
        emptyMap()
    }

    private fun manager(project: Project): Any? {
        val loader = ActionManager.getInstance().getAction(TASKS_ACTION_ID)?.javaClass?.classLoader ?: return null
        val managerClass = loader.loadClass("com.intellij.tasks.TaskManager")
        return managerClass.getMethod("getManager", Project::class.java).invoke(null, project)
    }

    private fun activeTask(project: Project): Any? = try {
        val manager = manager(project)
        val task = manager?.let { it.javaClass.getMethod("getActiveTask").invoke(it) }
        task?.takeUnless { call(it, "isDefault") == true }
    } catch (e: ReflectiveOperationException) {
        LOG.debug("Tasks & Contexts unavailable", e)
        null
    } catch (e: LinkageError) {
        LOG.debug("Tasks & Contexts unavailable", e)
        null
    }

    private fun call(target: Any, method: String): Any? = target.javaClass.getMethod(method).invoke(target)
}
