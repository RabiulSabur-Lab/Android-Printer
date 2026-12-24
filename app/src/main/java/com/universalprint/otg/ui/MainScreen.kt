package com.universalprint.otg.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.universalprint.otg.usb.TransferResult
import com.universalprint.otg.usb.UsbOtgPrinterManager
import com.universalprint.otg.usb.UsbPrinterDeviceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import android.graphics.Color as AndroidColor

enum class AppLanguage {
    EN,
    BN
}

private data class UiStrings(
    val appTitle: String,
    val offlineBadge: String,
    val usbSectionTitle: String,
    val scanUsb: String,
    val usbHostSupported: String,
    val usbHostMissing: String,
    val noUsbDevices: String,
    val noUsbHint: String,
    val printerClassBadge: String,
    val permissionGranted: String,
    val permissionRequired: String,
    val grantPermission: String,
    val selectedLabel: String,
    val interfacesLabel: String,
    val bulkOutLabel: String,
    val noBulkOutLabel: String,
    val pickerSectionTitle: String,
    val pickFileButton: String,
    val noFileSelected: String,
    val clearFile: String,
    val renderingPreview: String,
    val pageCounter: (Int, Int) -> String,
    val sendPickedFileRaw: String,
    val sendPickedFileHint: String,
    val actionsSectionTitle: String,
    val sendEscPosTest: String,
    val rawBytesTitle: String,
    val hexModeLabel: String,
    val textModeLabel: String,
    val rawInputHintHex: String,
    val rawInputHintText: String,
    val presetInitHello: String,
    val presetFeedCut: String,
    val sendRawBytes: String,
    val sendingProgress: String,
    val selectDeviceFirst: String,
    val logSectionTitle: String,
    val copyLog: String,
    val clearLog: String,
    val logCopiedSnackbar: String,
    val emptyLogPlaceholder: String
)

