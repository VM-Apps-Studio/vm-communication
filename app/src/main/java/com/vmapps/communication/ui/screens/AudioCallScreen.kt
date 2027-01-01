package com.vmapps.communication.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.PowerManager
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.vmapps.communication.R
import com.vmapps.communication.call.CallSignalingRepository
import com.vmapps.communication.call.CallState
import com.vmapps.communication.call.CallTonePlayer
import com.vmapps.communication.call.HandledCallsStore
import com.vmapps.communication.call.IceCandidatePayload
import com.vmapps.communication.call.WebRtcManager
import com.vmapps.communication.service.ActiveCallService
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.webrtc.PeerConnection
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import java.util.Locale

@Composable
fun AudioCallScreen(
    chatId: String,
    callerUid: String,
    callerName: String,
    peerName: String,
    isVideo: Boolean,
    signalingRepo: CallSignalingRepository,
    onEndCall: () -> Unit,
    incomingCallId: String = "",
    peerUid: String = ""
) {
    val context = LocalContext.current
    val view = LocalView.current
    val hostActivity = remember(context, view) {
        context.findActivity() ?: view.context.findActivity()
    }
    val scope = rememberCoroutineScope()
    val isCaller = incomingCallId.isBlank()

    var muted by remember { mutableStateOf(false) }
    var speakerOn by remember { mutableStateOf(isVideo) }
    var videoEnabled by remember { mutableStateOf(isVideo) }
    var isFrontCamera by remember { mutableStateOf(true) }
    var callId by rememberSaveable { mutableStateOf(incomingCallId) }
    var callState by remember { mutableStateOf(if (isCaller) CallState.CALLING else CallState.CONNECTING) }
    var elapsedSec by remember { mutableIntStateOf(0) }
    var hasRemoteVideo by remember { mutableStateOf(false) }
    var permissionDenied by remember { mutableStateOf(false) }
    var mediaReady by remember { mutableStateOf(false) }
    var pcReady by remember { mutableStateOf(false) }
    var mediaError by remember { mutableStateOf<String?>(null) }
    var lastAppliedAnswerSdp by remember { mutableStateOf("") }
    var lastAppliedOfferSdp by remember { mutableStateOf("") }
    var iceRestartAttempted by remember { mutableStateOf(false) }
    var callStarted by rememberSaveable { mutableStateOf(false) }
    var endedHandled by remember { mutableStateOf(false) }
    var disconnectDebounceActive by remember { mutableStateOf(false) }
    var failedRecoveryActive by remember { mutableStateOf(false) }

    val requiredPermissions = remember(isVideo) {
        if (isVideo) {
            arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        } else {
            arrayOf(Manifest.permission.RECORD_AUDIO)
        }
    }

    var permissionsGranted by remember {
        mutableStateOf(
            requiredPermissions.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        permissionsGranted = requiredPermissions.all { result[it] == true }
        permissionDenied = !permissionsGranted
    }

    LaunchedEffect(Unit) {
        if (!permissionsGranted) {
            permissionLauncher.launch(requiredPermissions)
        }
    }

    val webRtcManager = remember { WebRtcManager(context) }
    val tonePlayer = remember { CallTonePlayer(context) }

    val useProximityOff = !isVideo && !speakerOn && callState == CallState.CONNECTED
    DisposableEffect(useProximityOff) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val proxLock = if (useProximityOff && pm?.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK) == true) {
            runCatching {
                pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "vmcomm:proximity_call").apply {
                    setReferenceCounted(false)
                    acquire(4 * 60 * 60 * 1000L)
                }
            }.getOrNull()
        } else null
        onDispose {
            runCatching {
                if (proxLock?.isHeld == true) {
                    proxLock.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY)
                }
            }
        }
    }

    DisposableEffect(hostActivity, view) {
        val window = hostActivity?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        view.keepScreenOn = true
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            view.keepScreenOn = false
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            val isConfigChange = hostActivity?.isChangingConfigurations == true
            if (!isConfigChange) {
                ActiveCallService.stop(context)
                if (!endedHandled && callId.isNotBlank()) {
                    endedHandled = true
                    HandledCallsStore.markHandled(callId)
                    signalingRepo.endCallImmediately(callId, "ended")
                }
            }
            tonePlayer.stopAll()
            webRtcManager.release()
        }
    }

    LaunchedEffect(callState, isCaller) {
        if (isCaller && callState == CallState.RINGING) {
            tonePlayer.startOutgoingRingback(this)
        } else {
            tonePlayer.stopAll()
        }
    }

    LaunchedEffect(permissionsGranted, chatId, callerUid, isVideo) {
        if (!permissionsGranted) return@LaunchedEffect

        ActiveCallService.start(context, peerName, isVideo)

        val ready = webRtcManager.ensureInitialized()
        if (!ready) {
            mediaError = webRtcManager.initError ?: "Audio/Video engine unavailable"
        } else {
            mediaReady = true
            webRtcManager.updateTurnConfig(signalingRepo.fetchTurnConfig())
            webRtcManager.startLocalMedia(isVideo = isVideo)
            webRtcManager.setSpeakerphoneOn(speakerOn)
        }

        val activeId = if (isCaller && !callStarted && callId.isBlank() && callerUid.isNotBlank()) {
            callStarted = true
            signalingRepo.startCall(
                chatId = chatId,
                callerUid = callerUid,
                callerName = callerName,
                isVideo = isVideo,
                peerUid = peerUid
            ).getOrDefault("")
        } else {
            callId
        }

        if (activeId.isBlank()) return@LaunchedEffect
        callId = activeId
        if (!isCaller && callState != CallState.CONNECTED) {
            callState = CallState.CONNECTING
        }

        if (!ready) return@LaunchedEffect

        webRtcManager.createPeerConnection(
            onIceCandidate = { candidate ->
                scope.launch {
                    signalingRepo.addIceCandidate(
                        callId = activeId,
                        isCaller = isCaller,
                        candidate = IceCandidatePayload(
                            sdpMid = candidate.sdpMid ?: "",
                            sdpMLineIndex = candidate.sdpMLineIndex,
                            sdp = candidate.sdp
                        )
                    )
                }
            },
            onConnectionStateChange = { iceState ->
                when (iceState) {
                    PeerConnection.IceConnectionState.CHECKING -> {
                        if (callState != CallState.CONNECTED) {
                            callState = CallState.CONNECTING
                        }
                    }
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> {
                        disconnectDebounceActive = false
                        failedRecoveryActive = false
                        iceRestartAttempted = false
                        callState = CallState.CONNECTED
                        webRtcManager.setSpeakerphoneOn(speakerOn)
                        tonePlayer.stopAll()
                    }
                    PeerConnection.IceConnectionState.DISCONNECTED -> {
                        if (callState == CallState.CONNECTED && !disconnectDebounceActive) {
                            disconnectDebounceActive = true
                            scope.launch {
                                delay(2500L)
                                if (disconnectDebounceActive && callState == CallState.CONNECTED) {
                                    callState = CallState.RECONNECTING
                                }
                                delay(2000L)
                                if (disconnectDebounceActive && callState == CallState.RECONNECTING && isCaller) {
                                    webRtcManager.restartIce { newOffer ->
                                        scope.launch {
                                            signalingRepo.sendOffer(activeId, newOffer.type.canonicalForm(), newOffer.description)
                                        }
                                    }
                                }
                            }
                        } else if (callState != CallState.CONNECTED) {
                            callState = CallState.RECONNECTING
                        }
                    }
                    PeerConnection.IceConnectionState.FAILED -> {
                        if (!iceRestartAttempted) {
                            iceRestartAttempted = true
                            failedRecoveryActive = true
                            callState = CallState.RECONNECTING
                            if (isCaller) {
                                webRtcManager.restartIce { newOffer ->
                                    scope.launch {
                                        signalingRepo.sendOffer(activeId, newOffer.type.canonicalForm(), newOffer.description)
                                    }
                                }
                            }
                            scope.launch {
                                delay(12_000L)
                                if (failedRecoveryActive && callState != CallState.CONNECTED && !endedHandled) {
                                    endedHandled = true
                                    callState = CallState.ENDED
                                    ActiveCallService.stop(context)
                                    signalingRepo.endCallImmediately(activeId, "ended")
                                    onEndCall()
                                }
                            }
                        } else if (!failedRecoveryActive && !endedHandled) {
                            endedHandled = true
                            callState = CallState.ENDED
                            ActiveCallService.stop(context)
                            signalingRepo.endCallImmediately(activeId, "ended")
                            onEndCall()
                        }
                    }
                    PeerConnection.IceConnectionState.CLOSED -> {
                        if (!endedHandled) {
                            endedHandled = true
                            callState = CallState.ENDED
                        }
                    }
                    else -> Unit
                }
            },
            onRemoteVideoTrack = { hasRemoteVideo = true }
        )

        pcReady = true
        if (isCaller) {
            webRtcManager.createOffer { offer ->
                scope.launch {
                    signalingRepo.sendOffer(activeId, offer.type.canonicalForm(), offer.description)
                }
            }
        }
    }

    LaunchedEffect(callId, pcReady) {
        if (callId.isBlank()) return@LaunchedEffect
        launch {
            signalingRepo.observeCallStatus(callId).collect { status ->
                when (status.lowercase()) {
                    "accepted", "connected" -> if (callState != CallState.CONNECTED) {
                        callState = CallState.CONNECTING
                    }
                    "ended", "declined", "missed" -> {
                        if (!endedHandled) {
                            endedHandled = true
                            callState = CallState.ENDED
                            onEndCall()
                        }
                    }
                    "connecting" -> if (callState != CallState.CONNECTED) callState = CallState.CONNECTING
                    "ringing" -> if (isCaller && callState == CallState.CALLING) callState = CallState.RINGING
                    "calling" -> if (isCaller && callState != CallState.CONNECTED && callState != CallState.CONNECTING) callState = CallState.CALLING
                    else -> Unit
                }
            }
        }
        if (!pcReady) return@LaunchedEffect
        launch {
            signalingRepo.observeIceCandidates(callId, fromCaller = !isCaller).collect { ice ->
                webRtcManager.addRemoteIceCandidate(ice.sdpMid, ice.sdpMLineIndex, ice.sdp)
            }
        }
        if (isCaller) {
            launch {
                signalingRepo.observeAnswer(callId).collect { answer ->
                    if (answer != null && answer.sdp.isNotBlank() && answer.sdp != lastAppliedAnswerSdp) {
                        lastAppliedAnswerSdp = answer.sdp
                        webRtcManager.setRemoteDescription(answer.type, answer.sdp)
                    }
                }
            }
        } else {
            launch {
                signalingRepo.observeOffer(callId).collect { offer ->
                    if (offer != null && offer.sdp.isNotBlank() && offer.sdp != lastAppliedOfferSdp) {
                        lastAppliedOfferSdp = offer.sdp
                        webRtcManager.setRemoteDescription(offer.type, offer.sdp) {
                            webRtcManager.createAnswer { answer ->
                                scope.launch {
                                    signalingRepo.sendAnswer(callId, answer.type.canonicalForm(), answer.description)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    LaunchedEffect(callState) {
        if (callState == CallState.CONNECTED) {
            while (true) {
                delay(1000L)
                elapsedSec += 1
            }
        }
    }

    LaunchedEffect(callId, callState, isCaller) {
        if (isCaller && callId.isNotBlank() && (callState == CallState.RINGING || callState == CallState.CALLING)) {
            delay(45_000L)
            if (callState == CallState.RINGING || callState == CallState.CALLING) {
                if (!endedHandled) {
                    endedHandled = true
                    ActiveCallService.stop(context)
                    signalingRepo.endCallImmediately(callId, "missed")
                    onEndCall()
                }
            }
        }
    }

    val statusText = when {
        permissionDenied -> stringResource(R.string.call_permission_required)
        mediaError != null -> mediaError!!
        callState == CallState.CALLING -> stringResource(R.string.call_calling)
        callState == CallState.RINGING -> stringResource(R.string.call_ringing)
        callState == CallState.CONNECTING || callState == CallState.RECONNECTING -> stringResource(R.string.call_connecting)
        callState == CallState.CONNECTED -> String.format(Locale.US, "%02d:%02d", elapsedSec / 60, elapsedSec % 60)
        else -> stringResource(R.string.call_ended)
    }

    val eglContext = webRtcManager.eglBase?.eglBaseContext
    val isDarkVideoBackdrop = isVideo && hasRemoteVideo

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = if (isDarkVideoBackdrop) Color.Black else MaterialTheme.colorScheme.background
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (isVideo && mediaReady && eglContext != null) {
                AndroidView(
                    factory = { ctx ->
                        SurfaceViewRenderer(ctx).apply {
                            runCatching {
                                init(eglContext, null)
                                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                                setEnableHardwareScaler(true)
                                webRtcManager.attachRemoteSink(this)
                            }
                        }
                    },
                    onRelease = { renderer ->
                        webRtcManager.detachRemoteSink(renderer)
                        runCatching { renderer.release() }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            if (!isVideo || !hasRemoteVideo) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 88.dp, start = 32.dp, end = 32.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(116.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (videoEnabled) Icons.Default.Videocam else Icons.Default.Person,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(54.dp)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = peerName.ifBlank { stringResource(R.string.app_name) },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (permissionDenied || mediaError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                Text(
                    text = "${peerName.ifBlank { stringResource(R.string.app_name) }} · $statusText",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .statusBarsPadding()
                        .padding(16.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.50f))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            if (isVideo && videoEnabled && mediaReady && permissionsGranted && eglContext != null) {
                AndroidView(
                    factory = { ctx ->
                        SurfaceViewRenderer(ctx).apply {
                            runCatching {
                                init(eglContext, null)
                                setMirror(isFrontCamera)
                                setZOrderMediaOverlay(true)
                                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                                setEnableHardwareScaler(true)
                                webRtcManager.attachLocalSink(this)
                            }
                        }
                    },
                    update = { renderer ->
                        runCatching { renderer.setMirror(isFrontCamera) }
                    },
                    onRelease = { renderer ->
                        webRtcManager.detachLocalSink(renderer)
                        runCatching { renderer.release() }
                    },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(16.dp)
                        .size(width = 104.dp, height = 148.dp)
                        .clip(RoundedCornerShape(16.dp))
                )
            }

            // Modern control dock with unmistakable ACTIVE / INACTIVE states and concise labels
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = if (isDarkVideoBackdrop) Color.Black.copy(alpha = 0.58f) else MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 24.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    CallControlAction(
                        icon = if (muted) Icons.Default.MicOff else Icons.Default.Mic,
                        label = stringResource(if (muted) R.string.unmute else R.string.mute),
                        containerColor = if (muted) MaterialTheme.colorScheme.error else {
                            if (isDarkVideoBackdrop) Color.White.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHighest
                        },
                        contentColor = if (muted) MaterialTheme.colorScheme.onError else {
                            if (isDarkVideoBackdrop) Color.White else MaterialTheme.colorScheme.onSurface
                        },
                        labelColor = if (isDarkVideoBackdrop) Color.White.copy(alpha = 0.9f) else MaterialTheme.colorScheme.onSurfaceVariant,
                        onClick = {
                            muted = !muted
                            webRtcManager.setMicEnabled(!muted)
                        }
                    )
                    if (isVideo) {
                        CallControlAction(
                            icon = if (videoEnabled) Icons.Default.Videocam else Icons.Default.VideocamOff,
                            label = stringResource(if (videoEnabled) R.string.video_call else R.string.call_video_off),
                            containerColor = if (!videoEnabled) MaterialTheme.colorScheme.error else {
                                if (isDarkVideoBackdrop) Color.White.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHighest
                            },
                            contentColor = if (!videoEnabled) MaterialTheme.colorScheme.onError else {
                                if (isDarkVideoBackdrop) Color.White else MaterialTheme.colorScheme.onSurface
                            },
                            labelColor = if (isDarkVideoBackdrop) Color.White.copy(alpha = 0.9f) else MaterialTheme.colorScheme.onSurfaceVariant,
                            onClick = {
                                videoEnabled = !videoEnabled
                                webRtcManager.setVideoEnabled(videoEnabled)
                            }
                        )
                        CallControlAction(
                            icon = Icons.Default.Cameraswitch,
                            label = stringResource(R.string.call_flip_short),
                            containerColor = if (isDarkVideoBackdrop) Color.White.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = if (isDarkVideoBackdrop) Color.White else MaterialTheme.colorScheme.onSurface,
                            labelColor = if (isDarkVideoBackdrop) Color.White.copy(alpha = 0.9f) else MaterialTheme.colorScheme.onSurfaceVariant,
                            onClick = {
                                webRtcManager.switchCamera { front -> isFrontCamera = front }
                            }
                        )
                    }
                    CallControlAction(
                        icon = if (speakerOn) Icons.Default.VolumeUp else Icons.Default.PhoneInTalk,
                        label = stringResource(R.string.speaker),
                        containerColor = if (speakerOn) MaterialTheme.colorScheme.primary else {
                            if (isDarkVideoBackdrop) Color.White.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHighest
                        },
                        contentColor = if (speakerOn) MaterialTheme.colorScheme.onPrimary else {
                            if (isDarkVideoBackdrop) Color.White else MaterialTheme.colorScheme.onSurface
                        },
                        labelColor = if (isDarkVideoBackdrop) Color.White.copy(alpha = 0.9f) else {
                            if (speakerOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        onClick = {
                            speakerOn = !speakerOn
                            webRtcManager.setSpeakerphoneOn(speakerOn)
                        }
                    )
                    CallControlAction(
                        icon = Icons.Default.CallEnd,
                        label = stringResource(R.string.end_call),
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                        labelColor = if (isDarkVideoBackdrop) Color.White.copy(alpha = 0.9f) else MaterialTheme.colorScheme.error,
                        sizeDp = 52,
                        onClick = {
                            if (!endedHandled) {
                                endedHandled = true
                                signalingRepo.endCallImmediately(callId, "ended")
                            }
                            ActiveCallService.stop(context)
                            tonePlayer.stopAll()
                            webRtcManager.release()
                            onEndCall()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun CallControlAction(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    contentColor: Color,
    labelColor: Color,
    sizeDp: Int = 50,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier.widthIn(min = 54.dp)
    ) {
        Box(
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(CircleShape)
                .background(containerColor)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size(24.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
