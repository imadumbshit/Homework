package com.screenlens.desktop.data

import com.screenlens.ai.domain.model.OcrLanguage
import com.screenlens.ai.domain.model.OcrResult
import com.screenlens.ai.domain.model.OcrTextLine
import com.screenlens.ai.domain.ocr.OcrTextCleaner
import com.screenlens.ai.domain.ocr.TextSimilarity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

data class OcrEngineStatus(
    val available: Boolean,
    val executablePath: String? = null,
    val version: String? = null,
    val installedLanguages: Set<String> = emptySet(),
    val statusNote: String
)

/**
 * OCR cục bộ trên PC (0 token) sử dụng Tesseract OCR CLI nếu được cài đặt trên máy:
 * - Hỗ trợ tự động dò trên Windows, macOS (Homebrew), Linux PATH + cache kết quả probe để tránh gọi lại mỗi lần quét
 * - Đọc output TSV để tính độ tự tin, mật độ chữ và tọa độ bounding box từng dòng (phục vụ điền đáp án ABCD / Đúng-Sai)
 * - Nếu chưa cài Tesseract, trả về OcrResult rỗng an toàn để app tự fallback sang Vision
 */
class DesktopOcrEngine {

    private val cachedProbeByPath = ConcurrentHashMap<String, OcrEngineStatus>()

    fun probe(customPath: String = "", forceRefresh: Boolean = true): OcrEngineStatus {
        val key = customPath.trim()
        if (!forceRefresh) {
            cachedProbeByPath[key]?.let { return it }
        }
        val executable = findTesseractExecutable(key)
            ?: return OcrEngineStatus(
                available = false,
                statusNote = "Chưa tìm thấy Tesseract OCR cục bộ — app sẽ dùng Vision Fallback khi cần. Cài Tesseract để quét OCR 0 token."
            ).also { cachedProbeByPath[key] = it }

        val version = runCommand(listOf(executable, "--version"), timeoutSeconds = 5)
            ?.lineSequence()
            ?.firstOrNull()
            ?.trim()

        val langsOutput = runCommand(listOf(executable, "--list-langs"), timeoutSeconds = 5)
        val installedLangs = langsOutput
            ?.lineSequence()
            ?.drop(1)
            ?.map { it.trim().lowercase() }
            ?.filter { it.isNotBlank() }
            ?.toSet()
            ?: emptySet()

        val note = buildString {
            append(version ?: "Tesseract sẵn sàng")
            if (installedLangs.isNotEmpty()) {
                val preview = installedLangs.sorted().take(6).joinToString(", ")
                append(" · Ngôn ngữ: $preview")
                if (installedLangs.size > 6) append(" (+${installedLangs.size - 6})")
            }
        }

        return OcrEngineStatus(
            available = true,
            executablePath = executable,
            version = version,
            installedLanguages = installedLangs,
            statusNote = note
        ).also { cachedProbeByPath[key] = it }
    }

    suspend fun recognize(
        image: BufferedImage,
        language: OcrLanguage,
        customPath: String = ""
    ): OcrResult = withContext(Dispatchers.IO) {
        val startedAt = System.currentTimeMillis()
        // Tái sử dụng kết quả probe đã cache để tiết kiệm 300-600ms mỗi lượt quét
        val status = probe(customPath, forceRefresh = false)
        val executable = status.executablePath
            ?: return@withContext emptyResult(System.currentTimeMillis() - startedAt)

        val langArg = resolveTesseractLanguage(language, status.installedLanguages)
        val tmpPng = File.createTempFile("screenlens_ocr_", ".png")
        try {
            ImageIO.write(image, "png", tmpPng)
            val args = buildList {
                add(executable)
                add(tmpPng.absolutePath)
                add("stdout")
                if (langArg.isNotBlank()) {
                    add("-l")
                    add(langArg)
                }
                add("--psm")
                add("3")
                add("tsv")
            }

            val process = ProcessBuilder(args)
                .redirectErrorStream(false)
                .start()

            val stdout = process.inputStream.bufferedReader(Charsets.UTF_8).readText()
            val finished = process.waitFor(OCR_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return@withContext emptyResult(System.currentTimeMillis() - startedAt)
            }
            if (process.exitValue() != 0 && stdout.isBlank()) {
                return@withContext emptyResult(System.currentTimeMillis() - startedAt)
            }

            parseTsvOutput(
                tsv = stdout,
                imageWidth = image.width,
                imageHeight = image.height,
                durationMs = System.currentTimeMillis() - startedAt
            )
        } catch (_: Exception) {
            emptyResult(System.currentTimeMillis() - startedAt)
        } finally {
            runCatching { tmpPng.delete() }
        }
    }

