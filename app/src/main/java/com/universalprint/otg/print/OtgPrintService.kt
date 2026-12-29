package com.universalprint.otg.print

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.ParcelFileDescriptor
import android.print.PrintAttributes
import android.print.PrinterCapabilitiesInfo
import android.print.PrinterId
import android.print.PrinterInfo
import android.printservice.PrintJob
import android.printservice.PrintService
import android.printservice.PrinterDiscoverySession
import android.util.Log
import androidx.core.content.ContextCompat
import com.universalprint.otg.R
import com.universalprint.otg.usb.DiagnosticsLogStore
import com.universalprint.otg.usb.LogCategory
import com.universalprint.otg.usb.UsbOtgPrinterManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 100% offline Android PrintService exposing connected USB OTG printers in the system
 * "All printers" picker.
 *
 * - Canon LBP6030 / 6030B / 6018L (VID 0x04A9 / PID 0x2795) and other host-based
 *   CAPT/UFR-II-LT printers are shown honestly as UNAVAILABLE with a clear explanation
 *   and are never falsely marked as completed in onPrintJobQueued.
 * - Supported ESC/POS thermal printers render PDF pages via PdfRenderer into 1-bit
 *   ESC/POS GS v 0 raster bands over chunked USB Bulk-Out.
 * - Other authorized Class 7 / Bulk-Out USB printers stream PDF job bytes over Bulk-Out.
 */
class OtgPrintService : PrintService() {

    private lateinit var usbManager: UsbManager
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val cancelledJobs = ConcurrentHashMap<String, AtomicBoolean>()

    override fun onCreate() {
        super.onCreate()
        usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
    }

    override fun onDestroy() {
        serviceScope.cancel()
        cancelledJobs.clear()
        super.onDestroy()
    }

    override fun onCreatePrinterDiscoverySession(): PrinterDiscoverySession {
        return OtgPrinterDiscoverySession()
    }

    override fun onRequestCancelPrintJob(printJob: PrintJob) {
        val jobKey = printJob.id?.toString()
        if (jobKey != null) {
            cancelledJobs[jobKey]?.set(true)
        }
        DiagnosticsLogStore.warn(LogCategory.PRINT, "PrintService cancel requested for job=${jobKey ?: "unknown"}")
        if (printJob.isQueued || printJob.isStarted || printJob.isBlocked) {
            printJob.cancel()
        }
    }

