package com.vmapps.communication.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.ui.graphics.Color
import com.vmapps.communication.data.PresenceManager
import kotlinx.coroutines.delay
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vmapps.communication.R
import com.vmapps.communication.data.AccessConfig
import com.vmapps.communication.data.AccessControlRepository
import com.vmapps.communication.data.UserAccessRecord
import com.vmapps.communication.ui.components.ProfileAvatar
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class AdminSortMode {
    PENDING_FIRST, NEWEST_FIRST, NAME_AZ
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminPanelScreen(
    ownerUid: String,
    accessRepo: AccessControlRepository,
    presenceManager: PresenceManager,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current
    var inputReady by remember { mutableStateOf(false) }

    // 400ms Ghost-Tap Guard: absorb stray 8th tap right as the panel opens
    LaunchedEffect(Unit) {
        delay(400)
        inputReady = true
    }

    // Background Auto-Lock: automatically lock & close panel when app goes to background or screen locks
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                onBack()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val config by remember { accessRepo.observeAccessConfig() }.collectAsState(initial = AccessConfig())
    val usersFlow = remember { accessRepo.observeAllUsers() }
    var isInitialLoading by remember { mutableStateOf(true) }
    var isRefreshing by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }
    val users by remember(refreshTick) { usersFlow }.collectAsState(initial = emptyList())
    LaunchedEffect(users) {
        if (users.isNotEmpty()) isInitialLoading = false
    }
    LaunchedEffect(Unit) {
        delay(1200)
        isInitialLoading = false
    }
    val userIdsKey = remember(users) { users.map { it.uid }.sorted() }
    val presenceMap by remember(userIdsKey) {
        presenceManager.observePresenceDetailsMap(userIdsKey)
    }.collectAsState(initial = emptyMap())

    var filter by remember { mutableStateOf("all") }
    var searchQuery by remember { mutableStateOf("") }
    var sortMode by remember { mutableStateOf(AdminSortMode.PENDING_FIRST) }
    var showSortMenu by remember { mutableStateOf(false) }
    var expandedUid by remember { mutableStateOf<String?>(null) }

    var multiSelectMode by remember { mutableStateOf(false) }
    var selectedUids by remember { mutableStateOf<Set<String>>(emptySet()) }

    var confirmSuspendUser by remember { mutableStateOf<UserAccessRecord?>(null) }
    var confirmDeleteUsers by remember { mutableStateOf<List<UserAccessRecord>>(emptyList()) }

    val updatedMsg = stringResource(R.string.admin_action_done)
    val failedMsg = stringResource(R.string.admin_action_failed)
    val undoLabel = stringResource(R.string.admin_undo)
    val uidCopiedMsg = stringResource(R.string.admin_uid_copied)
    val bulkDoneTemplate = stringResource(R.string.admin_bulk_done)

    val pendingCount = remember(users) { users.count { it.accessStatus == "pending" && it.uid != ownerUid } }
    val approvedCount = remember(users) { users.count { it.accessStatus == "approved" || it.uid == ownerUid } }
    val suspendedCount = remember(users) { users.count { it.accessStatus == "suspended" && it.uid != ownerUid } }

    // Detect duplicate handles (case-insensitive) to highlight stale accounts
    val duplicateHandles = remember(users) {
        users.mapNotNull { it.handle.trim().lowercase().takeIf(String::isNotBlank) }
            .groupingBy { it }
            .eachCount()
            .filterValues { it > 1 }
            .keys
    }

    val filteredUsers = remember(users, filter, searchQuery, sortMode, ownerUid) {
        val byFilter = when (filter) {
            "pending" -> users.filter { it.accessStatus == "pending" && it.uid != ownerUid }
            "approved" -> users.filter { it.accessStatus == "approved" || it.uid == ownerUid }
            "suspended" -> users.filter { it.accessStatus == "suspended" && it.uid != ownerUid }
            else -> users
        }
        val q = searchQuery.trim().lowercase()
        val bySearch = if (q.isBlank()) {
            byFilter
        } else {
            byFilter.filter {
                it.name.lowercase().contains(q) ||
                    it.handle.lowercase().contains(q) ||
                    it.uid.lowercase().contains(q)
            }
        }
        val comparator = when (sortMode) {
            AdminSortMode.PENDING_FIRST -> compareBy<UserAccessRecord>(
                { if (it.uid == ownerUid) -1 else 0 },
                {
                    when (it.accessStatus) {
                        "pending" -> 0
                        "approved" -> 1
                        else -> 2
                    }
                },
                { it.name.lowercase() }
            )
            AdminSortMode.NEWEST_FIRST -> compareBy<UserAccessRecord>(
                { if (it.uid == ownerUid) -1 else 0 }
            ).thenByDescending { it.createdAt }
            AdminSortMode.NAME_AZ -> compareBy<UserAccessRecord>(
                { if (it.uid == ownerUid) -1 else 0 },
                { it.name.ifBlank { it.handle }.lowercase() }
            )
        }
        bySearch.sortedWith(comparator)
    }

    val selectableUsers = remember(filteredUsers, ownerUid) {
        filteredUsers.filter { it.uid != ownerUid }
    }

    fun applySingleUpdateWithUndo(
        user: UserAccessRecord,
        newStatus: String,
        newChat: Boolean,
        newCall: Boolean,
        newVideo: Boolean
    ) {
        val prev = user
        scope.launch {
            accessRepo.updateUserAccess(user.uid, newStatus, newChat, newCall, newVideo)
                .onSuccess {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    val result = snackbarHostState.showSnackbar(
                        message = updatedMsg,
                        actionLabel = if (prev.accessStatus != newStatus) undoLabel else null,
                        duration = SnackbarDuration.Short
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        accessRepo.updateUserAccess(
                            prev.uid,
                            prev.accessStatus,
                            prev.allowChat,
                            prev.allowCall,
                            prev.allowVideo
                        )
                    }
                }
                .onFailure {
                    Toast.makeText(context, failedMsg, Toast.LENGTH_SHORT).show()
                }
        }
    }

    fun exitMultiSelect() {
        multiSelectMode = false
        selectedUids = emptySet()
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    if (multiSelectMode) {
                        Text(
                            text = stringResource(R.string.selected_count, selectedUids.size),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    } else {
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
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { if (multiSelectMode) exitMultiSelect() else onBack() }) {
                        Icon(
                            imageVector = if (multiSelectMode) Icons.Default.Close else Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back)
                        )
                    }
                },
                actions = {
                    if (multiSelectMode) {
                        IconButton(
                            onClick = {
                                val allIds = selectableUsers.map { it.uid }.toSet()
                                selectedUids = if (selectedUids.size == allIds.size && allIds.isNotEmpty()) emptySet() else allIds
                            }
                        ) {
                            Icon(Icons.Default.SelectAll, contentDescription = stringResource(R.string.select_all))
                        }
                    } else {
                        Box {
                            IconButton(onClick = { showSortMenu = true }) {
                                Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = stringResource(R.string.admin_sort))
                            }
                            DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.admin_sort_pending)) },
                                    leadingIcon = {
                                        if (sortMode == AdminSortMode.PENDING_FIRST) Icon(Icons.Default.Check, null)
                                    },
                                    onClick = {
                                        sortMode = AdminSortMode.PENDING_FIRST
                                        showSortMenu = false
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.admin_sort_newest)) },
                                    leadingIcon = {
                                        if (sortMode == AdminSortMode.NEWEST_FIRST) Icon(Icons.Default.Check, null)
                                    },
                                    onClick = {
                                        sortMode = AdminSortMode.NEWEST_FIRST
                                        showSortMenu = false
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.admin_sort_name)) },
                                    leadingIcon = {
                                        if (sortMode == AdminSortMode.NAME_AZ) Icon(Icons.Default.Check, null)
                                    },
                                    onClick = {
                                        sortMode = AdminSortMode.NAME_AZ
                                        showSortMenu = false
                                    }
                                )
                            }
                        }
                        IconButton(onClick = { multiSelectMode = true }) {
                            Icon(Icons.Default.Checklist, contentDescription = stringResource(R.string.select_items))
                        }
                        val lockedMsg = stringResource(R.string.admin_panel_locked)
                        IconButton(onClick = {
                            Toast.makeText(context, lockedMsg, Toast.LENGTH_SHORT).show()
                            onBack()
                        }) {
                            Icon(Icons.Default.Lock, contentDescription = stringResource(R.string.admin_lock_exit))
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        bottomBar = {
            AnimatedVisibility(
                visible = multiSelectMode && selectedUids.isNotEmpty(),
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 4.dp,
                    shadowElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .navigationBarsPadding()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val targets = selectedUids.toList()
                        val selectedRecords = users.filter { it.uid in selectedUids && it.uid != ownerUid }
                        val anyVideoOff = selectedRecords.any { !it.allowVideo }

                        FilledTonalButton(
                            onClick = {
                                scope.launch {
                                    accessRepo.bulkUpdateStatus(targets, "approved", true, true, true)
                                        .onSuccess {
                                            Toast.makeText(context, String.format(bulkDoneTemplate, targets.size), Toast.LENGTH_SHORT).show()
                                            exitMultiSelect()
                                        }
                                        .onFailure { Toast.makeText(context, failedMsg, Toast.LENGTH_SHORT).show() }
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Icon(Icons.Default.CheckCircle, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.admin_approve_btn), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        FilledTonalButton(
                            onClick = {
                                scope.launch {
                                    accessRepo.bulkSetVideo(targets, anyVideoOff)
                                        .onSuccess {
                                            Toast.makeText(context, String.format(bulkDoneTemplate, targets.size), Toast.LENGTH_SHORT).show()
                                            exitMultiSelect()
                                        }
                                        .onFailure { Toast.makeText(context, failedMsg, Toast.LENGTH_SHORT).show() }
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Icon(if (anyVideoOff) Icons.Default.Videocam else Icons.Default.VideocamOff, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                stringResource(if (anyVideoOff) R.string.admin_video_on else R.string.admin_video_off),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    accessRepo.bulkUpdateStatus(targets, "suspended", false, false, false)
                                        .onSuccess {
                                            Toast.makeText(context, String.format(bulkDoneTemplate, targets.size), Toast.LENGTH_SHORT).show()
                                            exitMultiSelect()
                                        }
                                        .onFailure { Toast.makeText(context, failedMsg, Toast.LENGTH_SHORT).show() }
                                }
                            }
                        ) {
                            Icon(Icons.Default.Block, contentDescription = stringResource(R.string.admin_suspend_btn), tint = MaterialTheme.colorScheme.error)
                        }
                        IconButton(onClick = { confirmDeleteUsers = selectedRecords }) {
                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.delete), tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Master Toggle Card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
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
                            text = if (config.requireApproval) {
                                stringResource(R.string.admin_active_summary, approvedCount, pendingCount)
                            } else {
                                stringResource(R.string.admin_require_approval_sub)
                            },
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

            // 4-Box KPI Summary & Filter Strip (Zero clipping)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                KpiFilterCard(
                    label = stringResource(R.string.filter_all),
                    count = users.size,
                    selected = filter == "all",
                    modifier = Modifier.weight(1f),
                    onClick = { filter = "all" }
                )
                KpiFilterCard(
                    label = stringResource(R.string.admin_pending),
                    count = pendingCount,
                    selected = filter == "pending",
                    highlightColor = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.weight(1f),
                    onClick = { filter = "pending" }
                )
                KpiFilterCard(
                    label = stringResource(R.string.admin_approved),
                    count = approvedCount,
                    selected = filter == "approved",
                    highlightColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                    onClick = { filter = "approved" }
                )
                KpiFilterCard(
                    label = stringResource(R.string.admin_blocked),
                    count = suspendedCount,
                    selected = filter == "suspended",
                    highlightColor = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                    onClick = { filter = "suspended" }
                )
            }

            // Live Search Bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = {
                    Text(
                        stringResource(R.string.admin_search_hint),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                textStyle = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth()
            )

            // 1-Tap Approve All Pending banner
            AnimatedVisibility(visible = pendingCount > 0 && !multiSelectMode) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.admin_pending_banner, pendingCount),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                val pendingIds = users.filter { it.accessStatus == "pending" && it.uid != ownerUid }.map { it.uid }
                                scope.launch {
                                    accessRepo.bulkUpdateStatus(pendingIds, "approved", true, true, true)
                                        .onSuccess { Toast.makeText(context, String.format(bulkDoneTemplate, pendingIds.size), Toast.LENGTH_SHORT).show() }
                                        .onFailure { Toast.makeText(context, failedMsg, Toast.LENGTH_SHORT).show() }
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Icon(Icons.Default.DoneAll, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.admin_approve_all), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = {
                    scope.launch {
                        isRefreshing = true
                        refreshTick++
                        delay(450)
                        isRefreshing = false
                    }
                },
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) {
                if (isInitialLoading && users.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else if (filteredUsers.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.admin_no_users_found),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 24.dp)
                    ) {
                        items(filteredUsers, key = { it.uid }) { user ->
                            val isOwner = user.uid == ownerUid
                            val isDuplicate = user.handle.trim().lowercase() in duplicateHandles
                            val isExpanded = expandedUid == user.uid && !multiSelectMode
                            val isSelected = user.uid in selectedUids
                            val presence = presenceMap[user.uid] ?: (false to 0L)

                            CompactAdminUserRow(
                                user = user,
                                isOwner = isOwner,
                                isDuplicate = isDuplicate,
                                isExpanded = isExpanded,
                                multiSelectMode = multiSelectMode,
                                isSelected = isSelected,
                                isOnline = presence.first,
                                lastSeen = presence.second,
                                onRowClick = {
                                if (multiSelectMode) {
                                    if (!isOwner) {
                                        selectedUids = if (isSelected) selectedUids - user.uid else selectedUids + user.uid
                                    }
                                } else {
                                    expandedUid = if (isExpanded) null else user.uid
                                }
                            },
                            onCopyUid = {
                                clipboard.setText(AnnotatedString(user.uid))
                                Toast.makeText(context, uidCopiedMsg, Toast.LENGTH_SHORT).show()
                            },
                            onToggleFeature = { chat, call, video ->
                                applySingleUpdateWithUndo(user, user.accessStatus, chat, call, video)
                            },
                            onApprove = {
                                applySingleUpdateWithUndo(user, "approved", true, true, true)
                            },
                            onRequestSuspend = { confirmSuspendUser = user },
                                onRequestDelete = { confirmDeleteUsers = listOf(user) }
                            )
                        }
                    }
                }
            }
        }
    }

        if (!inputReady) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent().changes.forEach { it.consume() }
                            }
                        }
                    }
            )
        }
    }

    // Confirm single Suspend dialog
    confirmSuspendUser?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmSuspendUser = null },
            title = { Text(stringResource(R.string.admin_confirm_suspend_title)) },
            text = {
                Text(stringResource(R.string.admin_confirm_suspend_msg, target.name.ifBlank { target.handle.ifBlank { target.uid.take(8) } }))
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmSuspendUser = null
                        applySingleUpdateWithUndo(target, "suspended", false, false, false)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.admin_suspend_btn))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmSuspendUser = null }) {
                    Text(stringResource(R.string.admin_cancel))
                }
            }
        )
    }

    // Confirm Delete profile(s) dialog
    if (confirmDeleteUsers.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { confirmDeleteUsers = emptyList() },
            title = { Text(stringResource(R.string.admin_confirm_delete_title)) },
            text = {
                Text(stringResource(R.string.admin_confirm_delete_msg, confirmDeleteUsers.size))
            },
            confirmButton = {
                Button(
                    onClick = {
                        val toDelete = confirmDeleteUsers
                        confirmDeleteUsers = emptyList()
                        scope.launch {
                            accessRepo.deleteUserProfiles(toDelete)
                                .onSuccess {
                                    Toast.makeText(context, String.format(bulkDoneTemplate, toDelete.size), Toast.LENGTH_SHORT).show()
                                    exitMultiSelect()
                                }
                                .onFailure { Toast.makeText(context, failedMsg, Toast.LENGTH_SHORT).show() }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteUsers = emptyList() }) {
                    Text(stringResource(R.string.admin_cancel))
                }
            }
        )
    }
}

