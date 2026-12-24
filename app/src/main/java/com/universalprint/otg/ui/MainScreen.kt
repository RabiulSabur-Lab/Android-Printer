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
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.universalprint.otg.R
import com.universalprint.otg.bridge.BridgeProbeResult
import com.universalprint.otg.bridge.BridgeProtocol
import com.universalprint.otg.bridge.NetworkPrintBridgeClient
import com.universalprint.otg.usb.TransferOutcome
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

private enum class ConnectionMode {
    USB_OTG,
    LAN_BRIDGE
}

private data class UiStrings(
    val appTitle: String,
    val printerCardTitle: String,
    val usbModeLabel: String,
    val bridgeModeLabel: String,
    val scanUsb: String,
    val otgReady: String,
    val otgUnavailable: String,
    val noPrinterConnected: String,
    val noPrinterHint: String,
    val printerClassBadge: String,
    val hostBasedBadge: String,
    val permissionOk: String,
    val permissionNeeded: String,
    val grantPermission: String,
    val noBulkOut: String,
    val canonNoticeTitle: String,
    val canonNoticeBody: String,
    val switchToBridgeButton: String,
    val bridgeIppLabel: String,
    val bridgeHttpLabel: String,
    val bridgeUrlLabel: String,
    val bridgeUrlHintIpp: String,
    val bridgeUrlHintHttp: String,
    val bridgeHelperText: String,
    val testBridgeButton: String,
    val testingBridge: String,
    val documentCardTitle: String,
    val pickFileButton: String,
    val noFileSelected: String,
    val clearFile: String,
    val renderingPreview: String,
    val pageCounter: (Int, Int) -> String,
    val printCardTitle: String,
    val printButton: String,
    val printViaBridgeButton: String,
    val printingProgress: String,
    val printDocHint: (String) -> String,
    val printTestFallbackHint: String,
    val printBridgeTestFallbackHint: String,
    val connectPrinterFirst: String,
    val enterBridgeUrlFirst: String,
    val canonPrintBlockedHint: String,
    val advancedToggle: String,
    val probeUsbButton: String,
    val allowHostRawProbeLabel: String,
    val sendEscPosTest: String,
    val hexModeLabel: String,
    val textModeLabel: String,
    val presetHello: String,
    val presetFeedCut: String,
    val rawHintHex: String,
    val rawHintText: String,
    val sendRawBytes: String,
    val logsRowTitle: (Int) -> String,
    val copyLog: String,
    val clearLog: String,
    val logCopiedSnackbar: String,
    val emptyLogPlaceholder: String
)

