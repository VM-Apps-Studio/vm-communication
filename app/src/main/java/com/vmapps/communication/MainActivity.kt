package com.vmapps.communication

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.vmapps.communication.call.HandledCallsStore
import com.vmapps.communication.data.PreferencesManager
import com.vmapps.communication.service.CallActionReceiver
import com.google.firebase.auth.FirebaseAuth
import com.vmapps.communication.service.IncomingCallListenerService
import com.vmapps.communication.ui.navigation.AppNavHost
import com.vmapps.communication.ui.theme.VMCommunicationTheme
import com.vmapps.communication.update.AppUpdater
import java.util.Locale

data class PendingAnswerCall(
    val callId: String,
    val chatId: String,
    val isVideo: Boolean,
    val callerName: String
)

class MainActivity : ComponentActivity() {
    private val pendingAnswerState = mutableStateOf<PendingAnswerCall?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        HandledCallsStore.init(this)
        wakeOverLockScreenIfNeeded()
        handleIncomingCallIntent(intent)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }

        val prefs = PreferencesManager(this)
        setContent {
            val isDark by prefs.darkModeFlow.collectAsState(initial = false)
            val isAmoled by prefs.amoledBlackFlow.collectAsState(initial = false)
            val accentTheme by prefs.accentThemeFlow.collectAsState(initial = "teal")
            val lang by prefs.languageFlow.collectAsState(initial = "en")
            val pendingAnswer by pendingAnswerState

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
                    AppNavHost(
                        prefs = prefs,
                        activity = this@MainActivity,
                        pendingAnswerCall = pendingAnswer,
                        onPendingAnswerConsumed = { pendingAnswerState.value = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        wakeOverLockScreenIfNeeded()
        handleIncomingCallIntent(intent)
    }

    private fun handleIncomingCallIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.action == CallActionReceiver.ACTION_ANSWER_CALL) {
            val callId = intent.getStringExtra(CallActionReceiver.EXTRA_CALL_ID).orEmpty()
            val chatId = intent.getStringExtra(CallActionReceiver.EXTRA_CHAT_ID).orEmpty()
            val isVideo = intent.getBooleanExtra(CallActionReceiver.EXTRA_IS_VIDEO, false)
            val callerName = intent.getStringExtra(CallActionReceiver.EXTRA_CALLER_NAME).orEmpty()
            if (callId.isNotBlank() && !HandledCallsStore.isHandled(callId)) {
                pendingAnswerState.value = PendingAnswerCall(callId, chatId, isVideo, callerName)
            }
            intent.action = null
        }
    }

    private fun wakeOverLockScreenIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
    }

    override fun onResume() {
        super.onResume()
        IncomingCallListenerService.isAppInForeground = true
        IncomingCallListenerService.stopRingtoneOnly()
        IncomingCallListenerService.stop(this)
        AppUpdater.resumePendingInstallIfAllowed(this)
    }

    override fun onPause() {
        IncomingCallListenerService.isAppInForeground = false
        if (!isChangingConfigurations && FirebaseAuth.getInstance().currentUser != null) {
            IncomingCallListenerService.start(this)
        }
        super.onPause()
    }
}
