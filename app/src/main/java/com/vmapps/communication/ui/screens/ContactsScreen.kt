package com.vmapps.communication.ui.screens

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PeopleOutline
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.vmapps.communication.R
import com.vmapps.communication.auth.AuthRepository
import com.vmapps.communication.chat.QrCodeGenerator
import com.vmapps.communication.data.ContactsRepository
import com.vmapps.communication.data.UserProfile
import com.vmapps.communication.ui.components.EmptyStateCard
import com.vmapps.communication.ui.components.SettingsGroupCard
import com.vmapps.communication.ui.components.SettingsSectionHeader
import com.vmapps.communication.ui.components.SoftTextField
import com.vmapps.communication.ui.components.VmBottomBar
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactsScreen(
    authRepo: AuthRepository,
    contactsRepo: ContactsRepository,
    onOpenTab: (String) -> Unit,
    onOpenChat: (chatId: String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var myHandle by remember { mutableStateOf("") }
    var searchInput by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var foundUser by remember { mutableStateOf<UserProfile?>(null) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var showQrDialog by remember { mutableStateOf(false) }

    val requests by contactsRepo.observeIncomingRequests().collectAsState(initial = emptyList())
    val contacts by contactsRepo.observeMyContacts().collectAsState(initial = emptyList())
    val blockedUsers by contactsRepo.observeBlockedUsers().collectAsState(initial = emptyList())
    var blockTarget by remember { mutableStateOf<ContactEntry?>(null) }

    val notFoundText = stringResource(R.string.user_not_found)
    val selfText = stringResource(R.string.cannot_add_self)
    val reqSentText = stringResource(R.string.request_sent)

    LaunchedEffect(Unit) {
        authRepo.fetchMyProfile().onSuccess { p ->
            myHandle = p?.handle.orEmpty()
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
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.contacts),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                },
                actions = {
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
        },
        bottomBar = {
            VmBottomBar(currentRoute = "contacts", onNavigate = onOpenTab)
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Handle Search Bar
            SettingsGroupCard {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                            modifier = Modifier.height(50.dp)
                        ) {
                            Text(stringResource(R.string.search_btn))
                        }
                    }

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
                                Button(
                                    onClick = {
                                        scope.launch {
                                            contactsRepo.sendFriendRequest(target)
                                                .onSuccess {
                                                    statusMsg = "$reqSentText (@${target.handle})"
                                                    foundUser = null
                                                    searchInput = ""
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

            // Incoming Friend Requests
            if (requests.isNotEmpty()) {
                Column {
                    SettingsSectionHeader("${stringResource(R.string.incoming_requests)} (${requests.size})")
                    SettingsGroupCard {
                        requests.forEachIndexed { idx, req ->
                            if (idx > 0) HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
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
                                    onClick = { scope.launch { contactsRepo.acceptRequest(req) } },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(Icons.Default.Check, contentDescription = stringResource(R.string.accept), modifier = Modifier.size(18.dp))
                                }
                                FilledTonalIconButton(
                                    onClick = { scope.launch { contactsRepo.declineRequest(req) } },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.decline), modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }

            // My Contacts List
            Column {
                SettingsSectionHeader(stringResource(R.string.my_contacts))
                if (contacts.isEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    EmptyStateCard(
                        icon = Icons.Default.PeopleOutline,
                        title = stringResource(R.string.my_contacts),
                        subtitle = stringResource(R.string.no_contacts_yet)
                    )
                } else {
                    SettingsGroupCard {
                        contacts.forEachIndexed { idx, entry ->
                            if (idx > 0) HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        scope.launch {
                                            contactsRepo.openOrCreateDirectChat(entry.otherUid, entry.name.ifBlank { "@${entry.handle}" })
                                                .onSuccess { chatId -> onOpenChat(chatId) }
                                        }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(entry.name.ifBlank { "@${entry.handle}" }, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                    if (entry.handle.isNotBlank()) Text("@${entry.handle}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(Icons.Default.ChatBubbleOutline, contentDescription = stringResource(R.string.open_chat), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                IconButton(
                                    onClick = { blockTarget = entry },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Block,
                                        contentDescription = stringResource(R.string.block),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (blockedUsers.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.blocked_users),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                item {
                    SettingsGroupCard {
                        blockedUsers.forEachIndexed { idx, entry ->
                            if (idx > 0) HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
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

    if (blockTarget != null) {
        val target = blockTarget!!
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
