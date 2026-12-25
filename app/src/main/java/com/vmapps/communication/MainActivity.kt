package com.vmapps.communication

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.vmapps.communication.data.PreferencesManager
import com.vmapps.communication.ui.navigation.AppNavHost
import com.vmapps.communication.ui.theme.VMCommunicationTheme
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = PreferencesManager(this)
        setContent {
            val isDark by prefs.darkModeFlow.collectAsState(initial = false)
            val lang by prefs.languageFlow.collectAsState(initial = "hi")

            val baseContext = LocalContext.current
            val localizedContext = remember(lang) {
                val locale = Locale(lang)
                Locale.setDefault(locale)
                val config = Configuration(baseContext.resources.configuration)
                config.setLocale(locale)
                baseContext.createConfigurationContext(config)
            }

            CompositionLocalProvider(LocalContext provides localizedContext) {
                VMCommunicationTheme(darkTheme = isDark) {
                    AppNavHost(prefs = prefs)
                }
            }
        }
    }
}
