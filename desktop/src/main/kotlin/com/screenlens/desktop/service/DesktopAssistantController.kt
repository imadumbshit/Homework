package com.screenlens.desktop.service

import com.screenlens.ai.data.remote.MultiProviderAiClient
import com.screenlens.ai.domain.ai.AiFallbackExecutor
import com.screenlens.ai.domain.ai.PromptBuilder
import com.screenlens.ai.domain.model.AppSettings
import com.screenlens.ai.domain.model.CachedOcrEntry
import com.screenlens.ai.domain.model.DailyUsageStats
import com.screenlens.ai.domain.model.ExecutionPath
import com.screenlens.ai.domain.model.FallbackResult
import com.screenlens.ai.domain.model.ModelConfig
import com.screenlens.ai.domain.model.OcrResult
import com.screenlens.ai.domain.model.RoutingDecision
import com.screenlens.ai.domain.model.ScanHistoryItem
import com.screenlens.ai.domain.ocr.TextSimilarity
import com.screenlens.ai.domain.ocr.ThumbnailDiffDetector
import com.screenlens.ai.domain.routing.RoutingPolicy
import com.screenlens.desktop.data.DesktopImageProcessor
import com.screenlens.desktop.data.DesktopOcrEngine
import com.screenlens.desktop.data.DesktopPreferences
import com.screenlens.desktop.data.DesktopSettingsRepository
import com.screenlens.desktop.data.OcrEngineStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.awt.Rectangle
import java.awt.image.BufferedImage
import java.io.Closeable
import java.io.File
import java.util.UUID

data class DesktopLiveState(
    val isScanning: Boolean = false,
    val isPaused: Boolean = false,
    val isBubbleVisible: Boolean = false,
    val isRegionPickerOpen: Boolean = false,
    val lastPath: ExecutionPath? = null,
    val lastModelLabel: String? = null,
    val lastAnswer: String? = null,
    val lastOcrPreview: String = "",
    val lastLatencyMs: Long = 0L,
    val lastFallbackTriggered: Boolean = false,
    val lastError: String? = null,
    val lastStatusMessage: String = "Sẵn sàng quét OCR-First trên PC",
    val canRetryWithVision: Boolean = false,
    val monitors: List<ScreenMonitorInfo> = emptyList(),
    val ocrEngineStatus: OcrEngineStatus = OcrEngineStatus(
        available = false,
        statusNote = "Đang kiểm tra Tesseract OCR..."
    ),
    val hotkeyStatus: HotkeyStatus = HotkeyStatus(
        active = false,
        message = "Đang khởi tạo phím tắt..."
    ),
    val configPath: String = ""
)

/**
 * Bộ điều phối trung tâm cho ứng dụng ScreenLens AI trên PC.
 * Tái sử dụng hoàn toàn logic từ module :shared:
 * - ThumbnailDiffDetector (32x32 grayscale trước khi OCR)
 * - RoutingPolicy (Cache >=90% vs OCR+Text vs Vision Fallback)
 * - PromptBuilder (prompt tối giản token tiếng Việt)
 * - AiFallbackExecutor + MultiProviderAiClient (Fallback 429/Timeout/5xx + cooldown)
 */
