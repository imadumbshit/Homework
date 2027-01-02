package com.screenlens.desktop.service

import com.screenlens.ai.data.remote.MultiProviderAiClient
import com.screenlens.ai.domain.ai.AiFallbackExecutor
import com.screenlens.ai.domain.ai.AnswerParser
import com.screenlens.ai.domain.ai.ParsedAnswer
import com.screenlens.ai.domain.ai.PromptBuilder
import com.screenlens.ai.domain.model.AppSettings
import com.screenlens.ai.domain.model.AutoFillMode
import com.screenlens.ai.domain.model.CachedOcrEntry
import com.screenlens.ai.domain.model.DailyUsageStats
import com.screenlens.ai.domain.model.ExecutionPath
import com.screenlens.ai.domain.model.FallbackResult
import com.screenlens.ai.domain.model.ModelConfig
import com.screenlens.ai.domain.model.OcrResult
import com.screenlens.ai.domain.model.OcrTextLine
import com.screenlens.ai.domain.model.RoutingDecision
import com.screenlens.ai.domain.model.ScanHistoryItem
import com.screenlens.ai.domain.ocr.LruOcrAnswerCache
import com.screenlens.ai.domain.ocr.TextSimilarity
import com.screenlens.ai.domain.ocr.ThumbnailDiffDetector
import com.screenlens.ai.domain.routing.RoutingPolicy
import com.screenlens.desktop.data.DesktopImageProcessor
import com.screenlens.desktop.data.DesktopOcrEngine
import com.screenlens.desktop.data.DesktopPreferences
import com.screenlens.desktop.data.DesktopSettingsRepository
import com.screenlens.desktop.data.OcrEngineStatus
import com.screenlens.desktop.service.autofill.DesktopAnswerFillCoordinator
import com.screenlens.desktop.service.autofill.DesktopFillResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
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
    val isFullAutomationActive: Boolean = false,
    val lastPath: ExecutionPath? = null,
    val lastModelLabel: String? = null,
    val lastAnswer: String? = null,
    val lastParsedAnswer: ParsedAnswer? = null,
    val lastFillMessage: String? = null,
    val lastFillSuccess: Boolean = false,
    val canFillLastAnswer: Boolean = false,
    val lastOcrPreview: String = "",
    val lastOcrMs: Long = 0L,
    val lastAiMs: Long = 0L,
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
 * Bộ điều phối trung tâm cho ứng dụng ScreenLens AI trên PC (v1.1.0):
 * - Dùng chung toàn bộ lõi :shared (LRU Cache 20 câu, AnswerParser ABCD/Đúng-Sai, Fast Mode Prompt, HTTP/2 Pool)
 * - Tự động điền đáp án ABCD & Đúng/Sai qua DesktopAnswerFillCoordinator (Tesseract TSV box + Robot click)
 * - Chế độ Full Automation tự động toàn bộ có chống bấm lặp & tạm dừng 1 chạm
 */
