package com.screenlens.ai.domain.ocr

import java.security.MessageDigest
import kotlin.math.max

/**
 * Làm sạch văn bản OCR trên thiết bị trước khi băm (hash) và gửi tới AI:
 * - Loại bỏ ký tự điều khiển và dòng rác toàn ký hiệu
 * - Giữ nguyên dấu tiếng Việt (Unicode letters/numbers)
 * - Thu gọn khoảng trắng lặp để tiết kiệm tối đa token
 */
object OcrTextCleaner {
    private val multiSpaceRegex = Regex("[ \\t]+")
    private val multiNewlineRegex = Regex("\\n{3,}")
    private val statusBarNoiseRegex = Regex(
        "^(?:\\d{1,2}:\\d{2}|\\d{1,3}%|[45]G|LTE|Wi-?Fi|\\s)+$",
        RegexOption.IGNORE_CASE
    )

    fun clean(rawText: String): String {
        if (rawText.isBlank()) return ""

        val stripped = buildString(rawText.length) {
            for (ch in rawText) {
                when (ch) {
                    '\r' -> append('\n')
                    '\n', '\t' -> append(ch)
                    else -> if (!ch.isISOControl()) append(ch)
                }
            }
        }

        val cleanedLines = stripped
            .lineSequence()
            .map { line -> line.replace(multiSpaceRegex, " ").trim() }
            .filter { line ->
                line.isNotEmpty() &&
                    line.any { it.isLetterOrDigit() } &&
                    !statusBarNoiseRegex.matches(line)
            }
            .toList()

        return cleanedLines
            .joinToString("\n")
            .replace(multiNewlineRegex, "\n\n")
            .trim()
    }

    /**
     * Tính tỷ lệ ký tự chữ/số có nghĩa trên tổng ký tự không phải khoảng trắng.
     */
    fun meaningfulCharRatio(text: String): Float {
        val compact = text.filterNot { it.isWhitespace() }
        if (compact.isEmpty()) return 0f
        val meaningful = compact.count { it.isLetterOrDigit() }
        return meaningful.toFloat() / compact.length.toFloat()
    }
}

/**
 * Tính mã băm SHA-256 và độ tương đồng giữa 2 kết quả OCR
 * để chặn gọi API trùng lặp (ngưỡng mặc định > 90%).
 */
object TextSimilarity {
    private val nonWordRegex = Regex("[^\\p{L}\\p{N}\\s]+")
    private val whitespaceRegex = Regex("\\s+")

    fun normalizeForComparison(text: String): String {
        return text
            .lowercase()
            .replace(nonWordRegex, " ")
            .replace(whitespaceRegex, " ")
            .trim()
    }

    fun sha256(normalizedText: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(normalizedText.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * Tính độ tương đồng kết hợp [0.0, 1.0]:
     * - Trả về 1.0 nếu cùng hash chuẩn hóa
     * - Với chuỗi ngắn (< 12 ký tự): dùng Levenshtein normalized similarity
     * - Với chuỗi thường: kết hợp Dice-Sørensen trên character bigrams (60%)
     *   và Jaccard multiset trên token (40%) để ổn định trước sai lệch nhỏ của OCR
     *   (ví dụ đồng hồ đổi 1 phút hoặc mất 1 dấu câu).
     */
    fun similarity(previousNormalized: String, currentNormalized: String): Double {
        if (previousNormalized.isEmpty() && currentNormalized.isEmpty()) return 1.0
        if (previousNormalized.isEmpty() || currentNormalized.isEmpty()) return 0.0
        if (previousNormalized == currentNormalized) return 1.0

        val maxLen = max(previousNormalized.length, currentNormalized.length)
        if (maxLen < 12) {
            return levenshteinSimilarity(previousNormalized, currentNormalized)
        }

        val dice = diceCoefficientBigrams(previousNormalized, currentNormalized)
        val tokenSim = tokenMultisetDice(previousNormalized, currentNormalized)
        return (dice * 0.6 + tokenSim * 0.4).coerceIn(0.0, 1.0)
    }

    fun isDuplicate(
        previousNormalized: String,
        previousHash: String,
        currentNormalized: String,
        currentHash: String,
        threshold: Double = 0.90
    ): Pair<Boolean, Double> {
        if (currentNormalized.isEmpty()) return false to 0.0
        if (previousHash.isNotEmpty() && previousHash == currentHash) {
            return true to 1.0
        }
        val score = similarity(previousNormalized, currentNormalized)
        return (score >= threshold) to score
    }

    private fun diceCoefficientBigrams(a: String, b: String): Double {
        if (a.length < 2 || b.length < 2) {
            return if (a == b) 1.0 else 0.0
        }
        val aBigrams = HashMap<String, Int>()
        for (i in 0 until a.length - 1) {
            val bg = a.substring(i, i + 2)
            aBigrams[bg] = (aBigrams[bg] ?: 0) + 1
        }
        var intersection = 0
        var totalB = 0
        for (i in 0 until b.length - 1) {
            val bg = b.substring(i, i + 2)
            totalB++
            val count = aBigrams[bg] ?: 0
            if (count > 0) {
                intersection++
                aBigrams[bg] = count - 1
            }
        }
        val totalA = a.length - 1
        return (2.0 * intersection) / (totalA + totalB).toDouble()
    }

    private fun tokenMultisetDice(a: String, b: String): Double {
        val tokensA = a.split(' ').filter { it.isNotEmpty() }
        val tokensB = b.split(' ').filter { it.isNotEmpty() }
        if (tokensA.isEmpty() || tokensB.isEmpty()) return 0.0

        val counts = HashMap<String, Int>()
        for (t in tokensA) {
            counts[t] = (counts[t] ?: 0) + 1
        }
        var intersection = 0
        for (t in tokensB) {
            val c = counts[t] ?: 0
            if (c > 0) {
                intersection++
                counts[t] = c - 1
            }
        }
        return (2.0 * intersection) / (tokensA.size + tokensB.size).toDouble()
    }

    private fun levenshteinSimilarity(a: String, b: String): Double {
        val maxLen = max(a.length, b.length)
        if (maxLen == 0) return 1.0
        val prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(
                    curr[j - 1] + 1,
                    prev[j] + 1,
                    prev[j - 1] + cost
                )
            }
            System.arraycopy(curr, 0, prev, 0, prev.size)
        }
        return 1.0 - (prev[b.length].toDouble() / maxLen.toDouble())
    }
}
