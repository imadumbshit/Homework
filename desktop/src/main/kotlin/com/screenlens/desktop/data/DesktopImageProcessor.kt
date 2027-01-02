package com.screenlens.desktop.data

import java.awt.Image
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.Base64
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.imageio.stream.MemoryCacheImageOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Xử lý ảnh thuần JVM (BufferedImage) tương đương ImageProcessor trên Android:
 * - Thumbnail xám 32x32 cho ThumbnailDiffDetector (Auto-scan an toàn)
 * - Thu nhỏ cạnh dài 480..1920px giữ tỷ lệ
 * - Chuyển về TYPE_INT_RGB trước khi nén JPEG tránh lỗi đảo màu khi chụp có kênh alpha
 */
object DesktopImageProcessor {

    const val DEFAULT_THUMBNAIL_SIZE = 32

    fun toGrayscaleThumbnail(
        source: BufferedImage,
        size: Int = DEFAULT_THUMBNAIL_SIZE
    ): IntArray {
        val width = source.width.coerceAtLeast(1)
        val height = source.height.coerceAtLeast(1)
        val pixels = IntArray(size * size)
        var idx = 0
        // Lấy mẫu trực tiếp không cần cấp phát BufferedImage trung gian -> nhanh hơn ~10x cho Auto-Scan
        for (y in 0 until size) {
            val sy = ((y.toLong() * height) / size).toInt().coerceIn(0, height - 1)
            for (x in 0 until size) {
                val sx = ((x.toLong() * width) / size).toInt().coerceIn(0, width - 1)
                val rgb = source.getRGB(sx, sy)
                val r = (rgb shr 16) and 0xFF
                val gr = (rgb shr 8) and 0xFF
                val b = rgb and 0xFF
                pixels[idx++] = ((r * 30 + gr * 59 + b * 11) / 100).coerceIn(0, 255)
            }
        }
        return pixels
    }

    fun resizeDown(
        source: BufferedImage,
        maxDimensionPx: Int
    ): BufferedImage {
        val w = source.width.coerceAtLeast(1)
        val h = source.height.coerceAtLeast(1)
        val maxSide = max(w, h)
        if (maxSide <= maxDimensionPx) {
            return ensureRgb(source)
        }
        val scale = maxDimensionPx.toDouble() / maxSide.toDouble()
        val targetW = (w * scale).roundToInt().coerceAtLeast(1)
        val targetH = (h * scale).roundToInt().coerceAtLeast(1)

        val output = BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_RGB)
        val g = output.createGraphics()
        try {
            g.setRenderingHint(
                RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BILINEAR
            )
            g.setRenderingHint(
                RenderingHints.KEY_RENDERING,
                RenderingHints.VALUE_RENDER_SPEED
            )
            g.drawImage(source, 0, 0, targetW, targetH, null)
        } finally {
            g.dispose()
        }
        return output
    }

    fun encodeJpegBase64(
        source: BufferedImage,
        maxDimensionPx: Int = 1024,
        quality: Int = 72
    ): String {
        val jpegBytes = encodeJpegBytes(source, maxDimensionPx, quality)
        return Base64.getEncoder().encodeToString(jpegBytes)
    }

    fun encodeJpegBytes(
        source: BufferedImage,
        maxDimensionPx: Int = 1024,
        quality: Int = 72
    ): ByteArray {
        val prepared = resizeDown(source, maxDimensionPx)
        val writers = ImageIO.getImageWritersByFormatName("jpeg")
        check(writers.hasNext()) { "JVM không hỗ trợ ghi định dạng JPEG." }
        val writer = writers.next()
        val baos = ByteArrayOutputStream()
        try {
            val param = writer.defaultWriteParam.apply {
                if (canWriteCompressed()) {
                    compressionMode = ImageWriteParam.MODE_EXPLICIT
                    compressionQuality = (quality.coerceIn(30, 95) / 100f)
                }
            }
            MemoryCacheImageOutputStream(baos).use { stream ->
                writer.output = stream
                writer.write(null, IIOImage(prepared, null, null), param)
            }
        } finally {
            writer.dispose()
        }
        return baos.toByteArray()
    }

    private fun ensureRgb(source: BufferedImage): BufferedImage {
        if (source.type == BufferedImage.TYPE_INT_RGB) return source
        val rgb = BufferedImage(source.width, source.height, BufferedImage.TYPE_INT_RGB)
        val g = rgb.createGraphics()
        try {
            g.color = java.awt.Color.WHITE
            g.fillRect(0, 0, source.width, source.height)
            g.drawImage(source, 0, 0, null)
        } finally {
            g.dispose()
        }
        return rgb
    }
}
