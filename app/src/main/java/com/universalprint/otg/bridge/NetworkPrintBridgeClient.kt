package com.universalprint.otg.bridge

import android.os.SystemClock
import com.universalprint.otg.usb.TransferOutcome
import com.universalprint.otg.usb.TransferResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class BridgeProtocol {
    IPP_CUPS,
    HTTP_BRIDGE
}

data class BridgeProbeResult(
    val reachable: Boolean,
    val httpCode: Int,
    val ippStatusCode: Int?,
    val message: String
)

/**
 * Pure-Kotlin LAN Print Bridge client (zero third-party networking libraries).
 *
 * Supports:
 * 1. IPP/1.1 (CUPS) — sends standard RFC 8010/8011 Get-Printer-Attributes and Print-Job
 *    requests to a PC or Raspberry Pi CUPS server hosting Canon UFR II LT / CAPT drivers
 *    (e.g., http://192.168.1.10:631/printers/Canon_LBP6030 or ipp://...).
 * 2. Generic HTTP Print-Bridge — POSTs raw PDF/JPG/PNG/text bytes with Content-Type and
 *    X-Document-Name headers to a lightweight local print-bridge endpoint.
 */
class NetworkPrintBridgeClient(
    private val onLog: (String) -> Unit
) {
    private data class ResolvedEndpoint(
        val httpUrl: URL,
        val ippPrinterUri: String
    )

    suspend fun testConnection(
        rawEndpoint: String,
        protocol: BridgeProtocol
    ): BridgeProbeResult = withContext(Dispatchers.IO) {
        val resolved = resolveEndpoint(rawEndpoint, protocol).getOrElse { err ->
            val msg = err.message ?: "Invalid bridge URL."
            onLog("BRIDGE PROBE ERROR: $msg")
            return@withContext BridgeProbeResult(false, -1, null, msg)
        }

        val start = SystemClock.elapsedRealtime()
        onLog("BRIDGE PROBE [$protocol]: ${resolved.httpUrl} (ippUri=${resolved.ippPrinterUri})")

        when (protocol) {
            BridgeProtocol.IPP_CUPS -> probeIpp(resolved, start)
            BridgeProtocol.HTTP_BRIDGE -> probeHttp(resolved, start)
        }
    }

    suspend fun submitJob(
        rawEndpoint: String,
        protocol: BridgeProtocol,
        documentBytes: ByteArray,
        documentName: String,
        mimeType: String
    ): TransferResult = withContext(Dispatchers.IO) {
        if (documentBytes.isEmpty()) {
            val msg = "Document '$documentName' is empty (0 bytes)."
            onLog("BRIDGE ABORT: $msg")
            return@withContext TransferResult(
                false, 0, 0, 0, 0L, msg, TransferOutcome.BRIDGE_FAILED
            )
        }

        val resolved = resolveEndpoint(rawEndpoint, protocol).getOrElse { err ->
            val msg = err.message ?: "Invalid bridge URL."
            onLog("BRIDGE ABORT: $msg")
            return@withContext TransferResult(
                false, 0, documentBytes.size, 0, 0L, msg, TransferOutcome.BRIDGE_FAILED
            )
        }

        val start = SystemClock.elapsedRealtime()
        onLog(
            "BRIDGE TX START [$protocol]: '$documentName' (${documentBytes.size} B, $mimeType) -> ${resolved.httpUrl}"
        )

        when (protocol) {
            BridgeProtocol.IPP_CUPS -> submitIppPrintJob(
                resolved = resolved,
                documentBytes = documentBytes,
                documentName = documentName,
                mimeType = mimeType,
                startElapsed = start
            )

            BridgeProtocol.HTTP_BRIDGE -> submitHttpBridgeJob(
                resolved = resolved,
                documentBytes = documentBytes,
                documentName = documentName,
                mimeType = mimeType,
                startElapsed = start
            )
        }
    }

    fun buildPlainTextTestJob(): ByteArray {
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        return (
            "OTG-Print LAN Bridge Test Page\n" +
                "==============================\n" +
                "Timestamp: $now\n" +
                "Pipeline : Android OTG-Print -> LAN CUPS/IPP Bridge\n" +
                "Status   : Bridge job submission OK!\n\n"
            ).toByteArray(Charsets.UTF_8)
    }

    private fun probeIpp(resolved: ResolvedEndpoint, startElapsed: Long): BridgeProbeResult {
        var conn: HttpURLConnection? = null
        return try {
            val body = buildIppGetPrinterAttributes(resolved.ippPrinterUri)
            conn = openPostConnection(resolved.httpUrl, "application/ipp", body.size)
            conn.outputStream.use { it.write(body) }

            val httpCode = conn.responseCode
            val responseBytes = readResponseBytes(conn)
            val elapsed = elapsed(startElapsed)

            if (httpCode !in 200..299) {
                val msg = "CUPS/IPP HTTP $httpCode (${elapsed}ms). Check IP, port 631, and printer queue name."
                onLog("BRIDGE PROBE FAIL: $msg")
                return BridgeProbeResult(false, httpCode, null, msg)
            }

            val parsed = parseIppResponse(responseBytes)
            val ok = parsed.statusCode in 0x0000..0x00FF
            val msg = if (ok) {
                "CUPS/IPP reachable (HTTP $httpCode, IPP ${parsed.statusLabel}, ${elapsed}ms)"
            } else {
                "CUPS/IPP returned error (HTTP $httpCode, IPP ${parsed.statusLabel}, ${elapsed}ms)"
            }
            onLog(if (ok) "BRIDGE PROBE OK: $msg" else "BRIDGE PROBE FAIL: $msg")
            BridgeProbeResult(ok, httpCode, parsed.statusCode, msg)
        } catch (e: Exception) {
            val msg = "CUPS/IPP probe failed: ${e.javaClass.simpleName}: ${e.message}"
            onLog("BRIDGE PROBE ERROR: $msg")
            BridgeProbeResult(false, -1, null, msg)
        } finally {
            conn?.disconnect()
        }
    }

    private fun probeHttp(resolved: ResolvedEndpoint, startElapsed: Long): BridgeProbeResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (resolved.httpUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = PROBE_READ_TIMEOUT_MS
                instanceFollowRedirects = true
            }
            val code = conn.responseCode
            val elapsed = elapsed(startElapsed)
            // 2xx, 405 Method Not Allowed (POST-only print endpoint) still confirms bridge is reachable.
            val reachable = code in 200..299 || code == 405
            val msg = if (reachable) {
                "HTTP Bridge reachable (HTTP $code, ${elapsed}ms)"
            } else {
                "HTTP Bridge returned HTTP $code (${elapsed}ms)"
            }
            onLog(if (reachable) "BRIDGE PROBE OK: $msg" else "BRIDGE PROBE FAIL: $msg")
            BridgeProbeResult(reachable, code, null, msg)
        } catch (e: Exception) {
            val msg = "HTTP Bridge unreachable: ${e.javaClass.simpleName}: ${e.message}"
            onLog("BRIDGE PROBE ERROR: $msg")
            BridgeProbeResult(false, -1, null, msg)
        } finally {
            conn?.disconnect()
        }
    }

    private fun submitIppPrintJob(
        resolved: ResolvedEndpoint,
        documentBytes: ByteArray,
        documentName: String,
        mimeType: String,
        startElapsed: Long
    ): TransferResult {
        var conn: HttpURLConnection? = null
        return try {
            val header = buildIppPrintJobHeader(
                printerUri = resolved.ippPrinterUri,
                jobName = documentName,
                mimeType = mimeType
            )
            val totalPayload = header.size + documentBytes.size
            conn = openPostConnection(resolved.httpUrl, "application/ipp", totalPayload)
            conn.outputStream.use { out ->
                out.write(header)
                out.write(documentBytes)
                out.flush()
            }

            val httpCode = conn.responseCode
            val responseBytes = readResponseBytes(conn)
            val elapsed = elapsed(startElapsed)

            if (httpCode !in 200..299) {
                val msg = "CUPS/IPP rejected request (HTTP $httpCode, ${elapsed}ms)."
                onLog("BRIDGE TX FAIL: $msg")
                return TransferResult(
                    false, 0, documentBytes.size, 0, elapsed, msg, TransferOutcome.BRIDGE_FAILED
                )
            }

            val parsed = parseIppResponse(responseBytes)
            val accepted = parsed.statusCode in 0x0000..0x00FF
            val jobSuffix = parsed.jobId?.let { ", job-id=$it" } ?: ""
            val msg = if (accepted) {
                "CUPS/IPP ACCEPTED job (${documentBytes.size} B, IPP ${parsed.statusLabel}$jobSuffix, ${elapsed}ms) — host driver will render."
            } else {
                "CUPS/IPP rejected job (IPP ${parsed.statusLabel}, ${elapsed}ms)."
            }
            onLog(if (accepted) "BRIDGE TX OK: $msg" else "BRIDGE TX FAIL: $msg")
            TransferResult(
                success = accepted,
                bytesSent = if (accepted) documentBytes.size else 0,
                totalBytes = documentBytes.size,
                chunksSent = 1,
                elapsedMs = elapsed,
                message = msg,
                outcome = if (accepted) TransferOutcome.BRIDGE_JOB_ACCEPTED else TransferOutcome.BRIDGE_FAILED
            )
        } catch (e: Exception) {
            val msg = "CUPS/IPP print error: ${e.javaClass.simpleName}: ${e.message}"
            onLog("BRIDGE TX ERROR: $msg")
            TransferResult(
                false, 0, documentBytes.size, 0, elapsed(startElapsed), msg, TransferOutcome.BRIDGE_FAILED
            )
        } finally {
            conn?.disconnect()
        }
    }

    private fun submitHttpBridgeJob(
        resolved: ResolvedEndpoint,
        documentBytes: ByteArray,
        documentName: String,
        mimeType: String,
        startElapsed: Long
    ): TransferResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = openPostConnection(resolved.httpUrl, mimeType, documentBytes.size).apply {
                setRequestProperty("X-Document-Name", documentName.replace(Regex("[^A-Za-z0-9._ -]"), "_"))
            }
            conn.outputStream.use { out ->
                out.write(documentBytes)
                out.flush()
            }

            val httpCode = conn.responseCode
            val responseText = String(readResponseBytes(conn), Charsets.UTF_8).trim().take(120)
            val elapsed = elapsed(startElapsed)
            val accepted = httpCode in 200..299
            val extra = if (responseText.isNotEmpty()) " ($responseText)" else ""
            val msg = if (accepted) {
                "HTTP Bridge ACCEPTED job (${documentBytes.size} B, HTTP $httpCode, ${elapsed}ms)$extra"
            } else {
                "HTTP Bridge failed (HTTP $httpCode, ${elapsed}ms)$extra"
            }
            onLog(if (accepted) "BRIDGE TX OK: $msg" else "BRIDGE TX FAIL: $msg")
            TransferResult(
                success = accepted,
                bytesSent = if (accepted) documentBytes.size else 0,
                totalBytes = documentBytes.size,
                chunksSent = 1,
                elapsedMs = elapsed,
                message = msg,
                outcome = if (accepted) TransferOutcome.BRIDGE_JOB_ACCEPTED else TransferOutcome.BRIDGE_FAILED
            )
        } catch (e: Exception) {
            val msg = "HTTP Bridge error: ${e.javaClass.simpleName}: ${e.message}"
            onLog("BRIDGE TX ERROR: $msg")
            TransferResult(
                false, 0, documentBytes.size, 0, elapsed(startElapsed), msg, TransferOutcome.BRIDGE_FAILED
            )
        } finally {
            conn?.disconnect()
        }
    }

    private fun openPostConnection(url: URL, contentType: String, contentLength: Int): HttpURLConnection {
        return (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            doInput = true
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = JOB_READ_TIMEOUT_MS
            setRequestProperty("Content-Type", contentType)
            setRequestProperty("User-Agent", "OTG-Print/Android")
            setFixedLengthStreamingMode(contentLength)
        }
    }

    private fun readResponseBytes(conn: HttpURLConnection): ByteArray {
        val stream = runCatching { conn.inputStream }.getOrNull() ?: conn.errorStream ?: return ByteArray(0)
        return stream.use { it.readBytes() }
    }

    private fun resolveEndpoint(raw: String, protocol: BridgeProtocol): Result<ResolvedEndpoint> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Enter a LAN Bridge or CUPS/IPP URL first."))
        }

        val withScheme = if (trimmed.contains("://")) {
            trimmed
        } else {
            "http://$trimmed"
        }

        return runCatching {
            val parsed = URI(withScheme)
            val scheme = parsed.scheme?.lowercase(Locale.US)
                ?: throw IllegalArgumentException("Missing URL scheme.")
            val host = parsed.host
                ?: throw IllegalArgumentException("Invalid host in URL '$trimmed'.")
            val path = parsed.rawPath?.takeIf { it.isNotEmpty() } ?: "/"

            val httpScheme = when (scheme) {
                "ipp", "http" -> "http"
                "ipps", "https" -> "https"
                else -> throw IllegalArgumentException("Unsupported scheme '$scheme' (use http, https, ipp, or ipps).")
            }
            val port = when {
                parsed.port > 0 -> parsed.port
                protocol == BridgeProtocol.IPP_CUPS || scheme == "ipp" || scheme == "ipps" -> 631
                httpScheme == "https" -> 443
                else -> 80
            }

            val httpUrl = URL("$httpScheme://$host:$port$path")
            val ippScheme = if (httpScheme == "https") "ipps" else "ipp"
            val ippUri = "$ippScheme://$host:$port$path"
            ResolvedEndpoint(httpUrl = httpUrl, ippPrinterUri = ippUri)
        }
    }

    private fun buildIppGetPrinterAttributes(printerUri: String): ByteArray {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        out.writeByte(0x01) // IPP major 1
        out.writeByte(0x01) // IPP minor 1
        out.writeShort(IPP_OP_GET_PRINTER_ATTRIBUTES)
        out.writeInt(1) // request-id
        out.writeByte(IPP_TAG_OPERATION_ATTRS)
        writeIppAttr(out, IPP_TAG_CHARSET, "attributes-charset", "utf-8")
        writeIppAttr(out, IPP_TAG_NATURAL_LANGUAGE, "attributes-natural-language", "en")
        writeIppAttr(out, IPP_TAG_URI, "printer-uri", printerUri)
        writeIppAttr(out, IPP_TAG_KEYWORD, "requested-attributes", "printer-state")
        out.writeByte(IPP_TAG_END_OF_ATTRS)
        out.flush()
        return baos.toByteArray()
    }

    private fun buildIppPrintJobHeader(
        printerUri: String,
        jobName: String,
        mimeType: String
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        out.writeByte(0x01) // IPP major 1
        out.writeByte(0x01) // IPP minor 1
        out.writeShort(IPP_OP_PRINT_JOB)
        out.writeInt(2) // request-id
        out.writeByte(IPP_TAG_OPERATION_ATTRS)
        writeIppAttr(out, IPP_TAG_CHARSET, "attributes-charset", "utf-8")
        writeIppAttr(out, IPP_TAG_NATURAL_LANGUAGE, "attributes-natural-language", "en")
        writeIppAttr(out, IPP_TAG_URI, "printer-uri", printerUri)
        writeIppAttr(out, IPP_TAG_NAME_WITHOUT_LANG, "requesting-user-name", "OTG-Print")
        writeIppAttr(out, IPP_TAG_NAME_WITHOUT_LANG, "job-name", jobName.take(120))
        writeIppAttr(out, IPP_TAG_MIME_MEDIA_TYPE, "document-format", mimeType)
        out.writeByte(IPP_TAG_END_OF_ATTRS)
        out.flush()
        return baos.toByteArray()
    }

    private fun writeIppAttr(out: DataOutputStream, tag: Int, name: String, value: String) {
        val nameBytes = name.toByteArray(Charsets.UTF_8)
        val valueBytes = value.toByteArray(Charsets.UTF_8)
        out.writeByte(tag)
        out.writeShort(nameBytes.size)
        out.write(nameBytes)
        out.writeShort(valueBytes.size)
        out.write(valueBytes)
    }

    private data class ParsedIppResponse(
        val statusCode: Int,
        val statusLabel: String,
        val jobId: Int?
    )

    private fun parseIppResponse(bytes: ByteArray): ParsedIppResponse {
        if (bytes.size < 8) {
            return ParsedIppResponse(-1, "invalid-response(${bytes.size}B)", null)
        }
        val statusCode = ((bytes[2].toInt() and 0xFF) shl 8) or (bytes[3].toInt() and 0xFF)
        val jobId = extractIppIntegerAttribute(bytes, "job-id")
        val statusName = when (statusCode) {
            0x0000 -> "0x0000 successful-ok"
            0x0001 -> "0x0001 successful-ok-ignored-attrs"
            0x0002 -> "0x0002 successful-ok-conflicting-attrs"
            0x0400 -> "0x0400 client-error-bad-request"
            0x0401 -> "0x0401 client-error-forbidden"
            0x0402 -> "0x0402 client-error-not-authenticated"
            0x0406 -> "0x0406 client-error-not-found"
            0x040A -> "0x040A client-error-document-format-not-supported"
            0x0500 -> "0x0500 server-error-internal-error"
            0x0507 -> "0x0507 server-error-busy"
            else -> String.format(Locale.US, "0x%04X", statusCode)
        }
        return ParsedIppResponse(statusCode, statusName, jobId)
    }

    private fun extractIppIntegerAttribute(bytes: ByteArray, targetName: String): Int? {
        var i = 8
        while (i < bytes.size) {
            val tag = bytes[i].toInt() and 0xFF
            i += 1
            if (tag == IPP_TAG_END_OF_ATTRS) break
            if (tag in 0x00..0x0F) continue // group delimiter tag
            if (i + 2 > bytes.size) break
            val nameLen = ((bytes[i].toInt() and 0xFF) shl 8) or (bytes[i + 1].toInt() and 0xFF)
            i += 2
            if (i + nameLen + 2 > bytes.size) break
            val name = String(bytes, i, nameLen, Charsets.UTF_8)
            i += nameLen
            val valueLen = ((bytes[i].toInt() and 0xFF) shl 8) or (bytes[i + 1].toInt() and 0xFF)
            i += 2
            if (i + valueLen > bytes.size) break
            if (name == targetName && tag == IPP_TAG_INTEGER && valueLen == 4) {
                return ((bytes[i].toInt() and 0xFF) shl 24) or
                    ((bytes[i + 1].toInt() and 0xFF) shl 16) or
                    ((bytes[i + 2].toInt() and 0xFF) shl 8) or
                    (bytes[i + 3].toInt() and 0xFF)
            }
            i += valueLen
        }
        return null
    }

    private fun elapsed(startMs: Long): Long = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(0L)

    companion object {
        private const val CONNECT_TIMEOUT_MS = 5000
        private const val PROBE_READ_TIMEOUT_MS = 6000
        private const val JOB_READ_TIMEOUT_MS = 20000

        private const val IPP_OP_PRINT_JOB = 0x0002
        private const val IPP_OP_GET_PRINTER_ATTRIBUTES = 0x000B

        private const val IPP_TAG_OPERATION_ATTRS = 0x01
        private const val IPP_TAG_END_OF_ATTRS = 0x03
        private const val IPP_TAG_INTEGER = 0x21
        private const val IPP_TAG_NAME_WITHOUT_LANG = 0x42
        private const val IPP_TAG_KEYWORD = 0x44
        private const val IPP_TAG_URI = 0x45
        private const val IPP_TAG_CHARSET = 0x47
        private const val IPP_TAG_NATURAL_LANGUAGE = 0x48
        private const val IPP_TAG_MIME_MEDIA_TYPE = 0x49
    }
}
