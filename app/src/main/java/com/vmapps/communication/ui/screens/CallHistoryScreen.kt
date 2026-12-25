package com.vmapps.communication.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vmapps.communication.R
import com.vmapps.communication.ui.components.EmptyStateCard
import com.vmapps.communication.ui.components.SegmentedControl
import com.vmapps.communication.ui.components.VmBottomBar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallHistoryScreen(
    onOpenTab: (String) -> Unit
) {
    var filter by remember { mutableStateOf("all") }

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
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                SegmentedControl(
                    items = listOf(
                        "all" to stringResource(R.string.filter_all),
                        "missed" to stringResource(R.string.filter_missed)
                    ),
                    selectedItem = filter,
                    onItemSelected = { filter = it },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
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
                    subtitle = stringResource(R.string.calling_coming_soon)
                )
            }
        }
    }
}
