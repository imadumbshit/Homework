package com.screenlens.desktop.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BubbleChart
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ScreenshotMonitor
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.screenlens.ai.domain.model.AnswerMode
import com.screenlens.ai.domain.model.AppSettings
import com.screenlens.ai.domain.model.DailyUsageStats
import com.screenlens.desktop.data.DesktopPreferences
import com.screenlens.desktop.service.DesktopLiveState
import com.screenlens.desktop.ui.components.BadgePill
import com.screenlens.desktop.ui.components.buildSimpleBoldMarkdown
import com.screenlens.desktop.ui.components.executionPathColors
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
    liveState: DesktopLiveState,
    settings: AppSettings,
    desktopPrefs: DesktopPreferences,
    usage: DailyUsageStats,
    onScanScreen: () -> Unit,
    onOpenRegionPicker: () -> Unit,
    onScanClipboard: () -> Unit,
    onPickImageFile: () -> Unit,
    onRetryVision: () -> Unit,
    onCopyAnswer: () -> Unit,
    onToggleBubble: () -> Unit,
    onTogglePause: () -> Unit,
    onResetUsage: () -> Unit,
    onRefreshEnv: () -> Unit,
    onOpenModelsTab: () -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onUpdateDesktopPrefs: ((DesktopPreferences) -> DesktopPreferences) -> Unit
) {
    val activeKeyCount = settings.models.count { it.enabled && it.apiKey.isNotBlank() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header + primary desktop actions
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(18.dp),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            if (liveState.isScanning) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.5.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Column {
                            Text(
                                text = "ScreenLens AI · PC Desktop",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = liveState.lastStatusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = onToggleBubble) {
                            Icon(
                                imageVector = Icons.Default.BubbleChart,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (liveState.isBubbleVisible) "Ẩn bong bóng" else "Bật bong bóng")
                        }
                        OutlinedButton(onClick = onTogglePause) {
                            Icon(
                                imageVector = if (liveState.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (liveState.isPaused) "Tiếp tục" else "Tạm dừng")
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        enabled = !liveState.isScanning,
                        onClick = onScanScreen
                    ) {
                        Icon(Icons.Default.ScreenshotMonitor, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Quét màn hình (Ctrl+Shift+S)")
                    }
                    FilledTonalButton(
                        enabled = !liveState.isScanning,
                        onClick = onOpenRegionPicker
                    ) {
                        Icon(Icons.Default.Crop, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Chụp vùng (Ctrl+Shift+X)")
                    }
                    OutlinedButton(
                        enabled = !liveState.isScanning,
                        onClick = onScanClipboard
                    ) {
                        Icon(Icons.Default.ContentPaste, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Dán ảnh Clipboard")
                    }
                    OutlinedButton(
                        enabled = !liveState.isScanning,
                        onClick = onPickImageFile
                    ) {
                        Icon(Icons.Default.FolderOpen, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Mở file ảnh")
                    }
                }

                if (activeKeyCount == 0) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Chưa có API Key nào được cấu hình cho các model đang bật.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onOpenModelsTab) {
                                Text("Mở tab Models")
                            }
                        }
                    }
                }
            }
        }

        // 2-column responsive main content for PC screens
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.Top
        ) {
            // Left column: Last Answer + Quota
            Column(
                modifier = Modifier.weight(1.15f),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                ResultPreviewCard(
                    liveState = liveState,
                    onCopyAnswer = onCopyAnswer,
                    onRetryVision = onRetryVision
                )

                QuotaSummaryCard(
                    usage = usage,
                    onResetUsage = onResetUsage
                )
            }

            // Right column: Environment + Quick Switches
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                EnvironmentCard(
                    liveState = liveState,
                    desktopPrefs = desktopPrefs,
                    onRefreshEnv = onRefreshEnv,
                    onSelectMonitor = { index ->
                        onUpdateDesktopPrefs { it.copy(selectedScreenIndex = index) }
                    }
                )

                QuickSettingsCard(
                    settings = settings,
                    onUpdateSettings = onUpdateSettings
                )
            }
        }
    }
}