    override fun onPrintJobQueued(printJob: PrintJob) {
        val jobLabel = printJob.info.label ?: "unnamed-job"
        val printerLocalId = printJob.info.printerId?.localId
        DiagnosticsLogStore.info(
            LogCategory.PRINT,
            "PrintService job queued: '$jobLabel' -> printer=${printerLocalId ?: "null"}"
        )

        if (printerLocalId == null || printerLocalId == PLACEHOLDER_NO_PRINTER_ID) {
            val msg = "No supported USB OTG printer connected. Connect a printer and open OTG-Print."
            DiagnosticsLogStore.warn(LogCategory.PRINT, "Job '$jobLabel' failed: $msg")
            printJob.fail(msg)
            return
        }

        val device = findUsbDeviceByLocalId(printerLocalId)
        if (device == null) {
            val msg = "USB OTG printer disconnected. Reconnect OTG cable and retry."
            DiagnosticsLogStore.error(LogCategory.PRINT, "Job '$jobLabel' failed: $msg")
            printJob.fail(msg)
            return
        }

        val knownProfile = UsbOtgPrinterManager.lookupKnownPrinter(device.vendorId, device.productId)
        if (knownProfile?.requiresHostDriver == true) {
            val msg = "${knownProfile.modelName} (CAPT/UFR-II-LT) cannot print directly over Android USB OTG without a host driver."
            DiagnosticsLogStore.warn(LogCategory.PRINT, "Job '$jobLabel' rejected [Host-Based]: $msg")
            printJob.fail(msg)
            return
        }

        if (!usbManager.hasPermission(device)) {
            val msg = "USB OTG permission not granted. Open OTG-Print, tap Grant USB Permission, and retry."
            DiagnosticsLogStore.warn(LogCategory.PRINT, "Job '$jobLabel' blocked [Permission]: $msg")
            printJob.fail(msg)
            return
        }

        val bulkTarget = findPreferredBulkOut(device)
        if (bulkTarget == null) {
            val msg = "Selected USB device has no Bulk-Out endpoint."
            DiagnosticsLogStore.error(LogCategory.PRINT, "Job '$jobLabel' failed: $msg")
            printJob.fail(msg)
            return
        }

        val rawPfd = printJob.document.data
        if (rawPfd == null) {
            val msg = "Print document stream is empty."
            DiagnosticsLogStore.error(LogCategory.PRINT, "Job '$jobLabel' failed: $msg")
            printJob.fail(msg)
            return
        }

        val dupPfd = try {
            rawPfd.dup()
        } catch (e: Exception) {
            val msg = "Failed to read print document PFD: ${e.javaClass.simpleName}: ${e.message}"
            DiagnosticsLogStore.error(LogCategory.PRINT, "Job '$jobLabel' failed: $msg")
            printJob.fail(msg)
            return
        }

        val cancelFlag = AtomicBoolean(false)
        val jobKey = printJob.id?.toString()
        if (jobKey != null) {
            cancelledJobs[jobKey] = cancelFlag
        }

        if (!printJob.start()) {
            runCatching { dupPfd.close() }
            if (jobKey != null) cancelledJobs.remove(jobKey)
            DiagnosticsLogStore.warn(LogCategory.PRINT, "Job '$jobLabel' could not enter started state.")
            return
        }

        val mediaId = printJob.info.attributes.mediaSize?.id
        val useEscPosRaster = mediaId == MEDIA_ID_THERMAL_80MM ||
            mediaId == MEDIA_ID_THERMAL_58MM ||
            isLikelyEscPosPrinter(device)
        val thermalDotsWidth = if (mediaId == MEDIA_ID_THERMAL_58MM) 384 else 576

        serviceScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                executeUsbPrintJob(
                    device = device,
                    usbInterface = bulkTarget.first,
                    bulkOutEndpoint = bulkTarget.second,
                    pfd = dupPfd,
                    useEscPosRaster = useEscPosRaster,
                    thermalDotsWidth = thermalDotsWidth,
                    cancelFlag = cancelFlag
                )
            }

