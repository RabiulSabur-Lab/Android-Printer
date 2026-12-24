package com.universalprint.otg.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class UsbEndpointInfo(
    val address: Int,
    val endpointNumber: Int,
    val direction: Int,
    val type: Int,
    val maxPacketSize: Int
) {
    val isBulkOut: Boolean
        get() = type == UsbConstants.USB_ENDPOINT_XFER_BULK &&
            direction == UsbConstants.USB_DIR_OUT

    val addressHex: String
        get() = String.format(Locale.US, "0x%02X", address)

    val directionLabel: String
        get() = when (direction) {
            UsbConstants.USB_DIR_OUT -> "OUT"
            UsbConstants.USB_DIR_IN -> "IN"
            else -> "DIR($direction)"
        }

    val typeLabel: String
        get() = when (type) {
            UsbConstants.USB_ENDPOINT_XFER_BULK -> "BULK"
            UsbConstants.USB_ENDPOINT_XFER_INT -> "INT"
            UsbConstants.USB_ENDPOINT_XFER_ISOC -> "ISOC"
            UsbConstants.USB_ENDPOINT_XFER_CONTROL -> "CTRL"
            else -> "TYPE($type)"
        }
}

data class UsbInterfaceInfo(
    val index: Int,
    val id: Int,
    val alternateSetting: Int,
    val interfaceClass: Int,
    val interfaceSubclass: Int,
    val interfaceProtocol: Int,
    val name: String?,
    val endpoints: List<UsbEndpointInfo>
) {
    val isPrinterClass: Boolean
        get() = interfaceClass == UsbConstants.USB_CLASS_PRINTER

    val bulkOutEndpoints: List<UsbEndpointInfo>
        get() = endpoints.filter { it.isBulkOut }

    val classLabel: String
        get() = UsbOtgPrinterManager.usbClassName(interfaceClass)
}

data class BulkOutTarget(
    val interfaceIndex: Int,
    val interfaceId: Int,
    val interfaceClass: Int,
    val endpointIndex: Int,
    val endpoint: UsbEndpointInfo
) {
    val isPrinterClass: Boolean
        get() = interfaceClass == UsbConstants.USB_CLASS_PRINTER
}

data class UsbPrinterDeviceInfo(
    val device: UsbDevice,
    val deviceId: Int,
    val deviceName: String,
    val vendorId: Int,
    val productId: Int,
    val manufacturerName: String?,
    val productName: String?,
    val deviceClass: Int,
    val deviceSubclass: Int,
    val deviceProtocol: Int,
    val hasPermission: Boolean,
    val interfaces: List<UsbInterfaceInfo>,
    val bulkOutTargets: List<BulkOutTarget>
) {
    val vidHex: String
        get() = String.format(Locale.US, "0x%04X", vendorId)

    val pidHex: String
        get() = String.format(Locale.US, "0x%04X", productId)

    val isPrinterClass: Boolean
        get() = deviceClass == UsbConstants.USB_CLASS_PRINTER ||
            interfaces.any { it.isPrinterClass }

    val preferredBulkOut: BulkOutTarget?
        get() = bulkOutTargets.firstOrNull { it.isPrinterClass } ?: bulkOutTargets.firstOrNull()

    val displayTitle: String
        get() {
            val label = listOfNotNull(
                manufacturerName?.trim()?.takeIf { it.isNotEmpty() },
                productName?.trim()?.takeIf { it.isNotEmpty() }
            ).joinToString(" ")
            return if (label.isNotEmpty()) label else "USB Device ($vidHex:$pidHex)"
        }
}

data class TransferResult(
    val success: Boolean,
    val bytesSent: Int,
    val totalBytes: Int,
    val chunksSent: Int,
    val elapsedMs: Long,
    val message: String
)

/**
 * Offline USB OTG Host manager for discovering USB printers, requesting runtime permission
 * via PendingIntent.FLAG_MUTABLE, handling ACTION_USB_DEVICE_ATTACHED, and performing
 * chunked bulk-out transfers with timeout & diagnostics logging.
 */
class UsbOtgPrinterManager(private val context: Context) {

    private val appContext: Context = context.applicationContext
    private val usbManager: UsbManager =
        appContext.getSystemService(Context.USB_SERVICE) as UsbManager