    private data class LineAccumulator(
        val words: MutableList<String> = mutableListOf(),
        var minLeft: Int = Int.MAX_VALUE,
        var minTop: Int = Int.MAX_VALUE,
        var maxRight: Int = Int.MIN_VALUE,
        var maxBottom: Int = Int.MIN_VALUE,
        var confSum: Float = 0f,
        var confCount: Int = 0
    )

    companion object {
        private const val OCR_TIMEOUT_SECONDS = 25L

        internal fun resolveTesseractLanguage(
            language: OcrLanguage,
            installedLangs: Set<String>
        ): String {
            if (installedLangs.isEmpty()) {
                return when (language) {
                    OcrLanguage.LATIN_VI -> "eng"
                    OcrLanguage.CHINESE -> "chi_sim"
                    OcrLanguage.JAPANESE -> "jpn"
                    OcrLanguage.KOREAN -> "kor"
                    OcrLanguage.DEVANAGARI -> "hin"
                }
            }
            val preferred = when (language) {
                OcrLanguage.LATIN_VI -> listOf("vie", "eng")
                OcrLanguage.CHINESE -> listOf("chi_sim", "chi_tra", "eng")
                OcrLanguage.JAPANESE -> listOf("jpn", "eng")
                OcrLanguage.KOREAN -> listOf("kor", "eng")
                OcrLanguage.DEVANAGARI -> listOf("hin", "eng")
            }
            val selected = preferred.filter { it in installedLangs }
            return when {
                selected.isNotEmpty() -> {
                    // For Latin/VI combine vie+eng when both are present for best accuracy on mixed prompts
                    if (language == OcrLanguage.LATIN_VI) {
                        selected.joinToString("+")
                    } else {
                        val primary = selected.first()
                        if (primary != "eng" && "eng" in installedLangs) "$primary+eng" else primary
                    }
                }
                "eng" in installedLangs -> "eng"
                else -> installedLangs.first()
            }
        }

        internal fun parseTsvOutput(
            tsv: String,
            imageWidth: Int,
            imageHeight: Int,
            durationMs: Long
        ): OcrResult {
            val lines = tsv.lineSequence().drop(1) // skip header
            val lineAccumulators = linkedMapOf<Triple<Int, Int, Int>, LineAccumulator>()
            val blockIds = mutableSetOf<Int>()

            var confidenceSum = 0f
            var confidenceCount = 0
            var totalTextArea = 0f

            for (row in lines) {
                if (row.isBlank()) continue
                val cols = row.split('\t')
                if (cols.size < 12) continue

                val level = cols[0].toIntOrNull() ?: continue
                if (level != 5) continue // level 5 = word

                val text = cols[11].trim()
                if (text.isEmpty()) continue

                val blockNum = cols[2].toIntOrNull() ?: 0
                val parNum = cols[3].toIntOrNull() ?: 0
                val lineNum = cols[4].toIntOrNull() ?: 0
                val left = cols[6].toIntOrNull()?.coerceAtLeast(0) ?: 0
                val top = cols[7].toIntOrNull()?.coerceAtLeast(0) ?: 0
                val width = cols[8].toIntOrNull()?.coerceAtLeast(0) ?: 0
                val height = cols[9].toIntOrNull()?.coerceAtLeast(0) ?: 0
                val conf = cols[10].toFloatOrNull() ?: -1f

                blockIds.add(blockNum)
                val key = Triple(blockNum, parNum, lineNum)
                val acc = lineAccumulators.getOrPut(key) { LineAccumulator() }
                acc.words.add(text)
                if (width > 0 && height > 0) {
                    acc.minLeft = minOf(acc.minLeft, left)
                    acc.minTop = minOf(acc.minTop, top)
                    acc.maxRight = maxOf(acc.maxRight, left + width)
                    acc.maxBottom = maxOf(acc.maxBottom, top + height)
                }
                totalTextArea += (width * height).toFloat()

                if (conf >= 0f) {
                    val normConf = (conf / 100f).coerceIn(0f, 1f)
                    confidenceSum += normConf
                    confidenceCount++
                    acc.confSum += normConf
                    acc.confCount++
                }
            }

            val rawBuilder = StringBuilder()
            val ocrLines = ArrayList<OcrTextLine>(lineAccumulators.size)
            var lastBlock: Int? = null
            for ((key, acc) in lineAccumulators) {
                val lineText = acc.words.joinToString(" ").trim()
                if (lineText.isEmpty()) continue

                if (rawBuilder.isNotEmpty()) {
                    if (lastBlock != null && lastBlock != key.first) {
                        rawBuilder.append("\n\n")
                    } else {
                        rawBuilder.append('\n')
                    }
                }
                rawBuilder.append(lineText)
                lastBlock = key.first

                if (acc.minLeft < acc.maxRight && acc.minTop < acc.maxBottom) {
                    ocrLines.add(
                        OcrTextLine(
                            text = lineText,
                            left = acc.minLeft,
                            top = acc.minTop,
                            right = acc.maxRight,
                            bottom = acc.maxBottom,
                            confidence = if (acc.confCount > 0) acc.confSum / acc.confCount else 0f
                        )
                    )
                }
            }

            val rawText = rawBuilder.toString().trim()
            val cleanedText = OcrTextCleaner.clean(rawText)
            val normalized = TextSimilarity.normalizeForComparison(cleanedText)
            val hash = if (normalized.isNotEmpty()) TextSimilarity.sha256(normalized) else ""
            val avgConf = if (confidenceCount > 0) confidenceSum / confidenceCount else 0f
            val imageArea = (imageWidth.toFloat() * imageHeight.toFloat()).coerceAtLeast(1f)
            val density = (totalTextArea / imageArea).coerceIn(0f, 1f)

            return OcrResult(
                rawText = rawText,
                cleanedText = cleanedText,
                normalizedHash = hash,
                charCount = cleanedText.length,
                averageConfidence = avgConf,
                textDensity = density,
                blockCount = blockIds.size,
                durationMs = durationMs,
                lines = ocrLines
            )
        }

        private fun emptyResult(durationMs: Long): OcrResult = OcrResult(
            rawText = "",
            cleanedText = "",
            normalizedHash = "",
            charCount = 0,
            averageConfidence = 0f,
            textDensity = 0f,
            blockCount = 0,
            durationMs = durationMs,
            lines = emptyList()
        )

        private fun findTesseractExecutable(customPath: String): String? {
            if (customPath.isNotBlank()) {
                val file = File(customPath.trim())
                if (file.isFile && file.canExecute()) return file.absolutePath
                if (file.isFile) return file.absolutePath
            }

            val candidates = mutableListOf<String>()
            val os = System.getProperty("os.name").lowercase()

            if (os.contains("win")) {
                candidates.add("C:\\Program Files\\Tesseract-OCR\\tesseract.exe")
                candidates.add("C:\\Program Files (x86)\\Tesseract-OCR\\tesseract.exe")
                System.getenv("LOCALAPPDATA")?.let {
                    candidates.add("$it\\Programs\\Tesseract-OCR\\tesseract.exe")
                }
            } else if (os.contains("mac")) {
                candidates.add("/opt/homebrew/bin/tesseract")
                candidates.add("/usr/local/bin/tesseract")
            } else {
                candidates.add("/usr/bin/tesseract")
                candidates.add("/usr/local/bin/tesseract")
            }

            for (path in candidates) {
                val f = File(path)
                if (f.isFile && f.canExecute()) return f.absolutePath
            }

            val cmdName = if (os.contains("win")) "tesseract.exe" else "tesseract"
            val pathEnv = System.getenv("PATH").orEmpty()
            for (dir in pathEnv.split(File.pathSeparator)) {
                if (dir.isBlank()) continue
                val f = File(dir, cmdName)
                if (f.isFile && f.canExecute()) return f.absolutePath
            }

            return null
        }

        private fun runCommand(command: List<String>, timeoutSeconds: Long): String? {
            return runCatching {
                val process = ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .start()
                val text = process.inputStream.bufferedReader(Charsets.UTF_8).readText()
                if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                    process.destroyForcibly()
                    return null
                }
                if (process.exitValue() == 0) text else null
            }.getOrNull()
        }
    }
}
