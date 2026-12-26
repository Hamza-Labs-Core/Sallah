package com.copyimage.share.image

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import com.copyimage.share.cache.ClipboardCacheManager
import com.copyimage.share.logging.TraceLogger
import com.copyimage.share.settings.CopySettings
import com.copyimage.share.settings.OutputFormatMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.roundToInt

data class NormalizedImage(
    val file: File,
    val format: ImageFormat,
    val strategy: CopyStrategy,
    val sourceBytes: Int,
    val outputBytes: Int,
    val width: Int = 0,
    val height: Int = 0
)

/**
 * Reads any shared or picked photo URI, normalizes incompatible/rotated/oversized/EXIF-tagged
 * formats into a universally pasteable PNG/JPEG according to [CopySettings], and saves it
 * atomically into our own FileProvider cache.
 */
class ImageNormalizer(
    private val contentResolver: ContentResolver,
    private val cacheManager: ClipboardCacheManager,
    private val logger: TraceLogger
) {

    fun normalizeToCache(
        traceId: String,
        sourceUri: Uri,
        declaredMime: String?,
        settings: CopySettings = CopySettings(),
        protectedFileNames: Set<String> = emptySet()
    ): NormalizedImage {
        val resolvedMime = declaredMime
            ?.takeUnless { it == "image/*" || it == "*/*" }
            ?: runCatching { contentResolver.getType(sourceUri) }.getOrNull()

        val rawBytes = logger.traceSpan(
            traceId,
            "read_source_stream",
            mapOf("uriScheme" to sourceUri.scheme, "mime" to resolvedMime)
        ) {
            readBoundedBytes(sourceUri, MAX_INPUT_BYTES)
        }

        val detectedFormat = ImageSniffer.sniff(rawBytes, resolvedMime)
        val exifOrientation = if (detectedFormat == ImageFormat.JPEG) {
            ImageSniffer.parseJpegExifOrientation(rawBytes)
        } else {
            1
        }
        val hasExif = if (detectedFormat == ImageFormat.JPEG) {
            ImageSniffer.hasJpegExifSegment(rawBytes)
        } else {
            false
        }
        val strategy = ImageSniffer.decideStrategy(
            format = detectedFormat,
            byteSize = rawBytes.size.toLong(),
            exifOrientation = exifOrientation,
            forcePng = settings.outputFormatMode == OutputFormatMode.FORCE_PNG,
            stripExifMetadata = settings.stripExifMetadata,
            hasExifMetadata = hasExif
        )

        logger.info(
            traceId,
            "normalize_plan",
            mapOf(
                "detectedFormat" to detectedFormat.name,
                "exifOrientation" to exifOrientation,
                "hasExif" to hasExif,
                "stripExif" to settings.stripExifMetadata,
                "mode" to settings.outputFormatMode.name,
                "rawBytes" to rawBytes.size,
                "strategy" to strategy.name
            )
        )

        return when (strategy) {
            CopyStrategy.PASSTHROUGH -> {
                val dims = decodeBoundsOnly(rawBytes)
                val saved = logger.traceSpan(traceId, "cache_write_passthrough") {
                    cacheManager.saveBytesAtomic(
                        bytes = rawBytes,
                        extension = detectedFormat.extension,
                        protectedFileNames = protectedFileNames
                    )
                }
                NormalizedImage(
                    file = saved,
                    format = detectedFormat,
                    strategy = strategy,
                    sourceBytes = rawBytes.size,
                    outputBytes = rawBytes.size,
                    width = dims.first,
                    height = dims.second
                )
            }
            CopyStrategy.TRANSCODE_TO_UNIVERSAL -> {
                transcodeAndSave(traceId, rawBytes, exifOrientation, settings, protectedFileNames)
            }
        }
    }

    private fun transcodeAndSave(
        traceId: String,
        rawBytes: ByteArray,
        exifOrientation: Int,
        settings: CopySettings,
        protectedFileNames: Set<String>
    ): NormalizedImage {
        val bitmap = logger.traceSpan(traceId, "decode_bitmap") {
            decodeBoundedBitmap(rawBytes, exifOrientation, settings.maxDimensionPx)
        }

        try {
            val forcePng = settings.outputFormatMode == OutputFormatMode.FORCE_PNG
            val usePng = forcePng ||
                bitmap.hasAlpha() ||
                (bitmap.width.toLong() * bitmap.height.toLong() <= PNG_MAX_PIXELS)
            val targetFormat = if (usePng) ImageFormat.PNG else ImageFormat.JPEG
            val compressFormat = if (usePng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            val quality = if (usePng) 100 else JPEG_QUALITY

            val encodedBytes = logger.traceSpan(
                traceId,
                "encode_bitmap",
                mapOf(
                    "targetFormat" to targetFormat.name,
                    "width" to bitmap.width,
                    "height" to bitmap.height,
                    "hasAlpha" to bitmap.hasAlpha()
                )
            ) {
                ByteArrayOutputStream().use { out ->
                    if (!bitmap.compress(compressFormat, quality, out)) {
                        throw IOException("Bitmap.compress failed for $targetFormat")
                    }
                    out.toByteArray()
                }
            }

            val saved = logger.traceSpan(traceId, "cache_write_transcoded") {
                cacheManager.saveBytesAtomic(
                    bytes = encodedBytes,
                    extension = targetFormat.extension,
                    protectedFileNames = protectedFileNames
                )
            }

            return NormalizedImage(
                file = saved,
                format = targetFormat,
                strategy = CopyStrategy.TRANSCODE_TO_UNIVERSAL,
                sourceBytes = rawBytes.size,
                outputBytes = encodedBytes.size,
                width = bitmap.width,
                height = bitmap.height
            )
        } finally {
            bitmap.recycle()
        }
    }

    private fun decodeBoundsOnly(rawBytes: ByteArray): Pair<Int, Int> {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts)
        return (opts.outWidth.coerceAtLeast(0)) to (opts.outHeight.coerceAtLeast(0))
    }

    private fun decodeBoundedBitmap(
        rawBytes: ByteArray,
        exifOrientation: Int,
        maxDimensionPx: Int
    ): Bitmap {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(ByteBuffer.wrap(rawBytes))
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val w = info.size.width
                val h = info.size.height
                val maxSide = max(w, h)
                if (maxSide > maxDimensionPx) {
                    val scale = maxDimensionPx.toFloat() / maxSide.toFloat()
                    decoder.setTargetSize(
                        (w * scale).roundToInt().coerceAtLeast(1),
                        (h * scale).roundToInt().coerceAtLeast(1)
                    )
                }
            }
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDimensionPx)
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
            ?: throw IOException("BitmapFactory could not decode image bytes")
        return applyExifRotationIfNeeded(decoded, exifOrientation)
    }

    private fun applyExifRotationIfNeeded(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            2 -> matrix.setScale(-1f, 1f)
            3 -> matrix.setRotate(180f)
            4 -> {
                matrix.setRotate(180f)
                matrix.postScale(-1f, 1f)
            }
            5 -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            6 -> matrix.setRotate(90f)
            7 -> {
                matrix.setRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            8 -> matrix.setRotate(270f)
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) {
            bitmap.recycle()
        }
        return rotated
    }

    private fun computeInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var sample = 1
        val maxSide = max(width, height)
        while (maxSide / (sample * 2) >= maxDim) {
            sample *= 2
        }
        return sample
    }

    private fun readBoundedBytes(uri: Uri, maxBytes: Int): ByteArray {
        val input = contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to open InputStream for $uri")
        input.use { stream ->
            val buffer = ByteArray(16 * 1024)
            val out = ByteArrayOutputStream()
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read == -1) break
                total += read
                if (total > maxBytes) {
                    throw IOException("Image exceeds max supported size ($maxBytes bytes)")
                }
                out.write(buffer, 0, read)
            }
            val bytes = out.toByteArray()
            if (bytes.isEmpty()) {
                throw IOException("Shared image stream was empty")
            }
            return bytes
        }
    }

    companion object {
        private const val MAX_INPUT_BYTES = 50 * 1024 * 1024
        private const val PNG_MAX_PIXELS = 1_500_000L
        private const val JPEG_QUALITY = 92
    }
}
