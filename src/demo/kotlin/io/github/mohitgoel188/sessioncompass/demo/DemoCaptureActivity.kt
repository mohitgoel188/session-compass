package io.github.mohitgoel188.sessioncompass.demo

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.EDT
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.asContextElement
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.openapi.wm.WindowManager
import com.intellij.openapi.wm.ex.ToolWindowEx
import com.intellij.notification.Notification
import com.intellij.notification.NotificationsManager
import io.github.mohitgoel188.sessioncompass.ui.SessionLoader
import io.github.mohitgoel188.sessioncompass.ui.SessionPopup
import com.intellij.ui.SearchTextField
import com.intellij.ui.components.JBLabel
import com.intellij.ui.treeStructure.Tree
import io.github.mohitgoel188.sessioncompass.settings.SessionCompassSettings
import io.github.mohitgoel188.sessioncompass.settings.SessionCompassSettings.GroupBy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.awt.Component
import java.awt.Container
import java.awt.Dialog
import java.awt.Frame
import java.awt.Window
import java.awt.event.MouseEvent
import java.nio.file.Files
import java.nio.file.Path
import javax.swing.JComboBox
import javax.swing.Timer

/**
 * Demo builds only (-Pdemo): when `sessioncompass.capture` names a folder, walks through the
 * plugin's main views in the sandbox IDE, saves Marketplace screenshots (2x) and video frames
 * (1x, 10 fps) into it, then quits the IDE.
 */
class DemoCaptureActivity : ProjectActivity {
    override suspend fun execute(project: Project) {
        val out = System.getProperty("sessioncompass.capture")?.let(Path::of) ?: return
        DemoScript(project, out).run()
    }
}

private class DemoScript(private val project: Project, private val out: Path) {
    private val ui = Dispatchers.EDT + ModalityState.any().asContextElement()
    private lateinit var frame: Window
    private lateinit var still: WindowCapture
    private lateinit var video: WindowCapture
    private var recorder: Timer? = null
    private var frameNo = 0

    suspend fun run() {
        try {
            log("start")
            delay(SETTLE_MS)
            withContext(ui) { setUp() }
            waitFor("tool window rows") { tree()?.rowCount?.let { it > 0 } == true }
            withContext(ui) { selectFirstSession() }
            delay(PAUSE_MS)
            startRecording()
            hold(HOLD_MS)
            shot("1-overview")

            withContext(ui) { SessionLoader.load(project) { SessionPopup(project, it).show() } }
            waitFor("session popup") { search() != null }
            delay(PAUSE_MS)
            type("SHOP-142")
            hold(HOLD_MS)
            shot("2-find-by-ticket")

            withContext(ui) {
                search()?.text = ""
                groupBy(GroupBy.TICKET)
            }
            hold(HOLD_MS)
            shot("3-group-by-ticket")

            withContext(ui) { groupBy(GroupBy.DATE) }
            hold(HOLD_MS)
            shot("4-group-by-day")

            withContext(ui) {
                groupBy(GroupBy.REPO)
                clickLegend("purple")
            }
            hold(HOLD_MS)
            shot("5-color-legend")
            withContext(ui) {
                clickLegend("purple")
                closePopups()
            }
            delay(PAUSE_MS)

            withContext(ui) {
                val path = "${project.basePath}/src/checkout.py"
                SessionLoader.load(project) { sessions ->
                    SessionPopup(
                        project, sessions, title = "Agent Sessions That Edited checkout.py",
                        scope = SessionPopup.Scope("Edited checkout.py") { it.touched(path) },
                    ).show()
                }
            }
            waitFor("file popup") { search() != null }
            hold(HOLD_MS)
            shot("6-sessions-for-file")
            withContext(ui) { closePopups() }
            delay(PAUSE_MS)

            ApplicationManager.getApplication().invokeLater(
                { ShowSettingsUtil.getInstance().showSettingsDialog(project, "Session Compass") },
                ModalityState.nonModal(),
            )
            delay(LOAD_MS * 2)
            typeInto("Paste a prompt or branch name", "fix SHOP-142 on feature/shop-150-cart")
            hold(HOLD_MS)
            shot("7-settings")
            withContext(ui) { closeDialogs() }
            hold(PAUSE_MS)
            log("done: $frameNo video frames")
        } catch (e: Throwable) {
            log("failed: $e\n${e.stackTraceToString()}")
        } finally {
            withContext(ui) {
                recorder?.stop()
                if (::still.isInitialized) still.close()
                if (::video.isInitialized) video.close()
            }
            ApplicationManager.getApplication().invokeLater({ ApplicationManager.getApplication().exit(true, true, false) }, ModalityState.any())
        }
    }

