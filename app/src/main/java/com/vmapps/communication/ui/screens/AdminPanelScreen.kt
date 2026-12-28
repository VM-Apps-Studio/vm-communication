package com.vmapps.communication.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vmapps.communication.R
import com.vmapps.communication.data.AccessControlRepository
import com.vmapps.communication.data.UserAccessRecord
import com.vmapps.communication.ui.components.CompactFilterChipRow
import com.vmapps.communication.ui.components.ProfileAvatar
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminPanelScreen(
    ownerUid: String,
    accessRepo: AccessControlRepository,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val config by remember { accessRepo.observeAccessConfig() }.collectAsState(initial = com.vmapps.communication.data.AccessConfig())
    val users by remember { accessRepo.observeAllUsers() }.collectAsState(initial = emptyList())
    var filter by remember { mutableStateOf("all") }
    val updatedMsg = stringResource(R.string.admin_action_done)
    val failedMsg = stringResource(R.string.admin_action_failed)

    val filteredUsers = remember(users, filter) {
        when (filter) {
            "pending" -> users.filter { it.accessStatus == "pending" }
            "approved" -> users.filter { it.accessStatus == "approved" }
            "suspended" -> users.filter { it.accessStatus == "suspended" }
            else -> users
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AdminPanelSettings,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(R.string.admin_panel_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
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
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Master Toggle Card
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.admin_require_approval),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.admin_require_approval_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = config.requireApproval,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                accessRepo.setRequireApproval(enabled)
                                    .onSuccess { Toast.makeText(context, updatedMsg, Toast.LENGTH_SHORT).show() }
                                    .onFailure { Toast.makeText(context, failedMsg, Toast.LENGTH_SHORT).show() }
                            }
                        }
                    )
                }
            }

            CompactFilterChipRow(
                items = listOf(
                    "all" to "${stringResource(R.string.filter_all)} (${users.size})",
                    "pending" to "${stringResource(R.string.admin_pending)} (${users.count { it.accessStatus == "pending" }})",
                    "approved" to "${stringResource(R.string.admin_approved)} (${users.count { it.accessStatus == "approved" }})",
                    "suspended" to "${stringResource(R.string.admin_suspended)} (${users.count { it.accessStatus == "suspended" }})"
                ),
                selectedKey = filter,
                onSelect = { filter = it }
            )

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(filteredUsers, key = { it.uid }) { user ->
                    val isOwner = user.uid == ownerUid
                    AdminUserCard(
                        user = user,
                        isOwner = isOwner,
                        onUpdate = { status, chat, call, video ->
                            scope.launch {
                                accessRepo.updateUserAccess(user.uid, status, chat, call, video)
                                    .onSuccess { Toast.makeText(context, updatedMsg, Toast.LENGTH_SHORT).show() }
                                    .onFailure { Toast.makeText(context, failedMsg, Toast.LENGTH_SHORT).show() }
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun AdminUserCard(
    user: UserAccessRecord,
    isOwner: Boolean,
    onUpdate: (status: String, allowChat: Boolean, allowCall: Boolean, allowVideo: Boolean) -> Unit
) {
    val badgeColor = when {
        isOwner || user.accessStatus == "approved" -> MaterialTheme.colorScheme.primaryContainer
        user.accessStatus == "suspended" -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val badgeTextColor = when {
        isOwner || user.accessStatus == "approved" -> MaterialTheme.colorScheme.onPrimaryContainer
        user.accessStatus == "suspended" -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    val badgeLabel = when {
        isOwner -> stringResource(R.string.admin_owner_badge)
        user.accessStatus == "approved" -> stringResource(R.string.admin_approved)
        user.accessStatus == "suspended" -> stringResource(R.string.admin_suspended)
        else -> stringResource(R.string.admin_pending)
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ProfileAvatar(photoUrl = user.photoUrl, size = 44.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = user.name.ifBlank { user.handle.ifBlank { user.uid.take(8) } },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (user.handle.isNotBlank()) {
                        Text(
                            text = "@${user.handle}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Surface(color = badgeColor, shape = CircleShape) {
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = badgeTextColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            if (!isOwner) {
                // Per-feature permission toggles
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    FilterChip(
                        selected = user.allowChat,
                        onClick = { onUpdate(user.accessStatus, !user.allowChat, user.allowCall, user.allowVideo) },
                        label = { Text(stringResource(R.string.chats), style = MaterialTheme.typography.labelSmall) }
                    )
                    FilterChip(
                        selected = user.allowCall,
                        onClick = { onUpdate(user.accessStatus, user.allowChat, !user.allowCall, user.allowVideo) },
                        label = { Text(stringResource(R.string.audio_call), style = MaterialTheme.typography.labelSmall) }
                    )
                    FilterChip(
                        selected = user.allowVideo,
                        onClick = { onUpdate(user.accessStatus, user.allowChat, user.allowCall, !user.allowVideo) },
                        label = { Text(stringResource(R.string.video_call), style = MaterialTheme.typography.labelSmall) }
                    )
                }

                // 1-Tap Approve / Suspend actions
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (user.accessStatus != "approved") {
                        Button(
                            onClick = { onUpdate("approved", true, user.allowCall, user.allowVideo) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.admin_approve_btn))
                        }
                    }
                    if (user.accessStatus != "suspended") {
                        FilledTonalButton(
                            onClick = { onUpdate("suspended", false, false, false) },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            ),
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Icon(Icons.Default.Block, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.admin_suspend_btn))
                        }
                    }
                }
            }
        }
    }
}
