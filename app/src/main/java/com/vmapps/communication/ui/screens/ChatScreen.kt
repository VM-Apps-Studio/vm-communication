package com.vmapps.communication.ui.screens

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.core.content.ContextCompat
import com.vmapps.communication.transfer.VoiceNoteHelper
import com.vmapps.communication.transfer.VoiceNotePlayer
import com.vmapps.communication.transfer.VoiceNoteRecorder
import java.io.File
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.WifiTethering
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.vmapps.communication.transfer.GoogleDriveShareHelper
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.provider.OpenableColumns
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.automirrored.filled.Send
import com.vmapps.communication.transfer.FileTransferSignalingRepository
import com.vmapps.communication.transfer.P2pFileTransferService
import com.vmapps.communication.transfer.P2pTransferConfig
import com.vmapps.communication.transfer.formatFileSize
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vmapps.communication.R
import com.vmapps.communication.chat.ChatRepository
import com.vmapps.communication.data.ChatMessage
import com.vmapps.communication.data.PresenceManager
import com.vmapps.communication.ui.components.SoftTextField
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private sealed interface ChatListItem {
    val key: String
    data class DateHeader(override val key: String, val label: String) : ChatListItem
    data class MessageItem(override val key: String, val message: ChatMessage) : ChatListItem
}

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
    val scope = rememberCoroutineScope()
    val ftSignaling = remember { FileTransferSignalingRepository() }
    val transferProgress by P2pFileTransferService.progressFlow.collectAsState()
    val ftTooLargeMsg = stringResource(R.string.ft_too_large)
    val ftStartedMsg = stringResource(R.string.ft_waiting_accept)
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || otherUid.isBlank()) return@rememberLauncherForActivityResult
        var pickedName = "file_${System.currentTimeMillis()}"
        var pickedSize = 0L
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) pickedName = c.getString(nameIdx) ?: pickedName
                if (sizeIdx >= 0) pickedSize = c.getLong(sizeIdx)
            }
        }
        val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
        if (pickedSize > P2pTransferConfig.MAX_FILE_SIZE_BYTES) {
            Toast.makeText(context, ftTooLargeMsg, Toast.LENGTH_LONG).show()
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val senderName = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.displayName.orEmpty().ifBlank { "VM User" }
            ftSignaling.createTransferOffer(
                chatId = chatId,
                senderUid = currentUid,
                senderName = senderName,
                receiverUid = otherUid,
                fileName = pickedName,
                mimeType = mime,
                sizeBytes = pickedSize
            ).onSuccess { tid ->
                Toast.makeText(context, ftStartedMsg, Toast.LENGTH_SHORT).show()
                P2pFileTransferService.startSend(context, tid, uri, pickedName, pickedSize)
            }.onFailure { err ->
                Toast.makeText(context, err.localizedMessage ?: "Failed", Toast.LENGTH_SHORT).show()
            }
        }
    }
    var showAttachChooser by remember { mutableStateOf(false) }
    var pendingDriveFile by remember { mutableStateOf<Triple<Uri, String, Long>?>(null) }
    var pendingDriveMime by remember { mutableStateOf("application/octet-stream") }
    var driveUploadName by remember { mutableStateOf("") }
    var driveUploadPercent by remember { mutableIntStateOf(0) }
    var driveUploading by remember { mutableStateOf(false) }

    val voiceRecorder = remember { VoiceNoteRecorder(context) }
    val voicePlayer = remember { VoiceNotePlayer() }
    var vnRecording by remember { mutableStateOf(false) }
    var vnLocked by remember { mutableStateOf(false) }
    var vnPaused by remember { mutableStateOf(false) }
    var vnElapsedSec by remember { mutableIntStateOf(0) }
    var vnPreviewFile by remember { mutableStateOf<File?>(null) }
    var vnPreviewPlaying by remember { mutableStateOf(false) }
    var vnCancelHint by remember { mutableStateOf(false) }

    var playingMsgId by remember { mutableStateOf("") }
    var playingProgress by remember { mutableFloatStateOf(0f) }

    val vnPermMsg = stringResource(R.string.vn_perm_required)
    val vnTooShortMsg = stringResource(R.string.vn_too_short)
    val vnMaxMsg = stringResource(R.string.vn_max_reached)

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(context, vnPermMsg, Toast.LENGTH_SHORT).show()
        }
    }

    fun sendVoiceFile(file: File, durationSec: Int) {
        if (durationSec < 1) {
            runCatching { file.delete() }
            Toast.makeText(context, vnTooShortMsg, Toast.LENGTH_SHORT).show()
            return
        }
        VoiceNoteHelper.encodeFileToMessage(file, durationSec)
            .onSuccess { formatted ->
                scope.launch { chatRepo.sendMessage(chatId, currentUid, formatted) }
            }
            .onFailure { err ->
                Toast.makeText(context, err.localizedMessage ?: "Voice note failed", Toast.LENGTH_SHORT).show()
            }
        runCatching { file.delete() }
    }

    fun stopAndDiscardVoice() {
        voicePlayer.stop()
        voiceRecorder.cancel()
        vnPreviewFile?.let { runCatching { it.delete() } }
        vnPreviewFile = null
        vnPreviewPlaying = false
        vnRecording = false
        vnLocked = false
        vnPaused = false
        vnElapsedSec = 0
        vnCancelHint = false
    }

    LaunchedEffect(vnRecording, vnPaused) {
        if (vnRecording && !vnPaused) {
            while (vnRecording && !vnPaused) {
                delay(1000L)
                vnElapsedSec += 1
                if (vnElapsedSec >= VoiceNoteHelper.MAX_DURATION_SEC) {
                    val saved = voiceRecorder.stopAndKeepFile()
                    vnRecording = false
                    vnPaused = false
                    vnLocked = true
                    vnPreviewFile = saved
                    Toast.makeText(context, vnMaxMsg, Toast.LENGTH_SHORT).show()
                    break
                }
            }
        }
    }

    LaunchedEffect(playingMsgId) {
        if (playingMsgId.isNotBlank()) {
            while (playingMsgId.isNotBlank() && voicePlayer.activeKey == playingMsgId) {
                val dur = voicePlayer.durationMs()
                val pos = voicePlayer.currentPositionMs()
                if (dur > 0) {
                    playingProgress = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                }
                delay(120L)
            }
        } else {
            playingProgress = 0f
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            voiceRecorder.cancel()
            voicePlayer.stop()
            vnPreviewFile?.let { runCatching { it.delete() } }
        }
    }

    val driveSharedMsg = stringResource(R.string.ft_drive_shared)
    val driveAuthCancelledMsg = stringResource(R.string.ft_drive_auth_cancelled)
    val driveAuthFailedMsg = stringResource(R.string.ft_drive_auth_failed)

    fun startDriveUpload(accessToken: String, uri: Uri, name: String, sizeBytes: Long, mime: String) {
        driveUploading = true
        driveUploadName = name
        driveUploadPercent = 0
        scope.launch {
            GoogleDriveShareHelper.uploadAndShare(
                context = context,
                accessToken = accessToken,
                fileUri = uri,
                fileName = name,
                mimeType = mime,
                sizeBytes = sizeBytes,
                onProgress = { pct -> driveUploadPercent = pct }
            ).onSuccess { res ->
                val formatted = GoogleDriveShareHelper.formatDriveMessage(res.fileName, res.sizeBytes, res.shareUrl)
                chatRepo.sendMessage(chatId, currentUid, formatted)
                Toast.makeText(context, driveSharedMsg, Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, err.localizedMessage ?: "Drive upload failed", Toast.LENGTH_LONG).show()
            }
            driveUploading = false
            pendingDriveFile = null
        }
    }

    val driveAuthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val pending = pendingDriveFile ?: return@rememberLauncherForActivityResult
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            runCatching {
                val authResult = Identity.getAuthorizationClient(context)
                    .getAuthorizationResultFromIntent(result.data)
                val token = authResult.accessToken
                if (!token.isNullOrBlank()) {
                    startDriveUpload(token, pending.first, pending.second, pending.third, pendingDriveMime)
                } else {
                    pendingDriveFile = null
                    Toast.makeText(context, driveAuthFailedMsg, Toast.LENGTH_SHORT).show()
                }
            }.onFailure {
                pendingDriveFile = null
                Toast.makeText(context, driveAuthFailedMsg, Toast.LENGTH_SHORT).show()
            }
        } else {
            pendingDriveFile = null
            Toast.makeText(context, driveAuthCancelledMsg, Toast.LENGTH_SHORT).show()
        }
    }

    val driveFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        var pickedName = "file_${System.currentTimeMillis()}"
        var pickedSize = 0L
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) pickedName = c.getString(nameIdx) ?: pickedName
                if (sizeIdx >= 0) pickedSize = c.getLong(sizeIdx)
            }
        }
        val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
        pendingDriveFile = Triple(uri, pickedName, pickedSize)
        pendingDriveMime = mime

        val authRequest = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(GoogleDriveShareHelper.DRIVE_FILE_SCOPE)))
            .build()
        val hostActivity = context.findHostActivity()
        val authClient = if (hostActivity != null) {
            Identity.getAuthorizationClient(hostActivity)
        } else {
            Identity.getAuthorizationClient(context)
        }
        authClient.authorize(authRequest)
            .addOnSuccessListener { res ->
                if (res.hasResolution() && res.pendingIntent != null) {
                    runCatching {
                        driveAuthLauncher.launch(IntentSenderRequest.Builder(res.pendingIntent!!.intentSender).build())
                    }.onFailure {
                        pendingDriveFile = null
                        Toast.makeText(context, driveAuthFailedMsg, Toast.LENGTH_SHORT).show()
                    }
                } else {
                    val token = res.accessToken
                    if (!token.isNullOrBlank()) {
                        startDriveUpload(token, uri, pickedName, pickedSize, mime)
                    } else {
                        pendingDriveFile = null
                        Toast.makeText(context, driveAuthFailedMsg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .addOnFailureListener {
                pendingDriveFile = null
                Toast.makeText(context, driveAuthFailedMsg, Toast.LENGTH_LONG).show()
            }
    }

    val copiedMsg = stringResource(R.string.message_copied)
    val todayLabel = stringResource(R.string.date_today)
    val yesterdayLabel = stringResource(R.string.date_yesterday)
    val listState = rememberLazyListState()

    val visibleMessages = remember(messages, currentUid) {
        messages.filter { currentUid !in it.deletedFor }
    }

    val chatItems = remember(visibleMessages, todayLabel, yesterdayLabel) {
        buildList {
            var lastDayKey = ""
            visibleMessages.forEach { msg ->
                val dayKey = formatDayKey(msg.createdAt)
                if (dayKey.isNotEmpty() && dayKey != lastDayKey) {
                    lastDayKey = dayKey
                    add(
                        ChatListItem.DateHeader(
                            key = "hdr_$dayKey",
                            label = formatDayLabel(msg.createdAt, todayLabel, yesterdayLabel)
                        )
                    )
                }
                add(ChatListItem.MessageItem(key = msg.id, message = msg))
            }
        }
    }

    LaunchedEffect(chatId, currentUid, messages.size, hideReadReceipts) {
        chatRepo.markChatRead(chatId, currentUid, sendReadReceipt = !hideReadReceipts)
    }

    LaunchedEffect(chatItems.size) {
        if (chatItems.isNotEmpty()) {
            runCatching { listState.animateScrollToItem(chatItems.lastIndex) }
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
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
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
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(chatItems, key = { it.key }) { item ->
                    when (item) {
                        is ChatListItem.DateHeader -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    tonalElevation = 1.dp
                                ) {
                                    Text(
                                        text = item.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        is ChatListItem.MessageItem -> {
                            val msg = item.message
                            val isMine = msg.senderId == currentUid
                            val isRead = isMine && peerLastReadAt > 0L && msg.createdAt <= peerLastReadAt
                            val bubbleTextColor = if (isMine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            val metaColor = (if (isMine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant).copy(alpha = 0.74f)
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = if (isMine) Alignment.CenterEnd else Alignment.CenterStart
                            ) {
                                Surface(
                                    color = if (isMine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(
                                        topStart = 18.dp,
                                        topEnd = 18.dp,
                                        bottomStart = if (isMine) 18.dp else 4.dp,
                                        bottomEnd = if (isMine) 4.dp else 18.dp
                                    ),
                                    modifier = Modifier
                                        .widthIn(min = 84.dp, max = 304.dp)
                                        .combinedClickable(
                                            onClick = {},
                                            onLongClick = { selectedMessage = msg }
                                        )
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) {
                                        if (!msg.replyToText.isNullOrBlank()) {
                                            val quoteBg = if (isMine) {
                                                Color.Black.copy(alpha = 0.16f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainerHighest
                                            }
                                            val accentBar = if (isMine) {
                                                MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                                            } else {
                                                MaterialTheme.colorScheme.primary
                                            }
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(quoteBg)
                                                    .height(IntrinsicSize.Min)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .width(3.dp)
                                                        .fillMaxHeight()
                                                        .background(accentBar)
                                                )
                                                Text(
                                                    text = msg.replyToText,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = bubbleTextColor.copy(alpha = 0.85f),
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                                )
                                            }
                                            Spacer(Modifier.height(4.dp))
                                        }
                                        val voicePayload = if (!msg.deletedForEveryone) VoiceNoteHelper.parseVoiceMessage(msg.text) else null
                                        val drivePayload = if (!msg.deletedForEveryone && voicePayload == null) GoogleDriveShareHelper.parseDriveMessage(msg.text) else null
                                        if (voicePayload != null) {
                                            val isThisPlaying = playingMsgId == msg.id
                                            Row(
                                                modifier = Modifier
                                                    .widthIn(min = 180.dp, max = 250.dp)
                                                    .padding(vertical = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                FilledIconButton(
                                                    onClick = {
                                                        if (isThisPlaying) {
                                                            voicePlayer.stop()
                                                            playingMsgId = ""
                                                            playingProgress = 0f
                                                        } else {
                                                            scope.launch {
                                                                VoiceNoteHelper.decodeToCacheFile(context, msg.id, voicePayload.base64Data)
                                                                    .onSuccess { audioFile ->
                                                                        playingMsgId = msg.id
                                                                        playingProgress = 0f
                                                                        voicePlayer.play(
                                                                            key = msg.id,
                                                                            file = audioFile,
                                                                            onComplete = {
                                                                                if (playingMsgId == msg.id) {
                                                                                    playingMsgId = ""
                                                                                    playingProgress = 0f
                                                                                }
                                                                            },
                                                                            onError = {
                                                                                if (playingMsgId == msg.id) {
                                                                                    playingMsgId = ""
                                                                                    playingProgress = 0f
                                                                                }
                                                                            }
                                                                        )
                                                                    }
                                                            }
                                                        }
                                                    },
                                                    colors = IconButtonDefaults.filledIconButtonColors(
                                                        containerColor = if (isMine) Color.Black.copy(alpha = 0.22f) else MaterialTheme.colorScheme.primaryContainer,
                                                        contentColor = if (isMine) bubbleTextColor else MaterialTheme.colorScheme.onPrimaryContainer
                                                    ),
                                                    modifier = Modifier.size(38.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = if (isThisPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                                        contentDescription = stringResource(R.string.vn_label),
                                                        modifier = Modifier.size(22.dp)
                                                    )
                                                }
                                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    LinearProgressIndicator(
                                                        progress = { if (isThisPlaying) playingProgress else 0f },
                                                        color = bubbleTextColor,
                                                        trackColor = bubbleTextColor.copy(alpha = 0.25f),
                                                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape)
                                                    )
                                                    Text(
                                                        text = VoiceNoteHelper.formatDuration(voicePayload.durationSec),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = metaColor
                                                    )
                                                }
                                            }
                                        } else
                                        if (drivePayload != null) {
                                            Surface(
                                                color = if (isMine) Color.Black.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHighest,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .combinedClickable(
                                                        onClick = {
                                                            runCatching {
                                                                val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(drivePayload.url))
                                                                context.startActivity(viewIntent)
                                                            }
                                                        },
                                                        onLongClick = { selectedMessage = msg }
                                                    )
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.Description,
                                                        contentDescription = null,
                                                        tint = bubbleTextColor,
                                                        modifier = Modifier.size(28.dp)
                                                    )
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = drivePayload.fileName,
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = bubbleTextColor,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Text(
                                                            text = listOf(stringResource(R.string.ft_drive_file_label), drivePayload.sizeLabel)
                                                                .filter { it.isNotBlank() }
                                                                .joinToString(" · "),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = metaColor
                                                        )
                                                        Spacer(Modifier.height(2.dp))
                                                        Text(
                                                            text = stringResource(R.string.ft_drive_open),
                                                            style = MaterialTheme.typography.labelMedium,
                                                            fontWeight = FontWeight.Medium,
                                                            color = if (isMine) Color(0xFFBAE6FD) else MaterialTheme.colorScheme.primary
                                                        )
                                                    }
                                                }
                                            }
                                        } else {
                                            Text(
                                                text = if (msg.deletedForEveryone) stringResource(R.string.message_deleted) else msg.text,
                                                color = bubbleTextColor,
                                                fontStyle = if (msg.deletedForEveryone) FontStyle.Italic else FontStyle.Normal,
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                        }
                                        if (msg.reactions.isNotEmpty()) {
                                            Text(
                                                text = msg.reactions.values.joinToString(" "),
                                                style = MaterialTheme.typography.bodySmall,
                                                modifier = Modifier.padding(top = 2.dp)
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
                                                    color = metaColor
                                                )
                                            }
                                            Text(
                                                text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(msg.createdAt)),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = metaColor
                                            )
                                            if (isMine && !msg.deletedForEveryone) {
                                                Icon(
                                                    imageVector = if (isRead) Icons.Default.DoneAll else Icons.Default.Done,
                                                    contentDescription = null,
                                                    tint = if (isRead) Color(0xFF7DD3FC) else metaColor,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            }
                                        }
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
                            overflow = TextOverflow.Ellipsis,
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
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { replyingTo = null }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            if (driveUploading) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                        Text(
                            text = stringResource(R.string.ft_drive_uploading, driveUploadName, driveUploadPercent),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { driveUploadPercent / 100f },
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape)
                        )
                    }
                }
            }

            transferProgress?.let { prog ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = when (prog.status) {
                                    "completed" -> "${stringResource(R.string.ft_done_short)}: ${prog.fileName}"
                                    "failed" -> "${stringResource(R.string.ft_failed)}: ${prog.fileName}"
                                    "cancelled", "declined" -> "${stringResource(R.string.ft_declined)}: ${prog.fileName}"
                                    else -> "${prog.fileName} (${formatFileSize(prog.sizeBytes)}) · ${prog.percent}%"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    if (prog.status == "transferring" || prog.status == "connecting") {
                                        val ci = android.content.Intent(context, P2pFileTransferService::class.java).apply {
                                            action = P2pFileTransferService.ACTION_CANCEL
                                        }
                                        context.startService(ci)
                                    } else {
                                        P2pFileTransferService.clearProgress()
                                    }
                                },
                                modifier = Modifier.size(26.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cancel), modifier = Modifier.size(16.dp))
                            }
                        }
                        if (prog.status == "transferring" || prog.status == "connecting") {
                            Spacer(Modifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = { prog.percent / 100f },
                                modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape)
                            )
                        }
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (vnLocked || vnPreviewFile != null) {
                    // Locked hands-free voice recording / preview bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = { stopAndDiscardVoice() },
                            modifier = Modifier.size(42.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = stringResource(R.string.cancel),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (vnPreviewFile != null) {
                                    IconButton(
                                        onClick = {
                                            val f = vnPreviewFile ?: return@IconButton
                                            if (vnPreviewPlaying) {
                                                voicePlayer.stop()
                                                vnPreviewPlaying = false
                                            } else {
                                                vnPreviewPlaying = true
                                                voicePlayer.play(
                                                    key = "__preview__",
                                                    file = f,
                                                    onComplete = { vnPreviewPlaying = false },
                                                    onError = { vnPreviewPlaying = false }
                                                )
                                            }
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (vnPreviewPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                            contentDescription = stringResource(R.string.vn_preview),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Text(
                                        text = "${stringResource(R.string.vn_preview)} · ${VoiceNoteHelper.formatDuration(vnElapsedSec)}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(if (vnPaused) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.error)
                                    )
                                    Text(
                                        text = if (vnPaused) {
                                            "${stringResource(R.string.vn_paused)} · ${VoiceNoteHelper.formatDuration(vnElapsedSec)}"
                                        } else {
                                            "${VoiceNoteHelper.formatDuration(vnElapsedSec)} / 2:00"
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = {
                                            if (vnPaused) {
                                                voiceRecorder.resume()
                                                vnPaused = false
                                            } else {
                                                voiceRecorder.pause()
                                                vnPaused = true
                                            }
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (vnPaused) Icons.Default.Mic else Icons.Default.Pause,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            val f = voiceRecorder.stopAndKeepFile()
                                            vnRecording = false
                                            vnPaused = false
                                            vnPreviewFile = f
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Stop,
                                            contentDescription = stringResource(R.string.vn_preview),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                        FilledIconButton(
                            onClick = {
                                voicePlayer.stop()
                                val file = vnPreviewFile ?: voiceRecorder.stopAndKeepFile()
                                val dur = vnElapsedSec
                                vnPreviewFile = null
                                vnPreviewPlaying = false
                                vnRecording = false
                                vnLocked = false
                                vnPaused = false
                                vnElapsedSec = 0
                                if (file != null) sendVoiceFile(file, dur)
                            },
                            shape = CircleShape,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.send))
                        }
                    }
                } else {
                    // Normal WhatsApp-style pill input bar with Attach INSIDE & dynamic Mic/Send button
                    Column(modifier = Modifier.fillMaxWidth()) {
                        if (vnRecording) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(end = 16.dp, top = 4.dp),
                                horizontalArrangement = Arrangement.End
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(13.dp))
                                        Text(
                                            text = stringResource(R.string.vn_slide_lock),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(26.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp, max = 120.dp)
                            ) {
                                if (vnRecording) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .padding(horizontal = 16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.error)
                                        )
                                        Text(
                                            text = VoiceNoteHelper.formatDuration(vnElapsedSec),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Spacer(Modifier.weight(1f))
                                        Text(
                                            text = stringResource(R.string.vn_slide_cancel),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (vnCancelHint) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 16.dp, end = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(vertical = 12.dp),
                                            contentAlignment = Alignment.CenterStart
                                        ) {
                                            if (input.isEmpty()) {
                                                Text(
                                                    text = stringResource(R.string.type_message),
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            BasicTextField(
                                                value = input,
                                                onValueChange = { input = it },
                                                maxLines = 4,
                                                textStyle = MaterialTheme.typography.bodyLarge.copy(
                                                    color = MaterialTheme.colorScheme.onSurface
                                                ),
                                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                        IconButton(
                                            onClick = { showAttachChooser = true },
                                            modifier = Modifier.size(40.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.AttachFile,
                                                contentDescription = stringResource(R.string.ft_attach),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }

                            if (input.isNotBlank() && !vnRecording) {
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
                                    shape = CircleShape,
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.send))
                                }
                            } else {
                                var totalDragX by remember { mutableFloatStateOf(0f) }
                                var totalDragY by remember { mutableFloatStateOf(0f) }
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(if (vnRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                                        .pointerInput(Unit) {
                                            detectTapGestures(
                                                onTap = {
                                                    if (!vnRecording) {
                                                        Toast.makeText(context, vnTooShortMsg, Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            )
                                        }
                                        .pointerInput(Unit) {
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = {
                                                    val granted = ContextCompat.checkSelfPermission(
                                                        context,
                                                        Manifest.permission.RECORD_AUDIO
                                                    ) == PackageManager.PERMISSION_GRANTED
                                                    if (!granted) {
                                                        micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                                        return@detectDragGesturesAfterLongPress
                                                    }
                                                    totalDragX = 0f
                                                    totalDragY = 0f
                                                    vnCancelHint = false
                                                    vnElapsedSec = 0
                                                    vnPaused = false
                                                    voiceRecorder.start()
                                                        .onSuccess {
                                                            vnRecording = true
                                                            vnLocked = false
                                                        }
                                                        .onFailure {
                                                            Toast.makeText(context, "Mic unavailable", Toast.LENGTH_SHORT).show()
                                                        }
                                                },
                                                onDrag = { _, dragAmount ->
                                                    if (!vnRecording || vnLocked) return@detectDragGesturesAfterLongPress
                                                    totalDragX += dragAmount.x
                                                    totalDragY += dragAmount.y
                                                    vnCancelHint = totalDragX < -90f
                                                    if (totalDragY < -90f) {
                                                        vnLocked = true
                                                        vnCancelHint = false
                                                    } else if (totalDragX < -150f) {
                                                        stopAndDiscardVoice()
                                                    }
                                                },
                                                onDragEnd = {
                                                    if (!vnRecording || vnLocked) return@detectDragGesturesAfterLongPress
                                                    if (totalDragX < -110f) {
                                                        stopAndDiscardVoice()
                                                    } else {
                                                        val f = voiceRecorder.stopAndKeepFile()
                                                        val dur = vnElapsedSec
                                                        vnRecording = false
                                                        vnElapsedSec = 0
                                                        vnCancelHint = false
                                                        if (f != null) sendVoiceFile(f, dur)
                                                    }
                                                },
                                                onDragCancel = {
                                                    if (!vnLocked) stopAndDiscardVoice()
                                                }
                                            )
                                        }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Mic,
                                        contentDescription = stringResource(R.string.vn_record),
                                        tint = if (vnRecording) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAttachChooser) {
        AlertDialog(
            onDismissRequest = { showAttachChooser = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
            title = { Text(stringResource(R.string.ft_choose_method), style = MaterialTheme.typography.titleMedium) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(
                        onClick = {
                            showAttachChooser = false
                            driveFilePicker.launch(arrayOf("*/*"))
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudUpload,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(26.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.ft_method_drive),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = stringResource(R.string.ft_method_drive_sub),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                                )
                            }
                        }
                    }
                    Surface(
                        onClick = {
                            showAttachChooser = false
                            filePicker.launch(arrayOf("*/*"))
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.WifiTethering,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(26.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.ft_method_p2p),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = stringResource(R.string.ft_method_p2p_sub),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAttachChooser = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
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

private fun formatDayKey(millis: Long): String {
    if (millis <= 0L) return ""
    return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))
}

private fun formatDayLabel(millis: Long, today: String, yesterday: String): String {
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = millis }
    return when {
        now.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR) -> today
        now.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) - then.get(Calendar.DAY_OF_YEAR) == 1 -> yesterday
        else -> SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(millis))
    }
}

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}