private fun stringsFor(lang: AppLanguage): UiStrings = when (lang) {
    AppLanguage.EN -> UiStrings(
        appTitle = "Universal Print OTG",
        offlineBadge = "100% Free • Offline • No Ads",
        usbSectionTitle = "1. USB OTG Printers",
        scanUsb = "Scan USB",
        usbHostSupported = "USB Host OTG Ready",
        usbHostMissing = "USB Host Flag Missing (Check OTG Setting)",
        noUsbDevices = "No USB OTG devices detected.",
        noUsbHint = "Connect a USB OTG adapter + powered printer, then tap Scan USB. On Oppo/Realme/Vivo/OnePlus, turn on 'OTG Connection' in Android Settings.",
        printerClassBadge = "Printer Class 7",
        permissionGranted = "Permission OK",
        permissionRequired = "Permission Needed",
        grantPermission = "Grant USB Permission",
        selectedLabel = "Selected",
        interfacesLabel = "Interfaces",
        bulkOutLabel = "Bulk-Out Endpoints",
        noBulkOutLabel = "No Bulk-Out endpoint found",
        pickerSectionTitle = "2. Document Picker & Preview (SAF)",
        pickFileButton = "Pick PDF / JPG / PNG",
        noFileSelected = "No document selected yet. Uses Android SAF (zero storage permissions).",
        clearFile = "Clear",
        renderingPreview = "Rendering preview...",
        pageCounter = { current, total -> "Page $current / $total" },
        sendPickedFileRaw = "Send Picked File Raw Bytes",
        sendPickedFileHint = "Sends raw file bytes via chunked bulk-out (for PDF-direct / raw printers).",
        actionsSectionTitle = "3. Print & Raw USB Transfer",
        sendEscPosTest = "Send ESC/POS Test Page",
        rawBytesTitle = "Send Raw Bytes",
        hexModeLabel = "Hex Bytes",
        textModeLabel = "Text + Escapes",
        rawInputHintHex = "e.g. 1B 40 48 65 6C 6C 6F 0A 1B 64 03",
        rawInputHintText = "e.g. \\x1B@Hello OTG!\\n\\n\\n",
        presetInitHello = "Preset: Hello",
        presetFeedCut = "Preset: Feed+Cut",
        sendRawBytes = "Send Raw Bytes",
        sendingProgress = "Sending over USB OTG...",
        selectDeviceFirst = "Connect & select a USB device with permission first.",
        logSectionTitle = "4. Diagnostics Log",
        copyLog = "Copy Log",
        clearLog = "Clear",
        logCopiedSnackbar = "Diagnostics log copied to clipboard.",
        emptyLogPlaceholder = "Logs will appear here..."
    )

    AppLanguage.BN -> UiStrings(
        appTitle = "ইউনিভার্সাল প্রিন্ট OTG",
        offlineBadge = "১০০% ফ্রি • অফলাইন • বিজ্ঞাপনমুক্ত",
        usbSectionTitle = "১. USB OTG প্রিন্টার",
        scanUsb = "USB স্ক্যান",
        usbHostSupported = "USB Host OTG প্রস্তুত",
        usbHostMissing = "USB Host ফ্ল্যাগ নেই (OTG সেটিংস দেখুন)",
        noUsbDevices = "কোনো USB OTG ডিভাইস পাওয়া যায়নি।",
        noUsbHint = "USB OTG ক্যাবল ও চালু থাকা প্রিন্টার সংযুক্ত করে 'USB স্ক্যান' চাপুন। Oppo/Realme/Vivo/OnePlus ফোনে Settings থেকে 'OTG Connection' চালু করুন।",
        printerClassBadge = "প্রিন্টার ক্লাস ৭",
        permissionGranted = "অনুমতি আছে",
        permissionRequired = "অনুমতি প্রয়োজন",
        grantPermission = "USB অনুমতি দিন",
        selectedLabel = "নির্বাচিত",
        interfacesLabel = "ইন্টারফেস",
        bulkOutLabel = "Bulk-Out এন্ডপয়েন্ট",
        noBulkOutLabel = "কোনো Bulk-Out এন্ডপয়েন্ট পাওয়া যায়নি",
        pickerSectionTitle = "২. ফাইল নির্বাচন ও প্রিভিউ (SAF)",
        pickFileButton = "PDF / JPG / PNG বাছুন",
        noFileSelected = "এখনো কোনো ফাইল বাছা হয়নি। Android SAF ব্যবহৃত হয় (স্টোরেজ পারমিশন লাগে না)।",
        clearFile = "মুছুন",
        renderingPreview = "প্রিভিউ লোড হচ্ছে...",
        pageCounter = { current, total -> "পৃষ্ঠা $current / $total" },
        sendPickedFileRaw = "নির্বাচিত ফাইলের Raw Bytes পাঠান",
        sendPickedFileHint = "ফাইলের raw বাইট chunk আকারে bulk-out এ পাঠায় (PDF-direct / raw প্রিন্টারের জন্য)।",
        actionsSectionTitle = "৩. প্রিন্ট ও Raw USB ট্রান্সফার",
        sendEscPosTest = "ESC/POS টেস্ট পেজ পাঠান",
        rawBytesTitle = "Raw Bytes পাঠান",
        hexModeLabel = "হেক্স বাইট (Hex)",
        textModeLabel = "টেক্সট + Escape",
        rawInputHintHex = "যেমন: 1B 40 48 65 6C 6C 6F 0A 1B 64 03",
        rawInputHintText = "যেমন: \\x1B@Hello OTG!\\n\\n\\n",
        presetInitHello = "প্রিসেট: Hello",
        presetFeedCut = "প্রিসেট: Feed+Cut",
        sendRawBytes = "Raw Bytes পাঠান",
        sendingProgress = "USB OTG দিয়ে পাঠানো হচ্ছে...",
        selectDeviceFirst = "প্রথমে অনুমতিসহ একটি USB ডিভাইস সংযুক্ত ও নির্বাচন করুন।",
        logSectionTitle = "৪. ডায়াগনস্টিক লগ",
        copyLog = "লগ কপি করুন",
        clearLog = "মুছুন",
        logCopiedSnackbar = "ডায়াগনস্টিক লগ ক্লিপবোর্ডে কপি হয়েছে।",
        emptyLogPlaceholder = "লগ এখানে দেখা যাবে..."
    )
}

