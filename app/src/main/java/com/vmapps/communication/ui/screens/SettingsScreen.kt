package com.vmapps.communication.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.vmapps.communication.R
import com.vmapps.communication.auth.AuthRepository
import com.vmapps.communication.data.PreferencesManager
import kotlinx.coroutines.launch
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.vmapps.communication.BuildConfig
import com.vmapps.communication.update.AppUpdater
import com.vmapps.communication.update.ReleaseInfo

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    prefs: PreferencesManager,
    authRepo: AuthRepository,
    onBack: () -> Unit,
    onSignedOut: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var availableRelease by remember { mutableStateOf<ReleaseInfo?>(null) }

    fun triggerUpdateCheck() {
        if (isCheckingUpdate) return
        isCheckingUpdate = true
        scope.launch {
            val res = AppUpdater.fetchLatestRelease()
            isCheckingUpdate = false
            res.onSuccess { info ->
                if (info.tagName.isNotBlank() && AppUpdater.isNewer(BuildConfig.VERSION_NAME, info.tagName)) {
                    availableRelease = info
                } else {
                    Toast.makeText(context, "App is already up to date (${BuildConfig.VERSION_NAME})", Toast.LENGTH_SHORT).show()
                }
            }.onFailure {
                Toast.makeText(context, "Update check failed", Toast.LENGTH_SHORT).show()
            }
        }
    }

    availableRelease?.let { info ->
        AlertDialog(
            onDismissRequest = { availableRelease = null },
            title = { Text("Update Available: ${info.tagName}") },
            text = {
                Column {
                    Text("Current: ${BuildConfig.VERSION_NAME}")
                    if (info.notes.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(info.notes.take(400))
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val url = info.apkUrl
                    if (url != null) {
                        AppUpdater.startDownload(context, url, info.tagName)
                        Toast.makeText(context, "Downloading ${info.tagName}...", Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(context, "No APK attached in release", Toast.LENGTH_SHORT).show()
                    }
                    availableRelease = null
                }) { Text("Update Now") }
            },
            dismissButton = {
                TextButton(onClick = { availableRelease = null }) { Text("Later") }
            }
        )
    }

    val isDark by prefs.darkModeFlow.collectAsState(initial = false)
    val lang by prefs.languageFlow.collectAsState(initial = "hi")
    val hideLastSeen by prefs.hideLastSeenFlow.collectAsState(initial = false)
    val hideReadReceipts by prefs.hideReadReceiptsFlow.collectAsState(initial = false)
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.dark_mode))
                Switch(
                    checked = isDark,
                    onCheckedChange = { scope.launch { prefs.setDarkMode(it) } }
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.language), style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = lang == "hi",
                        onClick = { scope.launch { prefs.setLanguage("hi") } },
                        label = { Text(stringResource(R.string.hindi)) }
                    )
                    FilterChip(
                        selected = lang == "en",
                        onClick = { scope.launch { prefs.setLanguage("en") } },
                        label = { Text(stringResource(R.string.english)) }
                    )
                }
            }

            HorizontalDivider()
            Text(stringResource(R.string.privacy), style = MaterialTheme.typography.titleSmall)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.hide_last_seen))
                Switch(
                    checked = hideLastSeen,
                    onCheckedChange = { scope.launch { prefs.setHideLastSeen(it) } }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.hide_read_receipts))
                Switch(
                    checked = hideReadReceipts,
                    onCheckedChange = { scope.launch { prefs.setHideReadReceipts(it) } }
                )
            }

            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.version_label), style = MaterialTheme.typography.bodySmall)

            OutlinedButton(
                onClick = {
                    authRepo.signOut()
                    onSignedOut()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(stringResource(R.string.sign_out))
            }
        }
    }
}