class DesktopAssistantController(
    val settingsRepository: DesktopSettingsRepository = DesktopSettingsRepository(),
    private val ocrEngine: DesktopOcrEngine = DesktopOcrEngine(),
    private val routingPolicy: RoutingPolicy = RoutingPolicy(),
    private val fallbackExecutor: AiFallbackExecutor = AiFallbackExecutor(MultiProviderAiClient()),
    private val configFilePath: String = DesktopSettingsRepository.defaultStorageFile().absolutePath
) : Closeable {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val scanMutex = Mutex()

    private val _liveState = MutableStateFlow(
        DesktopLiveState(
            monitors = DesktopScreenCapture.listMonitors(),
            configPath = configFilePath
        )
    )
    val liveState: StateFlow<DesktopLiveState> = _liveState.asStateFlow()

    val settingsState: StateFlow<AppSettings> = settingsRepository.settingsFlow
        .stateIn(scope, SharingStarted.Eagerly, settingsRepository.currentSnapshot)

    val desktopPrefsState: StateFlow<DesktopPreferences> = settingsRepository.desktopPrefsFlow
        .stateIn(scope, SharingStarted.Eagerly, settingsRepository.currentDesktopPrefs)

    val usageState: StateFlow<DailyUsageStats> = settingsRepository.usageFlow
        .stateIn(
            scope,
            SharingStarted.Eagerly,
            DailyUsageStats(dateKey = "", dailyTotalQuotaEstimate = 500)
        )

    val historyState: StateFlow<List<ScanHistoryItem>> = settingsRepository.historyFlow
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private var lastThumbnail: IntArray? = null
    private var lastCacheEntry: CachedOcrEntry? = null
    private var lastCapturedImage: BufferedImage? = null
    private var autoScanJob: Job? = null
    private var settingsWatchJob: Job? = null

    /** Callback ẩn/hiện cửa sổ bong bóng khi chụp để tránh chụp dính chính nó */
    var onTemporarilyHideBubble: ((Boolean) -> Unit)? = null

    /** Callback hiển thị toast/notice nhẹ trong UI */
    var onUserNotice: ((String) -> Unit)? = null

    init {
        refreshEnvironment()
        val initialBubble = settingsRepository.currentDesktopPrefs.bubbleVisibleOnLaunch
        _liveState.update { it.copy(isBubbleVisible = initialBubble) }

        settingsWatchJob = scope.launch {
            settingsRepository.settingsFlow.collectLatest { settings ->
                restartAutoScanLoopIfNeeded(settings)
            }
        }
    }

    fun refreshEnvironment() {
        scope.launch {
            val monitors = DesktopScreenCapture.listMonitors()
            val ocrStatus = withContext(Dispatchers.IO) {
                ocrEngine.probe(settingsRepository.currentDesktopPrefs.tesseractPath)
            }
            _liveState.update {
                it.copy(
                    monitors = monitors,
                    ocrEngineStatus = ocrStatus
                )
            }
        }
    }

    fun updateHotkeyStatus(status: HotkeyStatus) {
        _liveState.update { it.copy(hotkeyStatus = status) }
    }

    fun setBubbleVisible(visible: Boolean) {
        _liveState.update { it.copy(isBubbleVisible = visible) }
    }

    fun toggleBubbleVisible() {
        val next = !_liveState.value.isBubbleVisible
        setBubbleVisible(next)
    }

    fun setRegionPickerOpen(open: Boolean) {
        _liveState.update { it.copy(isRegionPickerOpen = open) }
    }

    fun togglePause() {
        val nextPaused = !_liveState.value.isPaused
        _liveState.update {
            it.copy(
                isPaused = nextPaused,
                lastStatusMessage = if (nextPaused) "Đã tạm dừng Auto-scan" else "Đã tiếp tục hoạt động"
            )
        }
        restartAutoScanLoopIfNeeded(settingsState.value)
    }

    fun scanActiveScreen(forceVision: Boolean = false, bypassCache: Boolean = true) {
        if (_liveState.value.isPaused && !bypassCache) return
        scope.launch {
            performScreenCaptureAndScan(
                rect = null,
                forceVision = forceVision,
                fromAutoScan = false,
                bypassCache = bypassCache
            )
        }
    }

    fun scanRegion(rect: Rectangle, forceVision: Boolean = false) {
        _liveState.update { it.copy(isRegionPickerOpen = false) }
        if (rect.width < 12 || rect.height < 12) {
            _liveState.update { it.copy(lastStatusMessage = "Vùng chọn quá nhỏ, đã hủy.") }
            return
        }
        scope.launch {
            performScreenCaptureAndScan(
                rect = rect,
                forceVision = forceVision,
                fromAutoScan = false,
                bypassCache = true
            )
        }
    }

    fun scanClipboardImage(forceVision: Boolean = false) {
        scope.launch {
            val image = DesktopScreenCapture.readImageFromClipboard()
            if (image == null) {
                val msg = "Clipboard hiện không có ảnh. Hãy chụp bằng Win+Shift+S hoặc chọn vùng."
                _liveState.update { it.copy(lastStatusMessage = msg, lastError = msg) }
                onUserNotice?.invoke(msg)
                return@launch
            }
            processImage(
                image = image,
                forceVision = forceVision,
                fromAutoScan = false,
                bypassCache = true
            )
        }
    }

    fun scanImageFile(file: File, forceVision: Boolean = false) {
        scope.launch {
            val image = withContext(Dispatchers.IO) { DesktopScreenCapture.readImageFile(file) }
            if (image == null) {
                val msg = "Không đọc được file ảnh: ${file.name}"
                _liveState.update { it.copy(lastStatusMessage = msg, lastError = msg) }
                onUserNotice?.invoke(msg)
                return@launch
            }
            processImage(
                image = image,
                forceVision = forceVision,
                fromAutoScan = false,
                bypassCache = true
            )
        }
    }

    fun retryLastWithVision() {
        val last = lastCapturedImage
        if (last == null) {
            scanActiveScreen(forceVision = true, bypassCache = true)
            return
        }
        scope.launch {
            processImage(
                image = last,
                forceVision = true,
                fromAutoScan = false,
                bypassCache = true
            )
        }
    }

    fun copyLastAnswer(): Boolean {
        val answer = _liveState.value.lastAnswer?.takeIf { it.isNotBlank() } ?: return false
        val ok = DesktopScreenCapture.copyTextToClipboard(answer)
        if (ok) {
            onUserNotice?.invoke("Đã sao chép đáp án vào clipboard")
        }
        return ok
    }

    fun copyText(text: String) {
        if (DesktopScreenCapture.copyTextToClipboard(text)) {
            onUserNotice?.invoke("Đã sao chép")
        }
    }

    // ---------- Settings mutations ----------

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        scope.launch { settingsRepository.updateSettings(transform) }
    }

    fun updateDesktopPrefs(transform: (DesktopPreferences) -> DesktopPreferences) {
        scope.launch {
            settingsRepository.updateDesktopPrefs(transform)
            val ocrStatus = withContext(Dispatchers.IO) {
                ocrEngine.probe(settingsRepository.currentDesktopPrefs.tesseractPath)
            }
            _liveState.update { it.copy(ocrEngineStatus = ocrStatus) }
        }
    }

    fun saveModel(model: ModelConfig) {
        scope.launch { settingsRepository.saveModel(model) }
    }

    fun deleteModel(modelId: String) {
        scope.launch { settingsRepository.deleteModel(modelId) }
    }

    fun moveModel(modelId: String, direction: Int) {
        scope.launch { settingsRepository.moveModel(modelId, direction) }
    }

    fun toggleModelEnabled(modelId: String, enabled: Boolean) {
        scope.launch { settingsRepository.toggleModelEnabled(modelId, enabled) }
    }

    fun resetTodayUsage() {
        scope.launch { settingsRepository.resetTodayUsage() }
    }

    fun clearHistory() {
        scope.launch { settingsRepository.clearHistory() }
    }

    // ---------- Internal pipeline ----------

    private fun restartAutoScanLoopIfNeeded(settings: AppSettings) {
        autoScanJob?.cancel()
        if (!settings.autoScanEnabled || _liveState.value.isPaused) return

        val intervalMs = settings.autoScanIntervalSeconds.coerceIn(2, 30) * 1000L
        autoScanJob = scope.launch {
            while (isActive) {
                delay(intervalMs)
                if (!_liveState.value.isPaused && !_liveState.value.isRegionPickerOpen) {
                    performScreenCaptureAndScan(
                        rect = null,
                        forceVision = false,
                        fromAutoScan = true,
                        bypassCache = false
                    )
                }
            }
        }
    }

    internal suspend fun performScreenCaptureAndScan(
        rect: Rectangle?,
        forceVision: Boolean,
        fromAutoScan: Boolean,
        bypassCache: Boolean
    ) {
        if (!scanMutex.tryLock()) return
        try {
            val prefs = settingsRepository.currentDesktopPrefs
            val shouldHide = prefs.hideBubbleDuringCapture && _liveState.value.isBubbleVisible
            if (shouldHide) {
                onTemporarilyHideBubble?.invoke(true)
                delay(120L)
            }
            val captured = try {
                withContext(Dispatchers.IO) {
                    if (rect != null) {
                        DesktopScreenCapture.captureRect(rect)
                    } else {
                        DesktopScreenCapture.captureMonitor(prefs.selectedScreenIndex)
                    }
                }
            } finally {
                if (shouldHide) {
                    onTemporarilyHideBubble?.invoke(false)
                }
            }

            processImageLocked(
                image = captured,
                forceVision = forceVision,
                fromAutoScan = fromAutoScan,
                bypassCache = bypassCache
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val msg = "Không chụp được màn hình: ${t.message ?: t.javaClass.simpleName}"
            _liveState.update {
                it.copy(
                    isScanning = false,
                    lastError = msg,
                    lastStatusMessage = msg
                )
            }
        } finally {
            scanMutex.unlock()
        }
    }

    suspend fun processImage(
        image: BufferedImage,
        forceVision: Boolean = false,
        fromAutoScan: Boolean = false,
        bypassCache: Boolean = true
    ) {
        if (!scanMutex.tryLock()) return
        try {
            processImageLocked(image, forceVision, fromAutoScan, bypassCache)
        } finally {
            scanMutex.unlock()
        }
    }

    private suspend fun processImageLocked(
        image: BufferedImage,
        forceVision: Boolean,
        fromAutoScan: Boolean,
        bypassCache: Boolean
    ) {
        val settings = settingsRepository.currentSnapshot
        val desktopPrefs = settingsRepository.currentDesktopPrefs

        // Auto-scan an toàn: so sánh thumbnail 32x32 trước khi chạy OCR
        val thumb = DesktopImageProcessor.toGrayscaleThumbnail(image)
        if (fromAutoScan && !ThumbnailDiffDetector.hasSignificantChange(
                previous = lastThumbnail,
                current = thumb,
                threshold = settings.thumbnailDiffThreshold
            )
        ) {
            return
        }
        lastThumbnail = thumb
        lastCapturedImage = image

        _liveState.update {
            it.copy(
                isScanning = true,
                lastError = null,
                canRetryWithVision = true,
                lastStatusMessage = if (forceVision) "Đang nén ảnh gửi Vision..." else "Đang chạy OCR cục bộ..."
            )
        }

        try {
            val startedAt = System.currentTimeMillis()
            val ocrResult = if (forceVision || settings.forceVisionAlways) {
                OcrResult(
                    rawText = "",
                    cleanedText = "",
                    normalizedHash = "",
                    charCount = 0,
                    averageConfidence = 0f,
                    textDensity = 0f,
                    blockCount = 0,
                    durationMs = 0L
                )
            } else {
                ocrEngine.recognize(
                    image = image,
                    language = settings.ocrLanguage,
                    customPath = desktopPrefs.tesseractPath
                )
            }

            val decision = routingPolicy.decide(
                ocrResult = ocrResult,
                settings = settings,
                lastCache = lastCacheEntry,
                forceVisionByUser = forceVision,
                bypassCache = bypassCache
            )

            when (decision) {
                is RoutingDecision.UseCache -> {
                    settingsRepository.recordBlockedDuplicate()
                    val pct = (decision.similarity * 100).toInt()
                    _liveState.update {
                        it.copy(
                            isScanning = false,
                            lastPath = ExecutionPath.CACHE,
                            lastModelLabel = decision.cachedEntry.modelLabel,
                            lastAnswer = decision.cachedEntry.answerText,
                            lastOcrPreview = ocrResult.cleanedText.take(220),
                            lastLatencyMs = System.currentTimeMillis() - startedAt,
                            lastFallbackTriggered = false,
                            lastError = null,
                            lastStatusMessage = "Đã chặn gọi API trùng ($pct%)"
                        )
                    }
                }

                is RoutingDecision.SkipInsufficientOcr -> {
                    val hint = if (!_liveState.value.ocrEngineStatus.available) {
                        "${decision.reason} (Chưa cài Tesseract OCR trên máy)."
                    } else {
                        decision.reason
                    }
                    _liveState.update {
                        it.copy(
                            isScanning = false,
                            lastOcrPreview = ocrResult.cleanedText.take(220),
                            lastError = hint,
                            lastStatusMessage = hint
                        )
                    }
                }

                is RoutingDecision.UseOcrText -> {
                    _liveState.update {
                        it.copy(lastStatusMessage = "OCR rõ ràng → đang gọi model text...")
                    }
                    val request = PromptBuilder.buildTextRequest(
                        cleanedOcrText = decision.cleanedText,
                        answerMode = settings.answerMode
                    )
                    handleFallbackResult(
                        path = ExecutionPath.OCR_TEXT,
                        result = fallbackExecutor.execute(settings.models, request),
                        ocrText = decision.cleanedText,
                        reasonNote = decision.reason
                    )
                }

                is RoutingDecision.UseVision -> {
                    _liveState.update {
                        it.copy(lastStatusMessage = "Vision Fallback (${decision.reason})...")
                    }
                    val jpegBase64 = withContext(Dispatchers.Default) {
                        DesktopImageProcessor.encodeJpegBase64(
                            source = image,
                            maxDimensionPx = settings.visionMaxDimensionPx,
                            quality = settings.jpegQuality
                        )
                    }
                    val request = PromptBuilder.buildVisionRequest(
                        imageBase64Jpeg = jpegBase64,
                        supplementalOcrText = decision.supplementalOcrText,
                        answerMode = settings.answerMode
                    )
                    handleFallbackResult(
                        path = ExecutionPath.VISION,
                        result = fallbackExecutor.execute(settings.models, request),
                        ocrText = decision.supplementalOcrText,
                        reasonNote = decision.reason
                    )
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val msg = "Lỗi xử lý: ${t.message ?: t.javaClass.simpleName}"
            _liveState.update {
                it.copy(
                    isScanning = false,
                    lastError = msg,
                    lastStatusMessage = msg
                )
            }
        }
    }

    private suspend fun handleFallbackResult(
        path: ExecutionPath,
        result: FallbackResult,
        ocrText: String,
        reasonNote: String
    ) {
        when (result) {
            is FallbackResult.Success -> {
                val normalized = TextSimilarity.normalizeForComparison(ocrText)
                val hash = if (normalized.isNotEmpty()) TextSimilarity.sha256(normalized) else ""
                if (normalized.isNotEmpty()) {
                    lastCacheEntry = CachedOcrEntry(
                        normalizedText = normalized,
                        hash = hash,
                        answerText = result.response.text,
                        modelLabel = result.usedModel.label,
                        path = path,
                        timestampMs = System.currentTimeMillis()
                    )
                }

                settingsRepository.recordApiCall(
                    path = path,
                    fallbackTriggered = result.fallbackTriggered
                )
                settingsRepository.addHistoryItem(
                    ScanHistoryItem(
                        id = UUID.randomUUID().toString(),
                        timestampMs = System.currentTimeMillis(),
                        path = path,
                        answerText = result.response.text,
                        ocrPreview = ocrText.take(220),
                        modelLabel = result.usedModel.label,
                        latencyMs = result.response.latencyMs,
                        fallbackTriggered = result.fallbackTriggered
                    )
                )

                val statusMsg = buildString {
                    append("Hoàn tất · ${path.badgeLabel} · ${result.usedModel.label}")
                    append(" · ${result.response.latencyMs}ms")
                    if (result.fallbackTriggered) append(" (Fallback)")
                }
                _liveState.update {
                    it.copy(
                        isScanning = false,
                        lastPath = path,
                        lastModelLabel = result.usedModel.label,
                        lastAnswer = result.response.text,
                        lastOcrPreview = ocrText.take(220),
                        lastLatencyMs = result.response.latencyMs,
                        lastFallbackTriggered = result.fallbackTriggered,
                        lastError = null,
                        lastStatusMessage = statusMsg
                    )
                }
            }

            is FallbackResult.Failure -> {
                val msg = "${result.message}\n($reasonNote)"
                _liveState.update {
                    it.copy(
                        isScanning = false,
                        lastOcrPreview = ocrText.take(220),
                        lastError = msg,
                        lastStatusMessage = result.message.lineSequence().firstOrNull().orEmpty()
                    )
                }
            }
        }
    }

    override fun close() {
        autoScanJob?.cancel()
        settingsWatchJob?.cancel()
        scope.cancel()
    }
}