class DesktopAssistantController(
    val settingsRepository: DesktopSettingsRepository = DesktopSettingsRepository(),
    private val ocrEngine: DesktopOcrEngine = DesktopOcrEngine(),
    private val routingPolicy: RoutingPolicy = RoutingPolicy(),
    private val fallbackExecutor: AiFallbackExecutor = AiFallbackExecutor(MultiProviderAiClient()),
    private val answerFillCoordinator: DesktopAnswerFillCoordinator = DesktopAnswerFillCoordinator(),
    private val configFilePath: String = DesktopSettingsRepository.defaultStorageFile().absolutePath
) : Closeable {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val scanMutex = Mutex()
    private val fillMutex = Mutex()
    private val answerCache = LruOcrAnswerCache(maxEntries = 20)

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
    private var lastCapturedImage: BufferedImage? = null
    private var lastCaptureBounds: Rectangle? = null
    private var lastOcrLines: List<OcrTextLine> = emptyList()
    private var lastQuestionHash: String = ""
    private var lastFilledQuestionHash: String = ""
    private var lastParsedAnswer: ParsedAnswer? = null

    private var autoScanJob: Job? = null
    private var settingsWatchJob: Job? = null

    /** Callback ẩn/hiện cửa sổ bong bóng khi chụp/click để tránh tự va chạm */
    var onTemporarilyHideBubble: ((Boolean) -> Unit)? = null

    /** Callback hiển thị toast/notice nhẹ trong UI */
    var onUserNotice: ((String) -> Unit)? = null

    init {
        refreshEnvironment()
        val initialBubble = settingsRepository.currentDesktopPrefs.bubbleVisibleOnLaunch
        _liveState.update { it.copy(isBubbleVisible = initialBubble) }

        settingsWatchJob = scope.launch {
            settingsRepository.settingsFlow.collectLatest { settings ->
                _liveState.update {
                    it.copy(isFullAutomationActive = settings.fullAutomationEnabled && !it.isPaused)
                }
                restartAutoScanLoopIfNeeded(settings)
            }
        }
    }

    fun refreshEnvironment() {
        scope.launch {
            val monitors = DesktopScreenCapture.listMonitors()
            val ocrStatus = withContext(Dispatchers.IO) {
                ocrEngine.probe(settingsRepository.currentDesktopPrefs.tesseractPath, forceRefresh = true)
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
        val fullAuto = settingsState.value.fullAutomationEnabled
        _liveState.update {
            it.copy(
                isPaused = nextPaused,
                isFullAutomationActive = !nextPaused && fullAuto,
                lastStatusMessage = when {
                    nextPaused -> "Đã tạm dừng quét / tự động"
                    fullAuto -> "Full Automation đang chạy (ABCD & Đúng/Sai)"
                    else -> "Đã tiếp tục hoạt động"
                }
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
                captureBounds = null,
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
                captureBounds = null,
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
                captureBounds = lastCaptureBounds,
                forceVision = true,
                fromAutoScan = false,
                bypassCache = true
            )
        }
    }

    fun fillLastAnswer() {
        val parsed = lastParsedAnswer ?: return
        scope.launch {
            performFillAnswer(
                parsed = parsed,
                questionHash = lastQuestionHash,
                fromFullAutomation = false
            )
        }
    }

    fun copyLastAnswer(): Boolean {
        val answer = _liveState.value.lastAnswer?.takeIf { it.isNotBlank() } ?: return false
        val ok = DesktopScreenCapture.copyTextToClipboard(answer.replace("**", "").trim())
        if (ok) {
            onUserNotice?.invoke("Đã sao chép đáp án vào clipboard")
        }
        return ok
    }

    fun copyText(text: String) {
        if (DesktopScreenCapture.copyTextToClipboard(text.replace("**", "").trim())) {
            onUserNotice?.invoke("Đã sao chép")
        }
    }

    // ---------- Settings mutations ----------

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        scope.launch { settingsRepository.updateSettings(transform) }
    }

    fun setFullAutomationEnabled(enabled: Boolean) {
        updateSettings { current ->
            current.copy(
                fullAutomationEnabled = enabled,
                autoScanEnabled = if (enabled) true else current.autoScanEnabled,
                autoFillMode = if (enabled && current.autoFillMode == AutoFillMode.DISABLED) {
                    AutoFillMode.AUTO_SELECT
                } else {
                    current.autoFillMode
                }
            )
        }
    }

    fun setAutoFillMode(mode: AutoFillMode) {
        updateSettings { current ->
            current.copy(
                autoFillMode = mode,
                fullAutomationEnabled = if (mode == AutoFillMode.DISABLED) false else current.fullAutomationEnabled
            )
        }
    }

    fun updateDesktopPrefs(transform: (DesktopPreferences) -> DesktopPreferences) {
        scope.launch {
            settingsRepository.updateDesktopPrefs(transform)
            val ocrStatus = withContext(Dispatchers.IO) {
                ocrEngine.probe(settingsRepository.currentDesktopPrefs.tesseractPath, forceRefresh = true)
            }
            _liveState.update { it.copy(ocrEngineStatus = ocrStatus) }
        }
    }

    fun saveModel(model: ModelConfig) {
        scope.launch {
            settingsRepository.saveModel(model)
            fallbackExecutor.clearCooldowns()
        }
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
        val shouldLoop = settings.autoScanEnabled || settings.fullAutomationEnabled
        if (!shouldLoop || _liveState.value.isPaused) return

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
            val settings = settingsRepository.currentSnapshot
            val prefs = settingsRepository.currentDesktopPrefs
            val shouldHide = prefs.hideBubbleDuringCapture && _liveState.value.isBubbleVisible
            if (shouldHide) {
                onTemporarilyHideBubble?.invoke(true)
                delay(if (settings.fastModeEnabled) 65L else 120L)
            }
            val captureResult = try {
                withContext(Dispatchers.IO) {
                    if (rect != null) {
                        ScreenCaptureResult(
                            image = DesktopScreenCapture.captureRect(rect),
                            bounds = rect
                        )
                    } else {
                        DesktopScreenCapture.captureMonitorWithBounds(prefs.selectedScreenIndex)
                    }
                }
            } finally {
                if (shouldHide) {
                    onTemporarilyHideBubble?.invoke(false)
                }
            }

            processImageLocked(
                image = captureResult.image,
                captureBounds = captureResult.bounds,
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
        captureBounds: Rectangle? = null,
        forceVision: Boolean = false,
        fromAutoScan: Boolean = false,
        bypassCache: Boolean = true
    ) {
        if (!scanMutex.tryLock()) return
        try {
            processImageLocked(image, captureBounds, forceVision, fromAutoScan, bypassCache)
        } finally {
            scanMutex.unlock()
        }
    }

    private suspend fun processImageLocked(
        image: BufferedImage,
        captureBounds: Rectangle?,
        forceVision: Boolean,
        fromAutoScan: Boolean,
        bypassCache: Boolean
    ) {
        val settings = settingsRepository.currentSnapshot
        val desktopPrefs = settingsRepository.currentDesktopPrefs

        // Auto-scan / Full Automation an toàn: so sánh thumbnail 32x32 trực tiếp trước khi OCR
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
        lastCaptureBounds = captureBounds

        _liveState.update {
            it.copy(
                isScanning = true,
                lastError = null,
                lastFillMessage = null,
                canRetryWithVision = true,
                lastStatusMessage = when {
                    forceVision -> "Đang nén ảnh gửi Vision..."
                    settings.fullAutomationEnabled && fromAutoScan -> "Full Auto · Đang quét OCR cục bộ..."
                    else -> "Đang chạy OCR cục bộ..."
                }
            )
        }

        try {
            val willDefinitelyUseVision = forceVision ||
                settings.forceVisionAlways ||
                !settings.preferOcrFirst
            val needOcrForFill = captureBounds != null &&
                (settings.fullAutomationEnabled || settings.autoFillMode != AutoFillMode.DISABLED)

            // Nếu ép Vision nhưng vẫn bật điền đáp án, chạy song song OCR (để lấy tọa độ) + nén JPEG
            val (ocrResult, precompressedJpeg) = if (willDefinitelyUseVision) {
                coroutineScope {
                    val jpegDeferred = async(Dispatchers.Default) {
                        DesktopImageProcessor.encodeJpegBase64(
                            source = image,
                            maxDimensionPx = settings.visionMaxDimensionPx,
                            quality = settings.jpegQuality
                        )
                    }
                    val ocrDeferred = if (needOcrForFill && _liveState.value.ocrEngineStatus.available) {
                        async {
                            ocrEngine.recognize(
                                image = image,
                                language = settings.ocrLanguage,
                                customPath = desktopPrefs.tesseractPath
                            )
                        }
                    } else {
                        null
                    }
                    val ocr = ocrDeferred?.await() ?: OcrResult(
                        rawText = "",
                        cleanedText = "",
                        normalizedHash = "",
                        charCount = 0,
                        averageConfidence = 0f,
                        textDensity = 0f,
                        blockCount = 0,
                        durationMs = 0L
                    )
                    ocr to jpegDeferred.await()
                }
            } else {
                ocrEngine.recognize(
                    image = image,
                    language = settings.ocrLanguage,
                    customPath = desktopPrefs.tesseractPath
                ) to null
            }

            lastOcrLines = ocrResult.lines
            lastQuestionHash = ocrResult.normalizedHash

            val decision = routingPolicy.decideWithCache(
                ocrResult = ocrResult,
                settings = settings,
                cache = answerCache,
                forceVisionByUser = forceVision,
                bypassCache = bypassCache
            )

            val effectiveFast = settings.fastModeEnabled || settings.fullAutomationEnabled

            when (decision) {
                is RoutingDecision.UseCache -> {
                    settingsRepository.recordBlockedDuplicate()
                    val pct = (decision.similarity * 100).toInt()
                    val parsed = AnswerParser.parse(decision.cachedEntry.answerText)
                    lastParsedAnswer = parsed

                    _liveState.update {
                        it.copy(
                            isScanning = false,
                            lastPath = ExecutionPath.CACHE,
                            lastModelLabel = decision.cachedEntry.modelLabel,
                            lastAnswer = decision.cachedEntry.answerText,
                            lastParsedAnswer = parsed,
                            canFillLastAnswer = captureBounds != null,
                            lastOcrPreview = ocrResult.cleanedText.take(220),
                            lastOcrMs = ocrResult.durationMs,
                            lastAiMs = 0L,
                            lastLatencyMs = ocrResult.durationMs,
                            lastFallbackTriggered = false,
                            lastError = null,
                            lastStatusMessage = "Trúng LRU Cache ($pct%) · 0 token"
                        )
                    }
                    maybeAutoFill(parsed, ocrResult.normalizedHash, fromAutoScan)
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
                            lastOcrMs = ocrResult.durationMs,
                            lastError = if (fromAutoScan) null else hint,
                            lastStatusMessage = hint
                        )
                    }
                }

                is RoutingDecision.UseOcrText -> {
                    _liveState.update {
                        it.copy(lastStatusMessage = "OCR xong (${ocrResult.durationMs}ms) → đang hỏi AI...")
                    }
                    val request = PromptBuilder.buildTextRequest(
                        cleanedOcrText = decision.cleanedText,
                        answerMode = settings.answerMode,
                        fastMode = effectiveFast
                    )
                    handleFallbackResult(
                        path = ExecutionPath.OCR_TEXT,
                        result = fallbackExecutor.execute(settings.models, request),
                        ocrDurationMs = ocrResult.durationMs,
                        ocrText = decision.cleanedText,
                        normalizedHash = ocrResult.normalizedHash,
                        reasonNote = decision.reason,
                        fromAutoScan = fromAutoScan
                    )
                }

                is RoutingDecision.UseVision -> {
                    _liveState.update {
                        it.copy(lastStatusMessage = "Vision Fallback (${decision.reason})...")
                    }
                    val jpegBase64 = precompressedJpeg ?: withContext(Dispatchers.Default) {
                        DesktopImageProcessor.encodeJpegBase64(
                            source = image,
                            maxDimensionPx = settings.visionMaxDimensionPx,
                            quality = settings.jpegQuality
                        )
                    }
                    val request = PromptBuilder.buildVisionRequest(
                        imageBase64Jpeg = jpegBase64,
                        supplementalOcrText = decision.supplementalOcrText,
                        answerMode = settings.answerMode,
                        fastMode = effectiveFast
                    )
                    handleFallbackResult(
                        path = ExecutionPath.VISION,
                        result = fallbackExecutor.execute(settings.models, request),
                        ocrDurationMs = ocrResult.durationMs,
                        ocrText = decision.supplementalOcrText,
                        normalizedHash = ocrResult.normalizedHash,
                        reasonNote = decision.reason,
                        fromAutoScan = fromAutoScan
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
        ocrDurationMs: Long,
        ocrText: String,
        normalizedHash: String,
        reasonNote: String,
        fromAutoScan: Boolean
    ) {
        when (result) {
            is FallbackResult.Success -> {
                val normalized = TextSimilarity.normalizeForComparison(ocrText)
                val hash = normalizedHash.ifBlank {
                    if (normalized.isNotEmpty()) TextSimilarity.sha256(normalized) else ""
                }
                if (normalized.isNotEmpty() && hash.isNotEmpty()) {
                    answerCache.put(
                        CachedOcrEntry(
                            normalizedText = normalized,
                            hash = hash,
                            answerText = result.response.text,
                            modelLabel = result.usedModel.label,
                            path = path,
                            timestampMs = System.currentTimeMillis()
                        )
                    )
                }

                val parsed = AnswerParser.parse(result.response.text)
                lastParsedAnswer = parsed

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
                        fallbackTriggered = result.fallbackTriggered,
                        questionTypeLabel = parsed.displayChipLabel
                    )
                )

                val statusMsg = buildString {
                    append("Hoàn tất · ${path.badgeLabel} · ${result.usedModel.label}")
                    if (ocrDurationMs > 0) append(" · OCR ${ocrDurationMs}ms")
                    append(" · AI ${result.response.latencyMs}ms")
                    if (result.fallbackTriggered) append(" (Fallback)")
                }
                _liveState.update {
                    it.copy(
                        isScanning = false,
                        lastPath = path,
                        lastModelLabel = result.usedModel.label,
                        lastAnswer = result.response.text,
                        lastParsedAnswer = parsed,
                        canFillLastAnswer = lastCaptureBounds != null,
                        lastOcrPreview = ocrText.take(220),
                        lastOcrMs = ocrDurationMs,
                        lastAiMs = result.response.latencyMs,
                        lastLatencyMs = result.response.latencyMs,
                        lastFallbackTriggered = result.fallbackTriggered,
                        lastError = null,
                        lastStatusMessage = statusMsg
                    )
                }

                maybeAutoFill(parsed, hash, fromAutoScan)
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

    private suspend fun maybeAutoFill(
        parsed: ParsedAnswer,
        questionHash: String,
        fromAutoScan: Boolean
    ) {
        if (_liveState.value.isPaused) return
        val settings = settingsRepository.currentSnapshot
        val fullAuto = settings.fullAutomationEnabled
        val shouldAutoSelect = fullAuto || settings.autoFillMode == AutoFillMode.AUTO_SELECT
        if (!shouldAutoSelect) return

        // Chống bấm lặp lại cùng 1 câu hỏi liên tiếp
        if (questionHash.isNotEmpty() && questionHash == lastFilledQuestionHash) {
            return
        }

        if (!parsed.isAutoFillSupportedV1) {
            val msg = "Câu tự luận · Tự động điền sẽ hỗ trợ ở bản sau (v1.2)"
            _liveState.update { it.copy(lastFillMessage = msg, lastFillSuccess = false) }
            return
        }

        if (parsed.confidence < settings.autoFillMinConfidence) {
            val pct = (parsed.confidence * 100).toInt()
            _liveState.update {
                it.copy(
                    lastFillMessage = "Độ tin cậy thấp ($pct%) · Bấm 'Điền đáp án' để xác nhận tay",
                    lastFillSuccess = false
                )
            }
            return
        }

        delay(settings.fullAutomationDelayMs.coerceIn(250, 2000).toLong())
        if (_liveState.value.isPaused) return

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
            val bounds = lastCaptureBounds
            val image = lastCapturedImage
            if (parsed.isAutoFillSupportedV1 && (bounds == null || image == null)) {
                val msg = "Chỉ hỗ trợ tự click khi chụp trực tiếp màn hình / vùng màn hình."
                _liveState.update { it.copy(lastFillMessage = msg, lastFillSuccess = false) }
                onUserNotice?.invoke(msg)
                return
            }

            val settings = settingsRepository.currentSnapshot
            val shouldHide = settingsRepository.currentDesktopPrefs.hideBubbleDuringCapture &&
                _liveState.value.isBubbleVisible

            val result = answerFillCoordinator.fillAnswer(
                parsedAnswer = parsed,
                ocrLines = lastOcrLines,
                captureBounds = bounds ?: Rectangle(0, 0, 1, 1),
                imageWidth = image?.width ?: 1,
                imageHeight = image?.height ?: 1,
                minMatchScore = settings.autoFillMinConfidence,
                hideBubbleTemporarily = { hide ->
                    if (shouldHide) onTemporarilyHideBubble?.invoke(hide)
                }
            )

            when (result) {
                is DesktopFillResult.SelectedOption -> {
                    if (questionHash.isNotEmpty()) {
                        lastFilledQuestionHash = questionHash
                    }
                    val msg = "✓ Đã chọn ${result.label} tại (${result.screenX}, ${result.screenY})"
                    _liveState.update {
                        it.copy(
                            lastFillMessage = msg,
                            lastFillSuccess = true,
                            lastStatusMessage = msg
                        )
                    }

                    if (fromFullAutomation &&
                        settings.fullAutomationEnabled &&
                        settings.fullAutomationAutoNext &&
                        !_liveState.value.isPaused &&
                        bounds != null &&
                        image != null
                    ) {
                        delay(450)
                        if (!_liveState.value.isPaused) {
                            val movedNext = answerFillCoordinator.tryClickNextQuestion(
                                ocrLines = lastOcrLines,
                                captureBounds = bounds,
                                imageWidth = image.width,
                                imageHeight = image.height,
                                hideBubbleTemporarily = { hide ->
                                    if (shouldHide) onTemporarilyHideBubble?.invoke(hide)
                                }
                            )
                            if (movedNext) {
                                lastThumbnail = null
                                _liveState.update {
                                    it.copy(
                                        lastFillMessage = "✓ Đã chọn ${result.label} · Đã bấm chuyển câu tiếp",
                                        lastFillSuccess = true
                                    )
                                }
                            }
                        }
                    }
                }

                is DesktopFillResult.UnsupportedQuestionType -> {
                    _liveState.update {
                        it.copy(lastFillMessage = result.message, lastFillSuccess = false)
                    }
                    if (!fromFullAutomation) onUserNotice?.invoke(result.message)
                }

                is DesktopFillResult.TargetNotFound -> {
                    _liveState.update {
                        it.copy(lastFillMessage = result.reason, lastFillSuccess = false)
                    }
                    if (!fromFullAutomation) onUserNotice?.invoke(result.reason)
                }

                is DesktopFillResult.Failed -> {
                    _liveState.update {
                        it.copy(lastFillMessage = result.reason, lastFillSuccess = false)
                    }
                    if (!fromFullAutomation) onUserNotice?.invoke(result.reason)
                }
            }
        } finally {
            fillMutex.unlock()
        }
    }

    override fun close() {
        autoScanJob?.cancel()
        settingsWatchJob?.cancel()
        answerCache.clear()
        scope.cancel()
    }
}