    val hasUsbHostFeature: Boolean =
        appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_USB_HOST)

    private val permissionAction: String = "${appContext.packageName}.ACTION_USB_PERMISSION"

    private val _devices = MutableStateFlow<List<UsbPrinterDeviceInfo>>(emptyList())
    val devices: StateFlow<List<UsbPrinterDeviceInfo>> = _devices.asStateFlow()

    private val _selectedDeviceName = MutableStateFlow<String?>(null)
    val selectedDeviceName: StateFlow<String?> = _selectedDeviceName.asStateFlow()

    private val _isTransferring = MutableStateFlow(false)
    val isTransferring: StateFlow<Boolean> = _isTransferring.asStateFlow()

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    private var isReceiverRegistered: Boolean = false

    private val usbBroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                permissionAction -> {
                    val device = IntentCompat.getParcelableExtra(
                        intent,
                        UsbManager.EXTRA_DEVICE,
                        UsbDevice::class.java
                    )
                    val granted = intent.getBooleanExtra(
                        UsbManager.EXTRA_PERMISSION_GRANTED,
                        false
                    )
                    if (device != null) {
                        val vidHex = String.format(Locale.US, "0x%04X", device.vendorId)
                        val pidHex = String.format(Locale.US, "0x%04X", device.productId)
                        appendLog(
                            if (granted) {
                                "USB permission GRANTED for ${device.deviceName} ($vidHex:$pidHex)"
                            } else {
                                "USB permission DENIED for ${device.deviceName} ($vidHex:$pidHex)"
                            }
                        )
                        scanDevices(logDetails = false)
                        if (granted) {
                            _selectedDeviceName.value = device.deviceName
                        }
                    } else {
                        appendLog("USB permission broadcast received without EXTRA_DEVICE (granted=$granted)")
                        scanDevices(logDetails = false)
                    }
                }

                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    val device = IntentCompat.getParcelableExtra(
                        intent,
                        UsbManager.EXTRA_DEVICE,
                        UsbDevice::class.java
                    )
                    onDeviceAttached(device, source = "BroadcastReceiver")
                }

                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val device = IntentCompat.getParcelableExtra(
                        intent,
                        UsbManager.EXTRA_DEVICE,
                        UsbDevice::class.java
                    )
                    if (device != null) {
                        val vidHex = String.format(Locale.US, "0x%04X", device.vendorId)
                        val pidHex = String.format(Locale.US, "0x%04X", device.productId)
                        appendLog("USB DETACHED: ${device.deviceName} ($vidHex:$pidHex)")
                    } else {
                        appendLog("USB DETACHED event received")
                    }
                    scanDevices(logDetails = false)
                }
            }
        }
    }

    init {
        val abis = Build.SUPPORTED_ABIS.joinToString(", ")
        appendLog("Universal Print OTG started (100% offline, zero telemetry)")
        appendLog("Device: ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) | ABIs: $abis")
        appendLog("USB Host feature (FEATURE_USB_HOST): $hasUsbHostFeature")
        if (!hasUsbHostFeature) {
            appendLog("Note: FEATURE_USB_HOST reported false. On Oppo/Realme/Vivo/OnePlus, enable 'OTG Connection' in Android Settings.")
        }
    }

    fun registerReceivers() {
        if (isReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(permissionAction)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(
            appContext,
            usbBroadcastReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        isReceiverRegistered = true
        appendLog("Registered USB receivers (permission + attach/detach)")
    }

    fun unregisterReceivers() {
        if (!isReceiverRegistered) return
        try {
            appContext.unregisterReceiver(usbBroadcastReceiver)
        } catch (_: IllegalArgumentException) {
            // Already unregistered
        }
        isReceiverRegistered = false
    }

    /**
     * Call from MainActivity.onCreate() and MainActivity.onNewIntent() to handle
     * ACTION_USB_DEVICE_ATTACHED intents delivered directly to the Activity.
     */
    fun handleAttachedIntent(intent: Intent?) {
        if (intent?.action != UsbManager.ACTION_USB_DEVICE_ATTACHED) return
        val device = IntentCompat.getParcelableExtra(
            intent,
            UsbManager.EXTRA_DEVICE,
            UsbDevice::class.java
        )
        onDeviceAttached(device, source = "ActivityIntent")
    }

    private fun onDeviceAttached(device: UsbDevice?, source: String) {
        if (device != null) {
            val vidHex = String.format(Locale.US, "0x%04X", device.vendorId)
            val pidHex = String.format(Locale.US, "0x%04X", device.productId)
            appendLog("USB ATTACHED ($source): ${device.deviceName} VID=$vidHex(${device.vendorId}) PID=$pidHex(${device.productId})")
            scanDevices(logDetails = true)
            _selectedDeviceName.value = device.deviceName
            if (!usbManager.hasPermission(device)) {
                requestPermission(device)
            } else {
                appendLog("Permission already granted for attached device ${device.deviceName}")
            }
        } else {
            appendLog("USB ATTACHED ($source) received with null EXTRA_DEVICE; rescanning...")
            scanDevices(logDetails = true)
        }
    }

    fun selectDevice(deviceName: String) {
        _selectedDeviceName.value = deviceName
        appendLog("Selected USB device: $deviceName")
    }

    fun getSelectedDevice(): UsbPrinterDeviceInfo? {
        val currentList = _devices.value
        val selected = _selectedDeviceName.value
        return currentList.firstOrNull { it.deviceName == selected } ?: currentList.firstOrNull()
    }

    fun scanDevices(logDetails: Boolean = true): List<UsbPrinterDeviceInfo> {
        val rawDevices = try {
            usbManager.deviceList.values.toList()
        } catch (e: Exception) {
            appendLog("ERROR enumerating USB devices: ${e.javaClass.simpleName}: ${e.message}")
            emptyList()
        }

        val inspected = rawDevices.map { inspectDevice(it) }
            .sortedWith(
                compareByDescending<UsbPrinterDeviceInfo> { it.isPrinterClass }
                    .thenByDescending { it.bulkOutTargets.isNotEmpty() }
                    .thenBy { it.deviceName }
            )

        _devices.value = inspected

        val currentSelection = _selectedDeviceName.value
        if (currentSelection == null || inspected.none { it.deviceName == currentSelection }) {
            _selectedDeviceName.value = inspected.firstOrNull()?.deviceName
        }

        if (logDetails) {
            appendLog("USB scan complete: found ${inspected.size} device(s)")
            if (inspected.isEmpty()) {
                appendLog("No USB devices detected. Check OTG adapter, printer power, and phone OTG setting.")
            } else {
                inspected.forEachIndexed { idx, info ->
                    val bulkSummary = if (info.bulkOutTargets.isEmpty()) {
                        "none"
                    } else {
                        info.bulkOutTargets.joinToString(", ") { target ->
                            "if#${target.interfaceId}/ep${target.endpoint.endpointNumber}(${target.endpoint.addressHex}, maxPkt=${target.endpoint.maxPacketSize})"
                        }
                    }
                    appendLog(
                        "[${idx + 1}] ${info.deviceName} | ${info.displayTitle} | " +
                            "VID=${info.vidHex}(${info.vendorId}) PID=${info.pidHex}(${info.productId}) | " +
                            "class=${usbClassName(info.deviceClass)} | perm=${info.hasPermission} | " +
                            "ifaces=${info.interfaces.size} | bulkOut=[$bulkSummary]"
                    )
                    info.interfaces.forEach { iface ->
                        val epDesc = iface.endpoints.joinToString("; ") { ep ->
                            "${ep.typeLabel}-${ep.directionLabel}@${ep.addressHex}(#${ep.endpointNumber},pkt=${ep.maxPacketSize})"
                        }.ifEmpty { "no-endpoints" }
                        appendLog(
                            "    iface[idx=${iface.index}, id=${iface.id}, alt=${iface.alternateSetting}] " +
                                "class=${iface.classLabel}(${iface.interfaceClass}/${iface.interfaceSubclass}/${iface.interfaceProtocol}) -> $epDesc"
                        )
                    }
                }
            }
        }
        return inspected
    }

    private fun inspectDevice(device: UsbDevice): UsbPrinterDeviceInfo {
        val interfaces = mutableListOf<UsbInterfaceInfo>()
        val bulkOutTargets = mutableListOf<BulkOutTarget>()

        for (ifaceIdx in 0 until device.interfaceCount) {
            val usbInterface: UsbInterface = device.getInterface(ifaceIdx)
            val endpoints = mutableListOf<UsbEndpointInfo>()

            for (epIdx in 0 until usbInterface.endpointCount) {
                val ep: UsbEndpoint = usbInterface.getEndpoint(epIdx)
                val epInfo = UsbEndpointInfo(
                    address = ep.address,
                    endpointNumber = ep.endpointNumber,
                    direction = ep.direction,
                    type = ep.type,
                    maxPacketSize = ep.maxPacketSize
                )
                endpoints.add(epInfo)
                if (epInfo.isBulkOut) {
                    bulkOutTargets.add(
                        BulkOutTarget(
                            interfaceIndex = ifaceIdx,
                            interfaceId = usbInterface.id,
                            interfaceClass = usbInterface.interfaceClass,
                            endpointIndex = epIdx,
                            endpoint = epInfo
                        )
                    )
                }
            }

            interfaces.add(
                UsbInterfaceInfo(
                    index = ifaceIdx,
                    id = usbInterface.id,
                    alternateSetting = usbInterface.alternateSetting,
                    interfaceClass = usbInterface.interfaceClass,
                    interfaceSubclass = usbInterface.interfaceSubclass,
                    interfaceProtocol = usbInterface.interfaceProtocol,
                    name = usbInterface.name,
                    endpoints = endpoints
                )
            )
        }

        val safeManufacturer = runCatching { device.manufacturerName }.getOrNull()
        val safeProduct = runCatching { device.productName }.getOrNull()

        return UsbPrinterDeviceInfo(
            device = device,
            deviceId = device.deviceId,
            deviceName = device.deviceName,
            vendorId = device.vendorId,
            productId = device.productId,
            manufacturerName = safeManufacturer,
            productName = safeProduct,
            deviceClass = device.deviceClass,
            deviceSubclass = device.deviceSubclass,
            deviceProtocol = device.deviceProtocol,
            hasPermission = usbManager.hasPermission(device),
            interfaces = interfaces,
            bulkOutTargets = bulkOutTargets
        )
    }

    fun requestPermission(device: UsbDevice) {
        val vidHex = String.format(Locale.US, "0x%04X", device.vendorId)
        val pidHex = String.format(Locale.US, "0x%04X", device.productId)

        if (usbManager.hasPermission(device)) {
            appendLog("USB permission already granted for ${device.deviceName} ($vidHex:$pidHex)")
            scanDevices(logDetails = false)
            return
        }

        // Explicit Intent is required on Android 14+ (API 34/35) when using PendingIntent.FLAG_MUTABLE.
        val explicitIntent = Intent(permissionAction).apply {
            setPackage(appContext.packageName)
        }
        val pendingFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val permissionIntent = PendingIntent.getBroadcast(
            appContext,
            device.deviceId,
            explicitIntent,
            pendingFlags
        )

        appendLog("Requesting USB runtime permission (FLAG_MUTABLE) for ${device.deviceName} ($vidHex:$pidHex)...")
        try {
            usbManager.requestPermission(device, permissionIntent)
        } catch (e: Exception) {
            appendLog("ERROR requesting USB permission: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    suspend fun sendBulkOut(
        deviceInfo: UsbPrinterDeviceInfo,
        payload: ByteArray,
        label: String,
        chunkSize: Int = DEFAULT_CHUNK_SIZE,
        timeoutMs: Int = DEFAULT_TIMEOUT_MS
    ): TransferResult = withContext(Dispatchers.IO) {
        if (payload.isEmpty()) {
            val msg = "Payload '$label' is empty (0 bytes)."
            appendLog("ABORT: $msg")
            return@withContext TransferResult(false, 0, 0, 0, 0L, msg)
        }

        if (_isTransferring.value) {
            val msg = "Another USB transfer is already in progress."
            appendLog("ABORT: $msg")
            return@withContext TransferResult(false, 0, payload.size, 0, 0L, msg)
        }

        val device = deviceInfo.device
        if (!usbManager.hasPermission(device)) {
            val msg = "USB permission not granted for ${deviceInfo.deviceName}. Tap 'Grant USB Permission' first."
            appendLog("ABORT: $msg")
            return@withContext TransferResult(false, 0, payload.size, 0, 0L, msg)
        }

        val target = deviceInfo.preferredBulkOut
        if (target == null) {
            val msg = "No BULK-OUT endpoint found on ${deviceInfo.deviceName} (${deviceInfo.vidHex}:${deviceInfo.pidHex})."
            appendLog("ABORT: $msg")
            return@withContext TransferResult(false, 0, payload.size, 0, 0L, msg)
        }

        _isTransferring.value = true
        val startElapsed = SystemClock.elapsedRealtime()
        var connection: UsbDeviceConnection? = null
        var claimedInterface: UsbInterface? = null
        var totalSent = 0
        var chunksSent = 0

        try {
            val usbInterface = device.getInterface(target.interfaceIndex)
            val usbEndpoint = usbInterface.getEndpoint(target.endpointIndex)
            val effectiveChunkSize = chunkSize.coerceIn(
                minOf(usbEndpoint.maxPacketSize.coerceAtLeast(64), MAX_CHUNK_SIZE),
                MAX_CHUNK_SIZE
            )

            appendLog(
                "TX START [$label]: ${payload.size} bytes -> ${deviceInfo.deviceName} " +
                    "(${deviceInfo.vidHex}:${deviceInfo.pidHex}), iface#${target.interfaceId} " +
                    "(${usbClassName(target.interfaceClass)}), ep#${target.endpoint.endpointNumber} " +
                    "(${target.endpoint.addressHex}, maxPkt=${usbEndpoint.maxPacketSize}), " +
                    "chunkSize=$effectiveChunkSize, timeout=${timeoutMs}ms"
            )

            connection = usbManager.openDevice(device)
            if (connection == null) {
                val msg = "UsbManager.openDevice() returned null for ${deviceInfo.deviceName}."
                appendLog("TX FAIL: $msg")
                return@withContext TransferResult(false, 0, payload.size, 0, elapsed(startElapsed), msg)
            }

            val claimed = connection.claimInterface(usbInterface, true)
            if (!claimed) {
                val msg = "claimInterface(id=${usbInterface.id}, force=true) failed. Unplug/replug OTG cable or check if another app holds the printer."
                appendLog("TX FAIL: $msg")
                return@withContext TransferResult(false, 0, payload.size, 0, elapsed(startElapsed), msg)
            }
            claimedInterface = usbInterface

            var offset = 0
            var zeroWriteRetries = 0
            val estimatedChunks = (payload.size + effectiveChunkSize - 1) / effectiveChunkSize

            while (offset < payload.size) {
                val len = minOf(effectiveChunkSize, payload.size - offset)
                val chunk = payload.copyOfRange(offset, offset + len)
                val written = connection.bulkTransfer(usbEndpoint, chunk, chunk.size, timeoutMs)

                when {
                    written > 0 -> {
                        offset += written
                        totalSent += written
                        chunksSent += 1
                        zeroWriteRetries = 0
                        if (chunksSent <= 3 || chunksSent % 16 == 0 || offset >= payload.size) {
                            appendLog("  chunk $chunksSent/~$estimatedChunks: wrote $written/$len bytes (total $totalSent/${payload.size})")
                        }
                    }

                    written == 0 -> {
                        zeroWriteRetries += 1
                        appendLog("  chunk retry ($zeroWriteRetries/$MAX_ZERO_WRITE_RETRIES): bulkTransfer returned 0 at offset $offset")
                        if (zeroWriteRetries >= MAX_ZERO_WRITE_RETRIES) {
                            val msg = "bulkTransfer returned 0 bytes $MAX_ZERO_WRITE_RETRIES times in a row at offset $offset/${payload.size}."
                            appendLog("TX FAIL: $msg")
                            return@withContext TransferResult(
                                success = false,
                                bytesSent = totalSent,
                                totalBytes = payload.size,
                                chunksSent = chunksSent,
                                elapsedMs = elapsed(startElapsed),
                                message = msg
                            )
                        }
                        delay(50L)
                    }

                    else -> {
                        val msg = "bulkTransfer failed (code=$written, likely timeout after ${timeoutMs}ms or USB stall) at offset $offset/${payload.size}."
                        appendLog("TX FAIL: $msg")
                        return@withContext TransferResult(
                            success = false,
                            bytesSent = totalSent,
                            totalBytes = payload.size,
                            chunksSent = chunksSent,
                            elapsedMs = elapsed(startElapsed),
                            message = msg
                        )
                    }
                }
            }

            val totalMs = elapsed(startElapsed)
            val msg = "Sent $totalSent/${payload.size} bytes in $chunksSent chunk(s) (${totalMs}ms)."
            appendLog("TX OK [$label]: $msg")
            TransferResult(
                success = true,
                bytesSent = totalSent,
                totalBytes = payload.size,
                chunksSent = chunksSent,
                elapsedMs = totalMs,
                message = msg
            )
        } catch (e: Exception) {
            val msg = "USB transfer exception: ${e.javaClass.simpleName}: ${e.message}"
            appendLog("TX ERROR: $msg")
            TransferResult(
                success = false,
                bytesSent = totalSent,
                totalBytes = payload.size,
                chunksSent = chunksSent,
                elapsedMs = elapsed(startElapsed),
                message = msg
            )
        } finally {
            try {
                if (connection != null && claimedInterface != null) {
                    connection.releaseInterface(claimedInterface)
                }
            } catch (_: Exception) {
                // Ignore cleanup error
            }
            try {
                connection?.close()
            } catch (_: Exception) {
                // Ignore cleanup error
            }
            _isTransferring.value = false
        }
    }

    fun buildEscPosTestPage(deviceInfo: UsbPrinterDeviceInfo?): ByteArray {
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val out = ByteArrayOutputStream()

        // ESC @ : Initialize printer
        out.write(byteArrayOf(0x1B, 0x40))

        // ESC a 1 : Center align
        out.write(byteArrayOf(0x1B, 0x61, 0x01))
        // ESC E 1 : Bold ON
        out.write(byteArrayOf(0x1B, 0x45, 0x01))
        out.write("UNIVERSAL PRINT OTG\n".toByteArray(Charsets.US_ASCII))
        // ESC E 0 : Bold OFF
        out.write(byteArrayOf(0x1B, 0x45, 0x00))
        out.write("100% Free | Offline | Ad-Free\n".toByteArray(Charsets.US_ASCII))

        // ESC a 0 : Left align
        out.write(byteArrayOf(0x1B, 0x61, 0x00))
        out.write("--------------------------------\n".toByteArray(Charsets.US_ASCII))
        out.write("Date: $now\n".toByteArray(Charsets.US_ASCII))
        out.write("Host: ${Build.MANUFACTURER} ${Build.MODEL}\n".toByteArray(Charsets.US_ASCII))
        out.write("OS  : Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n".toByteArray(Charsets.US_ASCII))
        if (deviceInfo != null) {
            out.write("USB : ${deviceInfo.vidHex}:${deviceInfo.pidHex}\n".toByteArray(Charsets.US_ASCII))
            out.write("Path: ${deviceInfo.deviceName}\n".toByteArray(Charsets.US_ASCII))
            deviceInfo.preferredBulkOut?.let { ep ->
                out.write("EP  : IF#${ep.interfaceId} EP#${ep.endpoint.endpointNumber} (${ep.endpoint.addressHex})\n".toByteArray(Charsets.US_ASCII))
            }
        }
        out.write("--------------------------------\n".toByteArray(Charsets.US_ASCII))
        out.write("ESC/POS Bulk-Out Test: OK!\n".toByteArray(Charsets.US_ASCII))
        out.write("Chunked USB OTG Transfer Active.\n".toByteArray(Charsets.US_ASCII))
        out.write("--------------------------------\n\n".toByteArray(Charsets.US_ASCII))

        // ESC d 4 : Feed 4 lines
        out.write(byteArrayOf(0x1B, 0x64, 0x04))
        // GS V 66 0 : Feed and partial cut (ignored safely on printers without cutter)
        out.write(byteArrayOf(0x1D, 0x56, 0x42, 0x00))

        return out.toByteArray()
    }

    fun parseRawPayload(input: String, hexMode: Boolean): Result<ByteArray> {
        if (input.isBlank()) {
            return Result.failure(IllegalArgumentException("Raw input is empty."))
        }
        return if (hexMode) {
            parseHexBytes(input)
        } else {
            Result.success(parseEscapedText(input))
        }
    }

    private fun parseHexBytes(input: String): Result<ByteArray> {
        val cleaned = input
            .replace("0x", "", ignoreCase = true)
            .replace(Regex("[\\s,;:_-]+"), "")

        if (cleaned.isEmpty()) {
            return Result.failure(IllegalArgumentException("No hex bytes found."))
        }
        if (cleaned.length % 2 != 0) {
            return Result.failure(
                IllegalArgumentException("Hex string must have an even number of hex digits (got ${cleaned.length}).")
            )
        }
        val result = ByteArray(cleaned.length / 2)
        for (i in result.indices) {
            val pair = cleaned.substring(i * 2, i * 2 + 2)
            val value = pair.toIntOrNull(16)
                ?: return Result.failure(IllegalArgumentException("Invalid hex byte '$pair' at position ${i + 1}."))
            result[i] = value.toByte()
        }
        return Result.success(result)
    }

    private fun parseEscapedText(input: String): ByteArray {
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '\\' && i + 1 < input.length) {
                when (input[i + 1]) {
                    'n' -> {
                        out.write('\n'.code)
                        i += 2
                    }
                    'r' -> {
                        out.write('\r'.code)
                        i += 2
                    }
                    't' -> {
                        out.write('\t'.code)
                        i += 2
                    }
                    '0' -> {
                        out.write(0)
                        i += 2
                    }
                    '\\' -> {
                        out.write('\\'.code)
                        i += 2
                    }
                    'x', 'X' -> {
                        if (i + 3 < input.length) {
                            val hex = input.substring(i + 2, i + 4).toIntOrNull(16)
                            if (hex != null) {
                                out.write(hex)
                                i += 4
                                continue
                            }
                        }
                        out.write(ch.toString().toByteArray(Charsets.UTF_8))
                        i += 1
                    }
                    else -> {
                        out.write(ch.toString().toByteArray(Charsets.UTF_8))
                        i += 1
                    }
                }
            } else {
                out.write(ch.toString().toByteArray(Charsets.UTF_8))
                i += 1
            }
        }
        return out.toByteArray()
    }

    fun appendLog(message: String) {
        val ts = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
        val line = "[$ts] $message"
        _logs.update { current ->
            val updated = current + line
            if (updated.size > MAX_LOG_LINES) updated.takeLast(MAX_LOG_LINES) else updated
        }
    }

    fun clearLogs() {
        _logs.value = emptyList()
        appendLog("Diagnostics log cleared.")
    }

    fun buildDiagnosticsReport(): String {
        val sb = StringBuilder()
        sb.appendLine("=== Universal Print OTG Diagnostics ===")
        sb.appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})")
        sb.appendLine("ABIs: ${Build.SUPPORTED_ABIS.joinToString(", ")}")
        sb.appendLine("FEATURE_USB_HOST: $hasUsbHostFeature")
        sb.appendLine("Detected USB Devices: ${_devices.value.size}")
        _devices.value.forEach { d ->
            sb.appendLine("  - ${d.deviceName} | ${d.displayTitle} | VID=${d.vidHex}(${d.vendorId}) PID=${d.pidHex}(${d.productId}) | perm=${d.hasPermission}")
            d.interfaces.forEach { iface ->
                sb.appendLine("      IF#${iface.id} alt=${iface.alternateSetting} class=${iface.classLabel}(${iface.interfaceClass}/${iface.interfaceSubclass}/${iface.interfaceProtocol})")
                iface.endpoints.forEach { ep ->
                    sb.appendLine("        EP#${ep.endpointNumber} ${ep.typeLabel}-${ep.directionLabel} addr=${ep.addressHex} maxPkt=${ep.maxPacketSize}")
                }
            }
        }
        sb.appendLine("--- Log ---")
        _logs.value.forEach { sb.appendLine(it) }
        return sb.toString()
    }

    private fun elapsed(startMs: Long): Long = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(0L)

    companion object {
        const val DEFAULT_CHUNK_SIZE = 4096
        const val MAX_CHUNK_SIZE = 16384
        const val DEFAULT_TIMEOUT_MS = 5000
        private const val MAX_ZERO_WRITE_RETRIES = 3
        private const val MAX_LOG_LINES = 400

        fun usbClassName(usbClass: Int): String = when (usbClass) {
            UsbConstants.USB_CLASS_PER_INTERFACE -> "PER_INTERFACE(0)"
            UsbConstants.USB_CLASS_PRINTER -> "PRINTER(7)"
            UsbConstants.USB_CLASS_COMM -> "COMM(2)"
            UsbConstants.USB_CLASS_CDC_DATA -> "CDC_DATA(10)"
            UsbConstants.USB_CLASS_HID -> "HID(3)"
            UsbConstants.USB_CLASS_MASS_STORAGE -> "MASS_STORAGE(8)"
            UsbConstants.USB_CLASS_HUB -> "HUB(9)"
            UsbConstants.USB_CLASS_VENDOR_SPEC -> "VENDOR_SPEC(255)"
            else -> "CLASS($usbClass)"
        }
    }
}
