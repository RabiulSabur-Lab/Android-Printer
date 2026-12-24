package com.universalprint.otg

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.universalprint.otg.ui.AppLanguage
import com.universalprint.otg.ui.MainScreen
import com.universalprint.otg.usb.UsbOtgPrinterManager

class MainActivity : ComponentActivity() {

    private lateinit var usbPrinterManager: UsbOtgPrinterManager
    private var currentLanguage by mutableStateOf(AppLanguage.EN)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        currentLanguage = loadSavedLanguage()
        usbPrinterManager = UsbOtgPrinterManager(this)
        usbPrinterManager.registerReceivers()
        usbPrinterManager.scanDevices(logDetails = true)
        usbPrinterManager.handleAttachedIntent(intent)

        setContent {
            UniversalPrintTheme {
                MainScreen(
                    usbManager = usbPrinterManager,
                    language = currentLanguage,
                    onToggleLanguage = { toggleLanguage() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        usbPrinterManager.handleAttachedIntent(intent)
    }

    override fun onDestroy() {
        if (::usbPrinterManager.isInitialized) {
            usbPrinterManager.unregisterReceivers()
        }
        super.onDestroy()
    }

    private fun loadSavedLanguage(): AppLanguage {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return when (prefs.getString(KEY_LANGUAGE, AppLanguage.EN.name)) {
            AppLanguage.BN.name -> AppLanguage.BN
            else -> AppLanguage.EN
        }
    }

    private fun toggleLanguage() {
        val next = if (currentLanguage == AppLanguage.EN) AppLanguage.BN else AppLanguage.EN
        currentLanguage = next
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LANGUAGE, next.name)
            .apply()
        usbPrinterManager.appendLog("UI language switched to ${next.name}")
    }

    companion object {
        private const val PREFS_NAME = "universal_print_prefs"
        private const val KEY_LANGUAGE = "ui_language"
    }
}

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF0F5C4D),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFA7F2DE),
    onPrimaryContainer = Color(0xFF00201A),
    secondary = Color(0xFF4A635D),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCDE8E0),
    onSecondaryContainer = Color(0xFF06201B),
    tertiary = Color(0xFF436278),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFC8E6FF),
    onTertiaryContainer = Color(0xFF001E2E)
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF8CD5C2),
    onPrimary = Color(0xFF00382E),
    primaryContainer = Color(0xFF005143),
    onPrimaryContainer = Color(0xFFA7F2DE),
    secondary = Color(0xFFB1CCC4),
    onSecondary = Color(0xFF1C352F),
    secondaryContainer = Color(0xFF334B45),
    onSecondaryContainer = Color(0xFFCDE8E0),
    tertiary = Color(0xFFABCBE3),
    onTertiary = Color(0xFF113348),
    tertiaryContainer = Color(0xFF2B4A5F),
    onTertiaryContainer = Color(0xFFC8E6FF)
)

@Composable
private fun UniversalPrintTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
