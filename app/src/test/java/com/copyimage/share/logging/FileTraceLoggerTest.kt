package com.copyimage.share.logging

import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileTraceLoggerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `writes structured trace entries with traceId and elapsed timing to file`() {
        val logFile = File(tempFolder.newFolder("logs"), "copy_image_trace.log")
        var now = 1_000L
        val logger = FileTraceLogger(
            logFile = logFile,
            maxBytes = 64 * 1024,
            clock = { now },
            sink = { _, _, _ -> }
        )

        val traceId = "tr-test-1"
        val result = logger.traceSpan(traceId, "decode_image", mapOf("mime" to "image/heic")) {
            now += 42L
            "ok"
        }

        assertTrue(result == "ok")
        assertTrue(logFile.exists())
        val content = logFile.readText()
        assertTrue("Expected traceId in log: $content", content.contains("traceId=tr-test-1"))
        assertTrue("Expected span start in log: $content", content.contains("op=decode_image.start"))
        assertTrue("Expected span end with elapsedMs=42 in log: $content", content.contains("op=decode_image.ok") && content.contains("elapsedMs=42"))
    }

    @Test
    fun `rotates log file when exceeding maxBytes`() {
        val logDir = tempFolder.newFolder("logs_rotate")
        val logFile = File(logDir, "copy_image_trace.log")
        val logger = FileTraceLogger(
            logFile = logFile,
            maxBytes = 200L,
            clock = { 5_000L },
            sink = { _, _, _ -> }
        )

        repeat(10) { i ->
            logger.info("tr-$i", "event_$i", mapOf("payload" to "0123456789abcdef0123456789abcdef"))
        }

        val rotated = File(logDir, "copy_image_trace.log.1")
        assertTrue("Expected rotated backup log file to exist", rotated.exists())
        assertTrue("Expected active log file to exist", logFile.exists())
    }
}
