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
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class PrinterProtocolKind {
    CANON_CAPT_UFR2_HOST_BASED,
    STANDARD_OR_UNKNOWN
}

data class KnownPrinterProfile(
    val vendorId: Int,
    val productId: Int,
    val modelName: String,
    val protocolKind: PrinterProtocolKind,
    val protocolSummary: String,
    val requiresHostDriver: Boolean
)

enum class TransferOutcome {
    USB_BYTES_DELIVERED_ONLY,
    USB_TRANSFER_BLOCKED_HOST_BASED,
    USB_TRANSFER_FAILED
}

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

    val isBulkIn: Boolean
        get() = type == UsbConstants.USB_ENDPOINT_XFER_BULK &&
            direction == UsbConstants.USB_DIR_IN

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

    val bulkInEndpoints: List<UsbEndpointInfo>
        get() = endpoints.filter { it.isBulkIn }

    val classLabel: String
        get() = UsbOtgPrinterManager.usbClassName(interfaceClass)
}

data class BulkEndpointTarget(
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
    val bulkOutTargets: List<BulkEndpointTarget>,
    val bulkInTargets: List<BulkEndpointTarget>,
    val knownProfile: KnownPrinterProfile?,
    val ieee1284DeviceId: String?
) {
    val vidHex: String
        get() = String.format(Locale.US, "0x%04X", vendorId)

    val pidHex: String
        get() = String.format(Locale.US, "0x%04X", productId)

    val isPrinterClass: Boolean
        get() = deviceClass == UsbConstants.USB_CLASS_PRINTER ||
            interfaces.any { it.isPrinterClass }

    val preferredBulkOut: BulkEndpointTarget?
        get() = bulkOutTargets.firstOrNull { it.isPrinterClass } ?: bulkOutTargets.firstOrNull()

    val preferredBulkIn: BulkEndpointTarget?
        get() {
            val outTarget = preferredBulkOut
            if (outTarget != null) {
                bulkInTargets.firstOrNull { it.interfaceIndex == outTarget.interfaceIndex }
                    ?.let { return it }
            }
            return bulkInTargets.firstOrNull { it.isPrinterClass } ?: bulkInTargets.firstOrNull()
        }

    val isCanonHostBased: Boolean
        get() {
            if (knownProfile?.requiresHostDriver == true) return true
            if (vendorId == UsbOtgPrinterManager.CANON_VID && ieee1284DeviceId != null) {
                val upper = ieee1284DeviceId.uppercase(Locale.US)
                val looksCaptOrUfr = upper.contains("CAPT") ||
                    upper.contains("LIPSLX") ||
                    upper.contains("CPCA") ||
                    upper.contains("UFR")
                val hasStandardPdl = upper.contains("PDF") ||
                    upper.contains("PCL") ||
                    upper.contains("POSTSCRIPT")
                if (looksCaptOrUfr && !hasStandardPdl) return true
            }
            return false
        }

    val displayTitle: String
        get() {
            knownProfile?.let { return it.modelName }
            val label = listOfNotNull(
                manufacturerName?.trim()?.takeIf { it.isNotEmpty() },
                productName?.trim()?.takeIf { it.isNotEmpty() }
            ).joinToString(" ")
            return if (label.isNotEmpty()) label else "USB Device ($vidHex:$pidHex)"
        }
}

data class UsbProbeResult(
    val success: Boolean,
    val ieee1284DeviceId: String?,
    val portStatusByte: Int?,
    val portStatusSummary: String?,
    val bulkInBytesRead: Int,
    val bulkInHexPreview: String?,
    val message: String
)

data class ExperimentalHandshakeStep(
    val stepName: String,
    val txHex: String,
    val txBytesWritten: Int,
    val rxBytesRead: Int,
    val rxHex: String?,
    val rxAscii: String?
)

data class ExperimentalHandshakeResult(
    val hostlessFramingAccepted: Boolean,
    val ieee1284DeviceId: String?,
    val portStatusSummary: String?,
    val steps: List<ExperimentalHandshakeStep>,
    val totalRxBytes: Int,
    val elapsedMs: Long,
    val message: String
)

data class TransferResult(
    val success: Boolean,
    val bytesSent: Int,
    val totalBytes: Int,
    val chunksSent: Int,
    val elapsedMs: Long,
    val message: String,
    val outcome: TransferOutcome = if (success) {
        TransferOutcome.USB_BYTES_DELIVERED_ONLY
    } else {
        TransferOutcome.USB_TRANSFER_FAILED
    },
    val bulkInBytesRead: Int = 0
)

/**
 * 100% offline USB OTG Host manager for discovering USB printers (including Canon
 * LBP6030/6030B/6018L VID 0x04A9 / PID 0x2795), requesting runtime permission via
 * PendingIntent.FLAG_MUTABLE, probing IEEE 1284 Device ID + Port Status + Bulk-IN replies,
 * and running chunked bulk-out transfers with structured INFO/WARN/ERR diagnostics.
 */
class UsbOtgPrinterManager(private val context: Context) {

    private val appContext: Context = context.applicationContext
    private val usbManager: UsbManager =
        appContext.getSystemService(Context.USB_SERVICE) as UsbManager

