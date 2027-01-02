package com.screenlens.ai.ui.screens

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.screenlens.ai.domain.AppCapabilities
import com.screenlens.ai.domain.model.AiProviderType
import com.screenlens.ai.domain.model.AutoFillMode
import com.screenlens.ai.domain.model.DefaultModelPresets
import com.screenlens.ai.domain.model.ModelConfig
import com.screenlens.ai.domain.model.OcrLanguage
import com.screenlens.ai.domain.model.ThemePreference
import com.screenlens.ai.ui.components.AccessibilityGuideDialog
import com.screenlens.ai.ui.components.BadgePill
import com.screenlens.ai.ui.components.ModelEditorDialog
import com.screenlens.ai.ui.components.SectionCard
import com.screenlens.ai.ui.viewmodel.MainUiState
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelsScreen(
    uiState: MainUiState,
    hasAccessibilityPermission: Boolean,
    onOpenAccessibilitySettings: () -> Unit,
    onSaveModel: (ModelConfig) -> Unit,
    onAddFromTemplate: (ModelConfig) -> Unit,
    onDeleteModel: (String) -> Unit,
    onMoveModel: (String, Int) -> Unit,
    onToggleModelEnabled: (String, Boolean) -> Unit,
    onAutoFillModeChanged: (AutoFillMode) -> Unit,
    onFullAutomationChanged: (Boolean) -> Unit,
    onFullAutomationAutoNextChanged: (Boolean) -> Unit,
    onFullAutomationDelayChanged: (Int) -> Unit,
    onAutoFillMinConfidenceChanged: (Float) -> Unit,
    onFastModeChanged: (Boolean) -> Unit,
    onOcrLanguageChanged: (OcrLanguage) -> Unit,
    onMinOcrCharsChanged: (Int) -> Unit,
    onDuplicateSimilarityChanged: (Double) -> Unit,
    onJpegQualityChanged: (Int) -> Unit,
    onVisionMaxDimChanged: (Int) -> Unit,
    onThemeChanged: (ThemePreference) -> Unit
) {
    val settings = uiState.settings
    val accessibilityReady = hasAccessibilityPermission || uiState.liveService.isAccessibilityConnected
    var showDialog by remember { mutableStateOf(false) }
    var editingModel by remember { mutableStateOf<ModelConfig?>(null) }
    var showAccessibilityGuide by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ---------- Auto-Fill & Full Automation Settings ----------
        item {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Điền đáp án & Full Automation",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    BadgePill(
                        text = "Trắc nghiệm ABCD ✓",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    BadgePill(
                        text = "Đúng / Sai ✓",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    BadgePill(
                        text = "Tự luận · Sắp có ở v1.2",
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Full Automation (Làm tự động toàn bộ)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Tự quét khi đổi câu → Giải AI → Tự chạm chọn đáp án ABCD / Đúng-Sai. Chạm bong bóng để tạm dừng tức thì.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(10.dp))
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

                if (settings.fullAutomationEnabled) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Tự bấm nút \"Tiếp theo / Next\"",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Sau khi chọn xong đáp án, tự tìm nút chuyển câu kế tiếp",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Switch(
                            checked = settings.fullAutomationAutoNext,
                            onCheckedChange = onFullAutomationAutoNextChanged
                        )
                    }
                }

                if (!accessibilityReady) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { showAccessibilityGuide = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Bật quyền Trợ năng (Accessibility) để điền đáp án")
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

                Text(
                    text = "Chế độ điền khi không dùng Full Automation",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AutoFillMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.autoFillMode == mode,
                            onClick = { onAutoFillModeChanged(mode) },
                            label = { Text(mode.label) }
                        )
                    }
                }
                Text(
                    text = settings.autoFillMode.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Độ trễ trước khi tự chạm: ${settings.fullAutomationDelayMs}ms",
                    style = MaterialTheme.typography.bodyMedium
                )
                Slider(
                    value = settings.fullAutomationDelayMs.toFloat(),
                    onValueChange = { onFullAutomationDelayChanged((it / 50f).roundToInt() * 50) },
                    valueRange = 250f..2000f
                )

                Text(
                    text = "Ngưỡng tin cậy tự chọn: ${(settings.autoFillMinConfidence * 100).roundToInt()}%",
                    style = MaterialTheme.typography.bodyMedium
                )
                Slider(
                    value = settings.autoFillMinConfidence,
                    onValueChange = { onAutoFillMinConfidenceChanged(it) },
                    valueRange = 0.60f..0.95f
                )
            }
        }

        // ---------- Priority Models Header ----------
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Chuỗi model ưu tiên (Fallback)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Gặp 429 / Timeout sẽ tự nhảy xuống model tiếp theo.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = {
                        editingModel = null
                        showDialog = true
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Thêm")
                }
            }
        }

        // ---------- Priority Model Cards ----------
        itemsIndexed(settings.models, key = { _, m -> m.id }) { index, model ->
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BadgePill(
                        text = "#${index + 1}",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = model.label,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${model.providerType.name} · ${model.modelId}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Switch(
                        checked = model.enabled,
                        onCheckedChange = { onToggleModelEnabled(model.id, it) }
                    )
                }

                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    BadgePill(
                        text = if (model.isFreeTier) "Free tier" else "Siêu rẻ",
                        containerColor = if (model.isFreeTier) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                    BadgePill(
                        text = if (model.supportsVision) "Vision + Text" else "Text-only",
                        containerColor = if (model.supportsVision) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                    BadgePill(
                        text = if (model.apiKey.isNotBlank()) "Đã có API Key" else "Thiếu API Key",
                        containerColor = if (model.apiKey.isNotBlank()) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.tertiaryContainer
                        },
                        contentColor = if (model.apiKey.isNotBlank()) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        }
                    )
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = model.costHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Row {
                        IconButton(
                            onClick = { onMoveModel(model.id, -1) },
                            enabled = index > 0
                        ) {
                            Icon(Icons.Default.ArrowUpward, contentDescription = "Lên", modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = { onMoveModel(model.id, 1) },
                            enabled = index < settings.models.lastIndex
                        ) {
                            Icon(Icons.Default.ArrowDownward, contentDescription = "Xuống", modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = {
                                editingModel = model
                                showDialog = true
                            }
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = "Sửa", modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { onDeleteModel(model.id) }) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "Xóa",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // ---------- Preset Quick-Add ----------
        item {
            SectionCard {
                Text(
                    text = "Thêm nhanh preset miễn phí / dự phòng",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Hữu ích khi gắn key thứ 2 cho Gemini, OpenRouter hoặc Groq.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    DefaultModelPresets.quickTemplates().forEach { tpl ->
                        AssistChip(
                            onClick = { onAddFromTemplate(tpl) },
                            label = {
                                val tag = if (tpl.providerType == AiProviderType.GEMINI) "G" else "O"
                                Text("[$tag] ${tpl.label}")
                            }
                        )
                    }
                }
            }
        }

        // ---------- OCR, Speed & Appearance Tuning ----------
        item {
            SectionCard {
                Text(
                    text = "Tốc độ, Ngưỡng OCR & Giao diện",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Fast Mode (Tối ưu độ trễ)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Rút gọn prompt & thời gian ẩn overlay để tăng tốc giải bài",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.fastModeEnabled,
                        onCheckedChange = onFastModeChanged
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

                Text("Ngôn ngữ ML Kit OCR", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    OcrLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = settings.ocrLanguage == lang,
                            onClick = { onOcrLanguageChanged(lang) },
                            label = { Text(lang.shortCode) }
                        )
                    }
                }
                Text(
                    text = settings.ocrLanguage.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

                Text(
                    "Ngưỡng ký tự OCR tối thiểu: ${settings.minOcrCharsThreshold} ký tự",
                    style = MaterialTheme.typography.bodyMedium
                )
                Slider(
                    value = settings.minOcrCharsThreshold.toFloat(),
                    onValueChange = { onMinOcrCharsChanged(it.roundToInt()) },
                    valueRange = 5f..120f
                )

                Text(
                    "Chặn trùng lặp văn bản: ${(settings.duplicateSimilarityThreshold * 100).roundToInt()}%",
                    style = MaterialTheme.typography.bodyMedium
                )
                Slider(
                    value = settings.duplicateSimilarityThreshold.toFloat(),
                    onValueChange = { onDuplicateSimilarityChanged(it.toDouble()) },
                    valueRange = 0.70f..0.98f
                )

                Text(
                    "Chất lượng JPEG Vision: ${settings.jpegQuality}%",
                    style = MaterialTheme.typography.bodyMedium
                )
                Slider(
                    value = settings.jpegQuality.toFloat(),
                    onValueChange = { onJpegQualityChanged(it.roundToInt()) },
                    valueRange = 65f..75f,
                    steps = 9
                )

                Text(
                    "Cạnh dài tối đa Vision: ${settings.visionMaxDimensionPx}px",
                    style = MaterialTheme.typography.bodyMedium
                )
                Slider(
                    value = settings.visionMaxDimensionPx.toFloat(),
                    onValueChange = { onVisionMaxDimChanged(it.roundToInt()) },
                    valueRange = 960f..1080f
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

                Text("Giao diện ứng dụng", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemePreference.entries.forEach { pref ->
                        FilterChip(
                            selected = settings.themePreference == pref,
                            onClick = { onThemeChanged(pref) },
                            label = { Text(pref.label) }
                        )
                    }
                }
            }
        }

        // ---------- Version & Upgrade Readiness ----------
        item {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Update,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Phiên bản & Lộ trình cập nhật",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "ScreenLens AI v${AppCapabilities.versionName} (Build ${AppCapabilities.versionCode} · Settings Schema v${AppCapabilities.settingsSchemaVersion})",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Kiến trúc chiến lược điền đáp án đã sẵn sàng cho v1.2 (bổ sung tự động điền câu tự luận mà giữ nguyên toàn bộ cài đặt & API Key).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    if (showDialog) {
        ModelEditorDialog(
            initialModel = editingModel,
            onDismiss = { showDialog = false },
            onSave = { saved ->
                onSaveModel(saved)
                showDialog = false
            }
        )
    }

    if (showAccessibilityGuide) {
        AccessibilityGuideDialog(
            onOpenSettings = onOpenAccessibilitySettings,
            onDismiss = { showAccessibilityGuide = false }
        )
    }
}
