package com.vmapps.communication.ui.screens

import android.widget.Toast
import android.content.Context
import android.app.KeyguardManager
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vmapps.communication.BuildConfig
import com.vmapps.communication.R
import com.vmapps.communication.auth.AuthRepository
import com.vmapps.communication.data.PreferencesManager
import com.vmapps.communication.data.ProfileImageUtils
import com.vmapps.communication.ui.components.*
import com.vmapps.communication.update.AppUpdater
import com.vmapps.communication.update.ReleaseInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class UpdateStatusState { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, FAILED }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    prefs: PreferencesManager,
    authRepo: AuthRepository,
    onOpenTab: (String) -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenGuide: () -> Unit,
    onEditProfile: () -> Unit,
    onSignedOut: () -> Unit,
    isAdmin: Boolean = false,
    onOpenAdminPanel: () -> Unit = {}
) {
    val context = LocalContext.current
    val isDark by prefs.darkModeFlow.collectAsState(initial = false)
    val lang by prefs.languageFlow.collectAsState(initial = "en")
    val accentTheme by prefs.accentThemeFlow.collectAsState(initial = "teal")
    val scope = rememberCoroutineScope()
    var showOpenAdminConfirm by remember { mutableStateOf(false) }
    val adminAuthTitle = stringResource(R.string.admin_auth_title)
    val adminAuthSub = stringResource(R.string.admin_auth_subtitle)
    val adminAuthCancelled = stringResource(R.string.admin_auth_cancelled)
    val adminAuthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            onOpenAdminPanel()
        } else {
            Toast.makeText(context, adminAuthCancelled, Toast.LENGTH_SHORT).show()
        }
    }

    val currentUser = authRepo.currentUser
    val liveProfile by remember(currentUser?.uid) {
        authRepo.observeMyProfile()
    }.collectAsState(initial = null)

    val profileName = liveProfile?.name?.takeIf { it.isNotBlank() } ?: currentUser?.displayName.orEmpty()
    val profileHandle = liveProfile?.handle.orEmpty()
    val profilePhotoUrl = liveProfile?.photoUrl.orEmpty()

    var showQrDialog by remember { mutableStateOf(false) }
    var showPhotoOptions by remember { mutableStateOf(false) }
    var uploadingPhoto by remember { mutableStateOf(false) }
    var showSignOutConfirm by remember { mutableStateOf(false) }
    var versionTapCount by remember { mutableIntStateOf(0) }
    var lastVersionTapMs by remember { mutableLongStateOf(0L) }

    var checkingUpdate by remember { mutableStateOf(false) }
    var updateState by remember { mutableStateOf(UpdateStatusState.IDLE) }
    var availableRelease by remember { mutableStateOf<ReleaseInfo?>(null) }

    val photoUpdatedMsg = stringResource(R.string.profile_photo_updated)
    val photoRemovedMsg = stringResource(R.string.profile_photo_removed)
    val photoFailedMsg = stringResource(R.string.profile_photo_failed)

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            uploadingPhoto = true
            scope.launch {
                val compressed = withContext(Dispatchers.IO) {
                    runCatching { ProfileImageUtils.compressToWebpDataUri(context, uri) }.getOrNull()
                }
                if (compressed == null) {
                    Toast.makeText(context, photoFailedMsg, Toast.LENGTH_SHORT).show()
                } else {
                    authRepo.updatePhotoUrl(compressed.dataUri)
                        .onSuccess {
                            val kb = (compressed.sizeBytes / 1024f).let { if (it < 1f) 1 else it.toInt() }
                            Toast.makeText(context, "$photoUpdatedMsg ($kb KB WebP)", Toast.LENGTH_SHORT).show()
                        }
                        .onFailure {
                            Toast.makeText(context, photoFailedMsg, Toast.LENGTH_SHORT).show()
                        }
                }
                uploadingPhoto = false
            }
        }
    }

    val modeLabel = if (isDark) stringResource(R.string.preview_dark) else stringResource(R.string.preview_light)
    val langLabel = if (lang == "hi") stringResource(R.string.hindi) else stringResource(R.string.english)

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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Compact Profile Hero Card (Tappable WebP Avatar + Name + @handle + QR + Edit)
            SettingsGroupCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ProfileAvatar(
                        photoUrl = profilePhotoUrl,
                        size = 54.dp,
                        showCameraBadge = true,
                        isUploading = uploadingPhoto,
                        onClick = {
                            if (profilePhotoUrl.isNotBlank()) {
                                showPhotoOptions = true
                            } else {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                        }
                    )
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
                    }
                    if (profileHandle.isNotBlank()) {
                        IconButton(onClick = { showQrDialog = true }) {
                            Icon(
                                imageVector = Icons.Default.QrCode2,
                                contentDescription = stringResource(R.string.my_qr),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    IconButton(onClick = onEditProfile) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = stringResource(R.string.edit_profile),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Compact Drill-Down Settings Menu (fits cleanly on 1 screen!)
            SettingsGroupCard {
                SettingsActionRow(
                    icon = Icons.Default.Palette,
                    title = stringResource(R.string.appearance),
                    subtitle = "$modeLabel • ${accentTheme.replaceFirstChar { it.uppercase() }}",
                    onClick = onOpenAppearance,
                    trailing = { Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                SettingsActionRow(
                    icon = Icons.Default.Security,
                    title = stringResource(R.string.privacy),
                    subtitle = stringResource(R.string.privacy_sub),
                    onClick = onOpenPrivacy,
                    trailing = { Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                SettingsActionRow(
                    icon = Icons.Default.Translate,
                    title = stringResource(R.string.language),
                    subtitle = langLabel,
                    onClick = {
                        val next = if (lang == "en") "hi" else "en"
                        scope.launch { prefs.setLanguage(next) }
                    },
                    trailing = {
                        LanguageTogglePill(
                            selectedLang = lang,
                            onSelect = { selected -> scope.launch { prefs.setLanguage(selected) } }
                        )
                    }
                )
            }

            SettingsGroupCard {
                SettingsActionRow(
                    icon = Icons.AutoMirrored.Filled.HelpOutline,
                    title = stringResource(R.string.help_guide),
                    subtitle = stringResource(R.string.help_guide_sub),
                    onClick = onOpenGuide,
                    trailing = { Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                SettingsActionRow(
                    icon = Icons.Default.SystemUpdate,
                    title = stringResource(R.string.check_update),
                    subtitle = when (updateState) {
                        UpdateStatusState.IDLE -> "v${BuildConfig.VERSION_NAME}  ·  Build ${BuildConfig.VERSION_CODE}"
                        UpdateStatusState.CHECKING -> stringResource(R.string.checking_update)
                        UpdateStatusState.UP_TO_DATE -> "${stringResource(R.string.up_to_date)}  ·  v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"
                        UpdateStatusState.AVAILABLE -> stringResource(R.string.update_available)
                        UpdateStatusState.FAILED -> stringResource(R.string.update_failed)
                    },
                    onClick = {
                        if (!checkingUpdate) {
                            checkingUpdate = true
                            updateState = UpdateStatusState.CHECKING
                            scope.launch {
                                AppUpdater.fetchLatestRelease()
                                    .onSuccess { release ->
                                        val newer = AppUpdater.isNewer(
                                            BuildConfig.VERSION_NAME,
                                            BuildConfig.VERSION_CODE,
                                            release.versionName,
                                            release.versionCode
                                        )
                                        if (newer) {
                                            if (!release.apkUrl.isNullOrBlank()) {
                                                updateState = UpdateStatusState.AVAILABLE
                                                availableRelease = release
                                            } else {
                                                updateState = UpdateStatusState.FAILED
                                            }
                                        } else {
                                            updateState = UpdateStatusState.UP_TO_DATE
                                        }
                                    }
                                    .onFailure {
                                        updateState = UpdateStatusState.FAILED
                                    }
                                checkingUpdate = false
                            }
                        }
                    },
                    trailing = {
                        when {
                            checkingUpdate -> CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            updateState == UpdateStatusState.AVAILABLE && availableRelease != null -> {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = CircleShape
                                ) {
                                    Text(
                                        text = "v${availableRelease!!.versionName}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            else -> Icon(
                                Icons.Default.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                )
            }

            // Quiet Sign Out Row
            SettingsGroupCard {
                SettingsActionRow(
                    icon = Icons.AutoMirrored.Filled.Logout,
                    title = stringResource(R.string.sign_out),
                    iconTint = MaterialTheme.colorScheme.error,
                    iconContainer = MaterialTheme.colorScheme.errorContainer,
                    onClick = { showSignOutConfirm = true }
                )
            }

            // Quiet Version Footer (7 rapid taps open owner panel ONLY for admin UID)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        if (!isAdmin) return@clickable
                        val now = System.currentTimeMillis()
                        if (now - lastVersionTapMs > 3000L) {
                            versionTapCount = 1
                        } else {
                            versionTapCount += 1
                        }
                        lastVersionTapMs = now
                        if (versionTapCount >= 7) {
                            versionTapCount = 0
                            lastVersionTapMs = 0L
                            val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                            @Suppress("DEPRECATION")
                            val lockIntent = if (km != null && km.isDeviceSecure) {
                                km.createConfirmDeviceCredentialIntent(adminAuthTitle, adminAuthSub)
                            } else null
                            if (lockIntent != null) {
                                adminAuthLauncher.launch(lockIntent)
                            } else {
                                showOpenAdminConfirm = true
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "${stringResource(R.string.app_name)} · v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                )
            }
        }
    }

    if (showOpenAdminConfirm) {
        AlertDialog(
            onDismissRequest = { showOpenAdminConfirm = false },
            title = { Text(stringResource(R.string.admin_auth_title)) },
            text = { Text(stringResource(R.string.admin_open_confirm_msg)) },
            confirmButton = {
                Button(onClick = {
                    showOpenAdminConfirm = false
                    onOpenAdminPanel()
                }) {
                    Text(stringResource(R.string.admin_open_btn))
                }
            },
            dismissButton = {
                TextButton(onClick = { showOpenAdminConfirm = false }) {
                    Text(stringResource(R.string.admin_cancel))
                }
            }
        )
    }

    if (showPhotoOptions) {
        AlertDialog(
            onDismissRequest = { showPhotoOptions = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
            title = { Text(stringResource(R.string.profile_photo_title), style = MaterialTheme.typography.titleMedium) },
            text = {
                Text(
                    text = stringResource(R.string.profile_photo_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showPhotoOptions = false
                        uploadingPhoto = true
                        scope.launch {
                            authRepo.updatePhotoUrl("")
                                .onSuccess { Toast.makeText(context, photoRemovedMsg, Toast.LENGTH_SHORT).show() }
                                .onFailure { Toast.makeText(context, photoFailedMsg, Toast.LENGTH_SHORT).show() }
                            uploadingPhoto = false
                        }
                    }
                ) {
                    Text(stringResource(R.string.remove_photo), color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPhotoOptions = false
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    shape = CircleShape
                ) {
                    Text(stringResource(R.string.change_photo))
                }
            }
        )
    }

    if (showQrDialog && profileHandle.isNotBlank()) {
        QrCodeDialog(handle = profileHandle, onDismiss = { showQrDialog = false })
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
                TextButton(onClick = { showSignOutConfirm = false }) { Text(stringResource(R.string.cancel)) }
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
        UpdateDialog(release = availableRelease!!, onDismiss = { availableRelease = null })
    }
}
