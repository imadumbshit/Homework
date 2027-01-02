package com.screenlens.ai.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.screenlens.ai.domain.model.AnswerMode
import com.screenlens.ai.ui.components.AccessibilityGuideDialog
import com.screenlens.ai.ui.components.BadgePill
import com.screenlens.ai.ui.components.PermissionStatusRow
import com.screenlens.ai.ui.components.SectionCard
import com.screenlens.ai.ui.components.StatTile
import com.screenlens.ai.ui.viewmodel.MainUiState
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
    uiState: MainUiState,
    hasOverlayPermission: Boolean,
    hasNotificationPermission: Boolean,
    hasAccessibilityPermission: Boolean,
    onRequestOverlay: () -> Unit,
    onRequestNotification: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onStartService: () -> Unit,
    onStopService: () -> Unit,
    onTogglePause: () -> Unit,
    onRescanNow: () -> Unit,
    onPreferOcrChanged: (Boolean) -> Unit,
    onAutoVisionChanged: (Boolean) -> Unit,
    onForceVisionChanged: (Boolean) -> Unit,
    onAnswerModeChanged: (AnswerMode) -> Unit,
    onAutoScanChanged: (Boolean) -> Unit,
    onAutoScanIntervalChanged: (Int) -> Unit,
    onFullAutomationChanged: (Boolean) -> Unit,
    onFastModeChanged: (Boolean) -> Unit,
    onResetUsage: () -> Unit,
    onOpenModelsTab: () -> Unit
) {
    val live = uiState.liveService
    val settings = uiState.settings
    val usage = uiState.usage
    val readyModelsWithKey = settings.models.count { it.enabled && it.apiKey.isNotBlank() }
    val accessibilityReady = hasAccessibilityPermission || live.isAccessibilityConnected
    var showAccessibilityGuide by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // ---------- Hero Service Card ----------
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = when {
                        live.isRunning && settings.fullAutomationEnabled && !live.isPaused ->
                            MaterialTheme.colorScheme.secondaryContainer
                        live.isRunning -> MaterialTheme.colorScheme.primaryContainer
                        else -> MaterialTheme.colorScheme.surface
                    }
                ),
                border = BorderStroke(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    live.isRunning && live.isPaused -> "Đang tạm dừng"
                                    live.isRunning && settings.fullAutomationEnabled -> "Full Automation đang chạy"
                                    live.isRunning -> "Trợ lý nổi đang chạy"
                                    else -> "Trợ lý nổi đang tắt"
                                },
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = live.lastStatusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            BadgePill(
                                text = if (settings.preferOcrFirst && !settings.forceVisionAlways) {
                                    "OCR-First"
                                } else {
                                    "Vision"
                                },
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                contentColor = MaterialTheme.colorScheme.onSurface
                            )
                            if (settings.fastModeEnabled) {
                                BadgePill(
                                    text = "Fast Mode",
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    }

                    if (live.lastOcrMs > 0 || live.lastAiMs > 0) {
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Default.Bolt,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = "Tốc độ gần nhất: OCR ${live.lastOcrMs}ms · AI ${live.lastAiMs}ms",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                live.lastParsedAnswer?.let { parsed ->
                                    BadgePill(
                                        text = parsed.displayChipLabel,
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    if (!live.isRunning) {
                        Button(
                            onClick = onStartService,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Bật bong bóng nổi (MediaProjection)", fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onRescanNow,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(
                                    Icons.Default.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Quét lại")
                            }
                            OutlinedButton(
                                onClick = onTogglePause,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(
                                    if (live.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(if (live.isPaused) "Tiếp tục" else "Tạm dừng")
                            }
                            OutlinedButton(
                                onClick = onStopService,
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                                ),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(
                                    Icons.Default.Stop,
                                    contentDescription = "Tắt",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    if (readyModelsWithKey == 0) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Chưa có API Key nào được nhập.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary,
                                fontWeight = FontWeight.Medium
                            )
                            TextButton(onClick = onOpenModelsTab) {
                                Text("Nhập ngay")
                            }
                        }
                    }
                }
            }
        }

        // ---------- Full Automation Quick Control ----------
        item {
            SectionCard(
                containerColor = if (settings.fullAutomationEnabled) {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.surface
                }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Full Automation (Tự động toàn bộ)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Tự phát hiện câu mới → Giải AI → Chạm chọn ABCD / Đúng-Sai.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = settings.fullAutomationEnabled,
                        onCheckedChange = { enabled ->
                            onFullAutomationChanged(enabled)
                            if (enabled && !accessibilityReady) {
                                showAccessibilityGuide = true
                            }
                        }
                    )
                }

                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    BadgePill(
                        text = "ABCD ✓",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    BadgePill(
                        text = "Đúng / Sai ✓",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    BadgePill(
                        text = "Tự luận · Bản sau (v1.2)",
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (settings.fullAutomationEnabled && !accessibilityReady) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Cần bật Trợ năng để tự chạm đáp án.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                        TextButton(onClick = { showAccessibilityGuide = true }) {
                            Text("Bật ngay")
                        }
                    }
                }
            }
        }

        // ---------- Permissions Checklist ----------
        item {
            SectionCard {
                Text(
                    text = "Quyền hệ thống & Trợ năng",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(6.dp))
                PermissionStatusRow(
                    title = "Hiển thị trên ứng dụng khác",
                    subtitle = "SYSTEM_ALERT_WINDOW cho bong bóng nổi",
                    granted = hasOverlayPermission,
                    buttonLabel = "Cấp quyền",
                    onGrantClick = onRequestOverlay
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                PermissionStatusRow(
                    title = "Chụp màn hình (MediaProjection)",
                    subtitle = "Xin quyền mỗi phiên qua Foreground Service",
                    granted = live.hasMediaProjection,
                    buttonLabel = "Khởi động",
                    onGrantClick = onStartService
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                PermissionStatusRow(
                    title = "Trợ năng điền đáp án (Accessibility)",
                    subtitle = "Dùng để chọn ABCD / Đúng-Sai & Full Automation",
                    granted = accessibilityReady,
                    buttonLabel = "Hướng dẫn",
                    onGrantClick = { showAccessibilityGuide = true }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                PermissionStatusRow(
                    title = "Thông báo điều khiển",
                    subtitle = "POST_NOTIFICATIONS (Tạm dừng / Quét / Tắt)",
                    granted = hasNotificationPermission,
                    buttonLabel = "Cho phép",
                    onGrantClick = onRequestNotification
                )
            }
        }

        // ---------- Usage & Token Savings ----------
        item {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Tiết kiệm & Quota hôm nay",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    TextButton(onClick = onResetUsage) {
                        Text("Đặt lại")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatTile(
                        label = "OCR + Text",
                        value = usage.ocrTextCalls.toString(),
                        hint = "Siêu rẻ / 0 ảnh",
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                        valueColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    StatTile(
                        label = "Vision",
                        value = usage.visionCalls.toString(),
                        hint = "Chỉ khi cần",
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                        valueColor = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.weight(1f)
                    )
                    StatTile(
                        label = "Chặn trùng",
                        value = usage.blockedDuplicateCalls.toString(),
                        hint = "LRU 0 token",
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                        valueColor = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Ước tính quota (${usage.totalApiCalls}/${usage.dailyTotalQuotaEstimate})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${usage.estimatedQuotaPercent}% · Fallback: ${usage.fallbackTriggers}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { usage.estimatedQuotaPercent / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(99.dp)),
                    strokeCap = StrokeCap.Round
                )
            }
        }

        // ---------- Smart OCR-First & Speed Controls ----------
        item {
            SectionCard {
                Text(
                    text = "Cơ chế OCR-First & Tăng tốc",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))

                ToggleSettingRow(
                    title = "Chế độ Tăng tốc (Fast Mode)",
                    subtitle = "Chụp nhanh 65ms, giữ kết nối HTTP/2, rút gọn token phản hồi",
                    checked = settings.fastModeEnabled,
                    onCheckedChange = onFastModeChanged
                )
                ToggleSettingRow(
                    title = "Ưu tiên OCR trước",
                    subtitle = "Đọc chữ offline bằng ML Kit (0 token), chỉ gửi text thuần",
                    checked = settings.preferOcrFirst,
                    onCheckedChange = onPreferOcrChanged
                )
                ToggleSettingRow(
                    title = "Tự động chuyển sang Vision khi OCR yếu",
                    subtitle = "Dành cho đồ thị, hình vẽ, công thức toán dạng ảnh",
                    checked = settings.autoVisionOnWeakOcr,
                    onCheckedChange = onAutoVisionChanged
                )
                ToggleSettingRow(
                    title = "Ép gửi ảnh (Vision luôn bật)",
                    subtitle = "Chạy song song OCR + nén JPEG để gửi ảnh nhanh nhất",
                    checked = settings.forceVisionAlways,
                    onCheckedChange = onForceVisionChanged
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                Text(
                    text = "Chế độ trả lời",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AnswerMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.answerMode == mode,
                            onClick = { onAnswerModeChanged(mode) },
                            label = { Text(mode.label) }
                        )
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                ToggleSettingRow(
                    title = "Auto-scan thông minh (${settings.autoScanIntervalSeconds}s)",
                    subtitle = "So sánh thumbnail 32×32 không cấp phát RAM trước khi chạy OCR",
                    checked = settings.autoScanEnabled || settings.fullAutomationEnabled,
                    onCheckedChange = onAutoScanChanged
                )
                if (settings.autoScanEnabled || settings.fullAutomationEnabled) {
                    Slider(
                        value = settings.autoScanIntervalSeconds.toFloat(),
                        onValueChange = { onAutoScanIntervalChanged(it.roundToInt()) },
                        valueRange = 2f..15f,
                        steps = 12
                    )
                }
            }
        }
    }

    if (showAccessibilityGuide) {
        AccessibilityGuideDialog(
            onOpenSettings = onOpenAccessibilitySettings,
            onDismiss = { showAccessibilityGuide = false }
        )
    }
}

@Composable
private fun ToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
