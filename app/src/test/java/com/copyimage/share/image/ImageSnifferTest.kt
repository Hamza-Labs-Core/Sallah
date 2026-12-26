package com.copyimage.share.image

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageSnifferTest {

    @Test
    fun `sniffs PNG magic bytes regardless of declared mime`() {
        val pngHeader = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D
        )
        assertEquals(ImageFormat.PNG, ImageSniffer.sniff(pngHeader, "image/*"))
    }

    @Test
    fun `sniffs JPEG magic bytes`() {
        val jpgHeader = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        assertEquals(ImageFormat.JPEG, ImageSniffer.sniff(jpgHeader, null))
    }

    @Test
    fun `sniffs GIF89a magic bytes`() {
        val gifHeader = "GIF89a\u0001\u0000".toByteArray(Charsets.US_ASCII)
        assertEquals(ImageFormat.GIF, ImageSniffer.sniff(gifHeader, null))
    }

    @Test
    fun `sniffs WEBP RIFF container`() {
        val webpHeader = "RIFF\u0024\u0000\u0000\u0000WEBPVP8 ".toByteArray(Charsets.US_ASCII)
        assertEquals(ImageFormat.WEBP, ImageSniffer.sniff(webpHeader, null))
    }

    @Test
    fun `sniffs HEIC ftyp box`() {
        val heicHeader = byteArrayOf(
            0x00, 0x00, 0x00, 0x18,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'h'.code.toByte(), 'e'.code.toByte(), 'i'.code.toByte(), 'c'.code.toByte()
        )
        assertEquals(ImageFormat.HEIC, ImageSniffer.sniff(heicHeader, "image/heic"))
    }

    @Test
    fun `sniffs AVIF ftyp box`() {
        val avifHeader = byteArrayOf(
            0x00, 0x00, 0x00, 0x1C,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'a'.code.toByte(), 'v'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte()
        )
        assertEquals(ImageFormat.AVIF, ImageSniffer.sniff(avifHeader, null))
    }

    @Test
    fun `parses JPEG EXIF orientation 6 (90 deg CW) in big-endian TIFF`() {
        val jpegWithOrientation6 = buildMinimalExifJpeg(orientation = 6, littleEndian = false)
        assertEquals(6, ImageSniffer.parseJpegExifOrientation(jpegWithOrientation6))
    }

    @Test
    fun `parses JPEG EXIF orientation 8 (270 deg CW) in little-endian TIFF`() {
        val jpegWithOrientation8 = buildMinimalExifJpeg(orientation = 8, littleEndian = true)
        assertEquals(8, ImageSniffer.parseJpegExifOrientation(jpegWithOrientation8))
    }

    @Test
    fun `returns normal orientation 1 when JPEG has no EXIF`() {
        val plainJpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(),
            0xFF.toByte(), 0xD9.toByte()
        )
        assertEquals(1, ImageSniffer.parseJpegExifOrientation(plainJpeg))
    }

    @Test
    fun `strategy passes through upright JPEG and PNG within size limit`() {
        assertEquals(
            CopyStrategy.PASSTHROUGH,
            ImageSniffer.decideStrategy(ImageFormat.PNG, byteSize = 512_000, exifOrientation = 1)
        )
        assertEquals(
            CopyStrategy.PASSTHROUGH,
            ImageSniffer.decideStrategy(ImageFormat.JPEG, byteSize = 2_000_000, exifOrientation = 1)
        )
    }

    @Test
    fun `strategy always preserves GIF animation via passthrough`() {
        assertEquals(
            CopyStrategy.PASSTHROUGH,
            ImageSniffer.decideStrategy(ImageFormat.GIF, byteSize = 15_000_000, exifOrientation = 1)
        )
    }

    @Test
    fun `strategy transcodes rotated JPEG, oversized JPEG, HEIC, AVIF, and WEBP`() {
        assertEquals(
            CopyStrategy.TRANSCODE_TO_UNIVERSAL,
            ImageSniffer.decideStrategy(ImageFormat.JPEG, byteSize = 1_000_000, exifOrientation = 6)
        )
        assertEquals(
            CopyStrategy.TRANSCODE_TO_UNIVERSAL,
            ImageSniffer.decideStrategy(ImageFormat.JPEG, byteSize = 20_000_000, exifOrientation = 1)
        )
        assertEquals(
            CopyStrategy.TRANSCODE_TO_UNIVERSAL,
            ImageSniffer.decideStrategy(ImageFormat.HEIC, byteSize = 800_000, exifOrientation = 1)
        )
        assertEquals(
            CopyStrategy.TRANSCODE_TO_UNIVERSAL,
            ImageSniffer.decideStrategy(ImageFormat.AVIF, byteSize = 500_000, exifOrientation = 1)
        )
        assertEquals(
            CopyStrategy.TRANSCODE_TO_UNIVERSAL,
            ImageSniffer.decideStrategy(ImageFormat.WEBP, byteSize = 300_000, exifOrientation = 1)
        )
    }

    @Test
    fun `strategy honors forcePng and stripExifMetadata for JPEG`() {
        val jpegWithExif = buildMinimalExifJpeg(orientation = 1, littleEndian = true)
        assertEquals(true, ImageSniffer.hasJpegExifSegment(jpegWithExif))

        assertEquals(
            CopyStrategy.TRANSCODE_TO_UNIVERSAL,
            ImageSniffer.decideStrategy(
                format = ImageFormat.JPEG,
                byteSize = 500_000,
                exifOrientation = 1,
                forcePng = true
            )
        )
        assertEquals(
            CopyStrategy.TRANSCODE_TO_UNIVERSAL,
            ImageSniffer.decideStrategy(
                format = ImageFormat.JPEG,
                byteSize = 500_000,
                exifOrientation = 1,
                stripExifMetadata = true,
                hasExifMetadata = true
            )
        )
    }

    private fun buildMinimalExifJpeg(orientation: Int, littleEndian: Boolean): ByteArray {
        val out = ArrayList<Byte>()
        fun addBytes(vararg b: Int) = b.forEach { out.add(it.toByte()) }
        fun addU16(v: Int) {
            if (littleEndian) {
                addBytes(v and 0xFF, (v ushr 8) and 0xFF)
            } else {
                addBytes((v ushr 8) and 0xFF, v and 0xFF)
            }
        }
        fun addU32(v: Int) {
            if (littleEndian) {
                addBytes(v and 0xFF, (v ushr 8) and 0xFF, (v ushr 16) and 0xFF, (v ushr 24) and 0xFF)
            } else {
                addBytes((v ushr 24) and 0xFF, (v ushr 16) and 0xFF, (v ushr 8) and 0xFF, v and 0xFF)
            }
        }

        // SOI
        addBytes(0xFF, 0xD8)
        // APP1 marker + length (2 + 6 + 8 + 2 + 12 = 30)
        addBytes(0xFF, 0xE1, 0x00, 30)
        // "Exif\0\0"
        addBytes('E'.code, 'x'.code, 'i'.code, 'f'.code, 0x00, 0x00)
        // TIFF header
        if (littleEndian) addBytes('I'.code, 'I'.code) else addBytes('M'.code, 'M'.code)
        addU16(0x002A)
        addU32(8) // IFD0 offset
        // IFD0: 1 entry
        addU16(1)
        // Tag 0x0112 (Orientation), Type 3 (SHORT), Count 1, Value
        addU16(0x0112)
        addU16(3)
        addU32(1)
        addU16(orientation)
        addU16(0)
        // EOI
        addBytes(0xFF, 0xD9)
        return out.toByteArray()
    }
}
