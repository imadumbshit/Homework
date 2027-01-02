package com.screenlens.ai.domain.routing

import com.screenlens.ai.domain.model.AppSettings
import com.screenlens.ai.domain.model.CachedOcrEntry
import com.screenlens.ai.domain.model.OcrResult
import com.screenlens.ai.domain.model.RoutingDecision
import com.screenlens.ai.domain.ocr.LruOcrAnswerCache
import com.screenlens.ai.domain.ocr.OcrTextCleaner
import com.screenlens.ai.domain.ocr.TextSimilarity

/**
 * Quy tắc phân luồng thông minh OCR-First:
 * 1. Nếu người dùng ép gửi ảnh (hoặc tắt OCR-First) -> Vision ngay.
 * 2. So sánh hash / similarity với cache trước khi gọi API (ngưỡng mặc định 90%).
 * 3. Luồng A (Text-Only siêu rẻ): chữ >= ngưỡng tối thiểu, độ tự tin & tỷ lệ ký tự hợp lý.
 * 4. Luồng B (Vision Fallback): chữ quá ít / độ tự tin thấp -> tự chuyển Vision nếu bật.
 */
class RoutingPolicy {
    fun decideWithCache(
        ocrResult: OcrResult,
        settings: AppSettings,
        cache: LruOcrAnswerCache,
        forceVisionByUser: Boolean = false,
        bypassCache: Boolean = false
    ): RoutingDecision {
        val normalizedCurrent = if (ocrResult.cleanedText.isNotEmpty()) {
            TextSimilarity.normalizeForComparison(ocrResult.cleanedText)
        } else {
            ""
        }
        val matched = if (!bypassCache && !forceVisionByUser && settings.preferOcrFirst && !settings.forceVisionAlways) {
            cache.findMatch(
                normalizedText = normalizedCurrent,
                hash = ocrResult.normalizedHash,
                threshold = settings.duplicateSimilarityThreshold
            )?.first
        } else {
            null
        }
        return decide(
            ocrResult = ocrResult,
            settings = settings,
            lastCache = matched,
            forceVisionByUser = forceVisionByUser,
            bypassCache = bypassCache
        )
    }

    fun decide(
        ocrResult: OcrResult,
        settings: AppSettings,
        lastCache: CachedOcrEntry?,
        forceVisionByUser: Boolean = false,
        bypassCache: Boolean = false
    ): RoutingDecision {
        if (forceVisionByUser) {
            return RoutingDecision.UseVision(
                reason = "Người dùng chủ động gửi ảnh (Vision)",
                supplementalOcrText = ocrResult.cleanedText,
                forcedByUser = true
            )
        }

        if (!settings.preferOcrFirst || settings.forceVisionAlways) {
            return RoutingDecision.UseVision(
                reason = if (settings.forceVisionAlways) {
                    "Đang bật chế độ ép gửi ảnh (Vision)"
                } else {
                    "Đã tắt ưu tiên OCR-First"
                },
                supplementalOcrText = ocrResult.cleanedText,
                forcedByUser = false
            )
        }

        // Bước 1: Kiểm tra trùng lặp văn bản OCR để chặn gọi API thừa (0 token)
        if (!bypassCache && lastCache != null && ocrResult.cleanedText.isNotEmpty()) {
            val normalizedCurrent = TextSimilarity.normalizeForComparison(ocrResult.cleanedText)
            val (isDup, score) = TextSimilarity.isDuplicate(
                previousNormalized = lastCache.normalizedText,
                previousHash = lastCache.hash,
                currentNormalized = normalizedCurrent,
                currentHash = ocrResult.normalizedHash,
                threshold = settings.duplicateSimilarityThreshold
            )
            if (isDup && ocrResult.charCount >= settings.minOcrCharsThreshold) {
                return RoutingDecision.UseCache(
                    similarity = score,
                    cachedEntry = lastCache
                )
            }
        }

        // Bước 2: Đánh giá chất lượng OCR
        val charRatio = OcrTextCleaner.meaningfulCharRatio(ocrResult.cleanedText)
        val hasEnoughChars = ocrResult.charCount >= settings.minOcrCharsThreshold
        val hasAcceptableConfidence = ocrResult.averageConfidence <= 0f ||
            ocrResult.averageConfidence >= settings.minOcrConfidence
        val hasReadableRatio = charRatio >= 0.55f

        val isOcrStrong = hasEnoughChars && hasAcceptableConfidence && hasReadableRatio

        return if (isOcrStrong) {
            RoutingDecision.UseOcrText(
                cleanedText = ocrResult.cleanedText,
                reason = "OCR rõ ràng (${ocrResult.charCount} ký tự)"
            )
        } else {
            val weakReason = when {
                ocrResult.isEmpty -> "OCR không đọc được chữ (có thể là hình/đồ thị)"
                !hasEnoughChars -> "OCR quá ít chữ (${ocrResult.charCount}/${settings.minOcrCharsThreshold})"
                !hasReadableRatio -> "OCR nhiều ký hiệu rác / công thức ảnh"
                else -> "Độ tự tin OCR thấp (${(ocrResult.averageConfidence * 100).toInt()}%)"
            }
            if (settings.autoVisionOnWeakOcr) {
                RoutingDecision.UseVision(
                    reason = weakReason,
                    supplementalOcrText = ocrResult.cleanedText,
                    forcedByUser = false
                )
            } else {
                RoutingDecision.SkipInsufficientOcr(
                    reason = "$weakReason. Bấm \"Gửi ảnh\" nếu cần phân tích hình vẽ/công thức."
                )
            }
        }
    }
}
