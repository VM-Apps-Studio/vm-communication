package com.vmapps.communication.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vmapps.communication.R
import com.vmapps.communication.data.PreferencesManager
import com.vmapps.communication.ui.components.SettingsGroupCard
import com.vmapps.communication.ui.components.TonalSwitchRow
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacySettingsScreen(
    prefs: PreferencesManager,
    onBack: () -> Unit
) {
    val hideLastSeen by prefs.hideLastSeenFlow.collectAsState(initial = false)
    val hideReadReceipts by prefs.hideReadReceiptsFlow.collectAsState(initial = false)
    val scope = rememberCoroutineScope()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.privacy), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            SettingsGroupCard {
                TonalSwitchRow(
                    icon = Icons.Default.VisibilityOff,
                    title = stringResource(R.string.hide_last_seen),
                    subtitle = stringResource(R.string.hide_last_seen_sub),
                    checked = hideLastSeen,
                    onCheckedChange = { scope.launch { prefs.setHideLastSeen(it) } }
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                )
                TonalSwitchRow(
                    icon = Icons.Default.DoneAll,
                    title = stringResource(R.string.hide_read_receipts),
                    subtitle = stringResource(R.string.hide_read_receipts_sub),
                    checked = hideReadReceipts,
                    onCheckedChange = { scope.launch { prefs.setHideReadReceipts(it) } }
                )
            }
        }
    }
}
