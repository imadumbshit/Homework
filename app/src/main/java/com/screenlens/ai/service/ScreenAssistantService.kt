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
import com.screenlens.ai.domain.ai.AnswerParser
import com.screenlens.ai.domain.ai.ParsedAnswer
import com.screenlens.ai.domain.ai.PromptBuilder
import com.screenlens.ai.domain.model.AppSettings
import com.screenlens.ai.domain.model.AutoFillMode
import com.screenlens.ai.domain.model.CachedOcrEntry
import com.screenlens.ai.domain.model.ExecutionPath
import com.screenlens.ai.domain.model.FallbackResult
import com.screenlens.ai.domain.model.OcrTextLine
import com.screenlens.ai.domain.model.RoutingDecision
import com.screenlens.ai.domain.model.ScanHistoryItem
import com.screenlens.ai.domain.ocr.LruOcrAnswerCache
import com.screenlens.ai.domain.ocr.TextSimilarity
import com.screenlens.ai.domain.ocr.ThumbnailDiffDetector
import com.screenlens.ai.service.autofill.AnswerFillAccessibilityService
import com.screenlens.ai.service.autofill.AnswerFillCoordinator
import com.screenlens.ai.service.autofill.FillResult
import com.screenlens.ai.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import java.util.UUID

/**
 * ForegroundService (foregroundServiceType="mediaProjection") điều phối toàn bộ luồng OCR-First v1.1:
 * - Pre-warm ML Kit OCR ngay khi khởi động để giảm độ trễ lần quét đầu
 * - LRU Cache 20 câu + Thumbnail diff nhanh không cấp phát Bitmap
 * - Điền đáp án ABCD & Đúng/Sai qua AnswerFillCoordinator (Accessibility + OCR tap fallback)
 * - Chế độ Full Automation tự động hoàn toàn với chống bấm lặp & tạm dừng 1 chạm
 */
