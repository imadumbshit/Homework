package com.screenlens.desktop.ui.overlay

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import java.awt.Cursor
import java.awt.Rectangle
import java.awt.image.BufferedImage
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Cửa sổ chọn vùng chụp tương tác (đóng băng màn hình hiện tại để kéo chuột khoanh chính xác câu hỏi).
 * Nhấn Esc để hủy.
 */
@Composable
fun RegionPickerWindow(
    snapshot: BufferedImage,
    monitorBounds: Rectangle,
    onRegionSelected: (BufferedImage, Rectangle) -> Unit,
    onCancel: () -> Unit
) {
    val composeBitmap = remember(snapshot) { snapshot.toComposeImageBitmap() }
    var dragStart by remember { mutableStateOf<Offset?>(null) }
    var dragEnd by remember { mutableStateOf<Offset?>(null) }

    val windowState = rememberWindowState(
        position = WindowPosition(monitorBounds.x.dp, monitorBounds.y.dp),
        size = DpSize(monitorBounds.width.dp, monitorBounds.height.dp)
    )

    Window(
        onCloseRequest = onCancel,
        state = windowState,
        title = "Chọn vùng chụp",
        undecorated = true,
        alwaysOnTop = true,
        resizable = false,
        onKeyEvent = { event ->
            if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                onCancel()
                true
            } else {
                false
            }
        }
    ) {
        window.cursor = Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR)
        window.setBounds(monitorBounds.x, monitorBounds.y, monitorBounds.width, monitorBounds.height)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(snapshot) {
                    detectDragGestures(
                        onDragStart = { start ->
                            dragStart = start
                            dragEnd = start
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            dragEnd = change.position
                        },
                        onDragEnd = {
                            val s = dragStart
                            val e = dragEnd
                            if (s != null && e != null) {
                                val viewW = size.width.toFloat().coerceAtLeast(1f)
                                val viewH = size.height.toFloat().coerceAtLeast(1f)
                                val scaleX = snapshot.width / viewW
                                val scaleY = snapshot.height / viewH

                                val x1 = (min(s.x, e.x) * scaleX).roundToInt().coerceIn(0, snapshot.width - 1)
                                val y1 = (min(s.y, e.y) * scaleY).roundToInt().coerceIn(0, snapshot.height - 1)
                                val w = (abs(e.x - s.x) * scaleX).roundToInt().coerceIn(1, snapshot.width - x1)
                                val h = (abs(e.y - s.y) * scaleY).roundToInt().coerceIn(1, snapshot.height - y1)

                                if (w >= 12 && h >= 12) {
                                    val cropped = snapshot.getSubimage(x1, y1, w, h)
                                    val copy = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
                                    val g = copy.createGraphics()
                                    g.drawImage(cropped, 0, 0, null)
                                    g.dispose()

                                    val screenRect = Rectangle(
                                        monitorBounds.x + (min(s.x, e.x) / viewW * monitorBounds.width).roundToInt(),
                                        monitorBounds.y + (min(s.y, e.y) / viewH * monitorBounds.height).roundToInt(),
                                        (abs(e.x - s.x) / viewW * monitorBounds.width).roundToInt().coerceAtLeast(1),
                                        (abs(e.y - s.y) / viewH * monitorBounds.height).roundToInt().coerceAtLeast(1)
                                    )
                                    onRegionSelected(copy, screenRect)
                                } else {
                                    onCancel()
                                }
                            } else {
                                onCancel()
                            }
                        },
                        onDragCancel = onCancel
                    )
                }
        ) {
            Image(
                bitmap = composeBitmap,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.FillBounds
            )

            Canvas(modifier = Modifier.fillMaxSize()) {
                val dimColor = Color.Black.copy(alpha = 0.42f)
                val s = dragStart
                val e = dragEnd
                if (s == null || e == null) {
                    drawRect(color = dimColor)
                } else {
                    val left = min(s.x, e.x)
                    val top = min(s.y, e.y)
                    val width = abs(e.x - s.x)
                    val height = abs(e.y - s.y)

                    // 4 dimmed rectangles around selection
                    drawRect(dimColor, Offset(0f, 0f), Size(size.width, top))
                    drawRect(dimColor, Offset(0f, top + height), Size(size.width, size.height - top - height))
                    drawRect(dimColor, Offset(0f, top), Size(left, height))
                    drawRect(dimColor, Offset(left + width, top), Size(size.width - left - width, height))

                    // Selection border
                    drawRect(
                        color = Color(0xFF2DD4BF),
                        topLeft = Offset(left, top),
                        size = Size(width, height),
                        style = Stroke(width = 2.5f)
                    )
                }
            }

            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 18.dp),
                color = Color(0xDD0F172A),
                shape = RoundedCornerShape(999.dp)
            ) {
                val s = dragStart
                val e = dragEnd
                val label = if (s != null && e != null) {
                    "Kéo để chọn vùng câu hỏi (${abs(e.x - s.x).roundToInt()} × ${abs(e.y - s.y).roundToInt()} px) · Esc để hủy"
                } else {
                    "Kéo chuột khoanh vùng câu hỏi cần quét OCR-First · Nhấn Esc để hủy"
                }
                Text(
                    text = label,
                    color = Color.White,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }
    }
}
