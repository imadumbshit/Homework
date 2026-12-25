package com.screenlens.ai.domain.ocr

import kotlin.math.abs

/**
 * So sánh nhanh ảnh thumbnail xám (mặc định 32x32) trước khi chạy OCR
 * để chế độ Auto-scan tiết kiệm pin và CPU khi màn hình đứng yên.
 */
object ThumbnailDiffDetector {
    /**
     * Tính sai khác trung bình đã chuẩn hóa [0.0, 1.0] giữa hai mảng độ sáng (0..255).
     */
    fun meanAbsoluteDiff(previous: IntArray, current: IntArray): Double {
        if (previous.isEmpty() || current.isEmpty()) return 1.0
        if (previous.size != current.size) return 1.0
        var totalDiff = 0L
        for (i in previous.indices) {
            totalDiff += abs(previous[i] - current[i])
        }
        return totalDiff.toDouble() / (previous.size.toDouble() * 255.0)
    }

    fun hasSignificantChange(
        previous: IntArray?,
        current: IntArray,
        threshold: Double = 0.04
    ): Boolean {
        if (previous == null) return true
        return meanAbsoluteDiff(previous, current) >= threshold
    }
}
