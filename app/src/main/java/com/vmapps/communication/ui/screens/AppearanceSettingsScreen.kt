package com.vmapps.communication.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vmapps.communication.R
import com.vmapps.communication.data.PreferencesManager
import com.vmapps.communication.ui.components.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppearanceSettingsScreen(
    prefs: PreferencesManager,
    onBack: () -> Unit
) {
    val isDark by prefs.darkModeFlow.collectAsState(initial = false)
    val isAmoled by prefs.amoledBlackFlow.collectAsState(initial = false)
    val accentTheme by prefs.accentThemeFlow.collectAsState(initial = "teal")
    val scope = rememberCoroutineScope()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.appearance), fontWeight = FontWeight.Bold) },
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
                    icon = Icons.Default.DarkMode,
                    title = stringResource(R.string.dark_mode),
                    subtitle = stringResource(R.string.dark_mode_sub),
                    checked = isDark,
                    onCheckedChange = { scope.launch { prefs.setDarkMode(it) } }
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                )
                TonalSwitchRow(
                    icon = Icons.Default.Contrast,
                    title = stringResource(R.string.amoled_black),
                    subtitle = stringResource(R.string.amoled_black_sub),
                    checked = isAmoled,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            prefs.setAmoledBlack(enabled)
                            if (enabled && !isDark) prefs.setDarkMode(true)
                        }
                    }
                )
            }

            SettingsGroupCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TonalIconBadge(icon = Icons.Default.Palette, sizeDp = 32)
                        Text(
                            text = stringResource(R.string.accent_color),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    ThemeSwatchGrid(
                        selectedTheme = accentTheme,
                        isDark = isDark,
                        onSelect = { id -> scope.launch { prefs.setAccentTheme(id) } }
                    )
                    Text(
                        text = stringResource(R.string.live_preview),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    ThemeLivePreview(
                        accentTheme = accentTheme,
                        amoledBlack = isAmoled
                    )
                }
            }
        }
    }
}