            if (jobKey != null) cancelledJobs.remove(jobKey)
            when {
                cancelFlag.get() || printJob.isCancelled -> {
                    DiagnosticsLogStore.warn(LogCategory.PRINT, "Job '$jobLabel' cancelled.")
                    if (!printJob.isCancelled) printJob.cancel()
                }
                outcome.isSuccess -> {
                    val sent = outcome.getOrDefault(0)
                    DiagnosticsLogStore.info(
                        LogCategory.PRINT,
                        "Job '$jobLabel' delivered $sent B over USB Bulk-Out (escPosRaster=$useEscPosRaster)."
                    )
                    printJob.complete()
                }
                else -> {
                    val errMsg = outcome.exceptionOrNull()?.message ?: "USB OTG print transfer failed."
                    DiagnosticsLogStore.error(LogCategory.PRINT, "Job '$jobLabel' failed: $errMsg")
                    printJob.fail(errMsg)
                }
            }
        }
    }

    private fun executeUsbPrintJob(
        device: UsbDevice,
        usbInterface: UsbInterface,
        bulkOutEndpoint: UsbEndpoint,
        pfd: ParcelFileDescriptor,
        useEscPosRaster: Boolean,
        thermalDotsWidth: Int,
        cancelFlag: AtomicBoolean
    ): Result<Int> {
        var connection: UsbDeviceConnection? = null
        var claimed = false
        return try {
            val payload: ByteArray = pfd.use { descriptor ->
                if (useEscPosRaster) {
                    renderPdfToEscPosRaster(descriptor, thermalDotsWidth, cancelFlag)
                } else {
                    FileInputStream(descriptor.fileDescriptor).use { it.readBytes() }
                }
            }

            if (cancelFlag.get()) {
                return Result.failure(IllegalStateException("Print job cancelled."))
            }
            if (payload.isEmpty()) {
                return Result.failure(IllegalStateException("Rendered print payload is empty (0 bytes)."))
            }

            connection = usbManager.openDevice(device)
                ?: return Result.failure(IllegalStateException("Could not open USB device ${device.deviceName}."))

            claimed = connection.claimInterface(usbInterface, true)
            if (!claimed) {
                return Result.failure(
                    IllegalStateException("Could not claim USB interface #${usbInterface.id}. Replug OTG cable.")
                )
            }

            var offset = 0
            var zeroRetries = 0
            val chunkSize = UsbOtgPrinterManager.DEFAULT_CHUNK_SIZE
            while (offset < payload.size) {
                if (cancelFlag.get()) {
                    return Result.failure(IllegalStateException("Print job cancelled."))
                }
                val len = minOf(chunkSize, payload.size - offset)
                val chunk = payload.copyOfRange(offset, offset + len)
                val written = connection.bulkTransfer(
                    bulkOutEndpoint,
                    chunk,
                    chunk.size,
                    UsbOtgPrinterManager.DEFAULT_TIMEOUT_MS
                )
                when {
                    written > 0 -> {
                        offset += written
                        zeroRetries = 0
                    }
                    written == 0 -> {
                        zeroRetries += 1
                        if (zeroRetries >= 3) {
                            return Result.failure(
                                IllegalStateException("USB bulkTransfer returned 0 bytes repeatedly at offset $offset.")
                            )
                        }
                        Thread.sleep(50L)
                    }
                    else -> {
                        return Result.failure(
                            IllegalStateException("USB bulkTransfer failed (rc=$written) at offset $offset/${payload.size}.")
                        )
                    }
                }
            }

            Log.i(
                TAG,
                "USB OTG PrintService sent $offset bytes (escPosRaster=$useEscPosRaster) to ${device.deviceName}"
            )
            Result.success(offset)
        } catch (e: Exception) {
            Log.e(TAG, "USB OTG PrintService error", e)
            Result.failure(e)
        } finally {
            try {
                if (connection != null && claimed) {
                    connection.releaseInterface(usbInterface)
                }
            } catch (_: Exception) {
                // Ignore cleanup failure
            }
            try {
                connection?.close()
            } catch (_: Exception) {
                // Ignore cleanup failure
            }
        }
    }

    /**
     * Converts Android Print Spooler PDF pages into standard ESC/POS GS v 0 1-bit raster bands
     * so 58mm/80mm USB OTG thermal printers render system print jobs directly offline.
     */
    private fun renderPdfToEscPosRaster(
        pfd: ParcelFileDescriptor,
        targetWidthDots: Int,
        cancelFlag: AtomicBoolean
    ): ByteArray {
        val alignedWidth = (targetWidthDots / 8) * 8
        val bytesPerRow = alignedWidth / 8
        val out = ByteArrayOutputStream()

        // ESC @ : Initialize printer
        out.write(byteArrayOf(0x1B, 0x40))

        PdfRenderer(pfd).use { renderer ->
            val pageCount = renderer.pageCount
            for (pageIndex in 0 until pageCount) {
                if (cancelFlag.get()) break
                renderer.openPage(pageIndex).use { page ->
                    val scale = if (page.width > 0) {
                        alignedWidth.toFloat() / page.width.toFloat()
                    } else {
                        1.0f
                    }
                    val targetHeight = (page.height * scale).toInt().coerceIn(1, 4096)
                    val bitmap = Bitmap.createBitmap(alignedWidth, targetHeight, Bitmap.Config.ARGB_8888)
                    try {
                        val canvas = Canvas(bitmap)
                        canvas.drawColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                        val pixels = IntArray(alignedWidth * targetHeight)
                        bitmap.getPixels(pixels, 0, alignedWidth, 0, 0, alignedWidth, targetHeight)

                        // Trim trailing pure-white margin to avoid wasting thermal paper
                        var lastDarkRow = targetHeight - 1
                        while (lastDarkRow > 0 && isRowWhite(pixels, alignedWidth, lastDarkRow)) {
                            lastDarkRow -= 1
                        }
                        val effectiveHeight = (lastDarkRow + 1).coerceAtLeast(1)

                        var row = 0
                        while (row < effectiveHeight) {
                            if (cancelFlag.get()) break
                            val bandHeight = minOf(RASTER_BAND_ROWS, effectiveHeight - row)
                            // GS v 0 m xL xH yL yH
                            out.write(
                                byteArrayOf(
                                    0x1D,
                                    0x76,
                                    0x30,
                                    0x00,
                                    (bytesPerRow and 0xFF).toByte(),
                                    ((bytesPerRow shr 8) and 0xFF).toByte(),
                                    (bandHeight and 0xFF).toByte(),
                                    ((bandHeight shr 8) and 0xFF).toByte()
                                )
                            )
                            for (y in row until (row + bandHeight)) {
                                val rowOffset = y * alignedWidth
                                for (byteIdx in 0 until bytesPerRow) {
                                    var b = 0
                                    val xBase = byteIdx * 8
                                    for (bit in 0 until 8) {
                                        val px = pixels[rowOffset + xBase + bit]
                                        val r = (px shr 16) and 0xFF
                                        val g = (px shr 8) and 0xFF
                                        val bl = px and 0xFF
                                        val luminance = (r * 30 + g * 59 + bl * 11) / 100
                                        if (luminance < 165) {
                                            b = b or (0x80 shr bit)
                                        }
                                    }
                                    out.write(b)
                                }
                            }
                            row += bandHeight
                        }

                        // Feed 3 lines between pages
                        out.write(byteArrayOf(0x1B, 0x64, 0x03))
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        }

        // Final feed + partial cut (safely ignored if printer has no cutter)
        out.write(byteArrayOf(0x1B, 0x64, 0x04))
        out.write(byteArrayOf(0x1D, 0x56, 0x42, 0x00))
        return out.toByteArray()
    }

    private fun isRowWhite(pixels: IntArray, width: Int, row: Int): Boolean {
        val rowOffset = row * width
        for (x in 0 until width) {
            val px = pixels[rowOffset + x]
            val r = (px shr 16) and 0xFF
            val g = (px shr 8) and 0xFF
            val b = px and 0xFF
            if ((r * 30 + g * 59 + b * 11) / 100 < 235) return false
        }
        return true
    }

    private fun findUsbDeviceByLocalId(localId: String): UsbDevice? {
        return runCatching { usbManager.deviceList.values }.getOrDefault(emptyList())
            .firstOrNull { localIdForDevice(it) == localId }
    }

    private fun localIdForDevice(device: UsbDevice): String =
        "usb:${device.vendorId}:${device.productId}:${device.deviceName}"

    private fun isPrinterCandidate(device: UsbDevice): Boolean {
        if (UsbOtgPrinterManager.lookupKnownPrinter(device.vendorId, device.productId) != null) {
            return true
        }
        if (device.deviceClass == UsbConstants.USB_CLASS_PRINTER) return true
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            if (iface.interfaceClass == UsbConstants.USB_CLASS_PRINTER) return true
            for (e in 0 until iface.endpointCount) {
                val ep = iface.getEndpoint(e)
                if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK &&
                    ep.direction == UsbConstants.USB_DIR_OUT
                ) {
                    return true
                }
            }
        }
        return false
    }

    private fun findPreferredBulkOut(device: UsbDevice): Pair<UsbInterface, UsbEndpoint>? {
        var fallback: Pair<UsbInterface, UsbEndpoint>? = null
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            for (e in 0 until iface.endpointCount) {
                val ep = iface.getEndpoint(e)
                if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK &&
                    ep.direction == UsbConstants.USB_DIR_OUT
                ) {
                    if (iface.interfaceClass == UsbConstants.USB_CLASS_PRINTER) {
                        return iface to ep
                    }
                    if (fallback == null) fallback = iface to ep
                }
            }
        }
        return fallback
    }

    private fun isLikelyEscPosPrinter(device: UsbDevice): Boolean {
        if (device.vendorId in ESC_POS_COMMON_VIDS) return true
        val mfg = runCatching { device.manufacturerName }.getOrNull() ?: ""
        val prod = runCatching { device.productName }.getOrNull() ?: ""
        val name = "$mfg $prod".lowercase(Locale.US)
        return name.contains("pos") ||
            name.contains("thermal") ||
            name.contains("receipt") ||
            name.contains("xprinter") ||
            name.contains("rongta") ||
            name.contains("bixolon") ||
            name.contains("star")
    }

    private fun buildPrinterInfo(device: UsbDevice, includeCapabilities: Boolean): PrinterInfo {
        val printerId = generatePrinterId(localIdForDevice(device))
        val known = UsbOtgPrinterManager.lookupKnownPrinter(device.vendorId, device.productId)
        val vidHex = String.format(Locale.US, "0x%04X", device.vendorId)
        val pidHex = String.format(Locale.US, "0x%04X", device.productId)
        val hasPerm = usbManager.hasPermission(device)
        val bulkOut = findPreferredBulkOut(device)
        val epHex = bulkOut?.second?.let { String.format(Locale.US, "0x%02X", it.address) } ?: "none"

        val baseName = known?.modelName ?: listOfNotNull(
            runCatching { device.manufacturerName }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() },
            runCatching { device.productName }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
        ).joinToString(" ").ifEmpty { "USB Printer ($vidHex:$pidHex)" }

        val (displayName, status, description) = when {
            known?.requiresHostDriver == true -> Triple(
                "$baseName (Unsupported OTG)",
                PrinterInfo.STATUS_UNAVAILABLE,
                "CAPT/UFR-II-LT host-based printer — direct Android USB OTG printing is not supported without a host driver"
            )
            !hasPerm -> Triple(
                baseName,
                PrinterInfo.STATUS_UNAVAILABLE,
                "Open OTG-Print to grant USB OTG permission ($vidHex:$pidHex)"
            )
            bulkOut == null -> Triple(
                baseName,
                PrinterInfo.STATUS_UNAVAILABLE,
                "No USB Bulk-Out endpoint found ($vidHex:$pidHex)"
            )
            else -> Triple(
                baseName,
                PrinterInfo.STATUS_IDLE,
                "USB OTG Ready ($vidHex:$pidHex • Bulk-Out $epHex)"
            )
        }

        val builder = PrinterInfo.Builder(printerId, displayName, status)
            .setDescription(description)
            .setIconResourceId(R.drawable.ic_printer_logo)

        if (includeCapabilities && known?.requiresHostDriver != true) {
            val isThermal = isLikelyEscPosPrinter(device)
            val thermal80 = PrintAttributes.MediaSize(
                MEDIA_ID_THERMAL_80MM,
                "80mm Thermal Roll",
                3150,
                11811
            )
            val thermal58 = PrintAttributes.MediaSize(
                MEDIA_ID_THERMAL_58MM,
                "58mm Thermal Roll",
                2283,
                11811
            )
            val caps = PrinterCapabilitiesInfo.Builder(printerId)
                .addMediaSize(thermal80, isThermal)
                .addMediaSize(thermal58, false)
                .addMediaSize(PrintAttributes.MediaSize.ISO_A4, !isThermal)
                .addMediaSize(PrintAttributes.MediaSize.NA_LETTER, false)
                .addMediaSize(PrintAttributes.MediaSize.ISO_A5, false)
                .addResolution(PrintAttributes.Resolution("203dpi", "203 DPI", 203, 203), true)
                .addResolution(PrintAttributes.Resolution("300dpi", "300 DPI", 300, 300), false)
                .setColorModes(
                    PrintAttributes.COLOR_MODE_MONOCHROME,
                    PrintAttributes.COLOR_MODE_MONOCHROME
                )
                .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                .build()
            builder.setCapabilities(caps)
        }

        return builder.build()
    }

    private fun buildNoDevicePlaceholderInfo(): PrinterInfo {
        val printerId = generatePrinterId(PLACEHOLDER_NO_PRINTER_ID)
        return PrinterInfo.Builder(
            printerId,
            "OTG-Print (No USB printer connected)",
            PrinterInfo.STATUS_UNAVAILABLE
        )
            .setDescription(
                "Connect a supported USB OTG printer and open OTG-Print (Canon LBP6030 CAPT/UFR-II-LT unsupported)"
            )
            .setIconResourceId(R.drawable.ic_printer_logo)
            .build()
    }

    private inner class OtgPrinterDiscoverySession : PrinterDiscoverySession() {
        private var receiverRegistered = false
        private val publishedIds = mutableSetOf<PrinterId>()

        private val usbReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                refreshPrinters()
            }
        }

        override fun onStartPrinterDiscovery(priorityList: List<PrinterId>) {
            registerUsbReceiver()
            refreshPrinters()
        }

        override fun onStopPrinterDiscovery() {
            unregisterUsbReceiver()
        }

        override fun onValidatePrinters(printerIds: List<PrinterId>) {
            refreshPrinters()
        }

        override fun onStartPrinterStateTracking(printerId: PrinterId) {
            val device = findUsbDeviceByLocalId(printerId.localId)
            val updated = if (device != null) {
                buildPrinterInfo(device, includeCapabilities = true)
            } else if (printerId.localId == PLACEHOLDER_NO_PRINTER_ID) {
                buildNoDevicePlaceholderInfo()
            } else {
                return
            }
            addPrinters(listOf(updated))
            publishedIds.add(updated.id)
        }

        override fun onStopPrinterStateTracking(printerId: PrinterId) {
            // No continuous polling needed; USB broadcast handles hot-plug updates.
        }

        override fun onDestroy() {
            unregisterUsbReceiver()
        }

        private fun refreshPrinters() {
            val detected = runCatching { usbManager.deviceList.values.toList() }
                .getOrDefault(emptyList())
                .filter { isPrinterCandidate(it) }

            val newPrinters = if (detected.isEmpty()) {
                listOf(buildNoDevicePlaceholderInfo())
            } else {
                detected.map { buildPrinterInfo(it, includeCapabilities = true) }
            }

            val newIds = newPrinters.map { it.id }.toSet()
            val removed = publishedIds.filter { it !in newIds }
            if (removed.isNotEmpty()) {
                removePrinters(removed)
                publishedIds.removeAll(removed.toSet())
            }
            addPrinters(newPrinters)
            publishedIds.addAll(newIds)
        }

        private fun registerUsbReceiver() {
            if (receiverRegistered) return
            val filter = IntentFilter().apply {
                addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            }
            ContextCompat.registerReceiver(
                this@OtgPrintService,
                usbReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            receiverRegistered = true
        }

        private fun unregisterUsbReceiver() {
            if (!receiverRegistered) return
            try {
                unregisterReceiver(usbReceiver)
            } catch (_: IllegalArgumentException) {
                // Already unregistered
            }
            receiverRegistered = false
        }
    }

    companion object {
        private const val TAG = "OtgPrintService"
        private const val PLACEHOLDER_NO_PRINTER_ID = "otg_no_usb_printer"
        private const val MEDIA_ID_THERMAL_80MM = "THERMAL_80MM"
        private const val MEDIA_ID_THERMAL_58MM = "THERMAL_58MM"
        private const val RASTER_BAND_ROWS = 256

        // Common ESC/POS 58mm/80mm receipt printer vendor IDs
        private val ESC_POS_COMMON_VIDS = setOf(
            0x0416, // Winbond / Nuvoton / Rongta / Xprinter
            0x0483, // STMicroelectronics thermal
            0x1A86, // QinHeng CH34x thermal
            0x0FE6, // Generic 58mm thermal / ICS Advent
            0x0519, // Star Micronics
            0x1504, // Bixolon
            0x04B8  // Epson (TM series ESC/POS)
        )
    }
}
