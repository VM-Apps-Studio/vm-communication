package com.vmapps.communication.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PeopleOutline
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.vmapps.communication.R
import com.vmapps.communication.auth.AuthRepository
import com.vmapps.communication.chat.QrCodeGenerator
import com.vmapps.communication.data.ContactEntry
import com.vmapps.communication.data.ContactsRepository
import com.vmapps.communication.data.PresenceManager
import com.vmapps.communication.data.UserProfile
import com.vmapps.communication.ui.components.EmptyStateCard
import com.vmapps.communication.ui.components.ProfileAvatar
import com.vmapps.communication.ui.components.SettingsGroupCard
import com.vmapps.communication.ui.components.SettingsSectionHeader
import com.vmapps.communication.ui.components.SoftTextField
import com.vmapps.communication.ui.components.VmBottomBar
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ContactsScreen(
    authRepo: AuthRepository,
    contactsRepo: ContactsRepository,
    onOpenTab: (String) -> Unit,
    onOpenChat: (chatId: String) -> Unit,
    onStartCall: (chatId: String, isVideo: Boolean) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var myHandle by remember { mutableStateOf("") }
    var searchInput by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var foundUser by remember { mutableStateOf<UserProfile?>(null) }
    var sentRequests by remember { mutableStateOf<List<UserProfile>>(emptyList()) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var showQrDialog by remember { mutableStateOf(false) }

    var refreshTick by remember { mutableIntStateOf(0) }
    var isRefreshing by remember { mutableStateOf(false) }

    val triggerRefresh: () -> Unit = {
        if (!isRefreshing) {
            isRefreshing = true
            refreshTick += 1
            scope.launch {
                authRepo.fetchMyProfile().onSuccess { p -> myHandle = p?.handle.orEmpty() }
                delay(450L)
                isRefreshing = false
            }
        }
    }

    val requests by remember(refreshTick) {
        contactsRepo.observeIncomingRequests()
    }.collectAsState(initial = emptyList())
    val contacts by remember(refreshTick) {
        contactsRepo.observeMyContacts()
    }.collectAsState(initial = emptyList())
    val blockedUsers by remember(refreshTick) {
        contactsRepo.observeBlockedUsers()
    }.collectAsState(initial = emptyList())

    val contactUids = remember(contacts) { contacts.map { it.otherUid }.distinct() }
    val presenceManager = remember { PresenceManager() }
    val onlineMap by remember(contactUids, refreshTick) {
        presenceManager.observeOnlineMap(contactUids)
    }.collectAsState(initial = emptyMap())
    val peerProfiles by remember(contactUids, refreshTick) {
        contactsRepo.observeUserProfiles(contactUids)
    }.collectAsState(initial = emptyMap())
    var blockTarget by remember { mutableStateOf<ContactEntry?>(null) }

    var selectionMode by remember { mutableStateOf(false) }
    var selectedUids by remember { mutableStateOf(setOf<String>()) }
    var pendingDeleteUids by remember { mutableStateOf<List<String>?>(null) }

    val notFoundText = stringResource(R.string.user_not_found)
    val selfText = stringResource(R.string.cannot_add_self)
    val reqSentText = stringResource(R.string.request_sent)
    val deleteFailedMsg = stringResource(R.string.delete_failed)
    val deletedMsg = stringResource(R.string.deleted_count)

    val allSelected = contacts.isNotEmpty() && selectedUids.size == contacts.size

    LaunchedEffect(Unit) {
        authRepo.fetchMyProfile().onSuccess { p ->
            myHandle = p?.handle.orEmpty()
        }
    }
    LaunchedEffect(contacts) {
        val acceptedUids = contacts.map { it.otherUid }.toSet()
        if (acceptedUids.isNotEmpty() && sentRequests.any { it.uid in acceptedUids }) {
            sentRequests = sentRequests.filterNot { it.uid in acceptedUids }
        }
    }

    val doSearch: () -> Unit = {
        val clean = searchInput.trim()
        if (clean.removePrefix("@").length >= 3 && !searching) {
            searching = true
            errorMsg = null
            statusMsg = null
            foundUser = null
            scope.launch {
                contactsRepo.findUserByHandle(clean)
                    .onSuccess { u ->
                        when {
                            u == null -> errorMsg = notFoundText
                            u.uid == authRepo.currentUser?.uid -> errorMsg = selfText
                            else -> foundUser = u
                        }
                    }
                    .onFailure { errorMsg = it.localizedMessage }
                searching = false
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (selectionMode) {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { selectionMode = false; selectedUids = emptySet() }) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cancel))
                        }
                    },
                    title = {
                        Text(
                            text = stringResource(R.string.selected_count, selectedUids.size),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    actions = {
                        IconButton(onClick = {
                            selectedUids = if (allSelected) emptySet() else contacts.map { it.otherUid }.toSet()
                        }) {
                            Icon(
                                imageVector = Icons.Default.SelectAll,
                                contentDescription = stringResource(R.string.select_all),
                                tint = if (allSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        IconButton(
                            onClick = { if (selectedUids.isNotEmpty()) pendingDeleteUids = selectedUids.toList() },
                            enabled = selectedUids.isNotEmpty()
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = stringResource(R.string.delete),
                                tint = if (selectedUids.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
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
                        IconButton(onClick = {
                            showSearch = false
                            searchInput = ""
                            errorMsg = null
                            statusMsg = null
                            foundUser = null
                        }) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cancel))
                        }
                    },
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth().padding(end = 8.dp)
                        ) {
                            SoftTextField(
                                value = searchInput,
                                onValueChange = { searchInput = it },
                                placeholder = stringResource(R.string.search_handle),
                                leadingIcon = Icons.Default.Search,
                                imeAction = ImeAction.Search,
                                onImeAction = doSearch,
                                showClear = true,
                                modifier = Modifier.weight(1f)
                            )
                            FilledTonalButton(
                                onClick = doSearch,
                                enabled = !searching && searchInput.trim().removePrefix("@").length >= 3,
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier.height(40.dp)
                            ) {
                                Text(stringResource(R.string.search_btn), style = MaterialTheme.typography.labelLarge)
                            }
                        }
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
                            text = stringResource(R.string.contacts),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    actions = {
                        IconButton(onClick = { showSearch = true }) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = stringResource(R.string.search_handle),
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
                        if (contacts.isNotEmpty()) {
                            IconButton(onClick = { selectionMode = true; selectedUids = emptySet() }) {
                                Icon(
                                    imageVector = Icons.Default.Checklist,
                                    contentDescription = stringResource(R.string.select_items),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (myHandle.isNotBlank()) {
                            IconButton(onClick = { showQrDialog = true }) {
                                Icon(
                                    imageVector = Icons.Default.QrCode2,
                                    contentDescription = stringResource(R.string.my_qr),
                                    tint = MaterialTheme.colorScheme.primary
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
            VmBottomBar(currentRoute = "contacts", onNavigate = onOpenTab)
        }
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = triggerRefresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Handle Search Results (search input moved into TopAppBar)
            if (!selectionMode && (errorMsg != null || statusMsg != null || foundUser != null)) {
                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                SettingsGroupCard {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (errorMsg != null) {
                            Text(errorMsg!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                        if (statusMsg != null) {
                            Text(statusMsg!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }

                        foundUser?.let { target ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primaryContainer),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(target.name.ifBlank { "@${target.handle}" }, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                                        Text("@${target.handle}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                    }
                                    val alreadyContact = contacts.any { it.otherUid == target.uid }
                                    val alreadySent = sentRequests.any { it.uid == target.uid }
                                    when {
                                        alreadyContact -> {
                                            FilledTonalButton(
                                                onClick = { },
                                                enabled = false,
                                                shape = CircleShape,
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                            ) {
                                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text(stringResource(R.string.already_added), style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                        alreadySent -> {
                                            FilledTonalButton(
                                                onClick = { },
                                                enabled = false,
                                                shape = CircleShape,
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                            ) {
                                                Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(15.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text(stringResource(R.string.request_pending), style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                        else -> {
                                            Button(
                                                onClick = {
                                                    scope.launch {
                                                        contactsRepo.sendFriendRequest(target)
                                                            .onSuccess {
                                                                statusMsg = "$reqSentText (@${target.handle})"
                                                                if (sentRequests.none { it.uid == target.uid }) {
                                                                    sentRequests = listOf(target) + sentRequests
                                                                }
                                                            }
                                                            .onFailure { errorMsg = it.localizedMessage }
                                                    }
                                                },
                                                shape = CircleShape,
                                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                            ) {
                                                Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text(stringResource(R.string.send_request), style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Sent Friend Requests (visible until accepted)
            if (sentRequests.isNotEmpty() && !selectionMode) {
                Column {
                    SettingsSectionHeader("${stringResource(R.string.sent_requests)} (${sentRequests.size})")
                    SettingsGroupCard {
                        sentRequests.forEachIndexed { idx, sent ->
                            if (idx > 0) HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.85.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.95f))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                ProfileAvatar(photoUrl = sent.photoUrl, size = 38.dp)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(sent.name.ifBlank { "@${sent.handle}" }, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                                    Text("@${sent.handle}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = CircleShape
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                                        Text(
                                            text = stringResource(R.string.request_pending),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            }

            // Incoming Friend Requests
            if (requests.isNotEmpty() && !selectionMode) {
                Column {
                    Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                        SettingsSectionHeader("${stringResource(R.string.incoming_requests)} (${requests.size})")
                    }
                    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                        requests.forEachIndexed { idx, req ->
                            if (idx > 0) HorizontalDivider(modifier = Modifier.padding(start = 66.dp, end = 16.dp), thickness = 0.85.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.95f))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(req.name.ifBlank { "@${req.handle}" }, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                    if (req.handle.isNotBlank()) Text("@${req.handle}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                }
                                FilledIconButton(
                                    onClick = { scope.launch { contactsRepo.acceptRequest(req).onFailure { errorMsg = it.localizedMessage } } },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(Icons.Default.Check, contentDescription = stringResource(R.string.accept), modifier = Modifier.size(18.dp))
                                }
                                FilledTonalIconButton(
                                    onClick = { scope.launch { contactsRepo.declineRequest(req).onFailure { errorMsg = it.localizedMessage } } },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.decline), modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                        }
                    }
                }
            }

            // My Contacts List
            Column {
                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                    SettingsSectionHeader(stringResource(R.string.my_contacts))
                }
                if (contacts.isEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                        EmptyStateCard(
                            icon = Icons.Default.PeopleOutline,
                            title = stringResource(R.string.my_contacts),
                            subtitle = stringResource(R.string.no_contacts_yet)
                        )
                    }
                } else {
                    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(thickness = 0.85.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.9f))
                        contacts.forEachIndexed { idx, entry ->
                            if (idx > 0) HorizontalDivider(modifier = Modifier.padding(start = 72.dp, end = 16.dp), thickness = 0.85.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.95f))
                            val isSelected = entry.otherUid in selectedUids
                            val livePeer = peerProfiles[entry.otherUid]
                            val displayName = livePeer?.name?.takeIf { it.isNotBlank() } ?: entry.name.ifBlank { "@${entry.handle}" }
                            val displayHandle = livePeer?.handle?.takeIf { it.isNotBlank() } ?: entry.handle
                            val displayPhoto = livePeer?.photoUrl.orEmpty()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
                                        else Color.Transparent
                                    )
                                    .combinedClickable(
                                        onClick = {
                                            if (selectionMode) {
                                                selectedUids = if (isSelected) selectedUids - entry.otherUid else selectedUids + entry.otherUid
                                            } else {
                                                scope.launch {
                                                    contactsRepo.openOrCreateDirectChat(entry.otherUid, displayName)
                                                        .onSuccess { chatId -> onOpenChat(chatId) }
                                                }
                                            }
                                        },
                                        onLongClick = {
                                            selectionMode = true
                                            selectedUids = selectedUids + entry.otherUid
                                        }
                                    )
                                    .padding(horizontal = 16.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (selectionMode) {
                                    Checkbox(
                                        checked = isSelected,
                                        onCheckedChange = {
                                            selectedUids = if (isSelected) selectedUids - entry.otherUid else selectedUids + entry.otherUid
                                        },
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                ProfileAvatar(photoUrl = displayPhoto, size = 44.dp, isOnline = onlineMap[entry.otherUid] ?: false)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(displayName, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (displayHandle.isNotBlank()) Text("@$displayHandle", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (!selectionMode) {
                                    val myUid = authRepo.currentUser?.uid.orEmpty()
                                    val directChatId = if (myUid.isNotBlank() && entry.otherUid.isNotBlank()) {
                                        listOf(myUid, entry.otherUid).sorted().joinToString("_")
                                    } else ""
                                    var rowMenuExpanded by remember(entry.otherUid) { mutableStateOf(false) }
                                    IconButton(
                                        onClick = {
                                            if (directChatId.isNotBlank()) onStartCall(directChatId, false)
                                        },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Call,
                                            contentDescription = stringResource(R.string.audio_call),
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            if (directChatId.isNotBlank()) onStartCall(directChatId, true)
                                        },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Videocam,
                                            contentDescription = stringResource(R.string.video_call),
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Box {
                                        IconButton(
                                            onClick = { rowMenuExpanded = true },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.MoreVert,
                                                contentDescription = stringResource(R.string.more_options),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(19.dp)
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = rowMenuExpanded,
                                            onDismissRequest = { rowMenuExpanded = false }
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.open_chat)) },
                                                leadingIcon = { Icon(Icons.Default.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                                onClick = {
                                                    rowMenuExpanded = false
                                                    scope.launch {
                                                        contactsRepo.openOrCreateDirectChat(entry.otherUid, displayName)
                                                            .onSuccess { chatId -> onOpenChat(chatId) }
                                                    }
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.block)) },
                                                leadingIcon = { Icon(Icons.Default.Block, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                                onClick = {
                                                    rowMenuExpanded = false
                                                    blockTarget = entry
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) },
                                                leadingIcon = { Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp)) },
                                                onClick = {
                                                    rowMenuExpanded = false
                                                    pendingDeleteUids = listOf(entry.otherUid)
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        HorizontalDivider(thickness = 0.85.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.9f))
                        }
                    }
                }
            }

            if (blockedUsers.isNotEmpty() && !selectionMode) {
                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                    SettingsSectionHeader(stringResource(R.string.blocked_users))
                }
                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                SettingsGroupCard {
                    blockedUsers.forEachIndexed { idx, entry ->
                        if (idx > 0) HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.85.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.95f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.name.ifBlank { "@${entry.handle}" }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                if (entry.handle.isNotBlank()) Text("@${entry.handle}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { scope.launch { contactsRepo.unblockUser(entry.otherUid) } }) {
                                Text(stringResource(R.string.unblock))
                            }
                        }
                    }
                }
                }
            }
        }
        }
    }

    pendingDeleteUids?.let { toDelete ->
        AlertDialog(
            onDismissRequest = { pendingDeleteUids = null },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
            title = { Text(stringResource(R.string.delete_contacts_title), style = MaterialTheme.typography.titleMedium) },
            text = {
                Text(
                    text = stringResource(R.string.delete_contacts_msg, toDelete.size),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteUids = null }) { Text(stringResource(R.string.cancel)) }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteUids = null
                        selectionMode = false
                        selectedUids = emptySet()
                        scope.launch {
                            contactsRepo.deleteContacts(toDelete)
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

    blockTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { blockTarget = null },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
            title = { Text(stringResource(R.string.block_confirm_title), style = MaterialTheme.typography.titleMedium) },
            text = {
                Text(
                    text = stringResource(R.string.block_confirm_msg, target.name.ifBlank { "@${target.handle}" }),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            dismissButton = {
                TextButton(onClick = { blockTarget = null }) { Text(stringResource(R.string.cancel)) }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch { contactsRepo.blockUser(target) }
                        blockTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.block))
                }
            }
        )
    }

    if (showQrDialog && myHandle.isNotBlank()) {
        QrCodeDialog(handle = myHandle, onDismiss = { showQrDialog = false })
    }
}

@Composable
fun QrCodeDialog(
    handle: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    val inviteLink = "https://vm-communication.app/invite/@$handle"
    val qrBitmap = remember(inviteLink) { QrCodeGenerator.generate(inviteLink, 420) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(stringResource(R.string.my_qr), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = CircleShape) {
                    Text(
                        text = "@$handle",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp)
                    )
                }
                if (qrBitmap != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color.White)
                            .padding(14.dp)
                    ) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = stringResource(R.string.my_qr),
                            modifier = Modifier.size(184.dp)
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.contacts_empty_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(inviteLink))
                            copied = true
                        },
                        shape = CircleShape,
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(stringResource(R.string.copy_link), maxLines = 1, style = MaterialTheme.typography.labelMedium)
                    }
                    Button(
                        onClick = {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, inviteLink)
                            }
                            context.startActivity(Intent.createChooser(sendIntent, null))
                        },
                        shape = CircleShape,
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(stringResource(R.string.share_invite), maxLines = 1, style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (copied) {
                    Text(stringResource(R.string.link_copied), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}
