package com.screenlens.ai.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.screenlens.ai.R
import com.screenlens.ai.ScreenLensApp
import com.screenlens.ai.data.image.ImageProcessor
import com.screenlens.ai.data.ocr.MlKitOcrEngine
import com.screenlens.ai.domain.ai.PromptBuilder
import com.screenlens.ai.domain.model.AppSettings
import com.screenlens.ai.domain.model.CachedOcrEntry
import com.screenlens.ai.domain.model.ExecutionPath
import com.screenlens.ai.domain.model.FallbackResult
import com.screenlens.ai.domain.model.RoutingDecision
import com.screenlens.ai.domain.model.ScanHistoryItem
import com.screenlens.ai.domain.ocr.TextSimilarity
import com.screenlens.ai.domain.ocr.ThumbnailDiffDetector
import com.screenlens.ai.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/**
 * ForegroundService (foregroundServiceType="mediaProjection") điều phối toàn bộ luồng OCR-First:
 * - Tạm ẩn overlay -> chụp màn hình -> hiện lại
 * - So sánh thumbnail diff khi Auto-scan để tiết kiệm pin
 * - Chạy ML Kit OCR cục bộ (0 token) -> Cache/Hash dedup (>90%) -> Smart Routing (Text vs Vision)
 * - Fallback Chain khi gặp lỗi 429 / Timeout / 5xx
 * - Giải phóng đầy đủ tài nguyên trong onDestroy()
 */
