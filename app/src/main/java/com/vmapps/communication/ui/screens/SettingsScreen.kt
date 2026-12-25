package com.vmapps.communication.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vmapps.communication.BuildConfig
import com.vmapps.communication.R
import com.vmapps.communication.auth.AuthRepository
import com.vmapps.communication.data.PreferencesManager
import com.vmapps.communication.ui.components.*
import com.vmapps.communication.update.AppUpdater
import com.vmapps.communication.update.ReleaseInfo
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    prefs: PreferencesManager,
    authRepo: AuthRepository,
    onOpenTab: (String) -> Unit,
    onEditProfile: () -> Unit,
    onSignedOut: () -> Unit
) {
    val isDark by prefs.darkModeFlow.collectAsState(initial = false)
    val isAmoled by prefs.amoledBlackFlow.collectAsState(initial = false)
    val accentTheme by prefs.accentThemeFlow.collectAsState(initial = "teal")
    val lang by prefs.languageFlow.collectAsState(initial = "hi")
    val hideLastSeen by prefs.hideLastSeenFlow.collectAsState(initial = false)
    val hideReadReceipts by prefs.hideReadReceiptsFlow.collectAsState(initial = false)
    val scope = rememberCoroutineScope()

    var checkingUpdate by remember { mutableStateOf(false) }
    var updateStatusText by remember { mutableStateOf<String?>(null) }
    var availableRelease by remember { mutableStateOf<ReleaseInfo?>(null) }

    val checkingLabel = stringResource(R.string.checking_update)
    val upToDateLabel = stringResource(R.string.up_to_date)
    val updateFailedLabel = stringResource(R.string.update_failed)
    val currentUser = authRepo.currentUser
    var profileName by remember { mutableStateOf(currentUser?.displayName.orEmpty()) }
    var profileHandle by remember { mutableStateOf("") }
    var showSignOutConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        authRepo.fetchMyProfile().onSuccess { p ->
            if (p != null) {
                if (p.name.isNotBlank()) profileName = p.name
                profileHandle = p.handle
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.settings),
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
            VmBottomBar(currentRoute = "settings", onNavigate = onOpenTab)
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Profile Header Card
            SettingsGroupCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Person,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = profileName.ifBlank { currentUser?.email ?: "" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (profileHandle.isNotBlank()) {
                            Text(
                                text = "@$profileHandle",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (!currentUser?.email.isNullOrBlank()) {
                            Text(
                                text = currentUser?.email.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(onClick = onEditProfile) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = stringResource(R.string.edit_profile),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Appearance Section (Dark Mode + AMOLED + 6+1 Dynamic Theme + Live Preview)
            Column {
                SettingsSectionHeader(stringResource(R.string.appearance))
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
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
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
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )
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

            // Language Section (Soft Borderless SegmentedControl - zero purple!)
            Column {
                SettingsSectionHeader(stringResource(R.string.language))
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
                            TonalIconBadge(icon = Icons.Default.Translate, sizeDp = 32)
                            Text(
                                text = stringResource(R.string.language),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        SegmentedControl(
                            items = listOf(
                                "hi" to stringResource(R.string.hindi),
                                "en" to stringResource(R.string.english)
                            ),
                            selectedItem = lang,
                            onItemSelected = { selected -> scope.launch { prefs.setLanguage(selected) } }
                        )
                    }
                }
            }

            // Privacy Section
            Column {
                SettingsSectionHeader(stringResource(R.string.privacy))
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
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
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

            // Real App & Auto-Updates Section
            Column {
                SettingsSectionHeader(stringResource(R.string.about_updates))
                SettingsGroupCard {
                    SettingsActionRow(
                        icon = Icons.Default.SystemUpdate,
                        title = stringResource(R.string.check_update),
                        subtitle = updateStatusText
                            ?: stringResource(R.string.version_label, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                        onClick = {
                            if (!checkingUpdate) {
                                checkingUpdate = true
                                updateStatusText = checkingLabel
                                scope.launch {
                                    AppUpdater.fetchLatestRelease()
                                        .onSuccess { release ->
                                            val newer = AppUpdater.isNewer(
                                                BuildConfig.VERSION_NAME,
                                                BuildConfig.VERSION_CODE,
                                                release.versionName,
                                                release.versionCode
                                            )
                                            if (newer && !release.apkUrl.isNullOrBlank()) {
                                                updateStatusText = "v${release.versionName}"
                                                availableRelease = release
                                            } else {
                                                updateStatusText = upToDateLabel
                                            }
                                        }
                                        .onFailure {
                                            updateStatusText = updateFailedLabel
                                        }
                                    checkingUpdate = false
                                }
                            }
                        },
                        trailing = {
                            if (checkingUpdate) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(
                                        text = "v${BuildConfig.VERSION_NAME}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    )
                }
            }

            // Account Sign Out (Quiet tonal destructive row with confirmation dialog)
            SettingsGroupCard {
                SettingsActionRow(
                    icon = Icons.AutoMirrored.Filled.Logout,
                    title = stringResource(R.string.sign_out),
                    iconTint = MaterialTheme.colorScheme.error,
                    iconContainer = MaterialTheme.colorScheme.errorContainer,
                    onClick = { showSignOutConfirm = true }
                )
            }

            Spacer(Modifier.height(4.dp))
        }
    }

    if (showSignOutConfirm) {
        AlertDialog(
            onDismissRequest = { showSignOutConfirm = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
            title = { Text(stringResource(R.string.sign_out_confirm_title), style = MaterialTheme.typography.titleMedium) },
            text = {
                Text(
                    text = stringResource(R.string.sign_out_confirm_msg),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            dismissButton = {
                TextButton(onClick = { showSignOutConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSignOutConfirm = false
                        authRepo.signOut()
                        onSignedOut()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(stringResource(R.string.sign_out))
                }
            }
        )
    }

    if (availableRelease != null) {
        UpdateDialog(
            release = availableRelease!!,
            onDismiss = { availableRelease = null }
        )
    }
}
