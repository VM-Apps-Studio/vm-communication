package com.vmapps.communication.ui.screens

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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vmapps.communication.R
import com.vmapps.communication.auth.AuthRepository
import com.vmapps.communication.ui.components.SoftTextField
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditProfileScreen(
    authRepo: AuthRepository,
    onBack: () -> Unit
) {
    val accountEmail = authRepo.currentUser?.email.orEmpty()
    var name by remember { mutableStateOf(authRepo.currentUser?.displayName.orEmpty()) }
    var handle by remember { mutableStateOf("") }
    var about by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val enterName = stringResource(R.string.enter_full_name)
    val handleMin = stringResource(R.string.handle_min_len)
    val handleTaken = stringResource(R.string.handle_already_exists)
    val updatedMsg = stringResource(R.string.profile_updated)

    LaunchedEffect(Unit) {
        authRepo.fetchMyProfile().onSuccess { p ->
            if (p != null) {
                if (p.name.isNotBlank()) name = p.name
                handle = p.handle
                about = p.about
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
                        onValueChange = { name = it; statusMsg = null; errorMsg = null },
                        placeholder = stringResource(R.string.display_name),
                        leadingIcon = Icons.Default.Person,
                        showClear = true
                    )
                    SoftTextField(
                        value = handle,
                        onValueChange = { handle = it; statusMsg = null; errorMsg = null },
                        placeholder = stringResource(R.string.handle_hint),
                        leadingIcon = Icons.Default.AlternateEmail,
                        showClear = true
                    )
                    SoftTextField(
                        value = about,
                        onValueChange = { about = it; statusMsg = null; errorMsg = null },
                        placeholder = stringResource(R.string.about_hint),
                        leadingIcon = Icons.Default.Info,
                        singleLine = false,
                        maxLines = 3
                    )

                    if (statusMsg != null) {
                        Text(
                            text = statusMsg!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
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
                            statusMsg = null
                            scope.launch {
                                authRepo.updateProfileWithHandle(cleanName, cleanHandle, about.trim())
                                    .onSuccess { savedHandle ->
                                        handle = savedHandle
                                        statusMsg = updatedMsg
                                    }
                                    .onFailure { err ->
                                        val m = err.localizedMessage.orEmpty()
                                        errorMsg = if (m.contains("HANDLE_TAKEN", ignoreCase = true) || m.contains("already taken", ignoreCase = true)) {
                                            handleTaken
                                        } else {
                                            m.ifBlank { "Update failed" }
                                        }
                                    }
                                loading = false
                            }
                        },
                        enabled = !loading,
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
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