class ScreenAssistantService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val scanMutex = Mutex()
    private val fillMutex = Mutex()

    private val app by lazy { application as ScreenLensApp }
    private val ocrEngine by lazy { MlKitOcrEngine() }
    private val answerCache = LruOcrAnswerCache(maxEntries = 20)
    private lateinit var captureManager: ScreenCaptureManager
    private lateinit var overlayController: OverlayViewController
    private lateinit var answerFillCoordinator: AnswerFillCoordinator

    private var currentSettings: AppSettings = AppSettings()
    private var settingsJob: Job? = null
    private var autoScanJob: Job? = null

    private var isPaused = false
    private var lastThumbnail: IntArray? = null
    private var lastCapturedBitmap: Bitmap? = null
    private var lastOcrLines: List<OcrTextLine> = emptyList()
    private var lastQuestionHash: String = ""
    private var lastFilledQuestionHash: String = ""
    private var lastParsedAnswer: ParsedAnswer? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()

        answerFillCoordinator = AnswerFillCoordinator(this)

        // Pre-warm ML Kit trên nền để loại bỏ cold-start latency
        serviceScope.launch {
            ocrEngine.warmUp(currentSettings.ocrLanguage)
        }

        captureManager = ScreenCaptureManager(
            context = this,
            onProjectionStopped = {
                ServiceStateHolder.update {
                    it.copy(
                        hasMediaProjection = false,
                        isFullAutomationActive = false,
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
            onFillAnswerRequested = {
                serviceScope.launch {
                    val parsed = lastParsedAnswer ?: return@launch
                    performFillAnswer(
                        parsed = parsed,
                        questionHash = lastQuestionHash,
                        fromFullAutomation = false
                    )
                }
            },
            onTogglePauseRequested = {
                togglePause()
            },
            onCloseServiceRequested = {
                stopSelf()
            }
        )

        settingsJob = serviceScope.launch {
            app.container.settingsRepository.settingsFlow.collectLatest { settings ->
                val intervalChanged = settings.autoScanIntervalSeconds != currentSettings.autoScanIntervalSeconds
                val autoChanged = settings.autoScanEnabled != currentSettings.autoScanEnabled
                val fullAutoChanged = settings.fullAutomationEnabled != currentSettings.fullAutomationEnabled
                val langChanged = settings.ocrLanguage != currentSettings.ocrLanguage
                currentSettings = settings

                if (langChanged) {
                    launch { ocrEngine.warmUp(settings.ocrLanguage) }
                }

                val isFullAutoLive = captureManager.isReady && !isPaused && settings.fullAutomationEnabled
                overlayController.updateModeVisuals(
                    paused = isPaused,
                    fullAutomation = settings.fullAutomationEnabled
                )
                ServiceStateHolder.update {
                    it.copy(
                        isFullAutomationActive = isFullAutoLive,
                        isAccessibilityConnected = AnswerFillAccessibilityService.instance != null
                    )
                }

                if (autoChanged || intervalChanged || fullAutoChanged) {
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
                overlayController.updateModeVisuals(
                    paused = false,
                    fullAutomation = currentSettings.fullAutomationEnabled
                )
                ServiceStateHolder.update {
                    it.copy(
                        isRunning = true,
                        isPaused = false,
                        hasMediaProjection = true,
                        isAccessibilityConnected = AnswerFillAccessibilityService.instance != null,
                        isFullAutomationActive = currentSettings.fullAutomationEnabled,
                        lastStatusMessage = if (currentSettings.fullAutomationEnabled) {
                            "Full Automation đang chạy (ABCD & Đúng/Sai)"
                        } else {
                            "Bong bóng nổi sẵn sàng (OCR-First)"
                        }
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
                overlayController.updateModeVisuals(
                    paused = false,
                    fullAutomation = currentSettings.fullAutomationEnabled
                )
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
        answerCache.clear()
        runCatching { overlayController.release() }
        runCatching { captureManager.release() }
        runCatching { ocrEngine.close() }
        ServiceStateHolder.resetServiceKeepAccessibility()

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
        overlayController.updateModeVisuals(
            paused = isPaused,
            fullAutomation = currentSettings.fullAutomationEnabled
        )
        if (isPaused) {
            overlayController.collapseToBubble()
        }
        ServiceStateHolder.update {
            it.copy(
                isPaused = isPaused,
                isFullAutomationActive = !isPaused && currentSettings.fullAutomationEnabled,
                lastStatusMessage = when {
                    isPaused -> "Đã tạm dừng quét"
                    currentSettings.fullAutomationEnabled -> "Full Automation đang chạy"
                    else -> "Đang hoạt động (OCR-First)"
                }
            )
        }
        restartAutoScanLoopIfNeeded()
        refreshNotification()
    }

    private fun restartAutoScanLoopIfNeeded() {
        autoScanJob?.cancel()
        val shouldLoop = currentSettings.autoScanEnabled || currentSettings.fullAutomationEnabled
        if (!captureManager.isReady || isPaused || !shouldLoop) return

        autoScanJob = serviceScope.launch {
            while (isActive && !isPaused && (currentSettings.autoScanEnabled || currentSettings.fullAutomationEnabled)) {
                val intervalMs = currentSettings.autoScanIntervalSeconds.coerceIn(2, 30) * 1000L
                delay(intervalMs)
                if (!isPaused && (currentSettings.autoScanEnabled || currentSettings.fullAutomationEnabled)) {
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

                // Auto-scan / Full Automation: kiểm tra thumbnail diff TRƯỚC khi chạy OCR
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

                // Bước 1: Chạy ML Kit OCR (song song nén JPEG nếu người dùng ép Vision để tăng tốc)
                val willDefinitelyUseVision = forceVision ||
                    currentSettings.forceVisionAlways ||
                    !currentSettings.preferOcrFirst

                val (ocrResult, precompressedJpeg) = if (willDefinitelyUseVision) {
                    coroutineScope {
                        val ocrDeferred = async { ocrEngine.recognize(bitmap, currentSettings.ocrLanguage) }
                        val jpegDeferred = async {
                            ImageProcessor.compressToBase64Jpeg(
                                source = bitmap,
                                maxDimensionPx = currentSettings.visionMaxDimensionPx,
                                quality = currentSettings.jpegQuality
                            )
                        }
                        ocrDeferred.await() to jpegDeferred.await()
                    }
                } else {
                    ocrEngine.recognize(bitmap, currentSettings.ocrLanguage) to null
                }

                lastOcrLines = ocrResult.lines
                lastQuestionHash = ocrResult.normalizedHash

                // Bước 2: Phân luồng thông minh OCR-First với LRU Cache 20 câu
                val decision = app.container.routingPolicy.decideWithCache(
                    ocrResult = ocrResult,
                    settings = currentSettings,
                    cache = answerCache,
                    forceVisionByUser = forceVision,
                    bypassCache = bypassCache
                )

                when (decision) {
                    is RoutingDecision.UseCache -> {
                        app.container.settingsRepository.recordBlockedDuplicate()
                        val pct = (decision.similarity * 100).toInt()
                        val parsed = AnswerParser.parse(decision.cachedEntry.answerText)
                        lastParsedAnswer = parsed

                        if (!fromAutoScan) {
                            overlayController.clearFillFeedback()
                            overlayController.showResult(
                                path = ExecutionPath.CACHE,
                                answerText = decision.cachedEntry.answerText,
                                modelLabel = decision.cachedEntry.modelLabel,
                                ocrMs = ocrResult.durationMs,
                                aiMs = 0L,
                                parsedAnswer = parsed,
                                autoFillMode = currentSettings.autoFillMode,
                                fullAutomation = currentSettings.fullAutomationEnabled,
                                note = "Trùng $pct% · 0 token"
                            )
                        }
                        ServiceStateHolder.update {
                            it.copy(
                                lastPath = ExecutionPath.CACHE,
                                lastModelLabel = decision.cachedEntry.modelLabel,
                                lastAnswer = decision.cachedEntry.answerText,
                                lastParsedAnswer = parsed,
                                lastOcrMs = ocrResult.durationMs,
                                lastAiMs = 0L,
                                lastStatusMessage = "Trúng cache ($pct%) · 0 token"
                            )
                        }
                        maybeAutoFill(parsed, ocrResult.normalizedHash, fromAutoScan)
                    }

                    is RoutingDecision.SkipInsufficientOcr -> {
                        if (!fromAutoScan) {
                            overlayController.showError(decision.reason)
                        }
                        ServiceStateHolder.update {
                            it.copy(lastStatusMessage = decision.reason)
                        }
                    }

                    is RoutingDecision.UseOcrText -> {
                        val effectiveFast = currentSettings.fastModeEnabled || currentSettings.fullAutomationEnabled
                        if (fromAutoScan) {
                            overlayController.showLoading(
                                if (currentSettings.fullAutomationEnabled) {
                                    "Full Auto · Đang giải (${ocrResult.durationMs}ms OCR)..."
                                } else {
                                    "Phát hiện câu mới · Gửi OCR + Text..."
                                }
                            )
                        } else {
                            overlayController.showLoading("OCR xong (${ocrResult.durationMs}ms) · Đang hỏi AI...")
                        }
                        val request = PromptBuilder.buildTextRequest(
                            cleanedOcrText = decision.cleanedText,
                            answerMode = currentSettings.answerMode,
                            fastMode = effectiveFast
                        )
                        executeAiRequest(
                            path = ExecutionPath.OCR_TEXT,
                            ocrDurationMs = ocrResult.durationMs,
                            ocrPreview = decision.cleanedText.take(140),
                            normalizedText = TextSimilarity.normalizeForComparison(decision.cleanedText),
                            normalizedHash = ocrResult.normalizedHash,
                            request = request,
                            fromAutoScan = fromAutoScan
                        )
                    }

                    is RoutingDecision.UseVision -> {
                        val effectiveFast = currentSettings.fastModeEnabled || currentSettings.fullAutomationEnabled
                        overlayController.showLoading("Đang gửi ảnh Vision...")
                        val base64Jpeg = precompressedJpeg ?: ImageProcessor.compressToBase64Jpeg(
                            source = bitmap,
                            maxDimensionPx = currentSettings.visionMaxDimensionPx,
                            quality = currentSettings.jpegQuality
                        )
                        val request = PromptBuilder.buildVisionRequest(
                            imageBase64Jpeg = base64Jpeg,
                            supplementalOcrText = decision.supplementalOcrText,
                            answerMode = currentSettings.answerMode,
                            fastMode = effectiveFast
                        )
                        executeAiRequest(
                            path = ExecutionPath.VISION,
                            ocrDurationMs = ocrResult.durationMs,
                            ocrPreview = decision.supplementalOcrText.ifBlank { "[Ảnh / Đồ thị / Công thức]" }.take(140),
                            normalizedText = TextSimilarity.normalizeForComparison(decision.supplementalOcrText),
                            normalizedHash = ocrResult.normalizedHash,
                            request = request,
                            fromAutoScan = fromAutoScan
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
        ocrDurationMs: Long,
        ocrPreview: String,
        normalizedText: String,
        normalizedHash: String,
        request: com.screenlens.ai.domain.model.AiRequest,
        fromAutoScan: Boolean
    ) {
        when (val result = app.container.fallbackExecutor.execute(currentSettings.models, request)) {
            is FallbackResult.Success -> {
                app.container.settingsRepository.recordApiCall(
                    path = path,
                    fallbackTriggered = result.fallbackTriggered
                )
                val parsed = AnswerParser.parse(result.response.text)
                lastParsedAnswer = parsed

                val note = if (result.fallbackTriggered) "Fallback" else null
                overlayController.clearFillFeedback()
                overlayController.showResult(
                    path = path,
                    answerText = result.response.text,
                    modelLabel = result.usedModel.label,
                    ocrMs = ocrDurationMs,
                    aiMs = result.response.latencyMs,
                    parsedAnswer = parsed,
                    autoFillMode = currentSettings.autoFillMode,
                    fullAutomation = currentSettings.fullAutomationEnabled,
                    note = note
                )

                if (normalizedHash.isNotEmpty()) {
                    answerCache.put(
                        CachedOcrEntry(
                            normalizedText = normalizedText,
                            hash = normalizedHash,
                            answerText = result.response.text,
                            modelLabel = result.usedModel.label,
                            path = path,
                            timestampMs = System.currentTimeMillis()
                        )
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
                        fallbackTriggered = result.fallbackTriggered,
                        questionTypeLabel = parsed.displayChipLabel
                    )
                )

                ServiceStateHolder.update {
                    it.copy(
                        lastPath = path,
                        lastModelLabel = result.usedModel.label,
                        lastAnswer = result.response.text,
                        lastParsedAnswer = parsed,
                        lastOcrMs = ocrDurationMs,
                        lastAiMs = result.response.latencyMs,
                        lastStatusMessage = "Hoàn tất (${path.badgeLabel}) · OCR ${ocrDurationMs}ms + AI ${result.response.latencyMs}ms"
                    )
                }

                maybeAutoFill(parsed, normalizedHash, fromAutoScan)
            }

            is FallbackResult.Failure -> {
                overlayController.showError(result.message)
                ServiceStateHolder.update {
                    it.copy(lastStatusMessage = result.message.lines().firstOrNull().orEmpty())
                }
            }
        }
    }

    private suspend fun maybeAutoFill(
        parsed: ParsedAnswer,
        questionHash: String,
        fromAutoScan: Boolean
    ) {
        if (isPaused) return
        val fullAuto = currentSettings.fullAutomationEnabled
        val shouldAutoSelect = fullAuto || currentSettings.autoFillMode == AutoFillMode.AUTO_SELECT
        if (!shouldAutoSelect) return

        // Chống bấm lặp lại cùng 1 câu hỏi liên tiếp
        if (questionHash.isNotEmpty() && questionHash == lastFilledQuestionHash) {
            return
        }

        // Phiên bản v1.1 chỉ tự động điền ABCD & Đúng/Sai
        if (!parsed.isAutoFillSupportedV1) {
            val msg = "Câu tự luận · Tự động điền sẽ hỗ trợ ở bản sau"
            overlayController.showFillFeedback(msg, isSuccess = false, isWarning = true)
            ServiceStateHolder.update { it.copy(lastFillMessage = msg) }
            return
        }

        if (parsed.confidence < currentSettings.autoFillMinConfidence) {
            val pct = (parsed.confidence * 100).toInt()
            val msg = "Độ tin cậy thấp ($pct%) · Bấm nút Điền để xác nhận tay"
            overlayController.showFillFeedback(msg, isSuccess = false, isWarning = true)
            return
        }

        val waitMs = currentSettings.fullAutomationDelayMs.coerceIn(250, 2000).toLong()
        delay(waitMs)
        if (isPaused) return

        performFillAnswer(
            parsed = parsed,
            questionHash = questionHash,
            fromFullAutomation = fullAuto || fromAutoScan
        )
    }

    private suspend fun performFillAnswer(
        parsed: ParsedAnswer,
        questionHash: String,
        fromFullAutomation: Boolean
    ) {
        if (!fillMutex.tryLock()) return
        try {
            val result = answerFillCoordinator.fillAnswer(
                parsedAnswer = parsed,
                ocrLines = lastOcrLines,
                minMatchScore = currentSettings.autoFillMinConfidence,
                hideOverlayTemporarily = { hidden -> overlayController.setTemporaryHidden(hidden) }
            )

            when (result) {
                is FillResult.SelectedOption -> {
                    if (questionHash.isNotEmpty()) {
                        lastFilledQuestionHash = questionHash
                    }
                    val msg = "✓ Đã chọn ${result.label} (${result.method.label})"
                    overlayController.showFillFeedback(msg, isSuccess = true)
                    ServiceStateHolder.update {
                        it.copy(
                            lastFillMessage = msg,
                            lastStatusMessage = msg
                        )
                    }

                    // Full Automation: tùy chọn tự bấm nút chuyển câu ("Tiếp theo / Next")
                    if (fromFullAutomation &&
                        currentSettings.fullAutomationEnabled &&
                        currentSettings.fullAutomationAutoNext &&
                        !isPaused
                    ) {
                        delay(450)
                        if (!isPaused) {
                            val movedNext = answerFillCoordinator.tryClickNextQuestion { hidden ->
                                overlayController.setTemporaryHidden(hidden)
                            }
                            if (movedNext) {
                                lastThumbnail = null
                                overlayController.showFillFeedback(
                                    "✓ Đã chọn ${result.label} · Đã chuyển câu tiếp",
                                    isSuccess = true
                                )
                            }
                        }
                    }
                }

                is FillResult.UnsupportedQuestionType -> {
                    overlayController.showFillFeedback(result.message, isSuccess = false, isWarning = true)
                    ServiceStateHolder.update { it.copy(lastFillMessage = result.message) }
                }

                FillResult.NeedsAccessibilityPermission -> {
                    val msg = "Cần bật Trợ năng (Accessibility) trong Cài đặt để điền đáp án"
                    overlayController.showFillFeedback(msg, isSuccess = false, isWarning = true)
                    ServiceStateHolder.update {
                        it.copy(
                            isAccessibilityConnected = false,
                            lastFillMessage = msg
                        )
                    }
                }

                is FillResult.TargetNotFound -> {
                    overlayController.showFillFeedback(result.reason, isSuccess = false, isWarning = true)
                    ServiceStateHolder.update { it.copy(lastFillMessage = result.reason) }
                }

                is FillResult.Failed -> {
                    overlayController.showFillFeedback(result.reason, isSuccess = false)
                    ServiceStateHolder.update { it.copy(lastFillMessage = result.reason) }
                }
            }
        } finally {
            fillMutex.unlock()
        }
    }

    private suspend fun captureCleanScreen(): Bitmap? {
        overlayController.setTemporaryHidden(true)
        // Fast Mode giảm thời gian chờ compositor từ 110ms xuống 65ms
        val hideDelayMs = if (currentSettings.fastModeEnabled) 65L else 110L
        delay(hideDelayMs)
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
            currentSettings.fullAutomationEnabled -> getString(
                R.string.notification_text_full_auto,
                currentSettings.autoScanIntervalSeconds
            )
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
