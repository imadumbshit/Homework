package com.screenlens.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPainter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberTrayState
import androidx.compose.ui.window.rememberWindowState
import com.screenlens.desktop.service.DesktopAssistantController
import com.screenlens.desktop.service.DesktopScreenCapture
import com.screenlens.desktop.service.GlobalHotkeyManager
import com.screenlens.desktop.ui.overlay.FloatingBubbleWindow
import com.screenlens.desktop.ui.overlay.RegionPickerWindow
import com.screenlens.desktop.ui.screens.DashboardScreen
import com.screenlens.desktop.ui.screens.HistoryScreen
import com.screenlens.desktop.ui.screens.ModelsScreen
import com.screenlens.desktop.ui.theme.ScreenLensDesktopTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.BasicStroke
import java.awt.Color
import java.awt.FileDialog
import java.awt.Frame
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.io.FilenameFilter
import java.awt.Rectangle

private enum class DesktopTab(val label: String) {
    DASHBOARD("Tổng quan"),
    MODELS("Cài đặt"),
    HISTORY("Lịch sử")
}

private data class FrozenRegionCapture(
    val image: BufferedImage,
    val bounds: Rectangle
)

fun main() = application {
    val controller = remember { DesktopAssistantController() }
    val liveState by controller.liveState.collectAsState()
    val settings by controller.settingsState.collectAsState()
    val desktopPrefs by controller.desktopPrefsState.collectAsState()
    val usage by controller.usageState.collectAsState()
    val history by controller.historyState.collectAsState()

    var mainWindowVisible by remember { mutableStateOf(true) }
    var activeTab by remember { mutableStateOf(DesktopTab.DASHBOARD) }
    var tempHideBubble by remember { mutableStateOf(false) }
    var regionCapture by remember { mutableStateOf<FrozenRegionCapture?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }
    val uiScope = rememberCoroutineScope()
    val appIcon = remember { createAppIconPainter() }
    val trayState = rememberTrayState()

    fun openRegionPicker() {
        uiScope.launch {
            val shouldHide = desktopPrefs.hideBubbleDuringCapture && liveState.isBubbleVisible
            if (shouldHide) {
                tempHideBubble = true
                kotlinx.coroutines.delay(if (settings.fastModeEnabled) 75L else 140L)
            }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val monitors = DesktopScreenCapture.listMonitors()
                    val monitor = monitors.getOrElse(desktopPrefs.selectedScreenIndex) {
                        monitors.firstOrNull() ?: error("Không tìm thấy màn hình.")
                    }
                    val shot = DesktopScreenCapture.captureRect(monitor.bounds)
                    FrozenRegionCapture(image = shot, bounds = monitor.bounds)
                }
            }
            if (shouldHide) tempHideBubble = false
            result.onSuccess {
                controller.setRegionPickerOpen(true)
                regionCapture = it
            }.onFailure { err ->
                snackbarHostState.showSnackbar("Không thể chụp vùng: ${err.message}")
            }
        }
    }

    fun pickImageFile() {
        uiScope.launch(Dispatchers.IO) {
            val dialog = FileDialog(null as Frame?, "Chọn ảnh cần quét", FileDialog.LOAD).apply {
                filenameFilter = FilenameFilter { _, name ->
                    val low = name.lowercase()
                    low.endsWith(".png") || low.endsWith(".jpg") || low.endsWith(".jpeg") || low.endsWith(".webp") || low.endsWith(".bmp")
                }
                isVisible = true
            }
            val fileName = dialog.file
            val dir = dialog.directory
            if (fileName != null && dir != null) {
                controller.scanImageFile(File(dir, fileName))
            }
        }
    }

    LaunchedEffect(controller) {
        controller.onTemporarilyHideBubble = { hide ->
            tempHideBubble = hide
        }
        controller.onUserNotice = { msg ->
            uiScope.launch { snackbarHostState.showSnackbar(msg) }
        }
    }

    DisposableEffect(Unit) {
        val hotkeyManager = if (desktopPrefs.enableGlobalHotkeys) {
            GlobalHotkeyManager(
                onQuickScan = { controller.scanActiveScreen(forceVision = false, bypassCache = true) },
                onRegionScan = { openRegionPicker() },
                onToggleBubble = { controller.toggleBubbleVisible() }
            ).also { mgr ->
                controller.updateHotkeyStatus(mgr.start())
            }
        } else {
            controller.updateHotkeyStatus(
                com.screenlens.desktop.service.HotkeyStatus(
                    active = false,
                    message = "Phím tắt toàn cục đã tắt trong cài đặt."
                )
            )
            null
        }

        onDispose {
            hotkeyManager?.close()
            controller.close()
        }
    }

    // System Tray icon
    Tray(
        icon = appIcon,
        state = trayState,
        tooltip = "ScreenLens AI v${DesktopCapabilities.VERSION_NAME} — Trợ lý AI nổi OCR-First",
        onAction = { mainWindowVisible = true },
        menu = {
            Item("Mở ScreenLens AI") { mainWindowVisible = true }
            Separator()
            Item("Quét màn hình (Ctrl+Shift+S)") {
                controller.scanActiveScreen(forceVision = false, bypassCache = true)
            }
            Item("Chụp vùng (Ctrl+Shift+X)") {
                openRegionPicker()
            }
            Item("Điền đáp án gần nhất (ABCD / Đúng-Sai)") {
                controller.fillLastAnswer()
            }
            Item("Dán ảnh Clipboard") {
                controller.scanClipboardImage()
            }
            Item(if (liveState.isBubbleVisible) "Ẩn bong bóng nổi" else "Hiện bong bóng nổi") {
                controller.toggleBubbleVisible()
            }
            Item(if (settings.fullAutomationEnabled) "Tắt Full Automation" else "Bật Full Automation") {
                controller.setFullAutomationEnabled(!settings.fullAutomationEnabled)
            }
            Item(if (liveState.isPaused) "Tiếp tục quét / tự động" else "Tạm dừng quét / tự động") {
                controller.togglePause()
            }
            Separator()
            Item("Thoát hoàn toàn") {
                exitApplication()
            }
        }
    )

    ScreenLensDesktopTheme(themePreference = settings.themePreference) {
        if (mainWindowVisible) {
            val windowState = rememberWindowState(size = DpSize(1160.dp, 780.dp))
            Window(
                onCloseRequest = {
                    if (desktopPrefs.minimizeToTrayOnClose) {
                        mainWindowVisible = false
                    } else {
                        exitApplication()
                    }
                },
                state = windowState,
                title = "ScreenLens AI v${DesktopCapabilities.VERSION_NAME} — OCR-First & Auto-Fill (PC)",
                icon = appIcon,
                onKeyEvent = { event ->
                    if (event.type == KeyEventType.KeyDown) {
                        val mod = event.isCtrlPressed || event.isMetaPressed
                        val shift = event.isShiftPressed
                        when {
                            mod && shift && event.key == Key.S -> {
                                controller.scanActiveScreen(forceVision = false, bypassCache = true)
                                true
                            }
                            mod && shift && event.key == Key.X -> {
                                openRegionPicker()
                                true
                            }
                            mod && shift && event.key == Key.B -> {
                                controller.toggleBubbleVisible()
                                true
                            }
                            mod && shift && event.key == Key.V -> {
                                controller.scanClipboardImage()
                                true
                            }
                            else -> false
                        }
                    } else {
                        false
                    }
                }
            ) {
                window.minimumSize = java.awt.Dimension(880, 600)

                Scaffold(
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    containerColor = MaterialTheme.colorScheme.background
                ) { padding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                    ) {
                        NavigationRail(
                            modifier = Modifier.fillMaxHeight(),
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            NavigationRailItem(
                                selected = activeTab == DesktopTab.DASHBOARD,
                                onClick = { activeTab = DesktopTab.DASHBOARD },
                                icon = { Icon(Icons.Default.Dashboard, contentDescription = null) },
                                label = { Text(DesktopTab.DASHBOARD.label) }
                            )
                            NavigationRailItem(
                                selected = activeTab == DesktopTab.MODELS,
                                onClick = { activeTab = DesktopTab.MODELS },
                                icon = { Icon(Icons.Default.Tune, contentDescription = null) },
                                label = { Text(DesktopTab.MODELS.label) }
                            )
                            NavigationRailItem(
                                selected = activeTab == DesktopTab.HISTORY,
                                onClick = { activeTab = DesktopTab.HISTORY },
                                icon = { Icon(Icons.Default.History, contentDescription = null) },
                                label = { Text(DesktopTab.HISTORY.label) }
                            )
                        }
                        VerticalDivider()
                        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            when (activeTab) {
                                DesktopTab.DASHBOARD -> DashboardScreen(
                                    liveState = liveState,
                                    settings = settings,
                                    desktopPrefs = desktopPrefs,
                                    usage = usage,
                                    onScanScreen = { controller.scanActiveScreen(forceVision = false, bypassCache = true) },
                                    onOpenRegionPicker = { openRegionPicker() },
                                    onScanClipboard = { controller.scanClipboardImage() },
                                    onPickImageFile = { pickImageFile() },
                                    onRetryVision = { controller.retryLastWithVision() },
                                    onFillAnswer = { controller.fillLastAnswer() },
                                    onCopyAnswer = { controller.copyLastAnswer() },
                                    onToggleBubble = { controller.toggleBubbleVisible() },
                                    onTogglePause = { controller.togglePause() },
                                    onSetFullAutomation = controller::setFullAutomationEnabled,
                                    onResetUsage = { controller.resetTodayUsage() },
                                    onRefreshEnv = { controller.refreshEnvironment() },
                                    onOpenModelsTab = { activeTab = DesktopTab.MODELS },
                                    onUpdateSettings = controller::updateSettings,
                                    onUpdateDesktopPrefs = controller::updateDesktopPrefs
                                )

                                DesktopTab.MODELS -> ModelsScreen(
                                    settings = settings,
                                    desktopPrefs = desktopPrefs,
                                    configPath = liveState.configPath,
                                    onSaveModel = controller::saveModel,
                                    onDeleteModel = controller::deleteModel,
                                    onMoveModel = controller::moveModel,
                                    onToggleModelEnabled = controller::toggleModelEnabled,
                                    onSetFullAutomation = controller::setFullAutomationEnabled,
                                    onSetAutoFillMode = controller::setAutoFillMode,
                                    onUpdateSettings = controller::updateSettings,
                                    onUpdateDesktopPrefs = controller::updateDesktopPrefs
                                )

                                DesktopTab.HISTORY -> HistoryScreen(
                                    history = history,
                                    onCopy = controller::copyText,
                                    onClearHistory = controller::clearHistory
                                )
                            }
                        }
                    }
                }
            }
        }

        if (liveState.isBubbleVisible && !tempHideBubble && regionCapture == null) {
            FloatingBubbleWindow(
                liveState = liveState,
                settings = settings,
                initialX = desktopPrefs.bubbleX,
                initialY = desktopPrefs.bubbleY,
                onPositionChanged = { x, y ->
                    controller.updateDesktopPrefs { it.copy(bubbleX = x, bubbleY = y) }
                },
                onScanScreen = { controller.scanActiveScreen(forceVision = false, bypassCache = true) },
                onRegionScan = { openRegionPicker() },
                onRetryVision = { controller.retryLastWithVision() },
                onFillAnswer = { controller.fillLastAnswer() },
                onTogglePause = { controller.togglePause() },
                onCopyAnswer = { controller.copyLastAnswer() },
                onHide = { controller.setBubbleVisible(false) }
            )
        }

        regionCapture?.let { capture ->
            RegionPickerWindow(
                snapshot = capture.image,
                monitorBounds = capture.bounds,
                onRegionSelected = { cropped, screenRect ->
                    regionCapture = null
                    controller.setRegionPickerOpen(false)
                    uiScope.launch {
                        controller.processImage(
                            image = cropped,
                            captureBounds = screenRect,
                            forceVision = false,
                            fromAutoScan = false,
                            bypassCache = true
                        )
                    }
                },
                onCancel = {
                    regionCapture = null
                    controller.setRegionPickerOpen(false)
                }
            )
        }
    }
}

private fun createAppIconPainter() = BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB).apply {
    val g = createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    g.color = Color(0x0F, 0x76, 0x6E)
    g.fillRoundRect(4, 4, 56, 56, 16, 16)
    g.color = Color.WHITE
    g.stroke = BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    // Simple lens + spark mark
    g.drawOval(16, 16, 32, 32)
    g.fillOval(28, 28, 8, 8)
    g.dispose()
}.toPainter()
