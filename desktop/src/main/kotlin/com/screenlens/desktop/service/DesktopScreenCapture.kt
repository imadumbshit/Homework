package com.screenlens.desktop.service

import java.awt.GraphicsEnvironment
import java.awt.Image
import java.awt.Rectangle
import java.awt.Robot
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

data class ScreenMonitorInfo(
    val index: Int,
    val label: String,
    val bounds: Rectangle
)

data class ScreenCaptureResult(
    val image: BufferedImage,
    val bounds: Rectangle
)

/**
 * Tiện ích chụp màn hình đa màn hình, lấy ảnh từ clipboard, mở file ảnh và copy text trên PC.
 * Tái sử dụng Robot instance để giảm độ trễ chụp màn hình.
 */
object DesktopScreenCapture {

    private val sharedRobot: Robot? by lazy {
        if (GraphicsEnvironment.isHeadless()) null else runCatching { Robot() }.getOrNull()
    }

    fun getRobotOrNull(): Robot? = sharedRobot

    fun listMonitors(): List<ScreenMonitorInfo> {
        if (GraphicsEnvironment.isHeadless()) return emptyList()
        return runCatching {
            val devices = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices
            devices.mapIndexed { idx, device ->
                val bounds = device.defaultConfiguration.bounds
                ScreenMonitorInfo(
                    index = idx,
                    label = "Màn hình ${idx + 1} (${bounds.width}×${bounds.height})",
                    bounds = bounds
                )
            }
        }.getOrDefault(emptyList())
    }

    fun captureMonitor(monitorIndex: Int): BufferedImage =
        captureMonitorWithBounds(monitorIndex).image

    fun captureMonitorWithBounds(monitorIndex: Int): ScreenCaptureResult {
        val monitors = listMonitors()
        require(monitors.isNotEmpty()) {
            "Không tìm thấy màn hình đồ họa (chế độ headless)."
        }
        val target = monitors.getOrElse(monitorIndex) { monitors.first() }
        return ScreenCaptureResult(
            image = captureRect(target.bounds),
            bounds = target.bounds
        )
    }

    fun captureRect(rect: Rectangle): BufferedImage {
        require(!GraphicsEnvironment.isHeadless()) {
            "Không thể chụp màn hình trong môi trường headless."
        }
        val safeRect = Rectangle(
            rect.x,
            rect.y,
            rect.width.coerceAtLeast(1),
            rect.height.coerceAtLeast(1)
        )
        val robot = sharedRobot ?: Robot()
        return synchronized(robot) {
            robot.createScreenCapture(safeRect)
        }
    }

    fun readImageFromClipboard(): BufferedImage? {
        if (GraphicsEnvironment.isHeadless()) return null
        return runCatching {
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            if (!clipboard.isDataFlavorAvailable(DataFlavor.imageFlavor)) return null
            val awtImage = clipboard.getData(DataFlavor.imageFlavor) as? Image ?: return null
            toBufferedImage(awtImage)
        }.getOrNull()
    }

    fun readImageFile(file: File): BufferedImage? {
        return runCatching { ImageIO.read(file) }.getOrNull()
    }

    fun copyTextToClipboard(text: String): Boolean {
        if (GraphicsEnvironment.isHeadless()) return false
        return runCatching {
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            clipboard.setContents(StringSelection(text), null)
            true
        }.getOrDefault(false)
    }

    private fun toBufferedImage(image: Image): BufferedImage {
        if (image is BufferedImage) return image
        val width = image.getWidth(null).coerceAtLeast(1)
        val height = image.getHeight(null).coerceAtLeast(1)
        val buffered = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = buffered.createGraphics()
        try {
            g.drawImage(image, 0, 0, null)
        } finally {
            g.dispose()
        }
        return buffered
    }
}