private data class PickedDocument(
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long
) {
    val isPdf: Boolean
        get() = mimeType.equals("application/pdf", ignoreCase = true) ||
            displayName.endsWith(".pdf", ignoreCase = true)
}

private data class PreviewRenderResult(
    val bitmap: Bitmap?,
    val pageCount: Int,
    val error: String?
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MainScreen(
    usbManager: UsbOtgPrinterManager,
    language: AppLanguage,
    onToggleLanguage: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val strings = remember(language) { stringsFor(language) }

    val devices by usbManager.devices.collectAsState()
    val selectedDeviceName by usbManager.selectedDeviceName.collectAsState()
    val isTransferring by usbManager.isTransferring.collectAsState()
    val logs by usbManager.logs.collectAsState()

    val selectedDevice: UsbPrinterDeviceInfo? = remember(devices, selectedDeviceName) {
        devices.firstOrNull { it.deviceName == selectedDeviceName } ?: devices.firstOrNull()
    }

    var pickedDoc by remember { mutableStateOf<PickedDocument?>(null) }
    var currentPageIndex by remember { mutableIntStateOf(0) }
    var pdfPageCount by remember { mutableIntStateOf(0) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isRenderingPreview by remember { mutableStateOf(false) }
    var previewError by remember { mutableStateOf<String?>(null) }

    var isHexMode by remember { mutableStateOf(true) }
    var rawInputText by remember { mutableStateOf("1B 40 48 65 6C 6C 6F 20 55 53 42 20 4F 54 47 0A 1B 64 03") }
    var lastTransferResult by remember { mutableStateOf<TransferResult?>(null) }

    val safLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val doc = readPickedDocumentMetadata(context, uri)
            pickedDoc = doc
            currentPageIndex = 0
            pdfPageCount = 0
            previewBitmap = null
            previewError = null
            usbManager.appendLog(
                "SAF picked: ${doc.displayName} (mime=${doc.mimeType}, size=${formatBytes(doc.sizeBytes)})"
            )
        }
    }

    // Re-render PDF page or image preview off the main thread whenever document or page changes.
    LaunchedEffect(pickedDoc, currentPageIndex) {
        val doc = pickedDoc ?: return@LaunchedEffect
        isRenderingPreview = true
        previewError = null

        val rendered = withContext(Dispatchers.IO) {
            if (doc.isPdf) {
                renderPdfPage(context, doc.uri, currentPageIndex)
            } else {
                renderImagePreview(context, doc.uri)
            }
        }

        previewBitmap = rendered.bitmap
        pdfPageCount = rendered.pageCount
        previewError = rendered.error
        isRenderingPreview = false

        if (rendered.error != null) {
            usbManager.appendLog("Preview error (${doc.displayName}): ${rendered.error}")
        } else if (doc.isPdf && rendered.bitmap != null) {
            usbManager.appendLog(
                "PdfRenderer rendered page ${currentPageIndex + 1}/${rendered.pageCount} " +
                    "(${rendered.bitmap.width}x${rendered.bitmap.height}px)"
            )
        } else if (rendered.bitmap != null) {
            usbManager.appendLog(
                "Image preview decoded (${rendered.bitmap.width}x${rendered.bitmap.height}px)"
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = strings.appTitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = strings.offlineBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                    }
                },
                actions = {
                    FilledTonalButton(
                        onClick = onToggleLanguage,
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Text(
                            text = if (language == AppLanguage.EN) "বাংলা" else "EN",
                            fontWeight = FontWeight.Bold
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. USB OTG Devices Card
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = strings.usbSectionTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        FilledTonalButton(
                            onClick = { usbManager.scanDevices(logDetails = true) },
                            enabled = !isTransferring
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(strings.scanUsb)
                        }
                    }

                    // USB Host status badge
                    Surface(
                        color = if (usbManager.hasUsbHostFeature) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.errorContainer
                        },
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (usbManager.hasUsbHostFeature) {
                                    Icons.Default.CheckCircle
                                } else {
                                    Icons.Default.Warning
                                },
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = if (usbManager.hasUsbHostFeature) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                }
                            )
                            Text(
                                text = if (usbManager.hasUsbHostFeature) {
                                    strings.usbHostSupported
                                } else {
                                    strings.usbHostMissing
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (usbManager.hasUsbHostFeature) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                }
                            )
                        }
                    }

                    if (devices.isEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = strings.noUsbDevices,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = strings.noUsbHint,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        devices.forEach { deviceInfo ->
                            val isSelected = selectedDevice?.deviceName == deviceInfo.deviceName
                            UsbDeviceItemCard(
                                deviceInfo = deviceInfo,
                                isSelected = isSelected,
                                strings = strings,
                                onSelect = { usbManager.selectDevice(deviceInfo.deviceName) },
                                onRequestPermission = { usbManager.requestPermission(deviceInfo.device) }
                            )
                        }
                    }
                }
            }

            // 2. SAF Document Picker & PdfRenderer Preview Card
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = strings.pickerSectionTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                safLauncher.launch(
                                    arrayOf("application/pdf", "image/jpeg", "image/png")
                                )
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(strings.pickFileButton)
                        }

                        if (pickedDoc != null) {
                            OutlinedButton(
                                onClick = {
                                    pickedDoc = null
                                    previewBitmap = null
                                    pdfPageCount = 0
                                    currentPageIndex = 0
                                    previewError = null
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Clear,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(strings.clearFile)
                            }
                        }
                    }

                    val doc = pickedDoc
                    if (doc == null) {
                        Text(
                            text = strings.noFileSelected,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = doc.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${doc.mimeType} • ${formatBytes(doc.sizeBytes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        // Preview Box (PdfRenderer or Image)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 180.dp, max = 360.dp)
                                .background(
                                    color = Color(0xFFECEFF1),
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .padding(8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            when {
                                isRenderingPreview -> {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                                        Text(
                                            text = strings.renderingPreview,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color.DarkGray
                                        )
                                    }
                                }

                                previewError != null -> {
                                    Text(
                                        text = previewError ?: "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }

                                previewBitmap != null -> {
                                    val bmp = previewBitmap!!
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = doc.displayName,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 340.dp)
                                    )
                                }
                            }
                        }

                        // PDF page navigation controls
                        if (doc.isPdf && pdfPageCount > 0) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = { if (currentPageIndex > 0) currentPageIndex -= 1 },
                                    enabled = currentPageIndex > 0 && !isRenderingPreview
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "Previous page"
                                    )
                                }

                                Text(
                                    text = strings.pageCounter(currentPageIndex + 1, pdfPageCount),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Medium
                                )

                                IconButton(
                                    onClick = {
                                        if (currentPageIndex + 1 < pdfPageCount) {
                                            currentPageIndex += 1
                                        }
                                    },
                                    enabled = (currentPageIndex + 1 < pdfPageCount) && !isRenderingPreview
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = "Next page"
                                    )
                                }
                            }
                        }

                        // Send picked file raw bytes button
                        FilledTonalButton(
                            onClick = {
                                val target = selectedDevice
                                if (target == null || !target.hasPermission) {
                                    scope.launch {
                                        snackbarHostState.showSnackbar(strings.selectDeviceFirst)
                                    }
                                    return@FilledTonalButton
                                }
                                scope.launch {
                                    val bytes = withContext(Dispatchers.IO) {
                                        runCatching {
                                            context.contentResolver.openInputStream(doc.uri)
                                                ?.use { it.readBytes() }
                                        }.getOrNull()
                                    }
                                    if (bytes == null || bytes.isEmpty()) {
                                        usbManager.appendLog("ERROR: Unable to read bytes from ${doc.displayName}")
                                        snackbarHostState.showSnackbar("Failed to read file bytes.")
                                    } else {
                                        val res = usbManager.sendBulkOut(
                                            deviceInfo = target,
                                            payload = bytes,
                                            label = "File:${doc.displayName}"
                                        )
                                        lastTransferResult = res
                                        snackbarHostState.showSnackbar(res.message)
                                    }
                                }
                            },
                            enabled = !isTransferring && selectedDevice?.hasPermission == true,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(strings.sendPickedFileRaw)
                        }
                        Text(
                            text = strings.sendPickedFileHint,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 3. ESC/POS Test Page & Send Raw Bytes Card
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = strings.actionsSectionTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )

                    Button(
                        onClick = {
                            val target = selectedDevice
                            if (target == null || !target.hasPermission) {
                                scope.launch {
                                    snackbarHostState.showSnackbar(strings.selectDeviceFirst)
                                }
                                return@Button
                            }
                            scope.launch {
                                val payload = usbManager.buildEscPosTestPage(target)
                                val res = usbManager.sendBulkOut(
                                    deviceInfo = target,
                                    payload = payload,
                                    label = "ESC/POS Test Page"
                                )
                                lastTransferResult = res
                                snackbarHostState.showSnackbar(res.message)
                            }
                        },
                        enabled = !isTransferring && selectedDevice?.hasPermission == true,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isTransferring) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(strings.sendingProgress)
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(strings.sendEscPosTest)
                        }
                    }

                    if (selectedDevice == null || selectedDevice.hasPermission.not()) {
                        Text(
                            text = strings.selectDeviceFirst,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    HorizontalDivider()

                    Text(
                        text = strings.rawBytesTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilterChip(
                            selected = isHexMode,
                            onClick = {
                                if (!isHexMode) {
                                    isHexMode = true
                                    rawInputText = "1B 40 48 65 6C 6C 6F 20 55 53 42 20 4F 54 47 0A 1B 64 03"
                                }
                            },
                            label = { Text(strings.hexModeLabel) }
                        )
                        FilterChip(
                            selected = !isHexMode,
                            onClick = {
                                if (isHexMode) {
                                    isHexMode = false
                                    rawInputText = "\\x1B@Hello from Universal Print OTG!\\n\\n\\n"
                                }
                            },
                            label = { Text(strings.textModeLabel) }
                        )
                        OutlinedButton(
                            onClick = {
                                isHexMode = true
                                rawInputText = "1B 40 48 65 6C 6C 6F 0A 1B 64 03"
                            }
                        ) {
                            Text(strings.presetInitHello, style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(
                            onClick = {
                                isHexMode = true
                                rawInputText = "1B 64 04 1D 56 42 00"
                            }
                        ) {
                            Text(strings.presetFeedCut, style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    OutlinedTextField(
                        value = rawInputText,
                        onValueChange = { rawInputText = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = {
                            Text(
                                text = if (isHexMode) strings.rawInputHintHex else strings.rawInputHintText,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp
                            )
                        },
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace
                        ),
                        minLines = 2,
                        maxLines = 4
                    )

                    FilledTonalButton(
                        onClick = {
                            val target = selectedDevice
                            if (target == null || !target.hasPermission) {
                                scope.launch {
                                    snackbarHostState.showSnackbar(strings.selectDeviceFirst)
                                }
                                return@FilledTonalButton
                            }
                            val parsed = usbManager.parseRawPayload(rawInputText, isHexMode)
                            parsed.onFailure { err ->
                                val msg = err.message ?: "Invalid raw payload"
                                usbManager.appendLog("RAW PARSE ERROR: $msg")
                                scope.launch { snackbarHostState.showSnackbar(msg) }
                            }.onSuccess { bytes ->
                                scope.launch {
                                    val res = usbManager.sendBulkOut(
                                        deviceInfo = target,
                                        payload = bytes,
                                        label = if (isHexMode) "Raw Hex" else "Raw Text"
                                    )
                                    lastTransferResult = res
                                    snackbarHostState.showSnackbar(res.message)
                                }
                            }
                        },
                        enabled = !isTransferring && selectedDevice?.hasPermission == true,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.sendRawBytes)
                    }

                    lastTransferResult?.let { result ->
                        Surface(
                            color = if (result.success) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.errorContainer
                            },
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (result.success) {
                                        Icons.Default.CheckCircle
                                    } else {
                                        Icons.Default.Warning
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = if (result.success) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    }
                                )
                                Text(
                                    text = result.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (result.success) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // 4. Copyable Diagnostics Log Card
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "${strings.logSectionTitle} (${logs.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilledTonalButton(
                                onClick = {
                                    val report = usbManager.buildDiagnosticsReport()
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                                        as ClipboardManager
                                    clipboard.setPrimaryClip(
                                        ClipData.newPlainText("UniversalPrintDiagnostics", report)
                                    )
                                    scope.launch {
                                        snackbarHostState.showSnackbar(strings.logCopiedSnackbar)
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Share,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(strings.copyLog)
                            }

                            IconButton(onClick = { usbManager.clearLogs() }) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = strings.clearLog
                                )
                            }
                        }
                    }

                    Surface(
                        color = Color(0xFF101418),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        SelectionContainer {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 140.dp, max = 300.dp)
                                    .verticalScroll(rememberScrollState())
                                    .horizontalScroll(rememberScrollState())
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = if (logs.isEmpty()) {
                                        strings.emptyLogPlaceholder
                                    } else {
                                        logs.joinToString("\n")
                                    },
                                    color = Color(0xFFD7F2E3),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UsbDeviceItemCard(
    deviceInfo: UsbPrinterDeviceInfo,
    isSelected: Boolean,
    strings: UiStrings,
    onSelect: () -> Unit,
    onRequestPermission: () -> Unit
) {
    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect),
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = if (isSelected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        colors = CardDefaults.outlinedCardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        )
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = deviceInfo.displayTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (isSelected) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = strings.selectedLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (deviceInfo.isPrinterClass) {
                    StatusBadge(
                        text = strings.printerClassBadge,
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
                StatusBadge(
                    text = if (deviceInfo.hasPermission) {
                        strings.permissionGranted
                    } else {
                        strings.permissionRequired
                    },
                    containerColor = if (deviceInfo.hasPermission) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    },
                    contentColor = if (deviceInfo.hasPermission) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onErrorContainer
                    }
                )
            }

            Text(
                text = "Path: ${deviceInfo.deviceName}\n" +
                    "VID: ${deviceInfo.vidHex} (${deviceInfo.vendorId})  •  " +
                    "PID: ${deviceInfo.pidHex} (${deviceInfo.productId})",
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace
            )

            // Interfaces list
            Text(
                text = "${strings.interfacesLabel} (${deviceInfo.interfaces.size}):",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            deviceInfo.interfaces.forEach { iface ->
                val epSummary = iface.endpoints.joinToString(", ") { ep ->
                    "${ep.typeLabel}-${ep.directionLabel} ${ep.addressHex} (${ep.maxPacketSize}B)"
                }.ifEmpty { "none" }
                Text(
                    text = "• IF#${iface.id} (alt ${iface.alternateSetting}) ${iface.classLabel} " +
                        "[${iface.interfaceClass}/${iface.interfaceSubclass}/${iface.interfaceProtocol}]: $epSummary",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Bulk-Out endpoints summary
            val bulkText = if (deviceInfo.bulkOutTargets.isEmpty()) {
                strings.noBulkOutLabel
            } else {
                deviceInfo.bulkOutTargets.joinToString(", ") { target ->
                    "IF#${target.interfaceId} EP#${target.endpoint.endpointNumber} " +
                        "(${target.endpoint.addressHex}, maxPkt=${target.endpoint.maxPacketSize}B)"
                }
            }
            Text(
                text = "${strings.bulkOutLabel}: $bulkText",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                color = if (deviceInfo.bulkOutTargets.isNotEmpty()) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.error
                }
            )

            if (!deviceInfo.hasPermission) {
                Button(
                    onClick = onRequestPermission,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(strings.grantPermission)
                }
            }
        }
    }
}

@Composable
private fun StatusBadge(
    text: String,
    containerColor: Color,
    contentColor: Color
) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

private fun readPickedDocumentMetadata(context: Context, uri: Uri): PickedDocument {
    var name = uri.lastPathSegment ?: "document"
    var size = -1L
    runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                    name = cursor.getString(nameIdx)
                }
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                    size = cursor.getLong(sizeIdx)
                }
            }
        }
    }
    val mime = context.contentResolver.getType(uri) ?: when {
        name.endsWith(".pdf", ignoreCase = true) -> "application/pdf"
        name.endsWith(".png", ignoreCase = true) -> "image/png"
        else -> "image/jpeg"
    }
    return PickedDocument(
        uri = uri,
        displayName = name,
        mimeType = mime,
        sizeBytes = size
    )
}

