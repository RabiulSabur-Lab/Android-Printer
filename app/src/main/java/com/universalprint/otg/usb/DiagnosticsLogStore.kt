package com.universalprint.otg.usb

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class LogSeverity {
    INFO,
    WARN,
    ERR
}

enum class LogCategory {
    USB,
    PROBE,
    FILE,
    PRINT,
    APP
}

data class LogEntry(
    val timestamp: String,
    val severity: LogSeverity,
    val category: LogCategory,
    val message: String
) {
    val formatted: String
        get() = "[$timestamp] [${severity.name}][${category.name}] $message"
}

/**
 * Lightweight in-process offline diagnostic log store shared by UsbOtgPrinterManager,
 * MainActivity/MainScreen, and OtgPrintService, with short-window deduplication support
 * to suppress duplicate USB attach/warning bursts across ActivityIntent & BroadcastReceiver.
 */
object DiagnosticsLogStore {
    private const val MAX_LOG_LINES = 400
    const val DEFAULT_DEDUP_WINDOW_MS = 3000L

    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    private val dedupTimestamps = ConcurrentHashMap<String, Long>()
    private val dedupLock = Any()

    fun log(severity: LogSeverity, category: LogCategory, message: String) {
        val ts = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
        val entry = LogEntry(
            timestamp = ts,
            severity = severity,
            category = category,
            message = message
        )
        _entries.update { current ->
            val updated = current + entry
            if (updated.size > MAX_LOG_LINES) updated.takeLast(MAX_LOG_LINES) else updated
        }
    }

    /**
     * Logs an entry only if no entry with the same [dedupKey] was logged within [windowMs].
     * Returns true if the entry was emitted, or false if suppressed as a recent duplicate.
     */
    fun logDeduped(
        severity: LogSeverity,
        category: LogCategory,
        message: String,
        dedupKey: String,
        windowMs: Long = DEFAULT_DEDUP_WINDOW_MS
    ): Boolean {
        val now = SystemClock.elapsedRealtime()
        synchronized(dedupLock) {
            val previous = dedupTimestamps[dedupKey]
            if (previous != null && (now - previous) < windowMs) {
                return false
            }
            dedupTimestamps[dedupKey] = now
        }
        log(severity, category, message)
        return true
    }

    fun clearDedupKeyPrefix(prefix: String) {
        synchronized(dedupLock) {
            val keys = dedupTimestamps.keys.filter { it.startsWith(prefix) }
            keys.forEach { dedupTimestamps.remove(it) }
        }
    }

    fun info(category: LogCategory, message: String) = log(LogSeverity.INFO, category, message)

    fun warn(category: LogCategory, message: String) = log(LogSeverity.WARN, category, message)

    fun error(category: LogCategory, message: String) = log(LogSeverity.ERR, category, message)

    fun clear() {
        synchronized(dedupLock) {
            dedupTimestamps.clear()
        }
        _entries.value = emptyList()
        info(LogCategory.APP, "Diagnostics log cleared.")
    }
}
