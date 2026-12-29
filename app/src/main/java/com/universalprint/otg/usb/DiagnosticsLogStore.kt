package com.universalprint.otg.usb

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
 * MainActivity/MainScreen, and OtgPrintService.
 */
object DiagnosticsLogStore {
    private const val MAX_LOG_LINES = 400

    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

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

    fun info(category: LogCategory, message: String) = log(LogSeverity.INFO, category, message)

    fun warn(category: LogCategory, message: String) = log(LogSeverity.WARN, category, message)

    fun error(category: LogCategory, message: String) = log(LogSeverity.ERR, category, message)

    fun clear() {
        _entries.value = emptyList()
        info(LogCategory.APP, "Diagnostics log cleared.")
    }
}
