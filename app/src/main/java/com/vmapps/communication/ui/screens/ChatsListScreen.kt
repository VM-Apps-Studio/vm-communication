package com.vmapps.communication.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Search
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
import com.vmapps.communication.chat.ChatRepository
import com.vmapps.communication.data.ChatSummary
import com.vmapps.communication.data.ContactsRepository
import com.vmapps.communication.ui.components.CompactFilterChipRow
import com.vmapps.communication.ui.components.EmptyStateCard
import com.vmapps.communication.ui.components.SoftTextField
import com.vmapps.communication.ui.components.VmBottomBar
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
    onOpenChat: (String) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf("all") }

    val rawChats by chatRepo.observeMyChats(currentUid).collectAsState(initial = emptyList())
    val contacts by contactsRepo.observeMyContacts().collectAsState(initial = emptyList())

    val contactNameMap = remember(contacts) {
        contacts.associate { it.otherUid to it.name.ifBlank { "@${it.handle}" } }
    }

    val displayedChats = remember(rawChats, contactNameMap, searchQuery, selectedFilter) {
        val q = searchQuery.trim().lowercase()
        rawChats.filter { chat ->
            val otherUid = chat.members.firstOrNull { it != currentUid }
            val resolvedTitle = otherUid?.let { contactNameMap[it] } ?: chat.title
            val matchesQuery = q.isEmpty() ||
                resolvedTitle.lowercase().contains(q) ||
                chat.lastMessage.lowercase().contains(q)
            val matchesFilter = when (selectedFilter) {
                "unread" -> chat.unreadCount > 0
                "groups" -> chat.members.size > 2
                else -> true
            }
            matchesQuery && matchesFilter
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.chats),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        bottomBar = {
            VmBottomBar(currentRoute = "chats", onNavigate = onOpenTab)
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { onOpenTab("contacts") },
                shape = RoundedCornerShape(14.dp),
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 2.dp)
            ) {
                Icon(Icons.Default.PersonAdd, contentDescription = stringResource(R.string.add_contact))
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
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SoftTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = stringResource(R.string.search_chats),
                        leadingIcon = Icons.Default.Search,
                        showClear = true
                    )
                    CompactFilterChipRow(
                        items = listOf(
                            "all" to stringResource(R.string.filter_all),
                            "unread" to stringResource(R.string.filter_unread),
                            "groups" to stringResource(R.string.filter_groups)
                        ),
                        selectedKey = selectedFilter,
                        onSelect = { selectedFilter = it },
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            if (displayedChats.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyStateCard(
                        icon = Icons.Default.ChatBubbleOutline,
                        title = stringResource(R.string.no_chats_title),
                        subtitle = stringResource(R.string.no_chats_yet),
                        actionLabel = stringResource(R.string.add_contact),
                        actionIcon = Icons.Default.PersonAdd,
                        onAction = { onOpenTab("contacts") }
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = 6.dp)
                ) {
                    itemsIndexed(displayedChats, key = { _, c -> c.id }) { idx, chat ->
                        val otherUid = chat.members.firstOrNull { it != currentUid }
                        val resolvedTitle = otherUid?.let { contactNameMap[it] }
                            ?.takeIf { it.isNotBlank() }
                            ?: chat.title.ifBlank { stringResource(R.string.chats) }
                        ChatListRow(
                            title = resolvedTitle,
                            lastMessage = chat.lastMessage,
                            updatedAt = chat.updatedAt,
                            onClick = { onOpenChat(chat.id) }
                        )
                        if (idx < displayedChats.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 74.dp, end = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatListRow(
    title: String,
    lastMessage: String,
    updatedAt: Long,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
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
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = formatChatTimestamp(updatedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = lastMessage.ifBlank { stringResource(R.string.type_message) },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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
