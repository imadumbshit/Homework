package com.screenlens.desktop.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.screenlens.ai.domain.model.AiProviderType
import com.screenlens.ai.domain.model.ExecutionPath
import com.screenlens.ai.domain.model.ModelConfig
import java.util.UUID

@Composable
fun BadgePill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = containerColor,
        shape = RoundedCornerShape(999.dp)
    ) {
        Text(
            text = text,
            color = contentColor,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun executionPathColors(path: ExecutionPath): Pair<Color, Color> = when (path) {
    ExecutionPath.OCR_TEXT -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
    ExecutionPath.VISION -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    ExecutionPath.CACHE -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
}

fun buildSimpleBoldMarkdown(raw: String): AnnotatedString = buildAnnotatedString {
    var cursor = 0
    while (cursor < raw.length) {
        val openIdx = raw.indexOf("**", startIndex = cursor)
        if (openIdx < 0) {
            append(raw.substring(cursor))
            break
        }
        val closeIdx = raw.indexOf("**", startIndex = openIdx + 2)
        if (closeIdx < 0) {
            append(raw.substring(cursor))
            break
        }
        append(raw.substring(cursor, openIdx))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
            append(raw.substring(openIdx + 2, closeIdx))
        }
        cursor = closeIdx + 2
    }
}

@Composable
fun ModelEditorDialog(
    initial: ModelConfig?,
    onDismiss: () -> Unit,
    onSave: (ModelConfig) -> Unit
) {
    var label by remember(initial) { mutableStateOf(initial?.label.orEmpty()) }
    var providerType by remember(initial) {
        mutableStateOf(initial?.providerType ?: AiProviderType.GEMINI)
    }
    var baseUrl by remember(initial) {
        mutableStateOf(initial?.baseUrl ?: AiProviderType.GEMINI.defaultBaseUrl)
    }
    var modelId by remember(initial) { mutableStateOf(initial?.modelId.orEmpty()) }
    var apiKey by remember(initial) { mutableStateOf(initial?.apiKey.orEmpty()) }
    var showKey by remember { mutableStateOf(false) }
    var supportsVision by remember(initial) { mutableStateOf(initial?.supportsVision ?: true) }
    var isFreeTier by remember(initial) { mutableStateOf(initial?.isFreeTier ?: true) }
    var dailyQuota by remember(initial) {
        mutableStateOf((initial?.dailyQuotaLimit ?: 500).toString())
    }
    var timeoutSec by remember(initial) {
        mutableStateOf((initial?.timeoutSeconds ?: 20).toString())
    }
    var costHint by remember(initial) {
        mutableStateOf(initial?.costHint ?: "Miễn phí / Siêu rẻ")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(min = 460.dp, max = 560.dp),
        title = {
            Text(
                text = if (initial == null) "Thêm model AI" else "Cấu hình ${initial.label}",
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AiProviderType.entries.forEach { provider ->
                        FilterChip(
                            selected = providerType == provider,
                            onClick = {
                                if (providerType != provider) {
                                    providerType = provider
                                    if (baseUrl.isBlank() ||
                                        baseUrl == AiProviderType.GEMINI.defaultBaseUrl ||
                                        baseUrl == AiProviderType.OPENAI_COMPATIBLE.defaultBaseUrl
                                    ) {
                                        baseUrl = provider.defaultBaseUrl
                                    }
                                }
                            },
                            label = { Text(provider.displayName) }
                        )
                    }
                }

                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Tên hiển thị") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = modelId,
                    onValueChange = { modelId = it },
                    label = { Text("Model ID (vd: gemini-3.5-flash-lite)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("Base URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API Key (lưu cục bộ trên PC)") },
                    singleLine = true,
                    visualTransformation = if (showKey) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                imageVector = if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (showKey) "Ẩn API Key" else "Hiện API Key"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = dailyQuota,
                        onValueChange = { dailyQuota = it.filter(Char::isDigit) },
                        label = { Text("Quota / ngày") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = timeoutSec,
                        onValueChange = { timeoutSec = it.filter(Char::isDigit) },
                        label = { Text("Timeout (giây)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedTextField(
                    value = costHint,
                    onValueChange = { costHint = it },
                    label = { Text("Ghi chú chi phí") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Hỗ trợ Vision (gửi ảnh)", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = supportsVision, onCheckedChange = { supportsVision = it })
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Free tier", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = isFreeTier, onCheckedChange = { isFreeTier = it })
                }
            }
        },
        confirmButton = {
            Button(
                enabled = label.isNotBlank() && modelId.isNotBlank() && baseUrl.isNotBlank(),
                onClick = {
                    onSave(
                        ModelConfig(
                            id = initial?.id ?: "custom-${UUID.randomUUID()}",
                            label = label.trim(),
                            providerType = providerType,
                            baseUrl = baseUrl.trim(),
                            modelId = modelId.trim(),
                            apiKey = apiKey.trim(),
                            supportsVision = supportsVision,
                            enabled = initial?.enabled ?: true,
                            isFreeTier = isFreeTier,
                            dailyQuotaLimit = dailyQuota.toIntOrNull()?.coerceIn(1, 100_000) ?: 500,
                            timeoutSeconds = timeoutSec.toIntOrNull()?.coerceIn(5, 120) ?: 20,
                            costHint = costHint.trim().ifBlank { "Tùy chỉnh" }
                        )
                    )
                }
            ) {
                Text("Lưu")
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss) { Text("Hủy") }
                Spacer(Modifier.width(4.dp))
            }
        }
    )
}
