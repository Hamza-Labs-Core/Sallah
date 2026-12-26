package com.copyimage.share.image

enum class ImageFormat(val mimeType: String, val extension: String) {
    PNG("image/png", "png"),
    JPEG("image/jpeg", "jpg"),
    GIF("image/gif", "gif"),
    WEBP("image/webp", "webp"),
    HEIC("image/heic", "heic"),
    AVIF("image/avif", "avif"),
    BMP("image/bmp", "bmp"),
    UNKNOWN("application/octet-stream", "bin")
}

enum class CopyStrategy {
    PASSTHROUGH,
    TRANSCODE_TO_UNIVERSAL
}

object ImageSniffer {

    private const val DEFAULT_MAX_PASSTHROUGH_BYTES = 10L * 1024L * 1024L

    fun sniff(header: ByteArray, declaredMime: String? = null): ImageFormat {
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (header.size >= 8 &&
            header[0] == 0x89.toByte() &&
            header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() &&
            header[3] == 0x47.toByte() &&
            header[4] == 0x0D.toByte() &&
            header[5] == 0x0A.toByte() &&
            header[6] == 0x1A.toByte() &&
            header[7] == 0x0A.toByte()
        ) {
            return ImageFormat.PNG
        }

        // JPEG: FF D8 FF
        if (header.size >= 3 &&
            header[0] == 0xFF.toByte() &&
            header[1] == 0xD8.toByte() &&
            header[2] == 0xFF.toByte()
        ) {
            return ImageFormat.JPEG
        }

        // GIF: GIF87a or GIF89a
        if (header.size >= 6) {
            val sig = String(header, 0, 6, Charsets.US_ASCII)
            if (sig == "GIF87a" || sig == "GIF89a") {
                return ImageFormat.GIF
            }
        }

        // WEBP: RIFF....WEBP
        if (header.size >= 12) {
            val riff = String(header, 0, 4, Charsets.US_ASCII)
            val webp = String(header, 8, 4, Charsets.US_ASCII)
            if (riff == "RIFF" && webp == "WEBP") {
                return ImageFormat.WEBP
            }
        }

        // ISO BMFF (HEIC / HEIF / AVIF): ....ftyp<brand>
        if (header.size >= 12) {
            val ftyp = String(header, 4, 4, Charsets.US_ASCII)
            if (ftyp == "ftyp") {
                val brand = String(header, 8, 4, Charsets.US_ASCII).lowercase()
                when (brand) {
                    "heic", "heix", "hevc", "hevx", "mif1", "msf1", "heis", "heim" -> return ImageFormat.HEIC
                    "avif", "avis" -> return ImageFormat.AVIF
                }
            }
        }

        // BMP: BM
        if (header.size >= 2 && header[0] == 'B'.code.toByte() && header[1] == 'M'.code.toByte()) {
            return ImageFormat.BMP
        }

        // Fallback to declared MIME type if magic bytes were inconclusive
        return when (declaredMime?.lowercase()?.trim()) {
            "image/png" -> ImageFormat.PNG
            "image/jpeg", "image/jpg" -> ImageFormat.JPEG
            "image/gif" -> ImageFormat.GIF
            "image/webp" -> ImageFormat.WEBP
            "image/heic", "image/heif" -> ImageFormat.HEIC
            "image/avif" -> ImageFormat.AVIF
            "image/bmp", "image/x-ms-bmp" -> ImageFormat.BMP
            else -> ImageFormat.UNKNOWN
        }
    }

    /**
     * Parses EXIF orientation (tag 0x0112) from a JPEG byte array without Android dependencies.
     * Returns 1 (normal) if no EXIF block or orientation tag is found.
     */
    fun parseJpegExifOrientation(bytes: ByteArray): Int {
        if (bytes.size < 4 || bytes[0] != 0xFF.toByte() || bytes[1] != 0xD8.toByte()) {
            return 1
        }
        var offset = 2
        while (offset + 4 <= bytes.size) {
            // Skip fill bytes
            while (offset < bytes.size && bytes[offset] != 0xFF.toByte()) {
                offset++
            }
            while (offset < bytes.size && bytes[offset] == 0xFF.toByte()) {
                offset++
            }
            if (offset >= bytes.size) return 1

            val marker = bytes[offset].toInt() and 0xFF
            offset++

            // SOS (0xDA) or EOI (0xD9) -> stop scanning headers
            if (marker == 0xDA || marker == 0xD9) return 1
            // Standalone markers without length
            if (marker == 0x01 || marker in 0xD0..0xD8) continue

            if (offset + 2 > bytes.size) return 1
            val segmentLength = readU16BE(bytes, offset)
            if (segmentLength < 2 || offset + segmentLength > bytes.size) return 1

            if (marker == 0xE1 && segmentLength >= 16) {
                val payloadStart = offset + 2
                if (bytes[payloadStart] == 'E'.code.toByte() &&
                    bytes[payloadStart + 1] == 'x'.code.toByte() &&
                    bytes[payloadStart + 2] == 'i'.code.toByte() &&
                    bytes[payloadStart + 3] == 'f'.code.toByte() &&
                    bytes[payloadStart + 4] == 0.toByte() &&
                    bytes[payloadStart + 5] == 0.toByte()
                ) {
                    val tiffStart = payloadStart + 6
                    val tiffEnd = offset + segmentLength
                    return parseTiffOrientation(bytes, tiffStart, tiffEnd)
                }
            }
            offset += segmentLength
        }
        return 1
    }