    private fun setUp() {
        frame = WindowManager.getInstance().getFrame(project) ?: error("no project frame")
        (frame as? Frame)?.extendedState = Frame.NORMAL
        frame.setBounds(FRAME_X, FRAME_Y, WIDTH, HEIGHT)
        still = WindowCapture(frame, 2.0)
        video = WindowCapture(frame, 1.0)
        FileEditorManager.getInstance(project).let { editors -> editors.openFiles.forEach(editors::closeFile) }
        SessionCompassSettings.get().state.ticketUrlTemplate = "https://acme.example/browse/{key}"
        val windows = ToolWindowManager.getInstance(project)
        windows.getToolWindow("Project")?.hide()
        windows.getToolWindow("Agent Sessions")?.let { tw ->
            tw.show()
            (tw as? ToolWindowEx)?.stretchWidth(TOOL_WINDOW_EXTRA_WIDTH)
        }
        clearNotifications()
    }

    private fun clearNotifications() {
        val manager = NotificationsManager.getNotificationsManager()
        (manager.getNotificationsOfType(Notification::class.java, project) +
            manager.getNotificationsOfType(Notification::class.java, null)).forEach { it.expire() }
    }

    private fun tree(): Tree? = components(frame).filterIsInstance<Tree>().firstOrNull { it.isShowing && it.rowCount > 0 }

    private suspend fun waitFor(what: String, test: () -> Boolean) {
        repeat(WAIT_TRIES) {
            if (withContext(ui) { test() }) return
            delay(WAIT_MS)
        }
        log("gave up waiting for $what")
    }

    private fun selectFirstSession() {
        val tree = tree() ?: return
        tree.expandRow(0)
        tree.setSelectionRow(1)
    }

    private fun startRecording() {
        recorder = Timer(FRAME_MS) { video.save(out.resolve("frames/%05d.png".format(frameNo++))) }.apply { start() }
    }

    private suspend fun hold(ms: Long) = delay(ms)

    private suspend fun shot(name: String) {
        withContext(ui) {
            clearNotifications()
            still.save(out.resolve("$name.png"))
        }
        log("shot $name frame=$frameNo")
    }

    private suspend fun type(text: String) {
        text.forEach { ch ->
            withContext(ui) { search()?.let { it.text = it.text + ch } }
            delay(TYPE_MS)
        }
    }

    private suspend fun typeInto(placeholder: String, text: String) {
        val field = withContext(ui) {
            popupComponents().filterIsInstance<com.intellij.ui.components.JBTextField>().firstOrNull { it.emptyText.text == placeholder }
        } ?: return log("no field '$placeholder'")
        text.forEach { ch ->
            withContext(ui) { field.text = field.text + ch }
            delay(TYPE_MS / 2)
        }
    }

    private fun popupComponents(): List<Component> =
        Window.getWindows().filter { it.isShowing && it !== frame }.flatMap { components(it) } + components(frame)

    private fun search(): javax.swing.text.JTextComponent? =
        popupComponents().filterIsInstance<SearchTextField>().firstOrNull { it.isShowing && it.textEditor.emptyText.text.startsWith("Ticket, title") }?.textEditor

    private fun groupBy(value: GroupBy) {
        popupComponents().filterIsInstance<JComboBox<*>>().firstOrNull { combo ->
            (0 until combo.itemCount).any { combo.getItemAt(it) == GroupBy.TICKET }
        }?.selectedItem = value
    }

    private fun clickLegend(color: String) {
        val chip = popupComponents().filterIsInstance<JBLabel>().firstOrNull { it.toolTipText?.startsWith("Show only $color") == true } ?: return
        val event = MouseEvent(chip, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, 4, 4, 1, false)
        chip.mouseListeners.forEach { it.mouseClicked(event) }
    }

    private fun closePopups() {
        JBPopupFactory.getInstance().getChildPopups((frame as javax.swing.RootPaneContainer).rootPane).forEach { it.cancel() }
    }

    private fun closeDialogs() {
        Window.getWindows().filterIsInstance<Dialog>().filter { it.isShowing }.forEach { dialog ->
            DialogWrapper.findInstance(dialog.focusOwner ?: dialog)?.close(DialogWrapper.CANCEL_EXIT_CODE) ?: dialog.dispose()
        }
    }

    private fun components(root: Component): List<Component> =
        listOf(root) + ((root as? Container)?.components?.flatMap { components(it) } ?: emptyList())

    private fun log(message: String) {
        Files.createDirectories(out)
        Files.writeString(
            out.resolve("capture.log"), "$message\n",
            java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND,
        )
    }

    private companion object {
        const val WIDTH = 1200
        const val HEIGHT = 760
        const val FRAME_X = 60
        const val FRAME_Y = 60
        const val FRAME_MS = 100
        const val TYPE_MS = 140L
        const val SETTLE_MS = 6_000L
        const val LOAD_MS = 1_500L
        const val HOLD_MS = 2_500L
        const val PAUSE_MS = 800L
        const val WAIT_MS = 250L
        const val WAIT_TRIES = 60
        const val TOOL_WINDOW_EXTRA_WIDTH = 420
    }
}
