package com.screenlens.ai.data.image

import android.graphics.Bitmap
import android.graphics.Color
import android.media.Image
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Xử lý ảnh chụp màn hình trên Dispatchers.Default:
 * - Chuyển ImageReader (RGBA_8888) sang Bitmap xử lý đúng rowStride padding
 * - Tạo thumbnail xám 32x32 để phát hiện thay đổi màn hình (Auto-scan tiết kiệm pin)
 * - Resize cạnh dài về 960–1080px và nén JPEG 65–75% khi cần Vision Fallback
 */
object ImageProcessor {
    private const val THUMBNAIL_SIZE = 32

    fun imageToBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width

        val rawBitmap = Bitmap.createBitmap(
            image.width + rowPadding / pixelStride,
            image.height,
            Bitmap.Config.ARGB_8888
        )
        buffer.rewind()
        rawBitmap.copyPixelsFromBuffer(buffer)

        return if (rowPadding == 0) {
            rawBitmap
        } else {
            val cropped = Bitmap.createBitmap(rawBitmap, 0, 0, image.width, image.height)
            rawBitmap.recycle()
            cropped
        }
    }

    suspend fun computeGrayscaleThumbnail(bitmap: Bitmap): IntArray =
        withContext(Dispatchers.Default) {
            val width = bitmap.width
            val height = bitmap.height
            if (width <= 0 || height <= 0) return@withContext IntArray(THUMBNAIL_SIZE * THUMBNAIL_SIZE)

            // Lấy mẫu trực tiếp lưới 32x32 không cần cấp phát Bitmap tạm -> nhanh và ít GC cho Auto-Scan
            val result = IntArray(THUMBNAIL_SIZE * THUMBNAIL_SIZE)
            val rowBuffer = IntArray(width)
            for (ty in 0 until THUMBNAIL_SIZE) {
                val sy = ((ty.toLong() * height) / THUMBNAIL_SIZE).toInt().coerceIn(0, height - 1)
                bitmap.getPixels(rowBuffer, 0, width, 0, sy, width, 1)
                val rowOffset = ty * THUMBNAIL_SIZE
                for (tx in 0 until THUMBNAIL_SIZE) {
                    val sx = ((tx.toLong() * width) / THUMBNAIL_SIZE).toInt().coerceIn(0, width - 1)
                    val p = rowBuffer[sx]
                    result[rowOffset + tx] =
                        (Color.red(p) * 30 + Color.green(p) * 59 + Color.blue(p) * 11) / 100
                }
            }
            result
        }

    suspend fun compressToBase64Jpeg(
        source: Bitmap,
        maxDimensionPx: Int = 1024,
        quality: Int = 72
    ): String = withContext(Dispatchers.Default) {
        val clampedQuality = quality.coerceIn(65, 75)
        val clampedMaxDim = maxDimensionPx.coerceIn(960, 1080)

        val longest = max(source.width, source.height)
        val targetBitmap = if (longest > clampedMaxDim) {
            val scale = clampedMaxDim.toFloat() / longest.toFloat()
            val newW = (source.width * scale).roundToInt().coerceAtLeast(1)
            val newH = (source.height * scale).roundToInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(source, newW, newH, true)
        } else {
            source
        }

        try {
            ByteArrayOutputStream().use { output ->
                targetBitmap.compress(Bitmap.CompressFormat.JPEG, clampedQuality, output)
                Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
            }
        } finally {
            if (targetBitmap !== source) {
                targetBitmap.recycle()
            }
        }
    }
}