private fun stringsFor(lang: AppLanguage): UiStrings = when (lang) {
    AppLanguage.EN -> UiStrings(
        appTitle = "OTG-Print",
        printerCardTitle = "Printer",
        usbModeLabel = "USB OTG",
        bridgeModeLabel = "LAN Bridge",
        scanUsb = "Scan USB",
        otgReady = "OTG Ready",
        otgUnavailable = "Check OTG",
        noPrinterConnected = "No USB printer detected",
        noPrinterHint = "Connect an OTG cable + powered printer, then tap Scan USB.",
        printerClassBadge = "Class 7",
        hostBasedBadge = "CAPT / UFR-II",
        permissionOk = "Ready",
        permissionNeeded = "Permission Needed",
        grantPermission = "Grant USB Permission",
        noBulkOut = "No Bulk-Out EP",
        canonNoticeTitle = "Host-based Canon CAPT / UFR II LT printer detected",
        canonNoticeBody = "Raw PDF or ESC/POS bytes sent over USB EP 0x01 will not render pages on Canon LBP6030/6030B/6018L without a host CAPT/UFR-II driver. Use LAN Bridge (PC or Raspberry Pi running CUPS + Canon driver) to print.",
        switchToBridgeButton = "Use LAN Bridge",
        bridgeIppLabel = "IPP / CUPS",
        bridgeHttpLabel = "HTTP Bridge",
        bridgeUrlLabel = "Bridge / CUPS URL",
        bridgeUrlHintIpp = "http://192.168.1.10:631/printers/Canon_LBP6030",
        bridgeUrlHintHttp = "http://192.168.1.10:8080/print",
        bridgeHelperText = "Local LAN only (same Wi-Fi as your PC / Raspberry Pi CUPS bridge).",
        testBridgeButton = "Test Bridge",
        testingBridge = "Testing...",
        documentCardTitle = "Document",
        pickFileButton = "Pick PDF / JPG / PNG",
        noFileSelected = "No file selected (uses offline SAF, zero storage permissions).",
        clearFile = "Clear",
        renderingPreview = "Loading preview...",
        pageCounter = { current, total -> "Page $current / $total" },
        printCardTitle = "Print",
        printButton = "Print",
        printViaBridgeButton = "Print via LAN Bridge",
        printingProgress = "Sending...",
        printDocHint = { name -> "Ready to print: $name" },
        printTestFallbackHint = "No file selected — sends an ESC/POS test page over USB.",
        printBridgeTestFallbackHint = "No file selected — sends a plain-text test job to the LAN Bridge.",
        connectPrinterFirst = "Connect and authorize a USB printer first.",
        enterBridgeUrlFirst = "Enter a valid LAN CUPS/IPP or HTTP Bridge URL above.",
        canonPrintBlockedHint = "Raw USB blocked for host-based Canon printer. Switch to LAN Bridge to print, or enable diagnostic probe under Advanced.",
        advancedToggle = "Advanced / Raw ESC-POS",
        probeUsbButton = "Probe USB (1284 + Bulk-IN)",
        allowHostRawProbeLabel = "Allow raw USB diagnostic probe on host-based printer",
        sendEscPosTest = "Send ESC/POS Test Page",
        hexModeLabel = "Hex",
        textModeLabel = "Text",
        presetHello = "Hello",
        presetFeedCut = "Feed+Cut",
        rawHintHex = "1B 40 48 65 6C 6C 6F 0A 1B 64 03",
        rawHintText = "\\x1B@Hello OTG!\\n\\n\\n",
        sendRawBytes = "Send Raw Bytes",
        logsRowTitle = { count -> "Logs ($count)" },
        copyLog = "Copy",
        clearLog = "Clear",
        logCopiedSnackbar = "Diagnostics log copied to clipboard.",
        emptyLogPlaceholder = "No log entries yet."
    )

    AppLanguage.BN -> UiStrings(
        appTitle = "OTG-Print",
        printerCardTitle = "প্রিন্টার",
        usbModeLabel = "USB OTG",
        bridgeModeLabel = "LAN ব্রিজ",
        scanUsb = "USB স্ক্যান",
        otgReady = "OTG প্রস্তুত",
        otgUnavailable = "OTG দেখুন",
        noPrinterConnected = "কোনো USB প্রিন্টার পাওয়া যায়নি",
        noPrinterHint = "OTG ক্যাবল ও চালু থাকা প্রিন্টার লাগিয়ে 'USB স্ক্যান' চাপুন।",
        printerClassBadge = "ক্লাস ৭",
        hostBasedBadge = "CAPT / UFR-II",
        permissionOk = "প্রস্তুত",
        permissionNeeded = "অনুমতি প্রয়োজন",
        grantPermission = "USB অনুমতি দিন",
        noBulkOut = "Bulk-Out EP নেই",
        canonNoticeTitle = "হোস্ট-ভিত্তিক Canon CAPT / UFR II LT প্রিন্টার শনাক্ত হয়েছে",
        canonNoticeBody = "Canon LBP6030/6030B/6018L প্রিন্টারে USB দিয়ে সরাসরি raw PDF বা ESC/POS পাঠালে পেজ প্রিন্ট হয় না (হোস্ট ড্রাইভার লাগে)। প্রিন্ট করতে একই Wi-Fi তে থাকা PC/Raspberry Pi এর CUPS LAN ব্রিজ ব্যবহার করুন।",
        switchToBridgeButton = "LAN ব্রিজ ব্যবহার করুন",
        bridgeIppLabel = "IPP / CUPS",
        bridgeHttpLabel = "HTTP ব্রিজ",
        bridgeUrlLabel = "ব্রিজ / CUPS URL",
        bridgeUrlHintIpp = "http://192.168.1.10:631/printers/Canon_LBP6030",
        bridgeUrlHintHttp = "http://192.168.1.10:8080/print",
        bridgeHelperText = "শুধুমাত্র লোকাল LAN (PC বা Raspberry Pi CUPS ব্রিজের সাথে একই Wi-Fi)।",
        testBridgeButton = "ব্রিজ টেস্ট",
        testingBridge = "টেস্ট হচ্ছে...",
        documentCardTitle = "ডকুমেন্ট",
        pickFileButton = "PDF / JPG / PNG বাছুন",
        noFileSelected = "কোনো ফাইল বাছা হয়নি (অফলাইন SAF, স্টোরেজ পারমিশন লাগে না)।",
        clearFile = "মুছুন",
        renderingPreview = "প্রিভিউ লোড হচ্ছে...",
        pageCounter = { current, total -> "পৃষ্ঠা $current / $total" },
        printCardTitle = "প্রিন্ট",
        printButton = "প্রিন্ট করুন",
        printViaBridgeButton = "LAN ব্রিজে প্রিন্ট করুন",
        printingProgress = "পাঠানো হচ্ছে...",
        printDocHint = { name -> "প্রিন্টের জন্য প্রস্তুত: $name" },
        printTestFallbackHint = "ফাইল বাছা নেই — USB দিয়ে ESC/POS টেস্ট পেজ পাঠাবে।",
        printBridgeTestFallbackHint = "ফাইল বাছা নেই — LAN ব্রিজে টেক্সট টেস্ট পেজ পাঠাবে।",
        connectPrinterFirst = "প্রথমে অনুমতিসহ একটি USB প্রিন্টার সংযুক্ত করুন।",
        enterBridgeUrlFirst = "উপরে একটি সঠিক LAN CUPS/IPP বা HTTP ব্রিজ URL দিন।",
        canonPrintBlockedHint = "হোস্ট-ভিত্তিক Canon প্রিন্টারে raw USB বন্ধ রাখা হয়েছে। প্রিন্ট করতে LAN ব্রিজ বেছে নিন, অথবা Advanced থেকে ডায়াগনস্টিক প্রোব চালু করুন।",
        advancedToggle = "অ্যাডভান্সড / Raw ESC-POS",
        probeUsbButton = "USB প্রোব (1284 + Bulk-IN)",
        allowHostRawProbeLabel = "হোস্ট-ভিত্তিক প্রিন্টারে raw USB ডায়াগনস্টিক প্রোব অনুমতি দিন",
        sendEscPosTest = "ESC/POS টেস্ট পেজ পাঠান",
        hexModeLabel = "হেক্স",
        textModeLabel = "টেক্সট",
        presetHello = "Hello",
        presetFeedCut = "Feed+Cut",
        rawHintHex = "1B 40 48 65 6C 6C 6F 0A 1B 64 03",
        rawHintText = "\\x1B@Hello OTG!\\n\\n\\n",
        sendRawBytes = "Raw Bytes পাঠান",
        logsRowTitle = { count -> "লগ ($count)" },
        copyLog = "কপি",
        clearLog = "মুছুন",
        logCopiedSnackbar = "ডায়াগনস্টিক লগ কপি হয়েছে।",
        emptyLogPlaceholder = "এখনো কোনো লগ নেই।"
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

private const val BRIDGE_PREFS_NAME = "otg_print_bridge_prefs"
private const val KEY_BRIDGE_URL = "bridge_url"
private const val KEY_BRIDGE_PROTOCOL = "bridge_protocol"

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

    val bridgeClient = remember(usbManager) {
        NetworkPrintBridgeClient(onLog = { usbManager.appendLog(it) })
    }
    val bridgePrefs = remember(context) {
        context.getSharedPreferences(BRIDGE_PREFS_NAME, Context.MODE_PRIVATE)
    }

    val devices by usbManager.devices.collectAsState()
    val selectedDeviceName by usbManager.selectedDeviceName.collectAsState()
    val isUsbBusy by usbManager.isTransferring.collectAsState()
    val logs by usbManager.logs.collectAsState()

    val selectedDevice: UsbPrinterDeviceInfo? = remember(devices, selectedDeviceName) {
        devices.firstOrNull { it.deviceName == selectedDeviceName } ?: devices.firstOrNull()
    }

    var connectionMode by remember { mutableStateOf(ConnectionMode.USB_OTG) }
    var bridgeProtocol by remember {
        val saved = bridgePrefs.getString(KEY_BRIDGE_PROTOCOL, BridgeProtocol.IPP_CUPS.name)
        mutableStateOf(
            if (saved == BridgeProtocol.HTTP_BRIDGE.name) {
                BridgeProtocol.HTTP_BRIDGE
            } else {
                BridgeProtocol.IPP_CUPS
            }
        )
    }
    var bridgeUrl by remember {
        mutableStateOf(bridgePrefs.getString(KEY_BRIDGE_URL, "") ?: "")
    }
    var isBridgeBusy by remember { mutableStateOf(false) }
    var bridgeProbeResult by remember { mutableStateOf<BridgeProbeResult?>(null) }

    var pickedDoc by remember { mutableStateOf<PickedDocument?>(null) }
    var currentPageIndex by remember { mutableIntStateOf(0) }
    var pdfPageCount by remember { mutableIntStateOf(0) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isRenderingPreview by remember { mutableStateOf(false) }
    var previewError by remember { mutableStateOf<String?>(null) }

    var showAdvanced by remember { mutableStateOf(false) }
    var showLogs by remember { mutableStateOf(false) }
    var allowHostRawProbe by remember { mutableStateOf(false) }
    var isHexMode by remember { mutableStateOf(true) }
    var rawInputText by remember { mutableStateOf("1B 40 48 65 6C 6C 6F 20 4F 54 47 0A 1B 64 03") }
    var lastTransferResult by remember { mutableStateOf<TransferResult?>(null) }

    val isBusy = isUsbBusy || isBridgeBusy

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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_printer_logo),
                            contentDescription = null,
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = strings.appTitle,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    FilledTonalButton(
                        onClick = onToggleLanguage,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier
                            .padding(end = 10.dp)
                            .height(34.dp)
                    ) {
                        Text(
                            text = if (language == AppLanguage.EN) "BN" else "EN",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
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
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Card 1: Printer (USB OTG or LAN Bridge)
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
                            text = strings.printerCardTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = connectionMode == ConnectionMode.USB_OTG,
                                onClick = { connectionMode = ConnectionMode.USB_OTG },
                                label = {
                                    Text(strings.usbModeLabel, style = MaterialTheme.typography.labelMedium)
                                }
                            )
                            FilterChip(
                                selected = connectionMode == ConnectionMode.LAN_BRIDGE,
                                onClick = { connectionMode = ConnectionMode.LAN_BRIDGE },
                                label = {
                                    Text(strings.bridgeModeLabel, style = MaterialTheme.typography.labelMedium)
                                }
                            )
                        }
                    }

                    if (connectionMode == ConnectionMode.USB_OTG) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StatusPill(
                                text = if (usbManager.hasUsbHostFeature) {
                                    strings.otgReady
                                } else {
                                    strings.otgUnavailable
                                },
                                containerColor = if (usbManager.hasUsbHostFeature) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.errorContainer
                                },
                                contentColor = if (usbManager.hasUsbHostFeature) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                }
                            )

                            FilledTonalButton(
                                onClick = { usbManager.scanDevices(logDetails = true) },
                                enabled = !isBusy,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(strings.scanUsb, style = MaterialTheme.typography.labelLarge)
                            }
                        }

                        if (devices.isEmpty()) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = strings.noPrinterConnected,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = strings.noPrinterHint,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else {
                            devices.forEach { deviceInfo ->
                                val isSelected = selectedDevice?.deviceName == deviceInfo.deviceName
                                CompactUsbDeviceCard(
                                    deviceInfo = deviceInfo,
                                    isSelected = isSelected,
                                    strings = strings,
                                    onSelect = { usbManager.selectDevice(deviceInfo.deviceName) },
                                    onRequestPermission = { usbManager.requestPermission(deviceInfo.device) }
                                )
                            }

                            if (selectedDevice?.isCanonHostBased == true) {
                                Surface(
                                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.75f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Info,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                                tint = MaterialTheme.colorScheme.onTertiaryContainer
                                            )
                                            Text(
                                                text = strings.canonNoticeTitle,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer
                                            )
                                        }
                                        Text(
                                            text = strings.canonNoticeBody,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                        FilledTonalButton(
                                            onClick = { connectionMode = ConnectionMode.LAN_BRIDGE },
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                        ) {
                                            Text(strings.switchToBridgeButton)
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        // LAN / IPP / CUPS / HTTP Print-Bridge mode
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = bridgeProtocol == BridgeProtocol.IPP_CUPS,
                                onClick = {
                                    bridgeProtocol = BridgeProtocol.IPP_CUPS
                                    bridgePrefs.edit()
                                        .putString(KEY_BRIDGE_PROTOCOL, BridgeProtocol.IPP_CUPS.name)
                                        .apply()
                                },
                                label = { Text(strings.bridgeIppLabel) }
                            )
                            FilterChip(
                                selected = bridgeProtocol == BridgeProtocol.HTTP_BRIDGE,
                                onClick = {
                                    bridgeProtocol = BridgeProtocol.HTTP_BRIDGE
                                    bridgePrefs.edit()
                                        .putString(KEY_BRIDGE_PROTOCOL, BridgeProtocol.HTTP_BRIDGE.name)
                                        .apply()
                                },
                                label = { Text(strings.bridgeHttpLabel) }
                            )
                        }

                        OutlinedTextField(
                            value = bridgeUrl,
                            onValueChange = { updated ->
                                bridgeUrl = updated
                                bridgePrefs.edit().putString(KEY_BRIDGE_URL, updated.trim()).apply()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(strings.bridgeUrlLabel) },
                            placeholder = {
                                Text(
                                    text = if (bridgeProtocol == BridgeProtocol.IPP_CUPS) {
                                        strings.bridgeUrlHintIpp
                                    } else {
                                        strings.bridgeUrlHintHttp
                                    },
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp
                                )
                            },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace
                            )
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = strings.bridgeHelperText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            FilledTonalButton(
                                onClick = {
                                    scope.launch {
                                        isBridgeBusy = true
                                        val res = bridgeClient.testConnection(bridgeUrl, bridgeProtocol)
                                        bridgeProbeResult = res
                                        isBridgeBusy = false
                                        snackbarHostState.showSnackbar(res.message)
                                    }
                                },
                                enabled = !isBusy && bridgeUrl.isNotBlank(),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = if (isBridgeBusy) strings.testingBridge else strings.testBridgeButton,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }

                        bridgeProbeResult?.let { probe ->
                            Surface(
                                color = if (probe.reachable) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.errorContainer
                                },
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = probe.message,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (probe.reachable) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    },
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Card 2: Document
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
                            text = strings.documentCardTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        if (pickedDoc != null) {
                            TextButton(
                                onClick = {
                                    pickedDoc = null
                                    previewBitmap = null
                                    pdfPageCount = 0
                                    currentPageIndex = 0
                                    previewError = null
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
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

                    OutlinedButton(
                        onClick = {
                            safLauncher.launch(
                                arrayOf("application/pdf", "image/jpeg", "image/png")
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.pickFileButton)
                    }

                    val doc = pickedDoc
                    if (doc == null) {
                        Text(
                            text = strings.noFileSelected,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = doc.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = formatBytes(doc.sizeBytes),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 160.dp, max = 300.dp)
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
                                        CircularProgressIndicator(modifier = Modifier.size(26.dp))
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
                                    Image(
                                        bitmap = previewBitmap!!.asImageBitmap(),
                                        contentDescription = doc.displayName,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 284.dp)
                                    )
                                }
                            }
                        }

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
                    }
                }
            }

            // Card 3: Print (Primary button + collapsible Advanced / Raw ESC-POS)
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = strings.printCardTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )

                    val usbReady = selectedDevice?.hasPermission == true
                    val isHostBasedBlocked = connectionMode == ConnectionMode.USB_OTG &&
                        selectedDevice?.isCanonHostBased == true &&
                        !allowHostRawProbe
                    val canPrimaryPrint = when (connectionMode) {
                        ConnectionMode.USB_OTG -> !isBusy && usbReady && !isHostBasedBlocked
                        ConnectionMode.LAN_BRIDGE -> !isBusy && bridgeUrl.isNotBlank()
                    }
                    val activeDoc = pickedDoc

                    Button(
                        onClick = {
                            if (connectionMode == ConnectionMode.LAN_BRIDGE) {
                                scope.launch {
                                    isBridgeBusy = true
                                    val res = if (activeDoc != null) {
                                        val bytes = withContext(Dispatchers.IO) {
                                            runCatching {
                                                context.contentResolver.openInputStream(activeDoc.uri)
                                                    ?.use { it.readBytes() }
                                            }.getOrNull()
                                        }
                                        if (bytes == null || bytes.isEmpty()) {
                                            usbManager.appendLog("ERROR: Unable to read bytes from ${activeDoc.displayName}")
                                            TransferResult(
                                                false, 0, 0, 0, 0L,
                                                "Failed to read selected file.",
                                                TransferOutcome.BRIDGE_FAILED
                                            )
                                        } else {
                                            bridgeClient.submitJob(
                                                rawEndpoint = bridgeUrl,
                                                protocol = bridgeProtocol,
                                                documentBytes = bytes,
                                                documentName = activeDoc.displayName,
                                                mimeType = activeDoc.mimeType
                                            )
                                        }
                                    } else {
                                        val testBytes = bridgeClient.buildPlainTextTestJob()
                                        bridgeClient.submitJob(
                                            rawEndpoint = bridgeUrl,
                                            protocol = bridgeProtocol,
                                            documentBytes = testBytes,
                                            documentName = "OTG-Print-Test.txt",
                                            mimeType = "text/plain"
                                        )
                                    }
                                    isBridgeBusy = false
                                    lastTransferResult = res
                                    snackbarHostState.showSnackbar(res.message)
                                }
                            } else {
                                val target = selectedDevice
                                if (target == null || !target.hasPermission) {
                                    scope.launch {
                                        snackbarHostState.showSnackbar(strings.connectPrinterFirst)
                                    }
                                    return@Button
                                }
                                scope.launch {
                                    val res = if (activeDoc != null) {
                                        val bytes = withContext(Dispatchers.IO) {
                                            runCatching {
                                                context.contentResolver.openInputStream(activeDoc.uri)
                                                    ?.use { it.readBytes() }
                                            }.getOrNull()
                                        }
                                        if (bytes == null || bytes.isEmpty()) {
                                            usbManager.appendLog("ERROR: Unable to read bytes from ${activeDoc.displayName}")
                                            TransferResult(
                                                false, 0, 0, 0, 0L,
                                                "Failed to read selected file.",
                                                TransferOutcome.USB_TRANSFER_FAILED
                                            )
                                        } else {
                                            usbManager.sendBulkOut(
                                                deviceInfo = target,
                                                payload = bytes,
                                                label = "File:${activeDoc.displayName}",
                                                allowHostBasedRawProbe = allowHostRawProbe
                                            )
                                        }
                                    } else {
                                        val testPayload = usbManager.buildEscPosTestPage(target)
                                        usbManager.sendBulkOut(
                                            deviceInfo = target,
                                            payload = testPayload,
                                            label = "ESC/POS Test Page",
                                            allowHostBasedRawProbe = allowHostRawProbe
                                        )
                                    }
                                    lastTransferResult = res
                                    snackbarHostState.showSnackbar(res.message)
                                }
                            }
                        },
                        enabled = canPrimaryPrint,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(strings.printingProgress)
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (connectionMode == ConnectionMode.LAN_BRIDGE) {
                                    strings.printViaBridgeButton
                                } else {
                                    strings.printButton
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Text(
                        text = when {
                            connectionMode == ConnectionMode.LAN_BRIDGE && bridgeUrl.isBlank() ->
                                strings.enterBridgeUrlFirst
                            connectionMode == ConnectionMode.LAN_BRIDGE && activeDoc != null ->
                                strings.printDocHint(activeDoc.displayName)
                            connectionMode == ConnectionMode.LAN_BRIDGE ->
                                strings.printBridgeTestFallbackHint
                            !usbReady -> strings.connectPrinterFirst
                            isHostBasedBlocked -> strings.canonPrintBlockedHint
                            activeDoc != null -> strings.printDocHint(activeDoc.displayName)
                            else -> strings.printTestFallbackHint
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )

                    lastTransferResult?.let { result ->
                        val (bgColor, fgColor, icon) = when (result.outcome) {
                            TransferOutcome.BRIDGE_JOB_ACCEPTED -> Triple(
                                MaterialTheme.colorScheme.secondaryContainer,
                                MaterialTheme.colorScheme.onSecondaryContainer,
                                Icons.Default.CheckCircle
                            )
                            TransferOutcome.USB_BYTES_DELIVERED_ONLY -> Triple(
                                MaterialTheme.colorScheme.tertiaryContainer,
                                MaterialTheme.colorScheme.onTertiaryContainer,
                                Icons.Default.Info
                            )
                            TransferOutcome.USB_TRANSFER_BLOCKED_HOST_BASED,
                            TransferOutcome.USB_TRANSFER_FAILED,
                            TransferOutcome.BRIDGE_FAILED -> Triple(
                                MaterialTheme.colorScheme.errorContainer,
                                MaterialTheme.colorScheme.onErrorContainer,
                                Icons.Default.Warning
                            )
                        }
                        Surface(
                            color = bgColor,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = fgColor
                                )
                                Text(
                                    text = result.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = fgColor
                                )
                            }
                        }
                    }

                    HorizontalDivider()

                    // Collapsible Advanced / Raw ESC-POS & USB Diagnostics section
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showAdvanced = !showAdvanced }
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = strings.advancedToggle,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Icon(
                            imageVector = if (showAdvanced) {
                                Icons.Default.KeyboardArrowUp
                            } else {
                                Icons.Default.KeyboardArrowDown
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    AnimatedVisibility(visible = showAdvanced) {
                        Column(
                            modifier = Modifier.padding(top = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // Read-only USB diagnostic probe (IEEE 1284 + Port Status + Bulk-IN EP 0x82)
                            OutlinedButton(
                                onClick = {
                                    val target = selectedDevice
                                    if (target == null || !target.hasPermission) {
                                        scope.launch {
                                            snackbarHostState.showSnackbar(strings.connectPrinterFirst)
                                        }
                                        return@OutlinedButton
                                    }
                                    scope.launch {
                                        val probe = usbManager.probePrinterDiagnostics(target)
                                        snackbarHostState.showSnackbar(probe.message)
                                    }
                                },
                                enabled = !isBusy && usbReady,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(strings.probeUsbButton)
                            }

                            if (selectedDevice?.isCanonHostBased == true) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = strings.allowHostRawProbeLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 8.dp)
                                    )
                                    Switch(
                                        checked = allowHostRawProbe,
                                        onCheckedChange = { enabled ->
                                            allowHostRawProbe = enabled
                                            usbManager.appendLog(
                                                "Manual raw USB diagnostic probe for host-based printer: ${if (enabled) "ENABLED" else "DISABLED"}"
                                            )
                                        }
                                    )
                                }
                            }

                            val rawUsbAllowed = !isBusy && usbReady &&
                                (selectedDevice?.isCanonHostBased != true || allowHostRawProbe)

                            FilledTonalButton(
                                onClick = {
                                    val target = selectedDevice ?: return@FilledTonalButton
                                    scope.launch {
                                        val payload = usbManager.buildEscPosTestPage(target)
                                        val res = usbManager.sendBulkOut(
                                            deviceInfo = target,
                                            payload = payload,
                                            label = "ESC/POS Test Page",
                                            allowHostBasedRawProbe = allowHostRawProbe
                                        )
                                        lastTransferResult = res
                                        snackbarHostState.showSnackbar(res.message)
                                    }
                                },
                                enabled = rawUsbAllowed,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(strings.sendEscPosTest)
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                FilterChip(
                                    selected = isHexMode,
                                    onClick = {
                                        if (!isHexMode) {
                                            isHexMode = true
                                            rawInputText = "1B 40 48 65 6C 6C 6F 20 4F 54 47 0A 1B 64 03"
                                        }
                                    },
                                    label = { Text(strings.hexModeLabel) }
                                )
                                FilterChip(
                                    selected = !isHexMode,
                                    onClick = {
                                        if (isHexMode) {
                                            isHexMode = false
                                            rawInputText = "\\x1B@Hello from OTG-Print!\\n\\n\\n"
                                        }
                                    },
                                    label = { Text(strings.textModeLabel) }
                                )
                                OutlinedButton(
                                    onClick = {
                                        isHexMode = true
                                        rawInputText = "1B 40 48 65 6C 6C 6F 0A 1B 64 03"
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text(strings.presetHello, style = MaterialTheme.typography.labelSmall)
                                }
                                OutlinedButton(
                                    onClick = {
                                        isHexMode = true
                                        rawInputText = "1B 64 04 1D 56 42 00"
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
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
                                        text = if (isHexMode) strings.rawHintHex else strings.rawHintText,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp
                                    )
                                },
                                textStyle = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace
                                ),
                                minLines = 2,
                                maxLines = 3
                            )

                            OutlinedButton(
                                onClick = {
                                    val target = selectedDevice ?: return@OutlinedButton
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
                                                label = if (isHexMode) "Raw Hex" else "Raw Text",
                                                allowHostBasedRawProbe = allowHostRawProbe
                                            )
                                            lastTransferResult = res
                                            snackbarHostState.showSnackbar(res.message)
                                        }
                                    }
                                },
                                enabled = rawUsbAllowed,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(strings.sendRawBytes)
                            }
                        }
                    }
                }
            }

            // Diagnostics Log: collapsed by default to compact Logs (N) row with Copy / Clear
            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showLogs = !showLogs }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (showLogs) {
                                    Icons.Default.KeyboardArrowUp
                                } else {
                                    Icons.Default.KeyboardArrowDown
                                },
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = strings.logsRowTitle(logs.size),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            TextButton(
                                onClick = {
                                    val report = usbManager.buildDiagnosticsReport()
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                                        as ClipboardManager
                                    clipboard.setPrimaryClip(
                                        ClipData.newPlainText("OTG-Print Diagnostics", report)
                                    )
                                    scope.launch {
                                        snackbarHostState.showSnackbar(strings.logCopiedSnackbar)
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Share,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(strings.copyLog, style = MaterialTheme.typography.labelMedium)
                            }

                            IconButton(
                                onClick = { usbManager.clearLogs() },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = strings.clearLog,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    AnimatedVisibility(visible = showLogs) {
                        Surface(
                            color = Color(0xFF101418),
                            shape = RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            SelectionContainer {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 120.dp, max = 260.dp)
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
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompactUsbDeviceCard(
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
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = deviceInfo.displayTitle,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (deviceInfo.isPrinterClass) {
                    StatusPill(
                        text = strings.printerClassBadge,
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
                if (deviceInfo.isCanonHostBased) {
                    StatusPill(
                        text = strings.hostBasedBadge,
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
                StatusPill(
                    text = if (deviceInfo.hasPermission) {
                        strings.permissionOk
                    } else {
                        strings.permissionNeeded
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

            val outSummary = deviceInfo.preferredBulkOut?.let { target ->
                "OUT ${target.endpoint.addressHex}"
            } ?: strings.noBulkOut
            val inSummary = deviceInfo.preferredBulkIn?.let { target ->
                " • IN ${target.endpoint.addressHex}"
            } ?: ""

            Text(
                text = "${deviceInfo.vidHex}:${deviceInfo.pidHex} • ${deviceInfo.deviceName}\n" +
                    "IFs: ${deviceInfo.interfaces.size} • $outSummary$inSummary",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            deviceInfo.ieee1284DeviceId?.let { id ->
                Text(
                    text = "1284: $id",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!deviceInfo.hasPermission) {
                FilledTonalButton(
                    onClick = onRequestPermission,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = 6.dp)
                ) {
                    Text(strings.grantPermission)
                }
            }
        }
    }
}

@Composable
private fun StatusPill(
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
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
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
    if (bytes < 0) return "unknown"
    return when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    }
}
