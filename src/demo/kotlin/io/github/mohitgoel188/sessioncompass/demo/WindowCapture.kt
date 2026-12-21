package io.github.mohitgoel188.sessioncompass.demo

import java.awt.Rectangle
import java.awt.RenderingHints
import java.awt.Window
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executors
import javax.imageio.ImageIO
import javax.swing.JComponent
import javax.swing.RootPaneContainer

/**
 * Paints the IDE frame and every visible window over it (popups, dialogs) into one image,
 * through Swing itself, so no screen-recording permission is needed. Call on the EDT.
 */
class WindowCapture(private val frame: Window, private val scale: Double) {
    private val writer = Executors.newSingleThreadExecutor()

    fun image(): BufferedImage {
        val area = frame.bounds
        val img = BufferedImage((area.width * scale).toInt(), (area.height * scale).toInt(), BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.scale(scale, scale)
        val windows = listOf(frame) + Window.getWindows().filter { it !== frame && it.isShowing && it.bounds.intersects(area) }
        windows.forEach { w ->
            val at: Rectangle = w.bounds
            val wg = g.create(at.x - area.x, at.y - area.y, at.width, at.height)
            val pane = (w as? RootPaneContainer)?.rootPane as JComponent?
            if (pane != null) pane.paint(wg) else w.paint(wg)
            wg.dispose()
        }
        g.dispose()
        return img
    }

    fun save(path: Path) {
        val img = image()
        writer.execute {
            Files.createDirectories(path.parent)
            ImageIO.write(img, "png", path.toFile())
        }
    }

    fun close() {
        writer.shutdown()
        writer.awaitTermination(2, java.util.concurrent.TimeUnit.MINUTES)
    }
}
