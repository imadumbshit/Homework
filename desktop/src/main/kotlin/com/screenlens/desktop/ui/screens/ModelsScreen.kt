package com.screenlens.desktop.ui.screens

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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import com.screenlens.ai.domain.model.AppSettings
import com.screenlens.ai.domain.model.AutoFillMode
import com.screenlens.ai.domain.model.DefaultModelPresets
import com.screenlens.ai.domain.model.ModelConfig
import com.screenlens.ai.domain.model.OcrLanguage
import com.screenlens.ai.domain.model.ThemePreference
import com.screenlens.desktop.DesktopCapabilities
import com.screenlens.desktop.data.DesktopPreferences
import com.screenlens.desktop.ui.components.BadgePill
import com.screenlens.desktop.ui.components.ModelEditorDialog
import java.util.UUID
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelsScreen(
    settings: AppSettings,
    desktopPrefs: DesktopPreferences,
    configPath: String,
    onSaveModel: (ModelConfig) -> Unit,
    onDeleteModel: (String) -> Unit,
    onMoveModel: (String, Int) -> Unit,
    onToggleModelEnabled: (String, Boolean) -> Unit,
    onSetFullAutomation: (Boolean) -> Unit,
    onSetAutoFillMode: (AutoFillMode) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onUpdateDesktopPrefs: ((DesktopPreferences) -> DesktopPreferences) -> Unit
) {
    var showDialog by remember { mutableStateOf(false) }
    var editingModel by remember { mutableStateOf<ModelConfig?>(null) }
    var tesseractInput by remember(desktopPrefs.tesseractPath) {
        mutableStateOf(desktopPrefs.tesseractPath)
    }
    val cardBorder = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ---------- Auto-Fill & Full Automation Settings ----------
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(18.dp),
                border = cardBorder,
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Điền đáp án & Full Automation (PC)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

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

                    DesktopSwitch(
                        label = "Full Automation (Làm tự động toàn bộ: quét → giải AI → tự click ABCD / Đúng-Sai)",
                        checked = settings.fullAutomationEnabled,
                        onCheckedChange = onSetFullAutomation
                    )

                    if (settings.fullAutomationEnabled) {
                        DesktopSwitch(
                            label = "Tự bấm nút \"Tiếp theo / Next\" sau khi chọn đáp án",
                            checked = settings.fullAutomationAutoNext,
                            onCheckedChange = { v ->
                                onUpdateSettings { it.copy(fullAutomationAutoNext = v) }
                            }
                        )
                    }

                    HorizontalDivider()

                    Text(
                        text = "Chế độ điền khi không bật Full Automation",
                        style = MaterialTheme.typography.labelLarge
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AutoFillMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.autoFillMode == mode,
                                onClick = { onSetAutoFillMode(mode) },
                                label = { Text(mode.label) }
                            )
                        }
                    }
                    Text(
                        text = settings.autoFillMode.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Độ trễ trước khi click: ${settings.fullAutomationDelayMs}ms",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Slider(
                                value = settings.fullAutomationDelayMs.toFloat(),
                                onValueChange = { v ->
                                    val snapped = ((v / 50f).roundToInt() * 50).coerceIn(250, 2000)
                                    onUpdateSettings { it.copy(fullAutomationDelayMs = snapped) }
                                },
                                valueRange = 250f..2000f
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Ngưỡng tin cậy tự chọn: ${(settings.autoFillMinConfidence * 100).roundToInt()}%",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Slider(
                                value = settings.autoFillMinConfidence,
                                onValueChange = { v ->
                                    onUpdateSettings { it.copy(autoFillMinConfidence = v.coerceIn(0.60f, 0.95f)) }
                                },
                                valueRange = 0.60f..0.95f
                            )
                        }
                    }
                }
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
                        text = "Chuỗi model ưu tiên (Fallback Chain)",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Gặp 429 / Timeout / 5xx sẽ tự đưa model vào cooldown và nhảy xuống model tiếp theo.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = {
                        editingModel = null
                        showDialog = true
                    }
                ) {
                    Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Thêm model")
                }
            }
        }

        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DefaultModelPresets.quickTemplates().takeLast(2).forEach { tpl ->
                    AssistChip(
                        onClick = {
                            editingModel = tpl.copy(id = "custom-${UUID.randomUUID()}")
                            showDialog = true
                        },
                        label = { Text("+ ${tpl.label}") }
                    )
                }
            }
        }

        itemsIndexed(settings.models, key = { _, m -> m.id }) { index, model ->
            ModelRowCard(
                rank = index + 1,
                total = settings.models.size,
                model = model,
                cardBorder = cardBorder,
                onEdit = {
                    editingModel = model
                    showDialog = true
                },
                onDelete = { onDeleteModel(model.id) },
                onMoveUp = { onMoveModel(model.id, -1) },
                onMoveDown = { onMoveModel(model.id, 1) },
                onToggleEnabled = { onToggleModelEnabled(model.id, it) }
            )
        }

        // ---------- OCR, Speed & Desktop Options ----------
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(18.dp),
                border = cardBorder,
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Tốc độ, Ngưỡng OCR & Giao diện",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )

                    DesktopSwitch(
                        label = "Fast Mode (rút gọn prompt, chụp nhanh 65ms, cache kết nối HTTP/2)",
                        checked = settings.fastModeEnabled,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(fastModeEnabled = v) } }
                    )

                    HorizontalDivider()

                    Text("Ngôn ngữ OCR cục bộ (Tesseract)", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OcrLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = settings.ocrLanguage == lang,
                                onClick = { onUpdateSettings { it.copy(ocrLanguage = lang) } },
                                label = { Text(lang.shortCode) }
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Tối thiểu ký tự OCR: ${settings.minOcrCharsThreshold}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Slider(
                                value = settings.minOcrCharsThreshold.toFloat(),
                                onValueChange = { v ->
                                    onUpdateSettings { it.copy(minOcrCharsThreshold = v.roundToInt()) }
                                },
                                valueRange = 10f..100f
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Chặn trùng OCR: ${(settings.duplicateSimilarityThreshold * 100).roundToInt()}%",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Slider(
                                value = settings.duplicateSimilarityThreshold.toFloat(),
                                onValueChange = { v ->
                                    onUpdateSettings { it.copy(duplicateSimilarityThreshold = v.toDouble()) }
                                },
                                valueRange = 0.70f..0.98f
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Chất lượng JPEG Vision: ${settings.jpegQuality}%",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Slider(
                                value = settings.jpegQuality.toFloat(),
                                onValueChange = { v ->
                                    onUpdateSettings { it.copy(jpegQuality = v.roundToInt()) }
                                },
                                valueRange = 50f..90f
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Cạnh dài tối đa ảnh Vision: ${settings.visionMaxDimensionPx}px",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Slider(
                                value = settings.visionMaxDimensionPx.toFloat(),
                                onValueChange = { v ->
                                    onUpdateSettings { it.copy(visionMaxDimensionPx = v.roundToInt()) }
                                },
                                valueRange = 640f..1600f
                            )
                        }
                    }

                    HorizontalDivider()

                    Text("Chủ đề giao diện", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemePreference.entries.forEach { pref ->
                            FilterChip(
                                selected = settings.themePreference == pref,
                                onClick = { onUpdateSettings { it.copy(themePreference = pref) } },
                                label = { Text(pref.label) }
                            )
                        }
                    }

                    HorizontalDivider()

                    Text("Tùy chọn PC Desktop", style = MaterialTheme.typography.labelLarge)

                    OutlinedTextField(
                        value = tesseractInput,
                        onValueChange = { tesseractInput = it },
                        label = { Text("Đường dẫn Tesseract (để trống để tự dò)") },
                        placeholder = { Text("vd: C:\\Program Files\\Tesseract-OCR\\tesseract.exe") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        trailingIcon = {
                            AssistChip(
                                onClick = {
                                    onUpdateDesktopPrefs { it.copy(tesseractPath = tesseractInput.trim()) }
                                },
                                label = { Text("Áp dụng") }
                            )
                        }
                    )

                    DesktopSwitch(
                        label = "Ẩn bong bóng nổi trong lúc chụp / tự click để tránh dính vào ảnh",
                        checked = desktopPrefs.hideBubbleDuringCapture,
                        onCheckedChange = { v ->
                            onUpdateDesktopPrefs { it.copy(hideBubbleDuringCapture = v) }
                        }
                    )
                    DesktopSwitch(
                        label = "Thu nhỏ xuống khay hệ thống (System Tray) khi bấm đóng",
                        checked = desktopPrefs.minimizeToTrayOnClose,
                        onCheckedChange = { v ->
                            onUpdateDesktopPrefs { it.copy(minimizeToTrayOnClose = v) }
                        }
                    )
                    DesktopSwitch(
                        label = "Tự mở bong bóng nổi khi khởi động ứng dụng",
                        checked = desktopPrefs.bubbleVisibleOnLaunch,
                        onCheckedChange = { v ->
                            onUpdateDesktopPrefs { it.copy(bubbleVisibleOnLaunch = v) }
                        }
                    )
                    DesktopSwitch(
                        label = "Bật phím tắt toàn cục (Ctrl+Shift+S / X / B — áp dụng khi mở lại)",
                        checked = desktopPrefs.enableGlobalHotkeys,
                        onCheckedChange = { v ->
                            onUpdateDesktopPrefs { it.copy(enableGlobalHotkeys = v) }
                        }
                    )

                    Text(
                        text = "File cấu hình cục bộ: $configPath",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // ---------- Version & Upgrade Readiness ----------
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(18.dp),
                border = cardBorder,
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Default.Update,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Phiên bản & Lộ trình cập nhật (PC)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "ScreenLens AI Desktop v${DesktopCapabilities.VERSION_NAME} (Build ${DesktopCapabilities.VERSION_CODE} · Settings Schema v${DesktopCapabilities.settingsSchemaVersion})",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Kiến trúc Strategy điền đáp án đã đồng bộ với Mobile v1.1 và sẵn sàng nâng cấp lên v1.2 (bổ sung tự luận) mà giữ nguyên toàn bộ cài đặt & API Key.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (showDialog) {
        ModelEditorDialog(
            initial = editingModel,
            onDismiss = { showDialog = false },
            onSave = { model ->
                onSaveModel(model)
                showDialog = false
            }
        )
    }
}

@Composable
private fun ModelRowCard(
    rank: Int,
    total: Int,
    model: ModelConfig,
    cardBorder: BorderStroke,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit
) {
    val hasKey = model.apiKey.isNotBlank()
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
        border = cardBorder,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            BadgePill(
                text = "#$rank",
                containerColor = if (model.enabled && hasKey) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
                contentColor = if (model.enabled && hasKey) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = model.label,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (model.supportsVision) {
                        BadgePill(
                            "Vision",
                            MaterialTheme.colorScheme.secondaryContainer,
                            MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    BadgePill(
                        if (hasKey) "Đã có Key" else "Thiếu Key",
                        if (hasKey) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
                        if (hasKey) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer
                    )
                }
                Text(
                    text = "${model.providerType.displayName} · ${model.modelId} · ${model.costHint}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(enabled = rank > 1, onClick = onMoveUp) {
                Icon(Icons.Default.ArrowUpward, contentDescription = "Ưu tiên hơn")
            }
            IconButton(enabled = rank < total, onClick = onMoveDown) {
                Icon(Icons.Default.ArrowDownward, contentDescription = "Hạ ưu tiên")
            }
            IconButton(onClick = onEdit) {
                Icon(Icons.Default.Edit, contentDescription = "Sửa model")
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "Xóa model")
            }
            Switch(checked = model.enabled, onCheckedChange = onToggleEnabled)
        }
    }
}

@Composable
private fun DesktopSwitch(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
