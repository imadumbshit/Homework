package com.screenlens.desktop.service

import com.github.kwhat.jnativehook.GlobalScreen
import com.github.kwhat.jnativehook.NativeHookException
import com.github.kwhat.jnativehook.keyboard.NativeKeyEvent
import com.github.kwhat.jnativehook.keyboard.NativeKeyListener
import java.io.Closeable
import java.util.logging.Level
import java.util.logging.Logger

data class HotkeyStatus(
    val active: Boolean,
    val message: String
)

/**
 * Phím tắt toàn hệ thống (Global Hotkeys) trên Windows / macOS / Linux (X11) qua JNativeHook:
 * - Ctrl + Shift + S : Quét nhanh màn hình đang chọn (OCR-First)
 * - Ctrl + Shift + X : Chụp vùng chọn (kéo chuột khoanh câu hỏi)
 * - Ctrl + Shift + B : Ẩn / Hiện bong bóng nổi
 *
 * Tự động bỏ qua an toàn nếu môi trường không hỗ trợ hook toàn cục (ví dụ Wayland hoặc headless).
 */
class GlobalHotkeyManager(
    private val onQuickScan: () -> Unit,
    private val onRegionScan: () -> Unit,
    private val onToggleBubble: () -> Unit
) : Closeable {

    private var registered = false
    private var listener: NativeKeyListener? = null
    private var lastTriggerMs = 0L

    fun start(): HotkeyStatus {
        if (registered) {
            return HotkeyStatus(true, "Phím tắt toàn cục đang bật (Ctrl+Shift+S / X / B)")
        }
        return try {
            // Tắt log mặc định quá ồn của JNativeHook
            val logger = Logger.getLogger(GlobalScreen::class.java.`package`.name)
            logger.level = Level.OFF
            logger.useParentHandlers = false

            if (!GlobalScreen.isNativeHookRegistered()) {
                GlobalScreen.registerNativeHook()
            }

            val keyListener = object : NativeKeyListener {
                override fun nativeKeyPressed(e: NativeKeyEvent) {
                    val modifiers = e.modifiers
                    val ctrlHeld = (modifiers and NativeKeyEvent.CTRL_MASK) != 0 ||
                        (modifiers and NativeKeyEvent.META_MASK) != 0
                    val shiftHeld = (modifiers and NativeKeyEvent.SHIFT_MASK) != 0
                    if (!ctrlHeld || !shiftHeld) return

                    val now = System.currentTimeMillis()
                    if (now - lastTriggerMs < 350L) return

                    when (e.keyCode) {
                        NativeKeyEvent.VC_S -> {
                            lastTriggerMs = now
                            onQuickScan()
                        }
                        NativeKeyEvent.VC_X -> {
                            lastTriggerMs = now
                            onRegionScan()
                        }
                        NativeKeyEvent.VC_B -> {
                            lastTriggerMs = now
                            onToggleBubble()
                        }
                    }
                }
            }

            GlobalScreen.addNativeKeyListener(keyListener)
            listener = keyListener
            registered = true
            HotkeyStatus(true, "Phím tắt toàn cục: Ctrl+Shift+S (Quét) · X (Vùng) · B (Bong bóng)")
        } catch (ex: NativeHookException) {
            HotkeyStatus(
                false,
                "Không thể bật phím tắt toàn cục (${ex.message ?: "không được OS hỗ trợ"}). Vẫn dùng được bong bóng nổi & phím tắt trong app."
            )
        } catch (t: Throwable) {
            HotkeyStatus(
                false,
                "Phím tắt toàn cục tạm tắt trên môi trường hiện tại (${t.javaClass.simpleName})."
            )
        }
    }

    override fun close() {
        runCatching {
            listener?.let { GlobalScreen.removeNativeKeyListener(it) }
            listener = null
            if (registered && GlobalScreen.isNativeHookRegistered()) {
                GlobalScreen.unregisterNativeHook()
            }
            registered = false
        }
    }
}