    val hasUsbHostFeature: Boolean =
        appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_USB_HOST)

    private val permissionAction: String = "${appContext.packageName}.ACTION_USB_PERMISSION"

    private val ieee1284Cache = ConcurrentHashMap<String, String>()
    private val recentAttachTimestamps = ConcurrentHashMap<String, Long>()
    private val attachLock = Any()

    private val _devices = MutableStateFlow<List<UsbPrinterDeviceInfo>>(emptyList())
    val devices: StateFlow<List<UsbPrinterDeviceInfo>> = _devices.asStateFlow()

    private val _selectedDeviceName = MutableStateFlow<String?>(null)
    val selectedDeviceName: StateFlow<String?> = _selectedDeviceName.asStateFlow()

    private val _isTransferring = MutableStateFlow(false)
    val isTransferring: StateFlow<Boolean> = _isTransferring.asStateFlow()

    val logEntries: StateFlow<List<LogEntry>> = DiagnosticsLogStore.entries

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
                        if (granted) {
                            logInfo(
                                LogCategory.USB,
                                "Permission GRANTED for ${device.deviceName} ($vidHex:$pidHex)"
                            )
                        } else {
                            logWarn(
                                LogCategory.USB,
                                "Permission DENIED for ${device.deviceName} ($vidHex:$pidHex)"
                            )
                        }
                        scanDevices(logDetails = false)
                        if (granted) {
                            _selectedDeviceName.value = device.deviceName
                        }
                    } else {
                        logWarn(
                            LogCategory.USB,
                            "Permission broadcast received without EXTRA_DEVICE (granted=$granted)"
                        )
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
                        val devKey = usbDeviceKey(device)
                        ieee1284Cache.remove(device.deviceName)
                        synchronized(attachLock) {
                            recentAttachTimestamps.remove(devKey)
                        }
                        DiagnosticsLogStore.clearDedupKeyPrefix("usb_attach:$devKey")
                        DiagnosticsLogStore.clearDedupKeyPrefix("usb_host_warn:$devKey")
                        val vidHex = String.format(Locale.US, "0x%04X", device.vendorId)
                        val pidHex = String.format(Locale.US, "0x%04X", device.productId)
                        logInfo(LogCategory.USB, "DETACHED: ${device.deviceName} ($vidHex:$pidHex)")
                    } else {
                        logInfo(LogCategory.USB, "DETACHED event received")
                    }
                    scanDevices(logDetails = false)
                }
            }
        }
    }

    init {
        val abis = Build.SUPPORTED_ABIS.joinToString(", ")
        logInfo(LogCategory.APP, "OTG-Print started (100% free, 100% offline USB OTG, zero telemetry)")
        logInfo(
            LogCategory.APP,
            "Device: ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) | ABIs: $abis"
        )
        if (hasUsbHostFeature) {
            logInfo(LogCategory.USB, "USB Host feature (FEATURE_USB_HOST): true")
        } else {
            logWarn(
                LogCategory.USB,
                "FEATURE_USB_HOST reported false. On Oppo/Realme/Vivo/OnePlus, enable 'OTG Connection' in Android Settings."
            )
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
        logInfo(LogCategory.USB, "Registered USB receivers (permission + attach/detach)")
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
            val devKey = usbDeviceKey(device)
            val now = SystemClock.elapsedRealtime()
            val isDuplicateAttach = synchronized(attachLock) {
                val prev = recentAttachTimestamps[devKey]
                if (prev != null && (now - prev) < ATTACH_DEDUP_WINDOW_MS) {
                    true
                } else {
                    recentAttachTimestamps[devKey] = now
                    false
                }
            }

            if (isDuplicateAttach) {
                // Suppress duplicate BroadcastReceiver / ActivityIntent attach logs within 3s window.
                scanDevices(logDetails = false)
                _selectedDeviceName.value = device.deviceName
                return
            }

            val vidHex = String.format(Locale.US, "0x%04X", device.vendorId)
            val pidHex = String.format(Locale.US, "0x%04X", device.productId)
            val known = lookupKnownPrinter(device.vendorId, device.productId)
            val profileNote = known?.let { " -> ${it.modelName} [${it.protocolSummary}]" } ?: ""
            DiagnosticsLogStore.logDeduped(
                severity = LogSeverity.INFO,
                category = LogCategory.USB,
                message = "ATTACHED ($source): ${device.deviceName} VID=$vidHex(${device.vendorId}) " +
                    "PID=$pidHex(${device.productId})$profileNote",
                dedupKey = "usb_attach:$devKey",
                windowMs = ATTACH_DEDUP_WINDOW_MS
            )
            scanDevices(logDetails = true)
            _selectedDeviceName.value = device.deviceName
            if (!usbManager.hasPermission(device)) {
                requestPermission(device)
            } else {
                logInfo(LogCategory.USB, "Permission already granted for attached device ${device.deviceName}")
            }
        } else {
            DiagnosticsLogStore.logDeduped(
                severity = LogSeverity.WARN,
                category = LogCategory.USB,
                message = "ATTACHED ($source) received with null EXTRA_DEVICE; rescanning...",
                dedupKey = "usb_attach:null_device",
                windowMs = ATTACH_DEDUP_WINDOW_MS
            )
            scanDevices(logDetails = true)
        }
    }

    private fun usbDeviceKey(device: UsbDevice): String =
        "${device.deviceName}|${device.vendorId}:${device.productId}"

    fun selectDevice(deviceName: String) {
        _selectedDeviceName.value = deviceName
        logInfo(LogCategory.USB, "Selected USB device: $deviceName")
    }

    fun scanDevices(logDetails: Boolean = true): List<UsbPrinterDeviceInfo> {
        val rawDevices = try {
            usbManager.deviceList.values.toList()
        } catch (e: Exception) {
            logError(LogCategory.USB, "Failed enumerating USB devices: ${e.javaClass.simpleName}: ${e.message}")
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
            logInfo(LogCategory.USB, "Scan complete: found ${inspected.size} device(s)")
            if (inspected.isEmpty()) {
                logInfo(LogCategory.USB, "No USB devices detected. Check OTG adapter, printer power, and phone OTG setting.")
            } else {
                inspected.forEachIndexed { idx, info ->
                    val outSummary = info.bulkOutTargets.joinToString(", ") { t ->
                        "if#${t.interfaceId}/ep${t.endpoint.endpointNumber}(${t.endpoint.addressHex},maxPkt=${t.endpoint.maxPacketSize})"
                    }.ifEmpty { "none" }
                    val inSummary = info.bulkInTargets.joinToString(", ") { t ->
                        "if#${t.interfaceId}/ep${t.endpoint.endpointNumber}(${t.endpoint.addressHex},maxPkt=${t.endpoint.maxPacketSize})"
                    }.ifEmpty { "none" }

                    logInfo(
                        LogCategory.USB,
                        "[${idx + 1}] ${info.deviceName} | ${info.displayTitle} | " +
                            "VID=${info.vidHex}(${info.vendorId}) PID=${info.pidHex}(${info.productId}) | " +
                            "devClass=${usbClassName(info.deviceClass)}(${info.deviceClass}/${info.deviceSubclass}/${info.deviceProtocol}) | " +
                            "mfg=${info.manufacturerName ?: "n/a"} prod=${info.productName ?: "n/a"} | " +
                            "perm=${info.hasPermission} | bulkOut=[$outSummary] | bulkIn=[$inSummary]"
                    )
                    info.interfaces.forEach { iface ->
                        val epDesc = iface.endpoints.joinToString("; ") { ep ->
                            "${ep.typeLabel}-${ep.directionLabel}@${ep.addressHex}(#${ep.endpointNumber},pkt=${ep.maxPacketSize})"
                        }.ifEmpty { "no-endpoints" }
                        logInfo(
                            LogCategory.USB,
                            "  iface[idx=${iface.index}, id=${iface.id}, alt=${iface.alternateSetting}] " +
                                "class=${iface.classLabel}(${iface.interfaceClass}/${iface.interfaceSubclass}/${iface.interfaceProtocol}) -> $epDesc"
                        )
                    }
                    info.ieee1284DeviceId?.let { id ->
                        logInfo(LogCategory.PROBE, "Cached IEEE-1284 Device ID: $id")
                    }
                    if (info.isCanonHostBased) {
                        val devKey = usbDeviceKey(info.device)
                        DiagnosticsLogStore.logDeduped(
                            severity = LogSeverity.WARN,
                            category = LogCategory.USB,
                            message = "Host-based printer detected: ${info.displayTitle} uses Canon CAPT / UFR II LT " +
                                "and cannot print directly over Android USB OTG without a host driver. " +
                                "Raw bytes sent to Bulk-Out ${info.preferredBulkOut?.endpoint?.addressHex ?: "EP"} will not render pages. " +
                                "IEEE 1284 / Bulk-IN diagnostics remain available under Advanced.",
                            dedupKey = "usb_host_warn:$devKey",
                            windowMs = ATTACH_DEDUP_WINDOW_MS
                        )
                    }
                }
            }
        }
        return inspected
    }

    private fun inspectDevice(device: UsbDevice): UsbPrinterDeviceInfo {
        val interfaces = mutableListOf<UsbInterfaceInfo>()
        val bulkOutTargets = mutableListOf<BulkEndpointTarget>()
        val bulkInTargets = mutableListOf<BulkEndpointTarget>()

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
                        BulkEndpointTarget(
                            interfaceIndex = ifaceIdx,
                            interfaceId = usbInterface.id,
                            interfaceClass = usbInterface.interfaceClass,
                            endpointIndex = epIdx,
                            endpoint = epInfo
                        )
                    )
                }
                if (epInfo.isBulkIn) {
                    bulkInTargets.add(
                        BulkEndpointTarget(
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
            bulkOutTargets = bulkOutTargets,
            bulkInTargets = bulkInTargets,
            knownProfile = lookupKnownPrinter(device.vendorId, device.productId),
            ieee1284DeviceId = ieee1284Cache[device.deviceName]
        )
    }

    fun requestPermission(device: UsbDevice) {
        val vidHex = String.format(Locale.US, "0x%04X", device.vendorId)
        val pidHex = String.format(Locale.US, "0x%04X", device.productId)

        if (usbManager.hasPermission(device)) {
            logInfo(LogCategory.USB, "Permission already granted for ${device.deviceName} ($vidHex:$pidHex)")
            scanDevices(logDetails = false)
            return
        }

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

        logInfo(
            LogCategory.USB,
            "Requesting USB runtime permission (FLAG_MUTABLE) for ${device.deviceName} ($vidHex:$pidHex)..."
        )
        try {
            usbManager.requestPermission(device, permissionIntent)
        } catch (e: Exception) {
            logError(LogCategory.USB, "Permission request failed: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /**
     * Safe read-only USB Printer Class 7 diagnostic probe logged strictly under [PROBE]:
     * 1. IEEE 1284 GET_DEVICE_ID (0xA1/0x00)
     * 2. USB Printer GET_PORT_STATUS (0xA1/0x01)
     * 3. Non-blocking Bulk-IN read attempt (e.g., EP 0x82 on Canon LBP6030)
     */
    suspend fun probePrinterDiagnostics(deviceInfo: UsbPrinterDeviceInfo): UsbProbeResult =
        withContext(Dispatchers.IO) {
            val device = deviceInfo.device
            if (!usbManager.hasPermission(device)) {
                val msg = "USB permission required before probing ${deviceInfo.deviceName}."
                logWarn(LogCategory.PROBE, msg)
                return@withContext UsbProbeResult(false, null, null, null, 0, null, msg)
            }
            if (_isTransferring.value) {
                val msg = "Another USB operation is already in progress."
                logWarn(LogCategory.PROBE, msg)
                return@withContext UsbProbeResult(false, null, null, null, 0, null, msg)
            }

            val targetIfaceIndex = deviceInfo.preferredBulkOut?.interfaceIndex
                ?: deviceInfo.preferredBulkIn?.interfaceIndex
                ?: 0
            if (device.interfaceCount == 0) {
                val msg = "Device ${deviceInfo.deviceName} exposes 0 USB interfaces."
                logError(LogCategory.PROBE, msg)
                return@withContext UsbProbeResult(false, null, null, null, 0, null, msg)
            }

            _isTransferring.value = true
            var connection: UsbDeviceConnection? = null
            var claimedInterface: UsbInterface? = null

            try {
                val usbInterface = device.getInterface(targetIfaceIndex)
                logInfo(
                    LogCategory.PROBE,
                    "Start: ${deviceInfo.displayTitle} (${deviceInfo.vidHex}:${deviceInfo.pidHex}) " +
                        "on ${deviceInfo.deviceName}, iface#${usbInterface.id} (${usbClassName(usbInterface.interfaceClass)})"
                )

                connection = usbManager.openDevice(device)
                if (connection == null) {
                    val msg = "openDevice() returned null for ${deviceInfo.deviceName}."
                    logError(LogCategory.PROBE, msg)
                    return@withContext UsbProbeResult(false, null, null, null, 0, null, msg)
                }

                if (!connection.claimInterface(usbInterface, true)) {
                    val msg = "claimInterface(id=${usbInterface.id}) failed."
                    logError(LogCategory.PROBE, msg)
                    return@withContext UsbProbeResult(false, null, null, null, 0, null, msg)
                }
                claimedInterface = usbInterface

                // 1. IEEE 1284 GET_DEVICE_ID
                val deviceId = readIeee1284DeviceId(connection, usbInterface)
                if (deviceId != null) {
                    ieee1284Cache[deviceInfo.deviceName] = deviceId
                    logInfo(LogCategory.PROBE, "IEEE-1284 GET_DEVICE_ID: $deviceId")
                } else {
                    logWarn(LogCategory.PROBE, "IEEE-1284 GET_DEVICE_ID: unavailable / not returned")
                }

                // 2. USB Printer GET_PORT_STATUS
                val portStatus = readPortStatus(connection, usbInterface)
                val portSummary = portStatus?.let { decodePortStatus(it) }
                if (portStatus != null) {
                    logInfo(
                        LogCategory.PROBE,
                        "USB GET_PORT_STATUS: 0x%02X (%s)".format(Locale.US, portStatus, portSummary)
                    )
                } else {
                    logWarn(LogCategory.PROBE, "USB GET_PORT_STATUS: unavailable / stalled")
                }

                // 3. Bulk-IN read attempt (e.g., EP 0x82 on Canon LBP6030)
                val bulkInTarget = deviceInfo.preferredBulkIn
                var bulkInCount = 0
                var bulkInHex: String? = null
                if (bulkInTarget != null && bulkInTarget.interfaceIndex == targetIfaceIndex) {
                    val inEp = usbInterface.getEndpoint(bulkInTarget.endpointIndex)
                    val readResult = attemptBulkInRead(connection, inEp, BULK_IN_PROBE_TIMEOUT_MS)
                    bulkInCount = readResult.bytesRead
                    bulkInHex = readResult.hexPreview
                } else {
                    logWarn(
                        LogCategory.PROBE,
                        "No Bulk-IN endpoint on claimed interface #${usbInterface.id}"
                    )
                }

                scanDevices(logDetails = false)

                val summary = buildString {
                    append("Probe OK")
                    if (deviceId != null) append(" | 1284 ID read")
                    if (portSummary != null) append(" | Status: $portSummary")
                    append(" | Bulk-IN: $bulkInCount B")
                }
                logInfo(LogCategory.PROBE, "Done: $summary")
                UsbProbeResult(
                    success = true,
                    ieee1284DeviceId = deviceId,
                    portStatusByte = portStatus,
                    portStatusSummary = portSummary,
                    bulkInBytesRead = bulkInCount,
                    bulkInHexPreview = bulkInHex,
                    message = summary
                )
            } catch (e: Exception) {
                val msg = "Probe error: ${e.javaClass.simpleName}: ${e.message}"
                logError(LogCategory.PROBE, msg)
                UsbProbeResult(false, null, null, null, 0, null, msg)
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

    /**
     * Explicit opt-in experimental CAPT / UFR-II-LT diagnostic handshake probe for
     * Canon LBP6030 / 6030B / 6018L (VID 0x04A9 / PID 0x2795).
     *
     * Sends safe read-only protocol inquiry frames to Bulk-Out (EP 0x01), reads Bulk-IN
     * (EP 0x82) responses with full hex + ASCII logging, and ALWAYS reports honest failure
     * for hostless page printing (never fakes success).
     */
    suspend fun runExperimentalCanonHandshakeProbe(
        deviceInfo: UsbPrinterDeviceInfo
    ): ExperimentalHandshakeResult = withContext(Dispatchers.IO) {
        val startElapsed = SystemClock.elapsedRealtime()
        val device = deviceInfo.device

        if (!usbManager.hasPermission(device)) {
            val msg = "USB permission required before running experimental CAPT/UFR-II-LT probe."
            logWarn(LogCategory.PROBE, "EXP HANDSHAKE ABORT: $msg")
            return@withContext ExperimentalHandshakeResult(
                hostlessFramingAccepted = false,
                ieee1284DeviceId = deviceInfo.ieee1284DeviceId,
                portStatusSummary = null,
                steps = emptyList(),
                totalRxBytes = 0,
                elapsedMs = 0L,
                message = msg
            )
        }
        if (_isTransferring.value) {
            val msg = "Another USB operation is already in progress."
            logWarn(LogCategory.PROBE, "EXP HANDSHAKE ABORT: $msg")
            return@withContext ExperimentalHandshakeResult(
                hostlessFramingAccepted = false,
                ieee1284DeviceId = deviceInfo.ieee1284DeviceId,
                portStatusSummary = null,
                steps = emptyList(),
                totalRxBytes = 0,
                elapsedMs = 0L,
                message = msg
            )
        }

        val outTarget = deviceInfo.preferredBulkOut
        if (outTarget == null) {
            val msg = "No Bulk-Out endpoint found on ${deviceInfo.deviceName}."
            logError(LogCategory.PROBE, "EXP HANDSHAKE FAIL: $msg")
            return@withContext ExperimentalHandshakeResult(
                hostlessFramingAccepted = false,
                ieee1284DeviceId = deviceInfo.ieee1284DeviceId,
                portStatusSummary = null,
                steps = emptyList(),
                totalRxBytes = 0,
                elapsedMs = 0L,
                message = msg
            )
        }

        _isTransferring.value = true
        var connection: UsbDeviceConnection? = null
        var claimedInterface: UsbInterface? = null
        val executedSteps = mutableListOf<ExperimentalHandshakeStep>()
        var totalRxBytes = 0
        var deviceId: String? = deviceInfo.ieee1284DeviceId
        var portSummary: String? = null

        try {
            val usbInterface = device.getInterface(outTarget.interfaceIndex)
            val outEp = usbInterface.getEndpoint(outTarget.endpointIndex)
            val inTarget = deviceInfo.preferredBulkIn?.takeIf { it.interfaceIndex == outTarget.interfaceIndex }
            val inEp = inTarget?.let { usbInterface.getEndpoint(it.endpointIndex) }
            val inEpHex = inTarget?.endpoint?.addressHex ?: "none"

            logInfo(
                LogCategory.PROBE,
                "EXP CAPT/UFR-II-LT HANDSHAKE START: ${deviceInfo.displayTitle} " +
                    "(${deviceInfo.vidHex}:${deviceInfo.pidHex}, ${deviceInfo.deviceName}), " +
                    "iface#${usbInterface.id}, OUT=${outTarget.endpoint.addressHex}, " +
                    "IN=$inEpHex"
            )

            connection = usbManager.openDevice(device)
            if (connection == null) {
                val msg = "openDevice() returned null for ${deviceInfo.deviceName}."
                logError(LogCategory.PROBE, "EXP HANDSHAKE FAIL: $msg")
                return@withContext ExperimentalHandshakeResult(
                    false, deviceId, null, emptyList(), 0, elapsed(startElapsed), msg
                )
            }

            if (!connection.claimInterface(usbInterface, true)) {
                val msg = "claimInterface(id=${usbInterface.id}, force=true) failed."
                logError(LogCategory.PROBE, "EXP HANDSHAKE FAIL: $msg")
                return@withContext ExperimentalHandshakeResult(
                    false, deviceId, null, emptyList(), 0, elapsed(startElapsed), msg
                )
            }
            claimedInterface = usbInterface

            // Baseline USB Printer Class 7 control reads
            deviceId = readIeee1284DeviceId(connection, usbInterface)
            if (deviceId != null) {
                ieee1284Cache[deviceInfo.deviceName] = deviceId
                logInfo(LogCategory.PROBE, "  [Control] IEEE-1284 GET_DEVICE_ID: $deviceId")
            } else {
                logWarn(LogCategory.PROBE, "  [Control] IEEE-1284 GET_DEVICE_ID: unavailable")
            }

            val portByte = readPortStatus(connection, usbInterface)
            portSummary = portByte?.let { decodePortStatus(it) }
            if (portByte != null) {
                logInfo(
                    LogCategory.PROBE,
                    "  [Control] GET_PORT_STATUS: 0x%02X (%s)".format(Locale.US, portByte, portSummary)
                )
            } else {
                logWarn(LogCategory.PROBE, "  [Control] GET_PORT_STATUS: unavailable")
            }

            // Drain any stale bytes waiting on Bulk-IN before inquiry frames
            if (inEp != null) {
                val drainBuf = ByteArray(maxOf(inEp.maxPacketSize, 64).coerceAtMost(512))
                val drainRc = connection.bulkTransfer(inEp, drainBuf, drainBuf.size, 250)
                if (drainRc > 0) {
                    val slice = drainBuf.copyOf(drainRc)
                    logInfo(
                        LogCategory.PROBE,
                        "  [Drain] Bulk-IN $inEpHex: $drainRc B | hex=[${bytesToHex(slice)}]"
                    )
                }
            }

            // Read-only protocol inquiry frames: CAPT status opcodes + UFR-II-LT/PJL envelope probe
            val inquiries: List<Pair<String, ByteArray>> = listOf(
                "CAPT_GET_EXT_STATUS" to byteArrayOf(
                    0xA0.toByte(), 0xA0.toByte(), 0x04, 0x00
                ),
                "CAPT_GET_STATUS" to byteArrayOf(
                    0xA1.toByte(), 0xA0.toByte(), 0x04, 0x00
                ),
                "PJL_UFR_INFO_ID" to "\u001B%-12345X@PJL INFO ID\r\n\u001B%-12345X"
                    .toByteArray(Charsets.US_ASCII)
            )

            for ((stepName, frame) in inquiries) {
                val txHex = bytesToHex(frame)
                val txWritten = connection.bulkTransfer(outEp, frame, frame.size, DEFAULT_TIMEOUT_MS)
                logInfo(
                    LogCategory.PROBE,
                    "  [$stepName] TX ${outTarget.endpoint.addressHex} ($txWritten/${frame.size} B): [$txHex]"
                )

                var rxCount = 0
                var rxHex: String? = null
                var rxAscii: String? = null

                if (txWritten > 0 && inEp != null) {
                    val rxBuf = ByteArray(512)
                    val rxRc = connection.bulkTransfer(inEp, rxBuf, rxBuf.size, BULK_IN_HANDSHAKE_TIMEOUT_MS)
                    if (rxRc > 0) {
                        val rxSlice = rxBuf.copyOf(rxRc)
                        rxCount = rxRc
                        totalRxBytes += rxRc
                        rxHex = bytesToHex(rxSlice, maxBytes = 256)
                        rxAscii = bytesToPrintableAscii(rxSlice, maxChars = 160)
                        logInfo(
                            LogCategory.PROBE,
                            "  [$stepName] RX $inEpHex ($rxRc B): hex=[$rxHex] | ascii=\"$rxAscii\""
                        )
                    } else if (rxRc == 0) {
                        logWarn(
                            LogCategory.PROBE,
                            "  [$stepName] RX $inEpHex: 0 bytes (empty ZLP)"
                        )
                    } else {
                        logWarn(
                            LogCategory.PROBE,
                            "  [$stepName] RX $inEpHex: timeout / no reply within ${BULK_IN_HANDSHAKE_TIMEOUT_MS}ms (rc=$rxRc)"
                        )
                    }
                } else if (txWritten <= 0) {
                    logError(
                        LogCategory.PROBE,
                        "  [$stepName] TX failed (rc=$txWritten); skipping Bulk-IN read."
                    )
                } else {
                    logWarn(LogCategory.PROBE, "  [$stepName] No Bulk-IN endpoint on claimed interface.")
                }

                executedSteps.add(
                    ExperimentalHandshakeStep(
                        stepName = stepName,
                        txHex = txHex,
                        txBytesWritten = txWritten,
                        rxBytesRead = rxCount,
                        rxHex = rxHex,
                        rxAscii = rxAscii
                    )
                )
            }

            scanDevices(logDetails = false)
            val totalMs = elapsed(startElapsed)

            // Always report honest failure for hostless printing on LBP6030 (0x04A9:0x2795).
            val honestMessage = if (totalRxBytes > 0) {
                "Hostless CAPT/UFR-II-LT framing NOT accepted for printing (${totalMs}ms). " +
                    "Bulk-IN replied with $totalRxBytes B across ${executedSteps.size} probe(s) (full hex logged under [PROBE]); " +
                    "Canon LBP6030 still requires a stateful host CAPT/UFR-II-LT raster driver."
            } else {
                "Experimental CAPT/UFR-II-LT handshake failed (${totalMs}ms): 0 B received on Bulk-IN across " +
                    "${executedSteps.size} inquiry frame(s). Hostless framing is not accepted on ${deviceInfo.displayTitle} without a host driver."
            }

            logError(LogCategory.PROBE, "EXP HANDSHAKE RESULT [UNSUPPORTED]: $honestMessage")
            ExperimentalHandshakeResult(
                hostlessFramingAccepted = false,
                ieee1284DeviceId = deviceId,
                portStatusSummary = portSummary,
                steps = executedSteps,
                totalRxBytes = totalRxBytes,
                elapsedMs = totalMs,
                message = honestMessage
            )
        } catch (e: Exception) {
            val msg = "Experimental handshake exception: ${e.javaClass.simpleName}: ${e.message}"
            logError(LogCategory.PROBE, msg)
            ExperimentalHandshakeResult(
                hostlessFramingAccepted = false,
                ieee1284DeviceId = deviceId,
                portStatusSummary = portSummary,
                steps = executedSteps,
                totalRxBytes = totalRxBytes,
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

    private fun bytesToHex(bytes: ByteArray, maxBytes: Int = bytes.size): String {
        val count = minOf(bytes.size, maxBytes)
        val hex = (0 until count).joinToString(" ") { idx ->
            String.format(Locale.US, "%02X", bytes[idx].toInt() and 0xFF)
        }
        return if (bytes.size > maxBytes) "$hex ...(+${bytes.size - maxBytes}B)" else hex
    }

    private fun bytesToPrintableAscii(bytes: ByteArray, maxChars: Int = bytes.size): String {
        val count = minOf(bytes.size, maxChars)
        return buildString(count) {
            for (idx in 0 until count) {
                val c = bytes[idx].toInt() and 0xFF
                append(if (c in 32..126) c.toChar() else '.')
            }
        }
    }

    suspend fun sendBulkOut(
        deviceInfo: UsbPrinterDeviceInfo,
        payload: ByteArray,
        label: String,
        chunkSize: Int = DEFAULT_CHUNK_SIZE,
        timeoutMs: Int = DEFAULT_TIMEOUT_MS,
        allowHostBasedRawProbe: Boolean = false
    ): TransferResult = withContext(Dispatchers.IO) {
        if (payload.isEmpty()) {
            val msg = "Payload '$label' is empty (0 bytes)."
            logWarn(LogCategory.USB, "Abort TX: $msg")
            return@withContext TransferResult(
                false, 0, 0, 0, 0L, msg, TransferOutcome.USB_TRANSFER_FAILED
            )
        }

        if (deviceInfo.isCanonHostBased && !allowHostBasedRawProbe) {
            val msg = "${deviceInfo.displayTitle} (CAPT/UFR-II-LT) cannot print directly over Android USB OTG without a host driver. " +
                "Run Probe USB (1284 + Bulk-IN) or enable 'Allow raw USB diagnostic probe' under Advanced for diagnostics."
            logWarn(LogCategory.USB, "Blocked [Host-Based Guard]: $msg")
            return@withContext TransferResult(
                success = false,
                bytesSent = 0,
                totalBytes = payload.size,
                chunksSent = 0,
                elapsedMs = 0L,
                message = msg,
                outcome = TransferOutcome.USB_TRANSFER_BLOCKED_HOST_BASED
            )
        }

        if (_isTransferring.value) {
            val msg = "Another USB transfer is already in progress."
            logWarn(LogCategory.USB, "Abort TX: $msg")
            return@withContext TransferResult(
                false, 0, payload.size, 0, 0L, msg, TransferOutcome.USB_TRANSFER_FAILED
            )
        }

        val device = deviceInfo.device
        if (!usbManager.hasPermission(device)) {
            val msg = "USB permission not granted for ${deviceInfo.deviceName}. Tap 'Grant USB Permission' first."
            logWarn(LogCategory.USB, "Abort TX: $msg")
            return@withContext TransferResult(
                false, 0, payload.size, 0, 0L, msg, TransferOutcome.USB_TRANSFER_FAILED
            )
        }

        val target = deviceInfo.preferredBulkOut
        if (target == null) {
            val msg = "No BULK-OUT endpoint found on ${deviceInfo.deviceName} (${deviceInfo.vidHex}:${deviceInfo.pidHex})."
            logError(LogCategory.USB, "Abort TX: $msg")
            return@withContext TransferResult(
                false, 0, payload.size, 0, 0L, msg, TransferOutcome.USB_TRANSFER_FAILED
            )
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

            logInfo(
                LogCategory.USB,
                "TX START [$label]: ${payload.size} bytes -> ${deviceInfo.displayTitle} " +
                    "(${deviceInfo.vidHex}:${deviceInfo.pidHex}, ${deviceInfo.deviceName}), " +
                    "iface#${target.interfaceId} (${usbClassName(target.interfaceClass)}), " +
                    "OUT ep#${target.endpoint.endpointNumber} (${target.endpoint.addressHex}, maxPkt=${usbEndpoint.maxPacketSize}), " +
                    "chunkSize=$effectiveChunkSize, timeout=${timeoutMs}ms"
            )
            if (deviceInfo.isCanonHostBased) {
                logWarn(
                    LogCategory.PROBE,
                    "Manual raw USB diagnostic probe on host-based Canon printer — USB EP acceptance does NOT confirm page rendering."
                )
            }

            connection = usbManager.openDevice(device)
            if (connection == null) {
                val msg = "UsbManager.openDevice() returned null for ${deviceInfo.deviceName}."
                logError(LogCategory.USB, "TX FAIL: $msg")
                return@withContext TransferResult(
                    false, 0, payload.size, 0, elapsed(startElapsed), msg, TransferOutcome.USB_TRANSFER_FAILED
                )
            }

            val claimed = connection.claimInterface(usbInterface, true)
            if (!claimed) {
                val msg = "claimInterface(id=${usbInterface.id}, force=true) failed. Unplug/replug OTG cable."
                logError(LogCategory.USB, "TX FAIL: $msg")
                return@withContext TransferResult(
                    false, 0, payload.size, 0, elapsed(startElapsed), msg, TransferOutcome.USB_TRANSFER_FAILED
                )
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
                            logInfo(
                                LogCategory.USB,
                                "  chunk $chunksSent/~$estimatedChunks: wrote $written/$len bytes (total $totalSent/${payload.size})"
                            )
                        }
                    }

                    written == 0 -> {
                        zeroWriteRetries += 1
                        logWarn(
                            LogCategory.USB,
                            "  chunk retry ($zeroWriteRetries/$MAX_ZERO_WRITE_RETRIES): bulkTransfer returned 0 at offset $offset"
                        )
                        if (zeroWriteRetries >= MAX_ZERO_WRITE_RETRIES) {
                            val msg = "bulkTransfer returned 0 bytes $MAX_ZERO_WRITE_RETRIES times at offset $offset/${payload.size}."
                            logError(LogCategory.USB, "TX FAIL: $msg")
                            return@withContext TransferResult(
                                false, totalSent, payload.size, chunksSent, elapsed(startElapsed), msg, TransferOutcome.USB_TRANSFER_FAILED
                            )
                        }
                        delay(50L)
                    }

                    else -> {
                        val msg = "bulkTransfer failed (code=$written, timeout=${timeoutMs}ms or USB stall) at offset $offset/${payload.size}."
                        logError(LogCategory.USB, "TX FAIL: $msg")
                        return@withContext TransferResult(
                            false, totalSent, payload.size, chunksSent, elapsed(startElapsed), msg, TransferOutcome.USB_TRANSFER_FAILED
                        )
                    }
                }
            }

            // Optional post-transfer Bulk-IN read attempt logged under [PROBE]
            var bulkInRead = 0
            val bulkInTarget = deviceInfo.preferredBulkIn
            if (bulkInTarget != null && bulkInTarget.interfaceIndex == target.interfaceIndex) {
                val inEp = usbInterface.getEndpoint(bulkInTarget.endpointIndex)
                val inResult = attemptBulkInRead(connection, inEp, BULK_IN_POST_TX_TIMEOUT_MS)
                bulkInRead = inResult.bytesRead
            }

            val totalMs = elapsed(startElapsed)
            val msg = if (deviceInfo.isCanonHostBased) {
                "USB EP ${target.endpoint.addressHex} received $totalSent/${payload.size} B ($chunksSent chunk(s), ${totalMs}ms; Bulk-IN: $bulkInRead B). " +
                    "Transport only — NOT rendered (Canon LBP6030 needs UFR II LT / CAPT host driver)."
            } else {
                "USB EP ${target.endpoint.addressHex} received $totalSent/${payload.size} B ($chunksSent chunk(s), ${totalMs}ms; Bulk-IN: $bulkInRead B). " +
                    "USB bytes sent — verify physical printer output."
            }
            if (deviceInfo.isCanonHostBased) {
                logWarn(LogCategory.USB, "TX TRANSPORT ONLY [$label]: $msg")
            } else {
                logInfo(LogCategory.USB, "TX TRANSPORT OK [$label]: $msg")
            }
            TransferResult(
                success = true,
                bytesSent = totalSent,
                totalBytes = payload.size,
                chunksSent = chunksSent,
                elapsedMs = totalMs,
                message = msg,
                outcome = TransferOutcome.USB_BYTES_DELIVERED_ONLY,
                bulkInBytesRead = bulkInRead
            )
        } catch (e: Exception) {
            val msg = "USB transfer exception: ${e.javaClass.simpleName}: ${e.message}"
            logError(LogCategory.USB, "TX ERROR: $msg")
            TransferResult(
                false, totalSent, payload.size, chunksSent, elapsed(startElapsed), msg, TransferOutcome.USB_TRANSFER_FAILED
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

    private data class BulkInReadResult(val bytesRead: Int, val hexPreview: String?)

    private fun attemptBulkInRead(
        connection: UsbDeviceConnection,
        inEndpoint: UsbEndpoint,
        timeoutMs: Int
    ): BulkInReadResult {
        val buf = ByteArray(maxOf(inEndpoint.maxPacketSize, 64).coerceAtMost(512))
        val rc = connection.bulkTransfer(inEndpoint, buf, buf.size, timeoutMs)
        val epHex = String.format(Locale.US, "0x%02X", inEndpoint.address)
        return when {
            rc > 0 -> {
                val slice = buf.copyOf(rc)
                val hex = slice.take(32).joinToString(" ") { b ->
                    String.format(Locale.US, "%02X", b.toInt() and 0xFF)
                }
                val ascii = slice.take(48).map { b ->
                    val c = b.toInt() and 0xFF
                    if (c in 32..126) c.toChar() else '.'
                }.joinToString("")
                logInfo(LogCategory.PROBE, "Bulk-IN $epHex: read $rc byte(s) | hex=[$hex] | ascii=\"$ascii\"")
                BulkInReadResult(rc, hex)
            }
            rc == 0 -> {
                logInfo(LogCategory.PROBE, "Bulk-IN $epHex: read 0 bytes (empty packet)")
                BulkInReadResult(0, null)
            }
            else -> {
                logInfo(LogCategory.PROBE, "Bulk-IN $epHex: no reply within ${timeoutMs}ms (rc=$rc)")
                BulkInReadResult(0, null)
            }
        }
    }

    private fun readIeee1284DeviceId(
        connection: UsbDeviceConnection,
        usbInterface: UsbInterface
    ): String? {
        val requestType = UsbConstants.USB_DIR_IN or UsbConstants.USB_TYPE_CLASS or USB_RECIP_INTERFACE
        val buffer = ByteArray(1024)
        val wIndex = (usbInterface.id shl 8) or (usbInterface.alternateSetting and 0xFF)
        val rc = connection.controlTransfer(
            requestType,
            USB_PRINTER_REQ_GET_DEVICE_ID,
            0,
            wIndex,
            buffer,
            buffer.size,
            CONTROL_TIMEOUT_MS
        )
        if (rc <= 2) return null
        val declaredLen = ((buffer[0].toInt() and 0xFF) shl 8) or (buffer[1].toInt() and 0xFF)
        val payloadLen = minOf(rc, declaredLen).coerceAtLeast(2) - 2
        if (payloadLen <= 0) return null
        return String(buffer, 2, payloadLen, Charsets.US_ASCII).trim('\u0000', ' ', '\r', '\n')
            .takeIf { it.isNotEmpty() }
    }

    private fun readPortStatus(
        connection: UsbDeviceConnection,
        usbInterface: UsbInterface
    ): Int? {
        val requestType = UsbConstants.USB_DIR_IN or UsbConstants.USB_TYPE_CLASS or USB_RECIP_INTERFACE
        val buffer = ByteArray(1)
        val rc = connection.controlTransfer(
            requestType,
            USB_PRINTER_REQ_GET_PORT_STATUS,
            0,
            usbInterface.id,
            buffer,
            1,
            CONTROL_TIMEOUT_MS
        )
        return if (rc == 1) buffer[0].toInt() and 0xFF else null
    }

    private fun decodePortStatus(status: Int): String {
        val paperEmpty = (status and 0x20) != 0
        val selected = (status and 0x10) != 0
        val notError = (status and 0x08) != 0
        return "online=$selected, paperEmpty=$paperEmpty, noError=$notError"
    }

    fun buildEscPosTestPage(deviceInfo: UsbPrinterDeviceInfo?): ByteArray {
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val out = ByteArrayOutputStream()

        out.write(byteArrayOf(0x1B, 0x40))
        out.write(byteArrayOf(0x1B, 0x61, 0x01))
        out.write(byteArrayOf(0x1B, 0x45, 0x01))
        out.write("OTG-PRINT\n".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf(0x1B, 0x45, 0x00))
        out.write("100% Free | Offline | Ad-Free\n".toByteArray(Charsets.US_ASCII))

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

        out.write(byteArrayOf(0x1B, 0x64, 0x04))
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

    fun logInfo(category: LogCategory, message: String) {
        DiagnosticsLogStore.info(category, message)
    }

    fun logWarn(category: LogCategory, message: String) {
        DiagnosticsLogStore.warn(category, message)
    }

    fun logError(category: LogCategory, message: String) {
        DiagnosticsLogStore.error(category, message)
    }

    fun appendLog(
        message: String,
        severity: LogSeverity = LogSeverity.INFO,
        category: LogCategory = LogCategory.APP
    ) {
        DiagnosticsLogStore.log(severity, category, message)
    }

    fun clearLogs() {
        DiagnosticsLogStore.clear()
    }

    fun buildDiagnosticsReport(): String {
        val sb = StringBuilder()
        sb.appendLine("=== OTG-Print Diagnostics ===")
        sb.appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})")
        sb.appendLine("ABIs: ${Build.SUPPORTED_ABIS.joinToString(", ")}")
        sb.appendLine("FEATURE_USB_HOST: $hasUsbHostFeature")
        sb.appendLine("Detected USB Devices: ${_devices.value.size}")
        _devices.value.forEach { d ->
            sb.appendLine(
                "  - ${d.deviceName} | ${d.displayTitle} | VID=${d.vidHex}(${d.vendorId}) " +
                    "PID=${d.pidHex}(${d.productId}) | perm=${d.hasPermission} | canonHostBased=${d.isCanonHostBased}"
            )
            d.knownProfile?.let { p ->
                sb.appendLine("      Profile: ${p.modelName} [${p.protocolSummary}]")
            }
            d.ieee1284DeviceId?.let { id ->
                sb.appendLine("      IEEE-1284: $id")
            }
            d.interfaces.forEach { iface ->
                sb.appendLine(
                    "      IF#${iface.id} alt=${iface.alternateSetting} " +
                        "class=${iface.classLabel}(${iface.interfaceClass}/${iface.interfaceSubclass}/${iface.interfaceProtocol})"
                )
                iface.endpoints.forEach { ep ->
                    sb.appendLine(
                        "        EP#${ep.endpointNumber} ${ep.typeLabel}-${ep.directionLabel} " +
                            "addr=${ep.addressHex} maxPkt=${ep.maxPacketSize}"
                    )
                }
            }
        }
        sb.appendLine("--- Log ---")
        logEntries.value.forEach { sb.appendLine(it.formatted) }
        return sb.toString()
    }

    private fun elapsed(startMs: Long): Long = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(0L)

    companion object {
        const val CANON_VID = 0x04A9 // 1193
        const val CANON_LBP6030_PID = 0x2795 // 10133

        const val DEFAULT_CHUNK_SIZE = 4096
        const val MAX_CHUNK_SIZE = 16384
        const val DEFAULT_TIMEOUT_MS = 5000
        private const val ATTACH_DEDUP_WINDOW_MS = 3000L
        private const val CONTROL_TIMEOUT_MS = 1500
        private const val BULK_IN_PROBE_TIMEOUT_MS = 450
        private const val BULK_IN_HANDSHAKE_TIMEOUT_MS = 800
        private const val BULK_IN_POST_TX_TIMEOUT_MS = 350
        private const val MAX_ZERO_WRITE_RETRIES = 3

        private const val USB_RECIP_INTERFACE = 0x01
        private const val USB_PRINTER_REQ_GET_DEVICE_ID = 0x00
        private const val USB_PRINTER_REQ_GET_PORT_STATUS = 0x01

        private val KNOWN_PRINTERS = listOf(
            KnownPrinterProfile(
                vendorId = CANON_VID,
                productId = CANON_LBP6030_PID,
                modelName = "Canon LBP6030 / 6030B / 6018L",
                protocolKind = PrinterProtocolKind.CANON_CAPT_UFR2_HOST_BASED,
                protocolSummary = "Canon UFR II LT / CAPT (Host-Based GDI)",
                requiresHostDriver = true
            ),
            KnownPrinterProfile(
                vendorId = CANON_VID,
                productId = 0x2796,
                modelName = "Canon LBP6030w",
                protocolKind = PrinterProtocolKind.CANON_CAPT_UFR2_HOST_BASED,
                protocolSummary = "Canon UFR II LT / CAPT (Host-Based GDI)",
                requiresHostDriver = true
            ),
            KnownPrinterProfile(
                vendorId = CANON_VID,
                productId = 0x271A,
                modelName = "Canon LBP6000 / LBP6018",
                protocolKind = PrinterProtocolKind.CANON_CAPT_UFR2_HOST_BASED,
                protocolSummary = "Canon CAPT (Host-Based GDI)",
                requiresHostDriver = true
            ),
            KnownPrinterProfile(
                vendorId = CANON_VID,
                productId = 0x277C,
                modelName = "Canon LBP6020",
                protocolKind = PrinterProtocolKind.CANON_CAPT_UFR2_HOST_BASED,
                protocolSummary = "Canon CAPT (Host-Based GDI)",
                requiresHostDriver = true
            ),
            KnownPrinterProfile(
                vendorId = CANON_VID,
                productId = 0x2676,
                modelName = "Canon LBP2900",
                protocolKind = PrinterProtocolKind.CANON_CAPT_UFR2_HOST_BASED,
                protocolSummary = "Canon CAPT (Host-Based GDI)",
                requiresHostDriver = true
            )
        )

        fun lookupKnownPrinter(vendorId: Int, productId: Int): KnownPrinterProfile? =
            KNOWN_PRINTERS.firstOrNull { it.vendorId == vendorId && it.productId == productId }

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
