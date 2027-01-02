package com.screenlens.ai.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.screenlens.ai.domain.model.AiProviderType
import com.screenlens.ai.domain.model.ModelConfig
import java.util.UUID

@Composable
fun BadgePill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(containerColor)
            .padding(horizontal = 9.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = contentColor,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
fun PermissionStatusRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    buttonLabel: String,
    onGrantClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (granted) Icons.Default.CheckCircle else Icons.Default.WarningAmber,
            contentDescription = null,
            tint = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (granted) {
            BadgePill(
                text = "Đã cấp",
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            )
        } else {
            OutlinedButton(
                onClick = onGrantClick,
                modifier = Modifier.padding(start = 8.dp)
            ) {
                Text(buttonLabel, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    androidx.compose.material3.Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = containerColor),
        border = androidx.compose.foundation.BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
        ),
        elevation = androidx.compose.material3.CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            content = content
        )
    }
}

@Composable
fun AccessibilityGuideDialog(
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Bật Trợ năng điền đáp án",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Tính năng điền đáp án (ABCD & Đúng/Sai) và Full Automation cần dịch vụ Trợ năng của ScreenLens AI:",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = "1. Bấm 'Mở Cài đặt Trợ năng' bên dưới.\n" +
                        "2. Chọn 'Ứng dụng đã cài đặt' → 'ScreenLens AI · Điền đáp án'.\n" +
                        "3. Bật công tắc và xác nhận Cho phép.",
                    style = MaterialTheme.typography.bodySmall
                )
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = "Mẹo Android 13+: Nếu nút bị mờ (Cài đặt bị hạn chế), hãy mở Thông tin ứng dụng của ScreenLens AI → bấm dấu 3 chấm góc trên phải → 'Cho phép cài đặt bị hạn chế'.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Để sau") }
        },
        confirmButton = {
            Button(onClick = {
                onDismiss()
                onOpenSettings()
            }) {
                Text("Mở Cài đặt Trợ năng")
            }
        }
    )
}

@Composable
fun StatTile(
    label: String,
    value: String,
    hint: String,
    containerColor: Color,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = containerColor,
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = valueColor
            )
            Text(
                text = hint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

fun buildSimpleBoldMarkdown(raw: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < raw.length) {
        val start = raw.indexOf("**", i)
        if (start == -1) {
            append(raw.substring(i))
            break
        }
        if (start > i) append(raw.substring(i, start))
        val end = raw.indexOf("**", start + 2)
        if (end == -1) {
            append(raw.substring(start))
            break
        }
        pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
        append(raw.substring(start + 2, end))
        pop()
        i = end + 2
    }
}

@Composable
fun ModelEditorDialog(
    initialModel: ModelConfig?,
    onDismiss: () -> Unit,
    onSave: (ModelConfig) -> Unit
) {
    var providerType by remember {
        mutableStateOf(initialModel?.providerType ?: AiProviderType.GEMINI)
    }
    var label by remember { mutableStateOf(initialModel?.label.orEmpty()) }
    var baseUrl by remember {
        mutableStateOf(initialModel?.baseUrl ?: providerType.defaultBaseUrl)
    }
    var modelId by remember {
        mutableStateOf(initialModel?.modelId ?: "gemini-3.5-flash-lite")
    }
    var apiKey by remember { mutableStateOf(initialModel?.apiKey.orEmpty()) }
    var showApiKey by remember { mutableStateOf(false) }
    var supportsVision by remember { mutableStateOf(initialModel?.supportsVision ?: true) }
    var isFreeTier by remember { mutableStateOf(initialModel?.isFreeTier ?: true) }
    var dailyQuota by remember {
        mutableStateOf((initialModel?.dailyQuotaLimit ?: 500).toString())
    }
    var timeoutSec by remember {
        mutableStateOf((initialModel?.timeoutSeconds ?: 20).toString())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initialModel == null) "Thêm Model AI" else "Chỉnh sửa Model",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Loại Provider",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AiProviderType.entries.forEach { type ->
                        FilterChip(
                            selected = providerType == type,
                            onClick = {
                                providerType = type
                                if (initialModel == null) {
                                    baseUrl = type.defaultBaseUrl
                                    modelId = if (type == AiProviderType.GEMINI) {
                                        "gemini-3.5-flash-lite"
                                    } else {
                                        "google/gemma-4-31b-it:free"
                                    }
                                }
                            },
                            label = { Text(type.displayName) }
                        )
                    }
                }

                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Tên hiển thị") },
                    placeholder = { Text("VD: Gemini Key #2 dự phòng") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("Base URL") },
                    placeholder = { Text("https://api.groq.com/openai/v1/") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = modelId,
                    onValueChange = { modelId = it },
                    label = { Text("Model ID") },
                    placeholder = { Text("gemini-3.5-flash-lite") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API Key (lưu cục bộ)") },
                    singleLine = true,
                    visualTransformation = if (showApiKey) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(onClick = { showApiKey = !showApiKey }) {
                            Icon(
                                imageVector = if (showApiKey) {
                                    Icons.Default.VisibilityOff
                                } else {
                                    Icons.Default.Visibility
                                },
                                contentDescription = "Hiện/ẩn API Key"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = dailyQuota,
                        onValueChange = { v -> dailyQuota = v.filter { it.isDigit() } },
                        label = { Text("Quota/ngày") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = timeoutSec,
                        onValueChange = { v -> timeoutSec = v.filter { it.isDigit() } },
                        label = { Text("Timeout (s)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Hỗ trợ Vision (ảnh)", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = supportsVision, onCheckedChange = { supportsVision = it })
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Gói miễn phí (Free tier)", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = isFreeTier, onCheckedChange = { isFreeTier = it })
                }
                Spacer(Modifier.height(2.dp))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Hủy")
            }
        },
        confirmButton = {
            val canSave = modelId.isNotBlank() && baseUrl.trim().startsWith("https://")
            Button(
                enabled = canSave,
                onClick = {
                    val saved = ModelConfig(
                        id = initialModel?.id ?: "custom-${UUID.randomUUID().toString().take(8)}",
                        label = label.ifBlank { modelId.trim() },
                        providerType = providerType,
                        baseUrl = baseUrl.trim(),
                        modelId = modelId.trim(),
                        apiKey = apiKey.trim(),
                        supportsVision = supportsVision,
                        enabled = initialModel?.enabled ?: true,
                        isFreeTier = isFreeTier,
                        dailyQuotaLimit = dailyQuota.toIntOrNull()?.coerceIn(10, 100_000) ?: 500,
                        timeoutSeconds = timeoutSec.toIntOrNull()?.coerceIn(5, 90) ?: 20,
                        costHint = if (isFreeTier) "Free tier" else "Trả phí / Siêu rẻ"
                    )
                    onSave(saved)
                }
            ) {
                Text("Lưu")
            }
        }
    )
}
