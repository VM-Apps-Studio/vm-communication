package com.vmapps.communication.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vmapps.communication.R
import com.vmapps.communication.auth.AuthRepository
import com.vmapps.communication.data.ProfileImageUtils
import com.vmapps.communication.ui.components.ProfileAvatar
import com.vmapps.communication.ui.components.SoftTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditProfileScreen(
    authRepo: AuthRepository,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val accountEmail = authRepo.currentUser?.email.orEmpty()
    var name by remember { mutableStateOf(authRepo.currentUser?.displayName.orEmpty()) }
    var handle by remember { mutableStateOf("") }
    var about by remember { mutableStateOf("") }
    var photoUrl by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var uploadingPhoto by remember { mutableStateOf(false) }
    var showPhotoOptions by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val enterName = stringResource(R.string.enter_full_name)
    val handleMin = stringResource(R.string.handle_min_len)
    val handleTaken = stringResource(R.string.handle_already_exists)
    val updatedMsg = stringResource(R.string.profile_updated)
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
                            photoUrl = compressed.dataUri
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

    LaunchedEffect(Unit) {
        authRepo.fetchMyProfile().onSuccess { p ->
            if (p != null) {
                if (p.name.isNotBlank()) name = p.name
                handle = p.handle
                about = p.about
                photoUrl = p.photoUrl
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.edit_profile),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                },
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
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Centered Tappable Profile Photo (auto-compressed WebP)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ProfileAvatar(
                    photoUrl = photoUrl,
                    size = 84.dp,
                    showCameraBadge = true,
                    isUploading = uploadingPhoto,
                    onClick = {
                        if (photoUrl.isNotBlank()) {
                            showPhotoOptions = true
                        } else {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    }
                )
                Text(
                    text = stringResource(R.string.profile_photo_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Read-Only Account Email Card
            if (accountEmail.isNotBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Email,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.account_email_readonly),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = accountEmail,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Editable Profile Card (Name, Handle, About)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SoftTextField(
                        value = name,
                        onValueChange = { name = it; errorMsg = null },
                        placeholder = stringResource(R.string.display_name),
                        leadingIcon = Icons.Default.Person,
                        showClear = true
                    )
                    SoftTextField(
                        value = handle,
                        onValueChange = { handle = it; errorMsg = null },
                        placeholder = stringResource(R.string.handle_hint),
                        leadingIcon = Icons.Default.AlternateEmail,
                        showClear = true
                    )
                    SoftTextField(
                        value = about,
                        onValueChange = { about = it; errorMsg = null },
                        placeholder = stringResource(R.string.about_hint),
                        leadingIcon = Icons.Default.Info,
                        singleLine = false,
                        maxLines = 3
                    )

                    if (errorMsg != null) {
                        Text(
                            text = errorMsg!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = {
                            val cleanName = name.trim()
                            val cleanHandle = handle.trim().lowercase().replace(Regex("[^a-z0-9._]"), "")
                            when {
                                cleanName.isBlank() -> { errorMsg = enterName; return@Button }
                                cleanHandle.length < 3 -> { errorMsg = handleMin; return@Button }
                            }
                            loading = true
                            errorMsg = null
                            scope.launch {
                                authRepo.updateProfileWithHandle(cleanName, cleanHandle, about.trim())
                                    .onSuccess { savedHandle ->
                                        handle = savedHandle
                                        loading = false
                                        Toast.makeText(context, updatedMsg, Toast.LENGTH_SHORT).show()
                                        onBack()
                                    }
                                    .onFailure { err ->
                                        loading = false
                                        val m = err.localizedMessage.orEmpty()
                                        errorMsg = if (m.contains("HANDLE_TAKEN", ignoreCase = true) || m.contains("already taken", ignoreCase = true)) {
                                            handleTaken
                                        } else {
                                            m.ifBlank { "Update failed" }
                                        }
                                    }
                            }
                        },
                        enabled = !loading && !uploadingPhoto,
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        if (loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.save_changes),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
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
                                .onSuccess {
                                    photoUrl = ""
                                    Toast.makeText(context, photoRemovedMsg, Toast.LENGTH_SHORT).show()
                                }
                                .onFailure {
                                    Toast.makeText(context, photoFailedMsg, Toast.LENGTH_SHORT).show()
                                }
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
}