    private fun parseTiffOrientation(bytes: ByteArray, tiffStart: Int, tiffEnd: Int): Int {
        if (tiffStart + 8 > tiffEnd) return 1
        val littleEndian = when {
            bytes[tiffStart] == 'I'.code.toByte() && bytes[tiffStart + 1] == 'I'.code.toByte() -> true
            bytes[tiffStart] == 'M'.code.toByte() && bytes[tiffStart + 1] == 'M'.code.toByte() -> false
            else -> return 1
        }
        val magic = readU16(bytes, tiffStart + 2, littleEndian)
        if (magic != 0x002A) return 1

        val ifdOffset = readU32(bytes, tiffStart + 4, littleEndian)
        val ifdStart = tiffStart + ifdOffset
        if (ifdOffset < 8 || ifdStart + 2 > tiffEnd) return 1

        val entryCount = readU16(bytes, ifdStart, littleEndian)
        var cursor = ifdStart + 2
        for (i in 0 until entryCount) {
            if (cursor + 12 > tiffEnd) return 1
            val tag = readU16(bytes, cursor, littleEndian)
            if (tag == 0x0112) {
                val value = readU16(bytes, cursor + 8, littleEndian)
                return if (value in 1..8) value else 1
            }
            cursor += 12
        }
        return 1
    }

    /**
     * Returns true if a JPEG contains an APP1 EXIF segment (which may hold GPS/camera metadata).
     */
    fun hasJpegExifSegment(bytes: ByteArray): Boolean {
        if (bytes.size < 4 || bytes[0] != 0xFF.toByte() || bytes[1] != 0xD8.toByte()) {
            return false
        }
        var offset = 2
        while (offset + 4 <= bytes.size) {
            while (offset < bytes.size && bytes[offset] != 0xFF.toByte()) offset++
            while (offset < bytes.size && bytes[offset] == 0xFF.toByte()) offset++
            if (offset >= bytes.size) return false
            val marker = bytes[offset].toInt() and 0xFF
            offset++
            if (marker == 0xDA || marker == 0xD9) return false
            if (marker == 0x01 || marker in 0xD0..0xD8) continue
            if (offset + 2 > bytes.size) return false
            val segmentLength = readU16BE(bytes, offset)
            if (segmentLength < 2 || offset + segmentLength > bytes.size) return false
            if (marker == 0xE1 && segmentLength >= 8) {
                val p = offset + 2
                if (bytes[p] == 'E'.code.toByte() &&
                    bytes[p + 1] == 'x'.code.toByte() &&
                    bytes[p + 2] == 'i'.code.toByte() &&
                    bytes[p + 3] == 'f'.code.toByte()
                ) {
                    return true
                }
            }
            offset += segmentLength
        }
        return false
    }

    fun decideStrategy(
        format: ImageFormat,
        byteSize: Long,
        exifOrientation: Int,
        maxPassthroughBytes: Long = DEFAULT_MAX_PASSTHROUGH_BYTES,
        forcePng: Boolean = false,
        stripExifMetadata: Boolean = false,
        hasExifMetadata: Boolean = false
    ): CopyStrategy {
        return when (format) {
            ImageFormat.GIF -> CopyStrategy.PASSTHROUGH
            ImageFormat.PNG -> if (byteSize <= maxPassthroughBytes) {
                CopyStrategy.PASSTHROUGH
            } else {
                CopyStrategy.TRANSCODE_TO_UNIVERSAL
            }
            ImageFormat.JPEG -> {
                if (forcePng) return CopyStrategy.TRANSCODE_TO_UNIVERSAL
                if (stripExifMetadata && hasExifMetadata) return CopyStrategy.TRANSCODE_TO_UNIVERSAL
                if (exifOrientation == 1 && byteSize <= maxPassthroughBytes) {
                    CopyStrategy.PASSTHROUGH
                } else {
                    CopyStrategy.TRANSCODE_TO_UNIVERSAL
                }
            }
            ImageFormat.HEIC,
            ImageFormat.AVIF,
            ImageFormat.WEBP,
            ImageFormat.BMP,
            ImageFormat.UNKNOWN -> CopyStrategy.TRANSCODE_TO_UNIVERSAL
        }
    }

    private fun readU16BE(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)
    }

    private fun readU16(bytes: ByteArray, offset: Int, littleEndian: Boolean): Int {
        val b0 = bytes[offset].toInt() and 0xFF
        val b1 = bytes[offset + 1].toInt() and 0xFF
        return if (littleEndian) (b1 shl 8) or b0 else (b0 shl 8) or b1
    }

    private fun readU32(bytes: ByteArray, offset: Int, littleEndian: Boolean): Int {
        val b0 = bytes[offset].toInt() and 0xFF
        val b1 = bytes[offset + 1].toInt() and 0xFF
        val b2 = bytes[offset + 2].toInt() and 0xFF
        val b3 = bytes[offset + 3].toInt() and 0xFF
        return if (littleEndian) {
            (b3 shl 24) or (b2 shl 16) or (b1 shl 8) or b0
        } else {
            (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
        }
    }
}