@Composable
private fun KpiFilterCard(
    label: String,
    count: Int,
    selected: Boolean,
    modifier: Modifier = Modifier,
    highlightColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) highlightColor.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (selected) 1.2.dp else 0.6.dp,
            color = if (selected) highlightColor else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        ),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (selected) highlightColor else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) highlightColor else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CompactAdminUserRow(
    user: UserAccessRecord,
    isOwner: Boolean,
    isDuplicate: Boolean,
    isExpanded: Boolean,
    multiSelectMode: Boolean,
    isSelected: Boolean,
    isOnline: Boolean,
    lastSeen: Long,
    onRowClick: () -> Unit,
    onCopyUid: () -> Unit,
    onToggleFeature: (chat: Boolean, call: Boolean, video: Boolean) -> Unit,
    onApprove: () -> Unit,
    onRequestSuspend: () -> Unit,
    onRequestDelete: () -> Unit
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

    val joinedText = remember(user.createdAt) {
        if (user.createdAt <= 0L) "" else SimpleDateFormat("dd MMM", Locale.getDefault()).format(Date(user.createdAt))
    }
    val lastSeenFormatted = remember(lastSeen) {
        if (lastSeen <= 0L) "" else SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(lastSeen))
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isSelected || isExpanded) 1.dp else 0.6.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onRowClick)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (multiSelectMode) {
                    Checkbox(
                        checked = isSelected,
                        enabled = !isOwner,
                        onCheckedChange = { onRowClick() },
                        modifier = Modifier.size(22.dp)
                    )
                }
                ProfileAvatar(photoUrl = user.photoUrl, size = 38.dp, isOnline = isOnline)
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = user.name.ifBlank { user.handle.ifBlank { user.uid.take(8) } },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isDuplicate && !isOwner) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                                shape = CircleShape
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Icon(Icons.Default.Warning, null, modifier = Modifier.size(10.dp), tint = MaterialTheme.colorScheme.onErrorContainer)
                                    Text(
                                        text = stringResource(R.string.admin_duplicate_handle),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }
                    }
                    val onlineLabel = stringResource(R.string.status_online)
                    val lastSeenLabel = if (lastSeenFormatted.isNotBlank()) stringResource(R.string.status_last_seen, lastSeenFormatted) else ""
                    Text(
                        text = buildString {
                            if (user.handle.isNotBlank()) append("@${user.handle}") else append(user.uid.take(8))
                            if (isOnline) {
                                append(" · $onlineLabel")
                            } else if (lastSeenLabel.isNotBlank()) {
                                append(" · $lastSeenLabel")
                            } else if (joinedText.isNotBlank()) {
                                append(" · $joinedText")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isOnline) Color(0xFF22C55E) else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(color = badgeColor, shape = CircleShape) {
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = badgeTextColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                if (!multiSelectMode) {
                    Icon(
                        imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(
                    modifier = Modifier.padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                    // UID & Join Date meta row
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "UID: ${user.uid.take(6)}…${user.uid.takeLast(4)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        if (joinedText.isNotBlank()) {
                            Text(
                                text = stringResource(R.string.admin_joined_date, joinedText),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = onCopyUid, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.ContentCopy, contentDescription = stringResource(R.string.copy_message), modifier = Modifier.size(14.dp))
                        }
                    }

                    if (!isOwner) {
                        // Crisp feature toggles with unmistakable ON/OFF icons
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            FeatureToggleChip(
                                label = stringResource(R.string.chats),
                                enabled = user.allowChat,
                                modifier = Modifier.weight(1f),
                                onClick = { onToggleFeature(!user.allowChat, user.allowCall, user.allowVideo) }
                            )
                            FeatureToggleChip(
                                label = stringResource(R.string.audio_call),
                                enabled = user.allowCall,
                                modifier = Modifier.weight(1f),
                                onClick = { onToggleFeature(user.allowChat, !user.allowCall, user.allowVideo) }
                            )
                            FeatureToggleChip(
                                label = stringResource(R.string.video_call),
                                enabled = user.allowVideo,
                                modifier = Modifier.weight(1f),
                                onClick = { onToggleFeature(user.allowChat, user.allowCall, !user.allowVideo) }
                            )
                        }

                        // Compact, safe action buttons
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (user.accessStatus != "approved") {
                                Button(
                                    onClick = onApprove,
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp),
                                    modifier = Modifier.weight(1f).height(36.dp)
                                ) {
                                    Icon(Icons.Default.CheckCircle, null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(stringResource(R.string.admin_approve_btn), style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            if (user.accessStatus != "suspended") {
                                OutlinedButton(
                                    onClick = onRequestSuspend,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    contentPadding = PaddingValues(horizontal = 12.dp),
                                    modifier = Modifier.weight(1f).height(36.dp)
                                ) {
                                    Icon(Icons.Default.Block, null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(stringResource(R.string.admin_suspend_btn), style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            IconButton(
                                onClick = onRequestDelete,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.delete), tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeatureToggleChip(
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (enabled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 0.8.dp,
            color = if (enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        ),
        modifier = modifier.height(34.dp).clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = if (enabled) Icons.Default.Check else Icons.Default.Close,
                contentDescription = null,
                tint = if (enabled) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(13.dp)
            )
            Spacer(Modifier.width(3.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (enabled) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