private fun renderPdfPage(context: Context, uri: Uri, pageIndex: Int): PreviewRenderResult {
    return try {
        val pfd = context.contentResolver.openFileDescriptor(uri, "r")
            ?: return PreviewRenderResult(null, 0, "Could not open PDF file descriptor.")
        pfd.use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                val count = renderer.pageCount
                if (count <= 0) {
                    return PreviewRenderResult(null, 0, "PDF has 0 pages.")
                }
                val safeIndex = pageIndex.coerceIn(0, count - 1)
                renderer.openPage(safeIndex).use { page ->
                    val maxWidth = 1080
                    val scale = if (page.width > 0) {
                        (maxWidth.toFloat() / page.width.toFloat()).coerceIn(0.5f, 2.5f)
                    } else {
                        1.0f
                    }
                    val targetWidth = (page.width * scale).toInt().coerceIn(1, 1440)
                    val targetHeight = (page.height * scale).toInt().coerceIn(1, 2200)

                    val bitmap = Bitmap.createBitmap(
                        targetWidth,
                        targetHeight,
                        Bitmap.Config.ARGB_8888
                    )
                    // Fill white background so transparent PDFs remain readable in all themes.
                    val canvas = Canvas(bitmap)
                    canvas.drawColor(AndroidColor.WHITE)

                    page.render(
                        bitmap,
                        null,
                        null,
                        PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                    )
                    PreviewRenderResult(bitmap = bitmap, pageCount = count, error = null)
                }
            }
        }
    } catch (e: Exception) {
        PreviewRenderResult(
            bitmap = null,
            pageCount = 0,
            error = "PDF render error: ${e.javaClass.simpleName}: ${e.message}"
        )
    }
}

private fun renderImagePreview(context: Context, uri: Uri): PreviewRenderResult {
    return try {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }

        val maxDim = 1280
        var sampleSize = 1
        while (boundsOpts.outWidth / sampleSize > maxDim || boundsOpts.outHeight / sampleSize > maxDim) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        }

        if (bitmap == null) {
            PreviewRenderResult(null, 1, "Failed to decode image preview.")
        } else {
            PreviewRenderResult(bitmap, 1, null)
        }
    } catch (e: Exception) {
        PreviewRenderResult(
            bitmap = null,
            pageCount = 0,
            error = "Image decode error: ${e.javaClass.simpleName}: ${e.message}"
        )
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 0) return "unknown size"
    return when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    }
}
