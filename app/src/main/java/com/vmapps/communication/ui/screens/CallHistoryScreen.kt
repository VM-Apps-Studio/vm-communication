package com.vmapps.communication.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vmapps.communication.R
import com.vmapps.communication.ui.components.EmptyStateCard
import com.vmapps.communication.ui.components.VmBottomBar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallHistoryScreen(
    onOpenTab: (String) -> Unit,
    onStartAudioCall: (String) -> Unit
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.calls),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        bottomBar = {
            VmBottomBar(currentRoute = "calls", onNavigate = onOpenTab)
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { onStartAudioCall("VM Demo Room") },
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(Icons.Default.Call, contentDescription = stringResource(R.string.audio_call))
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                EmptyStateCard(
                    icon = Icons.Default.Call,
                    title = stringResource(R.string.no_calls_title),
                    subtitle = stringResource(R.string.no_calls_yet),
                    actionLabel = stringResource(R.string.start_demo_call),
                    actionIcon = Icons.Default.Call,
                    onAction = { onStartAudioCall("VM Demo Room") }
                )
            }
        }
    }
}
