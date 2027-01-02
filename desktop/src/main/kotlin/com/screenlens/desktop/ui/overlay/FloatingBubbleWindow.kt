package com.screenlens.desktop.ui.overlay

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenshotMonitor
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import com.screenlens.ai.domain.ai.QuestionType
import com.screenlens.ai.domain.model.AppSettings
import com.screenlens.ai.domain.model.AutoFillMode
import com.screenlens.desktop.service.DesktopLiveState
import com.screenlens.desktop.ui.components.BadgePill
import com.screenlens.desktop.ui.components.buildSimpleBoldMarkdown
import com.screenlens.desktop.ui.components.executionPathColors
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import kotlin.math.roundToInt

/**
 * Bong bóng nổi Always-On-Top v1.1.0 trên PC:
 * - Đổi màu theo trạng thái (Teal = Sẵn sàng, Indigo = Full Automation, Amber = Tạm dừng)
 * - Chạm 1 lần để tạm dừng ngay khi Full Automation đang chạy; nếu không thì quét ngay
 * - Thẻ nổi hiển thị dạng bài, tốc độ OCR+AI, trạng thái điền đáp án và nút 'Điền đáp án' ABCD/Đúng-Sai
 */
@Composable
fun FloatingBubbleWindow(
    liveState: DesktopLiveState,
    settings: AppSettings,
    initialX: Int?,
    initialY: Int?,
    onPositionChanged: (Int, Int) -> Unit,
    onScanScreen: () -> Unit,
    onRegionScan: () -> Unit,
    onRetryVision: () -> Unit,
    onFillAnswer: () -> Unit,
    onTogglePause: () -> Unit,
    onCopyAnswer: () -> Unit,
    onHide: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    val defaultPos = remember {
        val bounds = if (!GraphicsEnvironment.isHeadless()) {
            GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
        } else {
            java.awt.Rectangle(0, 0, 1280, 720)
        }
        val x = initialX ?: (bounds.x + bounds.width - 110)
        val y = initialY ?: (bounds.y + bounds.height / 3)
        x to y
    }

    val bubbleSize = DpSize(72.dp, 72.dp)
    val cardSize = DpSize(386.dp, 315.dp)
    val windowState = rememberWindowState(
        position = WindowPosition(defaultPos.first.dp, defaultPos.second.dp),
        size = if (expanded) cardSize else bubbleSize
    )

    // Auto-expand khi có kết quả mới hoặc lỗi mới
    LaunchedEffect(liveState.lastAnswer, liveState.lastError) {
        if (!liveState.lastAnswer.isNullOrBlank() || !liveState.lastError.isNullOrBlank()) {
            expanded = true
        }
    }

    LaunchedEffect(expanded) {
        windowState.size = if (expanded) cardSize else bubbleSize
    }

    Window(
        onCloseRequest = onHide,
        state = windowState,
        title = "ScreenLens AI Bubble",
        undecorated = true,
        transparent = true,
        alwaysOnTop = true,
        resizable = false,
        focusable = expanded
    ) {
        LaunchedEffect(expanded) {
            val target = if (expanded) Dimension(386, 315) else Dimension(72, 72)
            window.size = target
        }

        val dragModifier = Modifier.pointerInput(Unit) {
            detectDragGestures(
                onDragEnd = {
                    val loc = window.location
                    onPositionChanged(loc.x, loc.y)
                },
                onDrag = { change, dragAmount ->
                    change.consume()
                    val loc = window.location
                    window.setLocation(
                        loc.x + dragAmount.x.roundToInt(),
                        loc.y + dragAmount.y.roundToInt()
                    )
                }
            )
        }

        val bubbleAccentColor = when {
            liveState.isPaused -> Color(0xFFD97706)
            liveState.isFullAutomationActive -> MaterialTheme.colorScheme.secondary
            else -> MaterialTheme.colorScheme.primary
        }

        if (!expanded) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .padding(6.dp)
                    .then(dragModifier),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    onClick = {
                        if (liveState.isFullAutomationActive && !liveState.isPaused) {
                            onTogglePause()
                        } else {
                            onScanScreen()
                        }
                    },
                    modifier = Modifier.size(58.dp),
                    shape = CircleShape,
                    color = bubbleAccentColor,
                    shadowElevation = 6.dp,
                    border = BorderStroke(2.dp, Color.White.copy(alpha = 0.85f))
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (liveState.isScanning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(26.dp),
                                color = Color.White,
                                strokeWidth = 2.5.dp
                            )
                        } else {
                            Icon(
                                imageVector = if (liveState.isPaused) Icons.Default.Pause else Icons.Default.AutoAwesome,
                                contentDescription = if (liveState.isFullAutomationActive) {
                                    "Chạm để tạm dừng Full Automation"
                                } else {
                                    "Quét OCR-First"
                                },
                                tint = Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                }
                // Mini expand toggle dot
                Surface(
                    onClick = { expanded = true },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(20.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 3.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.OpenInFull,
                            contentDescription = "Mở rộng",
                            modifier = Modifier.size(12.dp),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        } else {
            val parsed = liveState.lastParsedAnswer
            val showFillBtn = (settings.autoFillMode != AutoFillMode.DISABLED || settings.fullAutomationEnabled) &&
                !liveState.lastAnswer.isNullOrBlank()

            Surface(
                modifier = Modifier
                    .padding(6.dp)
                    .fillMaxWidth()
                    .then(dragModifier),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                shadowElevation = 10.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(bubbleAccentColor)
                            )
                            Text(
                                text = if (liveState.isFullAutomationActive) "Full Auto" else "ScreenLens",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            liveState.lastPath?.let { path ->
                                val (bg, fg) = executionPathColors(path)
                                BadgePill(path.badgeLabel, bg, fg)
                            }
                            if (parsed != null && parsed.questionType != QuestionType.UNKNOWN) {
                                BadgePill(
                                    text = parsed.displayChipLabel,
                                    containerColor = if (parsed.isAutoFillSupportedV1) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    contentColor = if (parsed.isAutoFillSupportedV1) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                        Row {
                            IconButton(
                                onClick = { expanded = false },
                                modifier = Modifier.size(26.dp)
                            ) {
                                Icon(
                                    Icons.Default.CloseFullscreen,
                                    contentDescription = "Thu gọn",
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            IconButton(
                                onClick = onHide,
                                modifier = Modifier.size(26.dp)
                            ) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Ẩn bong bóng",
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }

                    if (liveState.lastOcrMs > 0 || liveState.lastAiMs > 0) {
                        Text(
                            text = buildString {
                                liveState.lastModelLabel?.let { append("$it · ") }
                                if (liveState.lastOcrMs > 0) append("OCR ${liveState.lastOcrMs}ms · ")
                                append("AI ${liveState.lastAiMs}ms")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Surface(
                        color = if (!liveState.lastError.isNullOrBlank()) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        Box(modifier = Modifier.padding(10.dp)) {
                            when {
                                liveState.isScanning -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp
                                        )
                                        Text(
                                            text = liveState.lastStatusMessage,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                                !liveState.lastError.isNullOrBlank() -> {
                                    Text(
                                        text = liveState.lastError,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 5,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                !liveState.lastAnswer.isNullOrBlank() -> {
                                    Text(
                                        text = buildSimpleBoldMarkdown(liveState.lastAnswer),
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 5,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                else -> {
                                    Text(
                                        text = "Bấm Quét hoặc Chụp vùng để giải đáp & chọn ABCD / Đúng-Sai.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    if (!liveState.lastFillMessage.isNullOrBlank()) {
                        Surface(
                            color = if (liveState.lastFillSuccess) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.tertiaryContainer
                            },
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = liveState.lastFillMessage,
                                color = if (liveState.lastFillSuccess) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (showFillBtn) {
                            Button(
                                enabled = !liveState.isScanning && liveState.canFillLastAnswer,
                                onClick = onFillAnswer,
                                modifier = Modifier.weight(1.25f)
                            ) {
                                Icon(Icons.Default.TouchApp, null, Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (parsed?.isAutoFillSupportedV1 == true) {
                                        "Điền ${parsed.choiceLetter ?: parsed.choiceContent}"
                                    } else {
                                        "Tự luận (v1.2)"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1
                                )
                            }
                        } else {
                            FilledTonalButton(
                                enabled = !liveState.isScanning,
                                onClick = onScanScreen,
                                modifier = Modifier.weight(1.1f)
                            ) {
                                Icon(Icons.Default.ScreenshotMonitor, null, Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Quét", style = MaterialTheme.typography.labelMedium)
                            }
                        }

                        if (showFillBtn) {
                            OutlinedButton(
                                enabled = !liveState.isScanning,
                                onClick = onScanScreen
                            ) {
                                Icon(Icons.Default.ScreenshotMonitor, null, Modifier.size(14.dp))
                            }
                        }
                        OutlinedButton(
                            enabled = !liveState.isScanning,
                            onClick = onRegionScan
                        ) {
                            Icon(Icons.Default.Crop, null, Modifier.size(14.dp))
                        }
                        OutlinedButton(
                            enabled = !liveState.isScanning && liveState.canRetryWithVision,
                            onClick = onRetryVision
                        ) {
                            Icon(Icons.Default.Image, null, Modifier.size(14.dp))
                        }
                        OutlinedButton(
                            enabled = !liveState.lastAnswer.isNullOrBlank(),
                            onClick = onCopyAnswer
                        ) {
                            Icon(Icons.Default.ContentCopy, null, Modifier.size(14.dp))
                        }
                        if (settings.fullAutomationEnabled || settings.autoScanEnabled) {
                            OutlinedButton(onClick = onTogglePause) {
                                Icon(
                                    if (liveState.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                    null,
                                    Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
