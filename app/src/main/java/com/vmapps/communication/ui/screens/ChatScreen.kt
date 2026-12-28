package com.vmapps.communication.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import android.widget.Toast
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vmapps.communication.R
import com.vmapps.communication.chat.ChatRepository
import com.vmapps.communication.data.ChatMessage
import com.vmapps.communication.data.PresenceManager
import com.vmapps.communication.ui.components.SoftTextField
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(
    chatId: String,
    currentUid: String,
    chatRepo: ChatRepository,
    hideReadReceipts: Boolean = false,
    onBack: () -> Unit,
    onStartCall: (isVideo: Boolean) -> Unit = {}
) {
    val presenceManager = remember { PresenceManager() }
    val otherUid = remember(chatId, currentUid) {
        chatId.split("_").firstOrNull { it.isNotBlank() && it != currentUid }.orEmpty()
    }

    val messages by chatRepo.observeMessages(chatId).collectAsState(initial = emptyList())
    val peerTitle by chatRepo.observeChatTitle(chatId, currentUid).collectAsState(initial = "")
    val peerOnlineState by remember(otherUid) {
        presenceManager.observeOnline(otherUid)
    }.collectAsState(initial = false to 0L)
    val peerTyping by remember(chatId, otherUid) {
        presenceManager.observeTyping(chatId, otherUid)
    }.collectAsState(initial = false)
    val peerLastReadAt by remember(chatId, otherUid) {
        chatRepo.observePeerLastReadAt(chatId, otherUid)
    }.collectAsState(initial = 0L)

    var input by remember { mutableStateOf("") }
    var replyingTo by remember { mutableStateOf<ChatMessage?>(null) }
    var editingMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var selectedMessage by remember { mutableStateOf<ChatMessage?>(null) }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val copiedMsg = stringResource(R.string.message_copied)
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val visibleMessages = remember(messages, currentUid) {
        messages.filter { currentUid !in it.deletedFor }
    }

    LaunchedEffect(chatId, currentUid, messages.size, hideReadReceipts) {
        chatRepo.markChatRead(chatId, currentUid, sendReadReceipt = !hideReadReceipts)
    }

    LaunchedEffect(visibleMessages.size) {
        if (visibleMessages.isNotEmpty()) {
            runCatching { listState.animateScrollToItem(visibleMessages.lastIndex) }
        }
    }

    // Debounced typing indicator broadcast
    LaunchedEffect(input, chatId, currentUid) {
        if (chatId.isBlank() || currentUid.isBlank()) return@LaunchedEffect
        if (input.isNotBlank()) {
            presenceManager.setTyping(chatId, currentUid, true)
            delay(2500L)
            presenceManager.setTyping(chatId, currentUid, false)
        } else {
            presenceManager.setTyping(chatId, currentUid, false)
        }
    }

    DisposableEffect(chatId, currentUid) {
        onDispose {
            if (chatId.isNotBlank() && currentUid.isNotBlank()) {
                presenceManager.setTyping(chatId, currentUid, false)
            }
        }
    }

    val isOnline = peerOnlineState.first
    val lastSeenMs = peerOnlineState.second
    val subtitleText = when {
        peerTyping -> stringResource(R.string.typing_indicator)
        isOnline -> stringResource(R.string.status_online)
        lastSeenMs > 0L -> stringResource(
            R.string.status_last_seen,
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(lastSeenMs))
        )
        else -> ""
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = peerTitle.ifBlank { stringResource(R.string.chats) },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        if (subtitleText.isNotBlank()) {
                            Text(
                                text = subtitleText,
                                style = MaterialTheme.typography.labelSmall,
                                color = when {
                                    peerTyping -> MaterialTheme.colorScheme.primary
                                    isOnline -> Color(0xFF22C55E)
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    IconButton(onClick = { onStartCall(false) }) {
                        Icon(Icons.Default.Call, contentDescription = stringResource(R.string.audio_call))
                    }
                    IconButton(onClick = { onStartCall(true) }) {
                        Icon(Icons.Default.Videocam, contentDescription = stringResource(R.string.video_call))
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
                .imePadding()
                .navigationBarsPadding()
        ) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(visibleMessages, key = { it.id }) { msg ->
                    val isMine = msg.senderId == currentUid
                    val isRead = isMine && peerLastReadAt > 0L && msg.createdAt <= peerLastReadAt
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = if (isMine) Alignment.CenterEnd else Alignment.CenterStart
                    ) {
                        Surface(
                            color = if (isMine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(
                                topStart = 18.dp,
                                topEnd = 18.dp,
                                bottomStart = if (isMine) 18.dp else 4.dp,
                                bottomEnd = if (isMine) 4.dp else 18.dp
                            ),
                            modifier = Modifier
                                .widthIn(max = 300.dp)
                                .combinedClickable(
                                    onClick = {},
                                    onLongClick = { selectedMessage = msg }
                                )
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                                if (!msg.replyToText.isNullOrBlank()) {
                                    Text(
                                        text = msg.replyToText,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontStyle = FontStyle.Italic,
                                        color = (if (isMine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant).copy(alpha = 0.78f)
                                    )
                                    Spacer(Modifier.height(3.dp))
                                }
                                Text(
                                    text = if (msg.deletedForEveryone) stringResource(R.string.message_deleted) else msg.text,
                                    color = if (isMine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    fontStyle = if (msg.deletedForEveryone) FontStyle.Italic else FontStyle.Normal
                                )
                                if (msg.reactions.isNotEmpty()) {
                                    Text(
                                        text = msg.reactions.values.joinToString(" "),
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                Spacer(Modifier.height(2.dp))
                                Row(
                                    modifier = Modifier.align(Alignment.End),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (msg.editedAt != null && !msg.deletedForEveryone) {
                                        Text(
                                            text = stringResource(R.string.edited),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = (if (isMine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant).copy(alpha = 0.7f)
                                        )
                                    }
                                    Text(
                                        text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(msg.createdAt)),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = (if (isMine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant).copy(alpha = 0.72f)
                                    )
                                    if (isMine && !msg.deletedForEveryone) {
                                        Icon(
                                            imageVector = if (isRead) Icons.Default.DoneAll else Icons.Default.Done,
                                            contentDescription = null,
                                            tint = if (isRead) Color(0xFFBAE6FD) else MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.72f),
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (editingMessage != null) {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${stringResource(R.string.editing_message)}: ${editingMessage!!.text}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { editingMessage = null; input = "" }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            if (replyingTo != null) {
                Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${stringResource(R.string.reply)}: ${replyingTo!!.text}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { replyingTo = null }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SoftTextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = stringResource(R.string.type_message),
                        singleLine = false,
                        maxLines = 4,
                        modifier = Modifier.weight(1f)
                    )
                    FilledIconButton(
                        onClick = {
                            val text = input
                            val editTarget = editingMessage
                            val replyText = replyingTo?.text
                            input = ""
                            replyingTo = null
                            editingMessage = null
                            presenceManager.setTyping(chatId, currentUid, false)
                            scope.launch {
                                if (editTarget != null) {
                                    chatRepo.editMessage(chatId, editTarget.id, text)
                                } else {
                                    chatRepo.sendMessage(chatId, currentUid, text, replyText)
                                }
                            }
                        },
                        enabled = input.isNotBlank(),
                        shape = CircleShape,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.send))
                    }
                }
            }
        }
    }

    if (selectedMessage != null) {
        val msg = selectedMessage!!
        AlertDialog(
            onDismissRequest = { selectedMessage = null },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
            title = { Text(msg.text.take(40), style = MaterialTheme.typography.titleMedium) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("👍", "❤️", "😂", "🙏").forEach { emoji ->
                            FilledTonalButton(
                                onClick = {
                                    scope.launch { chatRepo.toggleReaction(chatId, msg.id, currentUid, emoji) }
                                    selectedMessage = null
                                },
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) { Text(emoji) }
                        }
                    }
                    TextButton(onClick = {
                        replyingTo = msg
                        selectedMessage = null
                    }) { Text(stringResource(R.string.reply)) }
                    if (!msg.deletedForEveryone && msg.text.isNotBlank()) {
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(msg.text))
                            Toast.makeText(context, copiedMsg, Toast.LENGTH_SHORT).show()
                            selectedMessage = null
                        }) { Text(stringResource(R.string.copy_message)) }
                    }
                    TextButton(onClick = {
                        scope.launch { chatRepo.deleteForMe(chatId, msg.id, currentUid) }
                        selectedMessage = null
                    }) { Text(stringResource(R.string.delete_for_me)) }
                    if (msg.senderId == currentUid && !msg.deletedForEveryone) {
                        TextButton(onClick = {
                            replyingTo = null
                            editingMessage = msg
                            input = msg.text
                            selectedMessage = null
                        }) { Text(stringResource(R.string.edit_message)) }
                        TextButton(onClick = {
                            scope.launch { chatRepo.deleteForEveryone(chatId, msg.id) }
                            selectedMessage = null
                        }) { Text(stringResource(R.string.delete_for_everyone), color = MaterialTheme.colorScheme.error) }
                    }
                }
            },
            confirmButton = {}
        )
    }
}
