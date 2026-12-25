package com.vmapps.communication

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import com.vmapps.communication.data.PreferencesManager
import com.vmapps.communication.ui.navigation.AppNavHost
import com.vmapps.communication.ui.theme.VMCommunicationTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = PreferencesManager(this)
        setContent {
            val isDark by prefs.darkModeFlow.collectAsState(initial = false)
            VMCommunicationTheme(darkTheme = isDark) {
                AppNavHost(prefs = prefs)
            }
        }
    }
}
