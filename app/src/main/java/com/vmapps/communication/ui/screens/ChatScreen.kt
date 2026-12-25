package com.vmapps.communication.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import com.vmapps.communication.R
import com.vmapps.communication.chat.ChatRepository
import com.vmapps.communication.data.ChatMessage
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(chatId: String, currentUid: String, chatRepo: ChatRepository) {
    val messages by chatRepo.observeMessages(chatId).collectAsState(initial = emptyList())
    var input by remember { mutableStateOf("") }
    var replyingTo by remember { mutableStateOf<ChatMessage?>(null) }
    var selectedMessage by remember { mutableStateOf<ChatMessage?>(null) }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.chats)) }) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(messages.filter { currentUid !in it.deletedFor }, key = { it.id }) { msg ->
                    val isMine = msg.senderId == currentUid
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = if (isMine) Alignment.CenterEnd else Alignment.CenterStart
                    ) {
                        Surface(
                            color = if (isMine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.combinedClickable(
                                onClick = {},
                                onLongClick = { selectedMessage = msg }
                            )
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                if (!msg.replyToText.isNullOrBlank()) {
                                    Text(
                                        text = msg.replyToText,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontStyle = FontStyle.Italic,
                                        color = (if (isMine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant).copy(alpha = 0.75f)
                                    )
                                    Spacer(Modifier.height(2.dp))
                                }
                                Text(
                                    text = if (msg.deletedForEveryone) stringResource(R.string.message_deleted) else msg.text,
                                    color = if (isMine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontStyle = if (msg.deletedForEveryone) FontStyle.Italic else FontStyle.Normal
                                )
                                if (msg.editedAt != null && !msg.deletedForEveryone) {
                                    Text(
                                        text = stringResource(R.string.edited),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = (if (isMine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant).copy(alpha = 0.7f)
                                    )
                                }
                                if (msg.reactions.isNotEmpty()) {
                                    Text(
                                        text = msg.reactions.values.joinToString(" "),
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (replyingTo != null) {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "${stringResource(R.string.reply)}: ${replyingTo!!.text}",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { replyingTo = null }) {
                            Icon(Icons.Default.Close, contentDescription = null)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text(stringResource(R.string.type_message)) },
                    modifier = Modifier.weight(1f),
                    maxLines = 4
                )
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = {
                        val text = input
                        val replyText = replyingTo?.text
                        input = ""
                        replyingTo = null
                        scope.launch { chatRepo.sendMessage(chatId, currentUid, text, replyText) }
                    },
                    enabled = input.isNotBlank()
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.send))
                }
            }
        }
    }

    if (selectedMessage != null) {
        val msg = selectedMessage!!
        AlertDialog(
            onDismissRequest = { selectedMessage = null },
            title = { Text(msg.text.take(40)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        listOf("👍", "❤️", "😂", "🙏").forEach { emoji ->
                            TextButton(onClick = {
                                scope.launch { chatRepo.toggleReaction(chatId, msg.id, currentUid, emoji) }
                                selectedMessage = null
                            }) { Text(emoji) }
                        }
                    }
                    TextButton(onClick = {
                        replyingTo = msg
                        selectedMessage = null
                    }) { Text(stringResource(R.string.reply)) }
                    TextButton(onClick = {
                        scope.launch { chatRepo.deleteForMe(chatId, msg.id, currentUid) }
                        selectedMessage = null
                    }) { Text(stringResource(R.string.delete_for_me)) }
                    if (msg.senderId == currentUid && !msg.deletedForEveryone) {
                        TextButton(onClick = {
                            scope.launch { chatRepo.deleteForEveryone(chatId, msg.id) }
                            selectedMessage = null
                        }) { Text(stringResource(R.string.delete_for_everyone)) }
                    }
                }
            },
            confirmButton = {}
        )
    }
}
