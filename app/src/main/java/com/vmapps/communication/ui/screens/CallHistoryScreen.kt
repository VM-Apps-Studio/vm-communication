package com.vmapps.communication.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vmapps.communication.R
import com.vmapps.communication.auth.AuthRepository
import com.vmapps.communication.call.CallHistoryEntry
import com.vmapps.communication.call.CallSignalingRepository
import com.vmapps.communication.data.ContactEntry
import com.vmapps.communication.data.ContactsRepository
import com.vmapps.communication.ui.components.CompactFilterChipRow
import com.vmapps.communication.ui.components.EmptyStateCard
import com.vmapps.communication.ui.components.ProfileAvatar
import com.vmapps.communication.ui.components.VmBottomBar
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun CallHistoryScreen(
    authRepo: AuthRepository,
    contactsRepo: ContactsRepository,
    onOpenTab: (String) -> Unit,
    onStartCall: (chatId: String, isVideo: Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val signalingRepo = remember { CallSignalingRepository() }
    var filter by remember { mutableStateOf("all") }
    var pickerIsVideo by remember { mutableStateOf<Boolean?>(null) }
    val contacts by contactsRepo.observeMyContacts().collectAsState(initial = emptyList())
    val myUid = authRepo.currentUser?.uid.orEmpty()

    var refreshTick by remember { mutableIntStateOf(0) }
    var isRefreshing by remember { mutableStateOf(false) }

    val triggerRefresh: () -> Unit = {
        if (!isRefreshing) {
            isRefreshing = true
            refreshTick += 1
            scope.launch {
                delay(450L)
                isRefreshing = false
            }
        }
    }

    val rawCalls by remember(myUid, refreshTick) {
        signalingRepo.observeCallHistory(myUid)
    }.collectAsState(initial = emptyList())

    val peerUids = remember(rawCalls) { rawCalls.map { it.peerUid }.filter { it.isNotBlank() }.distinct() }
    val peerProfiles by remember(peerUids, refreshTick) {
        contactsRepo.observeUserProfiles(peerUids)
    }.collectAsState(initial = emptyMap())

    val contactNameMap = remember(contacts) {
        contacts.associate { it.otherUid to it.name.ifBlank { "@${it.handle}" } }
    }

    val displayedCalls = remember(rawCalls, filter) {
        when (filter) {
            "missed" -> rawCalls.filter {
                !it.isOutgoing && (it.status.equals("missed", true) || it.status.equals("declined", true) || it.status.equals("ringing", true))
            }
            else -> rawCalls
        }
    }

    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var pendingDeleteIds by remember { mutableStateOf<List<String>?>(null) }

    val deleteFailedMsg = stringResource(R.string.delete_failed)
    val deletedMsg = stringResource(R.string.deleted_count)
    val allSelected = displayedCalls.isNotEmpty() && selectedIds.size == displayedCalls.size

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (selectionMode) {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { selectionMode = false; selectedIds = emptySet() }) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cancel))
                        }
                    },
                    title = {
                        Text(
                            text = stringResource(R.string.selected_count, selectedIds.size),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    actions = {
                        IconButton(onClick = {
                            selectedIds = if (allSelected) emptySet() else displayedCalls.map { it.callId }.toSet()
                        }) {
                            Icon(
                                imageVector = Icons.Default.SelectAll,
                                contentDescription = stringResource(R.string.select_all),
                                tint = if (allSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        IconButton(
                            onClick = { if (selectedIds.isNotEmpty()) pendingDeleteIds = selectedIds.toList() },
                            enabled = selectedIds.isNotEmpty()
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = stringResource(R.string.delete),
                                tint = if (selectedIds.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    )
                )
            } else {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.calls),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    actions = {
                        IconButton(onClick = triggerRefresh) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = stringResource(R.string.refresh),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (displayedCalls.isNotEmpty()) {
                            IconButton(onClick = { selectionMode = true; selectedIds = emptySet() }) {
                                Icon(
                                    imageVector = Icons.Default.Checklist,
                                    contentDescription = stringResource(R.string.select_items),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    )
                )
            }
        },
        bottomBar = {
            VmBottomBar(currentRoute = "calls", onNavigate = onOpenTab)
        },
        floatingActionButton = {
            if (!selectionMode) {
                FloatingActionButton(
                    onClick = { pickerIsVideo = false },
                    shape = RoundedCornerShape(14.dp),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 2.dp)
                ) {
                    Icon(Icons.Default.Call, contentDescription = stringResource(R.string.audio_call))
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (!selectionMode) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        CallQuickAction(Icons.Default.Call, stringResource(R.string.audio_call)) {
                            pickerIsVideo = false
                        }
                        CallQuickAction(Icons.Default.Videocam, stringResource(R.string.video_call)) {
                            pickerIsVideo = true
                        }
                        CallQuickAction(Icons.Default.Dialpad, stringResource(R.string.action_keypad)) {
                            onOpenTab("contacts")
                        }
                        CallQuickAction(Icons.Default.FavoriteBorder, stringResource(R.string.filter_favourites)) {
                            onOpenTab("contacts")
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.recent),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            CompactFilterChipRow(
                items = listOf(
                    "all" to stringResource(R.string.filter_all),
                    "missed" to stringResource(R.string.filter_missed)
                ),
                selectedKey = filter,
                onSelect = { filter = it },
                modifier = Modifier.padding(horizontal = 16.dp)
            )

            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = triggerRefresh,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
            if (displayedCalls.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyStateCard(
                        icon = Icons.Default.Call,
                        title = stringResource(R.string.no_calls_title),
                        subtitle = stringResource(R.string.calling_coming_soon)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    itemsIndexed(displayedCalls, key = { _, c -> c.callId }) { idx, entry ->
                        val livePeer = peerProfiles[entry.peerUid]
                        val resolvedName = livePeer?.name?.takeIf { it.isNotBlank() }
                            ?: contactNameMap[entry.peerUid]
                            ?: entry.peerName.ifBlank { stringResource(R.string.calls) }
                        val isSelected = entry.callId in selectedIds
                        CallHistoryRow(
                            entry = entry,
                            displayName = resolvedName,
                            photoUrl = livePeer?.photoUrl.orEmpty(),
                            selectionMode = selectionMode,
                            isSelected = isSelected,
                            onClick = {
                                if (selectionMode) {
                                    selectedIds = if (isSelected) selectedIds - entry.callId else selectedIds + entry.callId
                                } else if (entry.chatId.isNotBlank()) {
                                    onStartCall(entry.chatId, entry.isVideo)
                                }
                            },
                            onLongClick = {
                                selectionMode = true
                                selectedIds = selectedIds + entry.callId
                            },
                            onDeleteSingle = { pendingDeleteIds = listOf(entry.callId) }
                        )
                        if (idx < displayedCalls.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 72.dp, end = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                            )
                        }
                    }
                }
            }
            }
        }
    }

    pendingDeleteIds?.let { toDelete ->
        AlertDialog(
            onDismissRequest = { pendingDeleteIds = null },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
            title = { Text(stringResource(R.string.delete_calls_title), style = MaterialTheme.typography.titleMedium) },
            text = {
                Text(
                    text = stringResource(R.string.delete_calls_msg, toDelete.size),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteIds = null }) { Text(stringResource(R.string.cancel)) }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteIds = null
                        selectionMode = false
                        selectedIds = emptySet()
                        scope.launch {
                            signalingRepo.deleteCallLogsForMe(toDelete, myUid)
                                .onSuccess {
                                    Toast.makeText(context, String.format(deletedMsg, toDelete.size), Toast.LENGTH_SHORT).show()
                                }
                                .onFailure {
                                    Toast.makeText(context, deleteFailedMsg, Toast.LENGTH_SHORT).show()
                                }
                        }
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.delete))
                }
            }
        )
    }

    pickerIsVideo?.let { isVideo ->
        CallContactPickerDialog(
            contacts = contacts,
            isVideo = isVideo,
            onDismiss = { pickerIsVideo = null },
            onOpenContacts = {
                pickerIsVideo = null
                onOpenTab("contacts")
            },
            onSelectContact = { entry ->
                pickerIsVideo = null
                if (myUid.isNotBlank() && entry.otherUid.isNotBlank()) {
                    val chatId = listOf(myUid, entry.otherUid).sorted().joinToString("_")
                    onStartCall(chatId, isVideo)
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CallHistoryRow(
    entry: CallHistoryEntry,
    displayName: String,
    photoUrl: String,
    selectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDeleteSingle: () -> Unit
) {
    val isMissed = !entry.isOutgoing && (
        entry.status.equals("missed", true) ||
            entry.status.equals("declined", true) ||
            entry.status.equals("ringing", true)
        )
    val dirIcon = when {
        isMissed -> Icons.AutoMirrored.Filled.CallMissed
        entry.isOutgoing -> Icons.AutoMirrored.Filled.CallMade
        else -> Icons.AutoMirrored.Filled.CallReceived
    }
    val dirTint = if (isMissed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
                else MaterialTheme.colorScheme.background
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (selectionMode) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onClick() },
                modifier = Modifier.size(22.dp)
            )
        }
        ProfileAvatar(photoUrl = photoUrl, size = 44.dp)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = displayName,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = if (isMissed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(dirIcon, contentDescription = null, tint = dirTint, modifier = Modifier.size(14.dp))
                Text(
                    text = formatCallTimestamp(entry.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (!selectionMode) {
            Icon(
                imageVector = if (entry.isVideo) Icons.Default.Videocam else Icons.Default.Call,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            IconButton(
                onClick = onDeleteSingle,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = stringResource(R.string.delete),
                    tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

private fun formatCallTimestamp(millis: Long): String {
    if (millis <= 0L) return ""
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = millis }
    val pattern = if (now.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
        now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
    ) "HH:mm" else "dd MMM, HH:mm"
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(millis))
}

@Composable
private fun CallContactPickerDialog(
    contacts: List<ContactEntry>,
    isVideo: Boolean,
    onDismiss: () -> Unit,
    onOpenContacts: () -> Unit,
    onSelectContact: (ContactEntry) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(20.dp),
        title = {
            Text(
                text = if (isVideo) stringResource(R.string.video_call) else stringResource(R.string.audio_call),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            if (contacts.isEmpty()) {
                Text(
                    text = stringResource(R.string.no_contacts_yet_call),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    contacts.forEach { entry ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectContact(entry) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.Person,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.name.ifBlank { "@${entry.handle}" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    if (entry.handle.isNotBlank()) {
                                        Text(
                                            text = "@${entry.handle}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Icon(
                                    imageVector = if (isVideo) Icons.Default.Videocam else Icons.Default.Call,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            FilledTonalButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
                ),
                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                modifier = Modifier.height(38.dp)
            ) {
                Text(stringResource(R.string.cancel))
            }
        },
        confirmButton = {
            if (contacts.isEmpty()) {
                Button(
                    onClick = onOpenContacts,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                    modifier = Modifier.height(38.dp)
                ) {
                    Text(stringResource(R.string.contacts))
                }
            }
        }
    )
}

@Composable
private fun CallQuickAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(22.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}
