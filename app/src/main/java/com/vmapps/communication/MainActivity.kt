package com.vmapps.communication

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.vmapps.communication.data.PreferencesManager
import com.vmapps.communication.ui.navigation.AppNavHost
import com.vmapps.communication.ui.theme.VMCommunicationTheme
import com.vmapps.communication.update.AppUpdater
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val prefs = PreferencesManager(this)
        setContent {
            val isDark by prefs.darkModeFlow.collectAsState(initial = false)
            val isAmoled by prefs.amoledBlackFlow.collectAsState(initial = false)
            val accentTheme by prefs.accentThemeFlow.collectAsState(initial = "teal")
            val lang by prefs.languageFlow.collectAsState(initial = "en")

            val baseContext = LocalContext.current
            val localizedContext = remember(lang) {
                val locale = Locale(lang)
                Locale.setDefault(locale)
                val config = Configuration(baseContext.resources.configuration)
                config.setLocale(locale)
                baseContext.createConfigurationContext(config)
            }

            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalActivityResultRegistryOwner provides this@MainActivity,
                LocalOnBackPressedDispatcherOwner provides this@MainActivity
            ) {
                VMCommunicationTheme(
                    darkTheme = isDark,
                    amoledBlack = isAmoled,
                    accentTheme = accentTheme
                ) {
                    AppNavHost(prefs = prefs, activity = this@MainActivity)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        AppUpdater.resumePendingInstallIfAllowed(this)
    }
}