class ScreenAssistantService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val scanMutex = Mutex()

    private val app by lazy { application as ScreenLensApp }
    private val ocrEngine by lazy { MlKitOcrEngine() }
    private lateinit var captureManager: ScreenCaptureManager
    private lateinit var overlayController: OverlayViewController

    private var currentSettings: AppSettings = AppSettings()
    private var settingsJob: Job? = null
    private var autoScanJob: Job? = null

    private var isPaused = false
    private var lastThumbnail: IntArray? = null
    private var lastCacheEntry: CachedOcrEntry? = null
    private var lastCapturedBitmap: Bitmap? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()

        captureManager = ScreenCaptureManager(
            context = this,
            onProjectionStopped = {
                ServiceStateHolder.update {
                    it.copy(
                        hasMediaProjection = false,
                        lastStatusMessage = "Quyền chụp màn hình đã dừng. Hãy bật lại dịch vụ."
                    )
                }
                stopSelf()
            }
        )

        overlayController = OverlayViewController(
            context = this,
            onScanRequested = {
                if (isPaused) {
                    togglePause()
                }
                triggerScan(forceVision = false, fromAutoScan = false, bypassCache = true)
            },
            onForceVisionRequested = {
                triggerScan(
                    forceVision = true,
                    fromAutoScan = false,
                    bypassCache = true,
                    reuseLastBitmap = true
                )
            },
            onCloseServiceRequested = {
                stopSelf()
            }
        )

        settingsJob = serviceScope.launch {
            app.container.settingsRepository.settingsFlow.collectLatest { settings ->
                val intervalChanged = settings.autoScanIntervalSeconds != currentSettings.autoScanIntervalSeconds
                val autoChanged = settings.autoScanEnabled != currentSettings.autoScanEnabled
                currentSettings = settings
                if (autoChanged || intervalChanged) {
                    restartAutoScanLoopIfNeeded()
                    refreshNotification()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                startInForeground()
                if (!Settings.canDrawOverlays(this)) {
                    ServiceStateHolder.update {
                        it.copy(lastStatusMessage = "Chưa cấp quyền hiển thị trên ứng dụng khác")
                    }
                    stopSelf()
                    return START_NOT_STICKY
                }

                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val projectionData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }

                if (resultCode != Activity.RESULT_OK || projectionData == null) {
                    ServiceStateHolder.update {
                        it.copy(lastStatusMessage = "Thiếu token MediaProjection")
                    }
                    stopSelf()
                    return START_NOT_STICKY
                }

                val started = captureManager.start(resultCode, projectionData)
                if (!started) {
                    ServiceStateHolder.update {
                        it.copy(lastStatusMessage = "Không thể khởi tạo MediaProjection")
                    }
                    stopSelf()
                    return START_NOT_STICKY
                }

                isPaused = false
                overlayController.attach()
                overlayController.setPausedVisual(false)
                ServiceStateHolder.update {
                    it.copy(
                        isRunning = true,
                        isPaused = false,
                        hasMediaProjection = true,
                        lastStatusMessage = "Bong bóng nổi sẵn sàng (OCR-First)"
                    )
                }
                restartAutoScanLoopIfNeeded()
                refreshNotification()
            }

            ACTION_TOGGLE_PAUSE -> togglePause()

            ACTION_RESCAN -> {
                if (isPaused) {
                    isPaused = false
                    ServiceStateHolder.update { it.copy(isPaused = false) }
                }
                overlayController.setPausedVisual(false)
                refreshNotification()
                triggerScan(forceVision = false, fromAutoScan = false, bypassCache = true)
            }

            ACTION_STOP -> {
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        autoScanJob?.cancel()
        settingsJob?.cancel()
        serviceScope.cancel()

        recycleLastBitmap()
        runCatching { overlayController.release() }
        runCatching { captureManager.release() }
        runCatching { ocrEngine.close() }
        ServiceStateHolder.reset()

        super.onDestroy()
    }

    private fun startInForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun togglePause() {
        isPaused = !isPaused
        overlayController.setPausedVisual(isPaused)
        if (isPaused) {
            overlayController.collapseToBubble()
        }
        ServiceStateHolder.update {
            it.copy(
                isPaused = isPaused,
                lastStatusMessage = if (isPaused) "Đã tạm dừng quét" else "Đang hoạt động (OCR-First)"
            )
        }
        restartAutoScanLoopIfNeeded()
        refreshNotification()
    }

    private fun restartAutoScanLoopIfNeeded() {
        autoScanJob?.cancel()
        if (!captureManager.isReady || isPaused || !currentSettings.autoScanEnabled) return

        autoScanJob = serviceScope.launch {
            while (isActive && !isPaused && currentSettings.autoScanEnabled) {
                delay(currentSettings.autoScanIntervalSeconds.coerceIn(2, 30) * 1000L)
                if (!isPaused && currentSettings.autoScanEnabled) {
                    triggerScan(forceVision = false, fromAutoScan = true, bypassCache = false)
                }
            }
        }
    }

    private fun triggerScan(
        forceVision: Boolean,
        fromAutoScan: Boolean,
        bypassCache: Boolean,
        reuseLastBitmap: Boolean = false
    ) {
        if (!captureManager.isReady) {
            overlayController.showError("MediaProjection chưa sẵn sàng. Hãy bật lại dịch vụ.")
            return
        }

        serviceScope.launch {
            if (!scanMutex.tryLock()) return@launch
            try {
                ServiceStateHolder.update { it.copy(isScanning = true) }

                val bitmap: Bitmap? = if (reuseLastBitmap && lastCapturedBitmap?.isRecycled == false) {
                    lastCapturedBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                } else {
                    if (!fromAutoScan) {
                        overlayController.showLoading("Đang chụp & quét OCR cục bộ...")
                    }
                    captureCleanScreen()
                }

                if (bitmap == null) {
                    if (!fromAutoScan) {
                        overlayController.showError("Không thể chụp khung hình hiện tại. Thử lại nhé!")
                    }
                    return@launch
                }

                // Auto-scan: kiểm tra thumbnail diff TRƯỚC khi chạy OCR để tiết kiệm pin
                if (fromAutoScan) {
                    val thumb = ImageProcessor.computeGrayscaleThumbnail(bitmap)
                    val changed = ThumbnailDiffDetector.hasSignificantChange(
                        previous = lastThumbnail,
                        current = thumb,
                        threshold = currentSettings.thumbnailDiffThreshold
                    )
                    if (!changed) {
                        bitmap.recycle()
                        return@launch
                    }
                    lastThumbnail = thumb
                } else {
                    lastThumbnail = ImageProcessor.computeGrayscaleThumbnail(bitmap)
                }

                updateLastBitmap(bitmap)

                // Bước 1: Chạy Google ML Kit OCR trực tiếp trên thiết bị (0 token)
                val ocrResult = ocrEngine.recognize(bitmap, currentSettings.ocrLanguage)

                // Bước 2: Phân luồng thông minh OCR-First
                val decision = app.container.routingPolicy.decide(
                    ocrResult = ocrResult,
                    settings = currentSettings,
                    lastCache = lastCacheEntry,
                    forceVisionByUser = forceVision,
                    bypassCache = bypassCache
                )

                when (decision) {
                    is RoutingDecision.UseCache -> {
                        app.container.settingsRepository.recordBlockedDuplicate()
                        val pct = (decision.similarity * 100).toInt()
                        if (!fromAutoScan) {
                            overlayController.showResult(
                                path = ExecutionPath.CACHE,
                                answerText = decision.cachedEntry.answerText,
                                modelLabel = decision.cachedEntry.modelLabel,
                                latencyMs = ocrResult.durationMs,
                                note = "Trùng $pct% · Tiết kiệm 1 lượt API"
                            )
                        }
                        ServiceStateHolder.update {
                            it.copy(
                                lastPath = ExecutionPath.CACHE,
                                lastModelLabel = decision.cachedEntry.modelLabel,
                                lastAnswer = decision.cachedEntry.answerText,
                                lastStatusMessage = "Đã chặn gọi API trùng ($pct%)"
                            )
                        }
                    }

                    is RoutingDecision.SkipInsufficientOcr -> {
                        overlayController.showError(decision.reason)
                        ServiceStateHolder.update {
                            it.copy(lastStatusMessage = decision.reason)
                        }
                    }

                    is RoutingDecision.UseOcrText -> {
                        if (fromAutoScan) {
                            overlayController.showLoading("Phát hiện thay đổi · Gửi OCR + Text...")
                        } else {
                            overlayController.showLoading("OCR xong (${ocrResult.durationMs}ms) · Đang hỏi AI...")
                        }
                        val request = PromptBuilder.buildTextRequest(
                            cleanedOcrText = decision.cleanedText,
                            answerMode = currentSettings.answerMode
                        )
                        executeAiRequest(
                            path = ExecutionPath.OCR_TEXT,
                            ocrPreview = decision.cleanedText.take(140),
                            normalizedText = TextSimilarity.normalizeForComparison(decision.cleanedText),
                            normalizedHash = ocrResult.normalizedHash,
                            request = request
                        )
                    }

                    is RoutingDecision.UseVision -> {
                        overlayController.showLoading("Đang nén ảnh & gọi Vision Fallback...")
                        val base64Jpeg = ImageProcessor.compressToBase64Jpeg(
                            source = bitmap,
                            maxDimensionPx = currentSettings.visionMaxDimensionPx,
                            quality = currentSettings.jpegQuality
                        )
                        val request = PromptBuilder.buildVisionRequest(
                            imageBase64Jpeg = base64Jpeg,
                            supplementalOcrText = decision.supplementalOcrText,
                            answerMode = currentSettings.answerMode
                        )
                        executeAiRequest(
                            path = ExecutionPath.VISION,
                            ocrPreview = decision.supplementalOcrText.ifBlank { "[Ảnh / Đồ thị / Công thức]" }.take(140),
                            normalizedText = TextSimilarity.normalizeForComparison(decision.supplementalOcrText),
                            normalizedHash = ocrResult.normalizedHash,
                            request = request
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                overlayController.showError("Lỗi xử lý: ${e.message ?: e.javaClass.simpleName}")
                ServiceStateHolder.update {
                    it.copy(lastStatusMessage = "Lỗi: ${e.message ?: "Không xác định"}")
                }
            } finally {
                ServiceStateHolder.update { it.copy(isScanning = false) }
                scanMutex.unlock()
            }
        }
    }

    private suspend fun executeAiRequest(
        path: ExecutionPath,
        ocrPreview: String,
        normalizedText: String,
        normalizedHash: String,
        request: com.screenlens.ai.domain.model.AiRequest
    ) {
        when (val result = app.container.fallbackExecutor.execute(currentSettings.models, request)) {
            is FallbackResult.Success -> {
                app.container.settingsRepository.recordApiCall(
                    path = path,
                    fallbackTriggered = result.fallbackTriggered
                )
                val note = if (result.fallbackTriggered) "Đã fallback dự phòng" else null
                overlayController.showResult(
                    path = path,
                    answerText = result.response.text,
                    modelLabel = result.usedModel.label,
                    latencyMs = result.response.latencyMs,
                    note = note
                )

                if (normalizedHash.isNotEmpty()) {
                    lastCacheEntry = CachedOcrEntry(
                        normalizedText = normalizedText,
                        hash = normalizedHash,
                        answerText = result.response.text,
                        modelLabel = result.usedModel.label,
                        path = path,
                        timestampMs = System.currentTimeMillis()
                    )
                }

                app.container.settingsRepository.addHistoryItem(
                    ScanHistoryItem(
                        id = UUID.randomUUID().toString(),
                        timestampMs = System.currentTimeMillis(),
                        path = path,
                        answerText = result.response.text,
                        ocrPreview = ocrPreview,
                        modelLabel = result.usedModel.label,
                        latencyMs = result.response.latencyMs,
                        fallbackTriggered = result.fallbackTriggered
                    )
                )

                ServiceStateHolder.update {
                    it.copy(
                        lastPath = path,
                        lastModelLabel = result.usedModel.label,
                        lastAnswer = result.response.text,
                        lastStatusMessage = "Hoàn tất (${path.badgeLabel}) · ${result.response.latencyMs}ms"
                    )
                }
            }

            is FallbackResult.Failure -> {
                overlayController.showError(result.message)
                ServiceStateHolder.update {
                    it.copy(lastStatusMessage = result.message.lines().firstOrNull().orEmpty())
                }
            }
        }
    }

    private suspend fun captureCleanScreen(): Bitmap? {
        overlayController.setTemporaryHidden(true)
        delay(110) // Chờ WindowManager ẩn hẳn overlay khỏi compositor trước khi chụp
        return try {
            captureManager.captureBitmap()
        } finally {
            overlayController.setTemporaryHidden(false)
        }
    }

    private fun updateLastBitmap(newBitmap: Bitmap) {
        val old = lastCapturedBitmap
        if (old !== newBitmap) {
            lastCapturedBitmap = newBitmap
            if (old != null && !old.isRecycled) {
                old.recycle()
            }
        }
    }

    private fun recycleLastBitmap() {
        lastCapturedBitmap?.let { if (!it.isRecycled) it.recycle() }
        lastCapturedBitmap = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    private fun refreshNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        nm?.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseIntent = serviceActionPendingIntent(101, ACTION_TOGGLE_PAUSE)
        val rescanIntent = serviceActionPendingIntent(102, ACTION_RESCAN)
        val stopIntent = serviceActionPendingIntent(103, ACTION_STOP)

        val title = if (isPaused) {
            getString(R.string.notification_title_paused)
        } else {
            getString(R.string.notification_title_running)
        }
        val content = when {
            isPaused -> "Nhấn Tiếp tục để bật lại trợ lý nổi"
            currentSettings.autoScanEnabled -> getString(
                R.string.notification_text_auto,
                currentSettings.autoScanIntervalSeconds
            )
            else -> getString(R.string.notification_text_idle)
        }

        val pauseActionLabel = if (isPaused) {
            getString(R.string.action_resume)
        } else {
            getString(R.string.action_pause)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_spark_scan)
            .setContentTitle(title)
            .setContentText(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(0, pauseActionLabel, pauseIntent)
            .addAction(0, getString(R.string.action_rescan), rescanIntent)
            .addAction(0, getString(R.string.action_stop), stopIntent)
            .build()
    }

    private fun serviceActionPendingIntent(requestCode: Int, action: String): PendingIntent {
        val intent = Intent(this, ScreenAssistantService::class.java).apply {
            this.action = action
        }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        private const val CHANNEL_ID = "screenlens_overlay_channel"
        private const val NOTIFICATION_ID = 4101

        const val ACTION_START = "com.screenlens.ai.ACTION_START"
        const val ACTION_STOP = "com.screenlens.ai.ACTION_STOP"
        const val ACTION_TOGGLE_PAUSE = "com.screenlens.ai.ACTION_TOGGLE_PAUSE"
        const val ACTION_RESCAN = "com.screenlens.ai.ACTION_RESCAN"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        fun createStartIntent(context: Context, resultCode: Int, data: Intent): Intent {
            return Intent(context, ScreenAssistantService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
        }

        fun createActionIntent(context: Context, action: String): Intent {
            return Intent(context, ScreenAssistantService::class.java).apply {
                this.action = action
            }
        }
    }
}