@Composable
private fun ResultPreviewCard(
    liveState: DesktopLiveState,
    onCopyAnswer: () -> Unit,
    onRetryVision: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        border = if (liveState.lastAnswer != null) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
        } else {
            null
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Kết quả gần nhất",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (liveState.canRetryWithVision) {
                        OutlinedButton(
                            enabled = !liveState.isScanning,
                            onClick = onRetryVision
                        ) {
                            Icon(Icons.Default.Image, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Gửi ảnh (Vision)")
                        }
                    }
                    if (!liveState.lastAnswer.isNullOrBlank()) {
                        FilledTonalButton(onClick = onCopyAnswer) {
                            Icon(Icons.Default.ContentCopy, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Sao chép")
                        }
                    }
                }
            }

            if (liveState.lastPath != null) {
                val (bg, fg) = executionPathColors(liveState.lastPath)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BadgePill(liveState.lastPath.badgeLabel, bg, fg)
                    liveState.lastModelLabel?.let {
                        BadgePill(
                            text = it,
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (liveState.lastLatencyMs > 0L) {
                        Text(
                            text = "${liveState.lastLatencyMs}ms",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (liveState.lastFallbackTriggered) {
                        BadgePill(
                            text = "Fallback",
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }

            if (!liveState.lastAnswer.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = buildSimpleBoldMarkdown(liveState.lastAnswer),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else if (liveState.lastError.isNullOrBlank()) {
                Text(
                    text = "Nhấn \"Quét màn hình\", \"Chụp vùng\" hoặc bật bong bóng nổi để bắt đầu giải đáp câu hỏi trên PC.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (!liveState.lastError.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = liveState.lastError,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (liveState.lastOcrPreview.isNotBlank()) {
                Text(
                    text = "OCR trích xuất: ${liveState.lastOcrPreview}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun QuotaSummaryCard(
    usage: DailyUsageStats,
    onResetUsage: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Quota hôm nay",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${usage.totalApiCalls} / ${usage.dailyTotalQuotaEstimate} lượt API (${usage.estimatedQuotaPercent}%)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onResetUsage) { Text("Đặt lại") }
            }

            LinearProgressIndicator(
                progress = { usage.estimatedQuotaPercent / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(99.dp))
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StatBox("OCR + Text", usage.ocrTextCalls.toString(), Modifier.weight(1f))
                StatBox("Vision", usage.visionCalls.toString(), Modifier.weight(1f))
                StatBox("Chặn trùng", usage.blockedDuplicateCalls.toString(), Modifier.weight(1f))
                StatBox("Fallback", usage.fallbackTriggers.toString(), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun StatBox(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EnvironmentCard(
    liveState: DesktopLiveState,
    desktopPrefs: DesktopPreferences,
    onRefreshEnv: () -> Unit,
    onSelectMonitor: (Int) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Môi trường PC",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                IconButton(onClick = onRefreshEnv) {
                    Icon(Icons.Default.Refresh, contentDescription = "Kiểm tra lại")
                }
            }

            // Tesseract OCR status
            StatusLine(
                ok = liveState.ocrEngineStatus.available,
                title = if (liveState.ocrEngineStatus.available) {
                    "OCR cục bộ (Tesseract) sẵn sàng"
                } else {
                    "Chưa có Tesseract OCR (đang dùng Vision)"
                },
                detail = liveState.ocrEngineStatus.statusNote
            )

            // Global hotkey status
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Keyboard,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = if (liveState.hotkeyStatus.active) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                Text(
                    text = liveState.hotkeyStatus.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (liveState.monitors.isNotEmpty()) {
                HorizontalDivider()
                Text(
                    text = "Màn hình chụp mặc định",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    liveState.monitors.forEach { monitor ->
                        FilterChip(
                            selected = desktopPrefs.selectedScreenIndex == monitor.index,
                            onClick = { onSelectMonitor(monitor.index) },
                            label = { Text(monitor.label) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusLine(ok: Boolean, title: String, detail: String) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .padding(top = 5.dp)
                .size(10.dp)
                .clip(CircleShape)
                .background(if (ok) Color(0xFF16A34A) else Color(0xFFD97706))
        )
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickSettingsCard(
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Điều khiển nhanh OCR-First",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            SwitchRow(
                label = "Ưu tiên OCR cục bộ trước (0 token)",
                checked = settings.preferOcrFirst,
                onCheckedChange = { v -> onUpdateSettings { it.copy(preferOcrFirst = v) } }
            )
            SwitchRow(
                label = "Tự gửi ảnh (Vision) khi OCR yếu",
                checked = settings.autoVisionOnWeakOcr,
                onCheckedChange = { v -> onUpdateSettings { it.copy(autoVisionOnWeakOcr = v) } }
            )
            SwitchRow(
                label = "Luôn gửi ảnh (bỏ qua OCR)",
                checked = settings.forceVisionAlways,
                onCheckedChange = { v -> onUpdateSettings { it.copy(forceVisionAlways = v) } }
            )
            SwitchRow(
                label = "Auto-scan định kỳ (kiểm tra diff 32×32)",
                checked = settings.autoScanEnabled,
                onCheckedChange = { v -> onUpdateSettings { it.copy(autoScanEnabled = v) } }
            )

            if (settings.autoScanEnabled) {
                Column {
                    Text(
                        text = "Chu kỳ Auto-scan: ${settings.autoScanIntervalSeconds} giây",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = settings.autoScanIntervalSeconds.toFloat(),
                        onValueChange = { v ->
                            onUpdateSettings { it.copy(autoScanIntervalSeconds = v.roundToInt()) }
                        },
                        valueRange = 2f..20f,
                        steps = 17
                    )
                }
            }

            HorizontalDivider()
            Text(
                text = "Chế độ trả lời",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AnswerMode.entries.forEach { mode ->
                    FilterChip(
                        selected = settings.answerMode == mode,
                        onClick = { onUpdateSettings { it.copy(answerMode = mode) } },
                        label = { Text(mode.label) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
