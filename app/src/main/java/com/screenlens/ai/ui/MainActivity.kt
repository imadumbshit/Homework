package com.screenlens.ai.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.screenlens.ai.domain.AppCapabilities
import com.screenlens.ai.service.ScreenAssistantService
import com.screenlens.ai.service.autofill.AnswerFillAccessibilityService
import com.screenlens.ai.ui.components.BadgePill
import com.screenlens.ai.ui.screens.DashboardScreen
import com.screenlens.ai.ui.screens.HistoryScreen
import com.screenlens.ai.ui.screens.ModelsScreen
import com.screenlens.ai.ui.theme.ScreenLensTheme
import com.screenlens.ai.ui.viewmodel.MainViewModel

private enum class AppTab(val label: String, val icon: ImageVector) {
    DASHBOARD("Tổng quan", Icons.Default.Dashboard),
    MODELS("Cài đặt", Icons.Default.Tune),
    HISTORY("Lịch sử", Icons.Default.History)
}

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    private var hasOverlayPermission by mutableStateOf(false)
    private var hasNotificationPermission by mutableStateOf(true)
    private var hasAccessibilityPermission by mutableStateOf(false)
    private var selectedTab by mutableIntStateOf(0)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted
    }

    private val mediaProjectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val startIntent = ScreenAssistantService.createStartIntent(
                context = this,
                resultCode = result.resultCode,
                data = result.data!!
            )
            ContextCompat.startForegroundService(this, startIntent)
            Toast.makeText(
                this,
                "Bong bóng ScreenLens AI đã bật! Chạm để quét.",
                Toast.LENGTH_SHORT
            ).show()
        } else {
            Toast.makeText(
                this,
                "Cần cấp quyền chụp màn hình (MediaProjection) để hoạt động.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        refreshPermissionStates()

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            ScreenLensTheme(themePreference = uiState.settings.themePreference) {
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "ScreenLens AI",
                                        fontWeight = FontWeight.Bold
                                    )
                                    BadgePill(
                                        text = "v${AppCapabilities.versionName}",
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        )
                    },
                    bottomBar = {
                        NavigationBar {
                            AppTab.entries.forEachIndexed { index, tab ->
                                NavigationBarItem(
                                    selected = selectedTab == index,
                                    onClick = { selectedTab = index },
                                    icon = { Icon(tab.icon, contentDescription = tab.label) },
                                    label = { Text(tab.label) }
                                )
                            }
                        }
                    }
                ) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                        when (AppTab.entries[selectedTab]) {
                            AppTab.DASHBOARD -> DashboardScreen(
                                uiState = uiState,
                                hasOverlayPermission = hasOverlayPermission,
                                hasNotificationPermission = hasNotificationPermission,
                                hasAccessibilityPermission = hasAccessibilityPermission,
                                onRequestOverlay = ::openOverlayPermissionSettings,
                                onRequestNotification = ::requestNotificationPermission,
                                onOpenAccessibilitySettings = ::openAccessibilitySettings,
                                onStartService = ::requestStartAssistantService,
                                onStopService = { sendServiceAction(ScreenAssistantService.ACTION_STOP) },
                                onTogglePause = { sendServiceAction(ScreenAssistantService.ACTION_TOGGLE_PAUSE) },
                                onRescanNow = { sendServiceAction(ScreenAssistantService.ACTION_RESCAN) },
                                onPreferOcrChanged = viewModel::setPreferOcrFirst,
                                onAutoVisionChanged = viewModel::setAutoVisionOnWeakOcr,
                                onForceVisionChanged = viewModel::setForceVisionAlways,
                                onAnswerModeChanged = viewModel::setAnswerMode,
                                onAutoScanChanged = viewModel::setAutoScanEnabled,
                                onAutoScanIntervalChanged = viewModel::setAutoScanInterval,
                                onFullAutomationChanged = viewModel::setFullAutomationEnabled,
                                onFastModeChanged = viewModel::setFastModeEnabled,
                                onResetUsage = viewModel::resetTodayUsage,
                                onOpenModelsTab = { selectedTab = AppTab.MODELS.ordinal }
                            )

                            AppTab.MODELS -> ModelsScreen(
                                uiState = uiState,
                                hasAccessibilityPermission = hasAccessibilityPermission,
                                onOpenAccessibilitySettings = ::openAccessibilitySettings,
                                onSaveModel = viewModel::saveModel,
                                onAddFromTemplate = viewModel::addModelFromTemplate,
                                onDeleteModel = viewModel::deleteModel,
                                onMoveModel = viewModel::moveModel,
                                onToggleModelEnabled = viewModel::toggleModelEnabled,
                                onAutoFillModeChanged = viewModel::setAutoFillMode,
                                onFullAutomationChanged = viewModel::setFullAutomationEnabled,
                                onFullAutomationAutoNextChanged = viewModel::setFullAutomationAutoNext,
                                onFullAutomationDelayChanged = viewModel::setFullAutomationDelayMs,
                                onAutoFillMinConfidenceChanged = viewModel::setAutoFillMinConfidence,
                                onFastModeChanged = viewModel::setFastModeEnabled,
                                onOcrLanguageChanged = viewModel::setOcrLanguage,
                                onMinOcrCharsChanged = viewModel::setMinOcrChars,
                                onDuplicateSimilarityChanged = viewModel::setDuplicateSimilarity,
                                onJpegQualityChanged = viewModel::setJpegQuality,
                                onVisionMaxDimChanged = viewModel::setVisionMaxDimension,
                                onThemeChanged = viewModel::setThemePreference
                            )

                            AppTab.HISTORY -> HistoryScreen(
                                history = uiState.history,
                                onClearHistory = viewModel::clearHistory
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionStates()
    }

    private fun refreshPermissionStates() {
        hasOverlayPermission = Settings.canDrawOverlays(this)
        hasAccessibilityPermission = AnswerFillAccessibilityService.isEnabledInSettings(this)
        hasNotificationPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun openOverlayPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        startActivity(intent)
    }

    private fun openAccessibilitySettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }.onFailure {
            Toast.makeText(
                this,
                "Hãy mở Cài đặt → Trợ năng → ScreenLens AI · Điền đáp án",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun requestStartAssistantService() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(
                this,
                "Hãy cấp quyền 'Hiển thị trên ứng dụng khác' trước.",
                Toast.LENGTH_SHORT
            ).show()
            openOverlayPermissionSettings()
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
            requestNotificationPermission()
        }

        val projectionManager =
            getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjectionLauncher.launch(projectionManager.createScreenCaptureIntent())
    }

    private fun sendServiceAction(action: String) {
        val intent = ScreenAssistantService.createActionIntent(this, action)
        startService(intent)
    }
}
