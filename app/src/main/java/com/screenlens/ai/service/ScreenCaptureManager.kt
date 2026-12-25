package com.screenlens.ai.service

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.DisplayMetrics
import android.view.WindowManager
import com.screenlens.ai.data.image.ImageProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.Closeable

/**
 * Quản lý MediaProjection + VirtualDisplay + ImageReader theo chuẩn Android 14+.
 * Luôn giải phóng toàn bộ tài nguyên trong release() / onDestroy().
 */
class ScreenCaptureManager(
    private val context: Context,
    private val onProjectionStopped: () -> Unit
) : Closeable {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var handlerThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null
    private var projectionCallback: MediaProjection.Callback? = null

    val isReady: Boolean
        get() = mediaProjection != null && virtualDisplay != null && imageReader != null

    fun start(resultCode: Int, data: Intent): Boolean {
        release()

        val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE)
            as? MediaProjectionManager ?: return false

        val projection = runCatching {
            manager.getMediaProjection(resultCode, data)
        }.getOrNull() ?: return false

        val thread = HandlerThread("ScreenLensCaptureThread").apply { start() }
        val handler = Handler(thread.looper)

        // Bắt buộc đăng ký Callback trước createVirtualDisplay trên Android 14+
        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                release()
                onProjectionStopped()
            }
        }
        projection.registerCallback(callback, handler)

        val (width, height, density) = readDisplayDimensions()
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)

        val display = projection.createVirtualDisplay(
            "ScreenLensVirtualDisplay",
            width,
            height,
            density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler
        )

        mediaProjection = projection
        handlerThread = thread
        backgroundHandler = handler
        projectionCallback = callback
        imageReader = reader
        virtualDisplay = display
        return true
    }

    suspend fun captureBitmap(): Bitmap? = withContext(Dispatchers.Default) {
        val reader = imageReader ?: return@withContext null

        // Thử đọc frame mới nhất (đợi tối đa ~300ms nếu VirtualDisplay chưa kịp đẩy khung hình)
        repeat(6) {
            val image = runCatching { reader.acquireLatestImage() }.getOrNull()
            if (image != null) {
                return@withContext try {
                    ImageProcessor.imageToBitmap(image)
                } finally {
                    image.close()
                }
            }
            delay(50)
        }
        null
    }

    private fun readDisplayDimensions(): Triple<Int, Int, Int> {
        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            val density = context.resources.displayMetrics.densityDpi
            Triple(bounds.width().coerceAtLeast(1), bounds.height().coerceAtLeast(1), density)
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            Triple(
                metrics.widthPixels.coerceAtLeast(1),
                metrics.heightPixels.coerceAtLeast(1),
                metrics.densityDpi
            )
        }
    }

    fun release() {
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null

        runCatching { imageReader?.close() }
        imageReader = null

        val proj = mediaProjection
        val cb = projectionCallback
        if (proj != null && cb != null) {
            runCatching { proj.unregisterCallback(cb) }
        }
        runCatching { proj?.stop() }
        mediaProjection = null
        projectionCallback = null

        runCatching { handlerThread?.quitSafely() }
        handlerThread = null
        backgroundHandler = null
    }

    override fun close() {
        release()
    }
}
