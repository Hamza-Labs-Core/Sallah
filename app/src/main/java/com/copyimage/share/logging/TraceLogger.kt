package com.copyimage.share.logging

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

interface TraceLogger {
    fun newTraceId(): String
    fun info(traceId: String, op: String, fields: Map<String, Any?> = emptyMap())
    fun error(traceId: String, op: String, throwable: Throwable?, fields: Map<String, Any?> = emptyMap())
    fun <T> traceSpan(
        traceId: String,
        op: String,
        fields: Map<String, Any?> = emptyMap(),
        block: () -> T
    ): T
}

class FileTraceLogger(
    private val logFile: File,
    private val maxBytes: Long = 512L * 1024L,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val sink: (level: String, tag: String, message: String) -> Unit = { level, tag, msg ->
        when (level) {
            "ERROR" -> Log.e(tag, msg)
            else -> Log.d(tag, msg)
        }
    }
) : TraceLogger {

    private val lock = Any()
    private val timeFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US)

    override fun newTraceId(): String = "tr-${UUID.randomUUID().toString().substring(0, 8)}"

    override fun info(traceId: String, op: String, fields: Map<String, Any?>) {
        writeLine("INFO", traceId, op, fields, null)
    }

    override fun error(
        traceId: String,
        op: String,
        throwable: Throwable?,
        fields: Map<String, Any?>
    ) {
        writeLine("ERROR", traceId, op, fields, throwable)
    }

    override fun <T> traceSpan(
        traceId: String,
        op: String,
        fields: Map<String, Any?>,
        block: () -> T
    ): T {
        val startMs = clock()
        info(traceId, "$op.start", fields)
        return try {
            val result = block()
            val elapsedMs = (clock() - startMs).coerceAtLeast(0L)
            info(traceId, "$op.ok", fields + mapOf("elapsedMs" to elapsedMs))
            result
        } catch (t: Throwable) {
            val elapsedMs = (clock() - startMs).coerceAtLeast(0L)
            error(traceId, "$op.fail", t, fields + mapOf("elapsedMs" to elapsedMs))
            throw t
        }
    }

    private fun writeLine(
        level: String,
        traceId: String,
        op: String,
        fields: Map<String, Any?>,
        throwable: Throwable?
    ) {
        val now = clock()
        val formattedFields = if (fields.isEmpty()) {
            ""
        } else {
            " " + fields.entries.joinToString(" ") { (k, v) -> "$k=${sanitize(v)}" }
        }
        val errSuffix = if (throwable != null) {
            " errType=${throwable.javaClass.simpleName} errMsg=${sanitize(throwable.message)}"
        } else {
            ""
        }
        val body = "traceId=$traceId op=$op$formattedFields$errSuffix"
        sink(level, TAG, body)

        synchronized(lock) {
            try {
                logFile.parentFile?.mkdirs()
                if (logFile.exists() && logFile.length() >= maxBytes) {
                    val backup = File(logFile.parentFile, "${logFile.name}.1")
                    if (backup.exists()) backup.delete()
                    logFile.renameTo(backup)
                }
                val ts = timeFormat.format(Date(now))
                logFile.appendText("$ts [$level] $body\n")
            } catch (_: Throwable) {
                // Logging must never crash a share-to-clipboard action.
            }
        }
    }

    private fun sanitize(value: Any?): String {
        return value?.toString()?.replace('\n', ' ')?.replace('\r', ' ') ?: "null"
    }

    companion object {
        private const val TAG = "CopyImageShare"
        const val DEFAULT_LOG_RELATIVE_PATH = "logs/copy_image_trace.log"

        @Volatile
        private var instance: FileTraceLogger? = null

        fun getInstance(context: Context): FileTraceLogger {
            return instance ?: synchronized(this) {
                instance ?: FileTraceLogger(
                    logFile = File(context.applicationContext.filesDir, DEFAULT_LOG_RELATIVE_PATH)
                ).also { instance = it }
            }
        }

        internal fun resetForTest() {
            synchronized(this) {
                instance = null
            }
        }
    }
}
