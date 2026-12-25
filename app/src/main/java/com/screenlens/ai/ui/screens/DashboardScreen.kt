package com.screenlens.ai.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.screenlens.ai.domain.model.AnswerMode
import com.screenlens.ai.ui.components.BadgePill
import com.screenlens.ai.ui.components.PermissionStatusRow
import com.screenlens.ai.ui.components.StatTile
import com.screenlens.ai.ui.viewmodel.MainUiState
import kotlin.math.roundToInt

@Composable
fun DashboardScreen(
    uiState: MainUiState,
    hasOverlayPermission: Boolean,
    hasNotificationPermission: Boolean,
    onRequestOverlay: () -> Unit,
    onRequestNotification: () -> Unit,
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
    onResetUsage: () -> Unit,
    onOpenModelsTab: () -> Unit
) {
    val live = uiState.liveService
    val settings = uiState.settings
    val usage = uiState.usage
    val readyModelsWithKey = settings.models.count { it.enabled && it.apiKey.isNotBlank() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // ---------- Hero Service Card ----------
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (live.isRunning) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surface
                    }
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    live.isRunning && live.isPaused -> "Đang tạm dừng"
                                    live.isRunning -> "Trợ lý nổi đang chạy"
                                    else -> "Trợ lý nổi đang tắt"
                                },
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = live.lastStatusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        BadgePill(
                            text = if (settings.preferOcrFirst && !settings.forceVisionAlways) {
                                "OCR-First"
                            } else {
                                "Vision"
                            },
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    if (!live.isRunning) {
                        Button(
                            onClick = onStartService,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Bật bong bóng nổi (MediaProjection)")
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

        // ---------- Permissions Checklist ----------
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Quyền hệ thống bắt buộc",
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
                        title = "Thông báo điều khiển",
                        subtitle = "POST_NOTIFICATIONS (Tạm dừng / Quét / Tắt)",
                        granted = hasNotificationPermission,
                        buttonLabel = "Cho phép",
                        onGrantClick = onRequestNotification
                    )
                }
            }
        }

        // ---------- Usage & Token Savings ----------
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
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
                            label = "Đã chặn trùng",
                            value = usage.blockedDuplicateCalls.toString(),
                            hint = "0 token gọi AI",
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
        }

        // ---------- Smart OCR-First Controls ----------
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Cơ chế OCR-First & Tự động quét",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(8.dp))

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
                        subtitle = "Bỏ qua luồng text thuần khi bạn muốn AI xem trực tiếp ảnh",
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
                        title = "Auto-scan an toàn (${settings.autoScanIntervalSeconds}s)",
                        subtitle = "So sánh thumbnail diff trước khi chạy OCR để tiết kiệm pin",
                        checked = settings.autoScanEnabled,
                        onCheckedChange = onAutoScanChanged
                    )
                    if (settings.autoScanEnabled) {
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
