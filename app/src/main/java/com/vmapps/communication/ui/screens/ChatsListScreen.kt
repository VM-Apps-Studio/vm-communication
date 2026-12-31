package com.vmapps.communication.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import com.vmapps.communication.chat.ChatRepository
import com.vmapps.communication.data.ContactsRepository
import com.vmapps.communication.data.PresenceManager
import com.vmapps.communication.ui.components.CompactFilterChipRow
import com.vmapps.communication.ui.components.EmptyStateCard
import com.vmapps.communication.ui.components.ProfileAvatar
import com.vmapps.communication.ui.components.SoftTextField
import com.vmapps.communication.ui.components.VmBottomBar
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatsListScreen(
    currentUid: String,
    chatRepo: ChatRepository,
    contactsRepo: ContactsRepository,
    onOpenTab: (String) -> Unit,
    onOpenChat: (String) -> Unit,
    pendingRequestsCount: Int = 0
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var searchQuery by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var selectedFilter by remember { mutableStateOf("all") }
    var selectedChatIds by remember { mutableStateOf(setOf<String>()) }
    var selectionMode by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showNewChatSheet by remember { mutableStateOf(false) }
    val deleteFailedMsg = stringResource(R.string.delete_failed)
    val deletedMsg = stringResource(R.string.deleted_count)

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

    val rawChats by remember(currentUid, refreshTick) {
        chatRepo.observeMyChats(currentUid)
    }.collectAsState(initial = emptyList())
    val contacts by remember(refreshTick) {
        contactsRepo.observeMyContacts()
    }.collectAsState(initial = emptyList())

    val peerUids = remember(rawChats, contacts, currentUid) {
        (rawChats.mapNotNull { c -> c.members.firstOrNull { it != currentUid } } + contacts.map { it.otherUid }).distinct()
    }
    val presenceManager = remember { PresenceManager() }
    val onlineMap by remember(peerUids, refreshTick) {
        presenceManager.observeOnlineMap(peerUids)
    }.collectAsState(initial = emptyMap())
    val peerProfiles by remember(peerUids, refreshTick) {
        contactsRepo.observeUserProfiles(peerUids)
    }.collectAsState(initial = emptyMap())

    val contactNameMap = remember(contacts) {
        contacts.associate { it.otherUid to it.name.ifBlank { "@${it.handle}" } }
    }

    val displayedChats = remember(rawChats, peerProfiles, contactNameMap, searchQuery, selectedFilter) {
        val q = searchQuery.trim().lowercase()
        rawChats.filter { chat ->
            val otherUid = chat.members.firstOrNull { it != currentUid }
            val resolvedTitle = otherUid?.let { id ->
                peerProfiles[id]?.name?.takeIf { it.isNotBlank() }
                    ?: peerProfiles[id]?.handle?.takeIf { it.isNotBlank() }?.let { "@$it" }
                    ?: contactNameMap[id]
            } ?: chat.title
            val matchesQuery = q.isEmpty() ||
                resolvedTitle.lowercase().contains(q) ||
                chat.lastMessage.lowercase().contains(q)
            val matchesFilter = when (selectedFilter) {
                "unread" -> chat.unreadCount > 0
                else -> true
            }
            matchesQuery && matchesFilter
        }
    }

    val allSelected = displayedChats.isNotEmpty() && selectedChatIds.size == displayedChats.size

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (selectionMode) {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { selectionMode = false; selectedChatIds = emptySet() }) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cancel))
                        }
                    },
                    title = {
                        Text(
                            text = stringResource(R.string.selected_count, selectedChatIds.size),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    actions = {
                        IconButton(onClick = {
                            selectedChatIds = if (allSelected) emptySet() else displayedChats.map { it.id }.toSet()
                        }) {
                            Icon(
                                imageVector = Icons.Default.SelectAll,
                                contentDescription = stringResource(R.string.select_all),
                                tint = if (allSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        IconButton(
                            onClick = { if (selectedChatIds.isNotEmpty()) showDeleteConfirm = true },
                            enabled = selectedChatIds.isNotEmpty()
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = stringResource(R.string.delete),
                                tint = if (selectedChatIds.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    )
                )
            } else if (showSearch) {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { showSearch = false; searchQuery = "" }) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cancel))
                        }
                    },
                    title = {
                        SoftTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = stringResource(R.string.search_chats),
                            leadingIcon = Icons.Default.Search,
                            showClear = true,
                            modifier = Modifier.fillMaxWidth().padding(end = 12.dp)
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    )
                )
            } else {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.chats),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    actions = {
                        IconButton(onClick = { showSearch = true }) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = stringResource(R.string.search_chats),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = triggerRefresh) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = stringResource(R.string.refresh),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (displayedChats.isNotEmpty()) {
                            IconButton(onClick = { selectionMode = true; selectedChatIds = emptySet() }) {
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
            VmBottomBar(currentRoute = "chats", onNavigate = onOpenTab)
        },
        floatingActionButton = {
            if (!selectionMode) {
                FloatingActionButton(
                    onClick = { showNewChatSheet = true },
                    shape = RoundedCornerShape(16.dp),
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 3.dp)
                ) {
                    Icon(Icons.Default.AddComment, contentDescription = stringResource(R.string.new_chat))
                }
            }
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
                CompactFilterChipRow(
                    items = listOf(
                        "all" to stringResource(R.string.filter_all),
                        "unread" to stringResource(R.string.filter_unread)
                    ),
                    selectedKey = selectedFilter,
                    onSelect = { selectedFilter = it },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
            HorizontalDivider(thickness = 0.85.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.9f))

            if (pendingRequestsCount > 0 && !selectionMode) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .clickable { onOpenTab("contacts") }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PersonAdd,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.pending_requests_banner, pendingRequestsCount),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = triggerRefresh,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (displayedChats.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        EmptyStateCard(
                            icon = Icons.Default.ChatBubbleOutline,
                            title = stringResource(R.string.no_chats_title),
                            subtitle = stringResource(R.string.no_chats_yet),
                            actionLabel = if (contacts.isNotEmpty()) stringResource(R.string.new_chat) else stringResource(R.string.add_contact),
                            actionIcon = if (contacts.isNotEmpty()) Icons.Default.AddComment else Icons.Default.PersonAdd,
                            onAction = {
                                if (contacts.isNotEmpty()) showNewChatSheet = true else onOpenTab("contacts")
                            }
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 6.dp, bottom = 88.dp)
                    ) {
                        itemsIndexed(displayedChats, key = { _, c -> c.id }) { idx, chat ->
                            val otherUid = chat.members.firstOrNull { it != currentUid }
                            val livePeer = otherUid?.let { peerProfiles[it] }
                            val resolvedTitle = livePeer?.name?.takeIf { it.isNotBlank() }
                                ?: livePeer?.handle?.takeIf { it.isNotBlank() }?.let { "@$it" }
                                ?: otherUid?.let { contactNameMap[it] }?.takeIf { it.isNotBlank() }
                                ?: chat.title.ifBlank { stringResource(R.string.chats) }
                            val peerPhoto = livePeer?.photoUrl.orEmpty()
                            val isSelected = chat.id in selectedChatIds
                            ChatListRow(
                                title = resolvedTitle,
                                photoUrl = peerPhoto,
                                isOnline = otherUid?.let { onlineMap[it] } ?: false,
                                lastMessage = chat.lastMessage,
                                updatedAt = chat.updatedAt,
                                unreadCount = chat.unreadCount,
                                selectionMode = selectionMode,
                                isSelected = isSelected,
                                onClick = {
                                    if (selectionMode) {
                                        selectedChatIds = if (isSelected) selectedChatIds - chat.id else selectedChatIds + chat.id
                                    } else {
                                        onOpenChat(chat.id)
                                    }
                                },
                                onLongClick = {
                                    selectionMode = true
                                    selectedChatIds = selectedChatIds + chat.id
                                }
                            )
                            if (idx < displayedChats.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 74.dp, end = 16.dp),
                                    thickness = 0.85.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.95f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewChatSheet) {
        ModalBottomSheet(
            onDismissRequest = { showNewChatSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.new_chat),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showNewChatSheet = false
                            onOpenTab("contacts")
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.PersonAdd,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Text(
                            text = stringResource(R.string.add_by_handle),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                if (contacts.isEmpty()) {
                    Text(
                        text = stringResource(R.string.no_contacts_yet),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 12.dp)
                    )
                } else {
                    Text(
                        text = stringResource(R.string.my_contacts),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, top = 6.dp)
                    )
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(contacts, key = { it.otherUid }) { entry ->
                            val livePeer = peerProfiles[entry.otherUid]
                            val displayName = livePeer?.name?.takeIf { it.isNotBlank() } ?: entry.name.ifBlank { "@${entry.handle}" }
                            val displayHandle = livePeer?.handle?.takeIf { it.isNotBlank() } ?: entry.handle
                            val displayPhoto = livePeer?.photoUrl.orEmpty()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        showNewChatSheet = false
                                        scope.launch {
                                            contactsRepo.openOrCreateDirectChat(entry.otherUid, displayName)
                                                .onSuccess { chatId -> onOpenChat(chatId) }
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                ProfileAvatar(
                                    photoUrl = displayPhoto,
                                    size = 42.dp,
                                    isOnline = onlineMap[entry.otherUid] ?: false
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = displayName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (displayHandle.isNotBlank()) {
                                        Text(
                                            text = "@$displayHandle",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Icon(
                                    imageVector = Icons.Default.ChatBubbleOutline,
                                    contentDescription = stringResource(R.string.open_chat),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDeleteConfirm && selectedChatIds.isNotEmpty()) {
        val count = selectedChatIds.size
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
            title = { Text(stringResource(R.string.delete_chats_title), style = MaterialTheme.typography.titleMedium) },
            text = {
                Text(
                    text = stringResource(R.string.delete_chats_msg, count),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val toDelete = selectedChatIds.toList()
                        showDeleteConfirm = false
                        selectionMode = false
                        selectedChatIds = emptySet()
                        scope.launch {
                            chatRepo.deleteChatsForMe(toDelete, currentUid)
                                .onSuccess {
                                    Toast.makeText(context, String.format(deletedMsg, toDelete.size), Toast.LENGTH_SHORT).show()
                                }
                                .onFailure {
                                    Toast.makeText(context, deleteFailedMsg, Toast.LENGTH_SHORT).show()
                                }
                        }
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(stringResource(R.string.delete))
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatListRow(
    title: String,
    photoUrl: String,
    isOnline: Boolean,
    lastMessage: String,
    updatedAt: Long,
    unreadCount: Int,
    selectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val hasUnread = unreadCount > 0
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
        if (photoUrl.startsWith("data:image/")) {
            ProfileAvatar(photoUrl = photoUrl, size = 48.dp, isOnline = isOnline)
        } else {
            Box(modifier = Modifier.size(48.dp)) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    val initial = title.trim().firstOrNull()?.uppercaseChar()?.toString()
                    if (initial != null && initial.first().isLetterOrDigit()) {
                        Text(
                            text = initial,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Person,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                if (isOnline) {
                    Box(
                        modifier = Modifier
                            .size(13.dp)
                            .align(Alignment.BottomEnd)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.background)
                            .padding(2.dp)
                            .clip(CircleShape)
                            .background(androidx.compose.ui.graphics.Color(0xFF22C55E))
                    )
                }
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (hasUnread) FontWeight.Bold else FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = formatChatTimestamp(updatedAt),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (hasUnread) FontWeight.Bold else FontWeight.Normal,
                    color = if (hasUnread) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = lastMessage.ifBlank { stringResource(R.string.type_message) },
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (hasUnread) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (hasUnread) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (hasUnread && !selectionMode) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 22.dp, minHeight = 22.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (unreadCount > 99) "99+" else unreadCount.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
            }
        }
    }
}

private fun formatChatTimestamp(millis: Long): String {
    if (millis <= 0L) return ""
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = millis }
    val pattern = if (now.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
        now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
    ) "HH:mm" else "dd MMM"
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(millis))
}
