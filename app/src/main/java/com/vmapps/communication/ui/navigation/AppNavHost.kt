package com.vmapps.communication.ui.navigation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.*
import android.widget.Toast
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.vmapps.communication.BuildConfig
import com.vmapps.communication.R
import com.vmapps.communication.auth.AuthRepository
import com.vmapps.communication.call.CallSignalingRepository
import com.vmapps.communication.call.CallTonePlayer
import com.vmapps.communication.PendingAnswerCall
import com.vmapps.communication.call.HandledCallsStore
import com.vmapps.communication.call.IncomingCall
import com.vmapps.communication.chat.ChatRepository
import com.vmapps.communication.data.AccessConfig
import com.vmapps.communication.data.AccessControlRepository
import com.vmapps.communication.data.ContactsRepository
import com.vmapps.communication.data.PreferencesManager
import com.vmapps.communication.data.PresenceManager
import com.vmapps.communication.service.IncomingCallListenerService
import com.vmapps.communication.service.VMFirebaseMessagingService
import com.vmapps.communication.ui.components.UpdateDialog
import com.vmapps.communication.ui.screens.*
import com.vmapps.communication.update.AppUpdater
import com.vmapps.communication.update.ReleaseInfo
import kotlinx.coroutines.launch

@Composable
fun AppNavHost(
    prefs: PreferencesManager,
    activity: ComponentActivity,
    pendingAnswerCall: PendingAnswerCall? = null,
    onPendingAnswerConsumed: () -> Unit = {}
) {
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val authRepo = remember { AuthRepository() }
    val chatRepo = remember { ChatRepository() }
    val contactsRepo = remember { ContactsRepository() }
    val signalingRepo = remember { CallSignalingRepository() }
    val presenceManager = remember { PresenceManager() }
    val accessRepo = remember { AccessControlRepository() }
    val tonePlayer = remember { CallTonePlayer(activity) }
    val hideLastSeen by prefs.hideLastSeenFlow.collectAsState(initial = false)
    val hideReadReceipts by prefs.hideReadReceiptsFlow.collectAsState(initial = false)
    val navBackStack by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStack?.destination?.route.orEmpty()
    val isInCall = currentRoute.startsWith("call/") || currentRoute.startsWith("incoming_call/")
    val signedInUid by remember { authRepo.observeCurrentUid() }
        .collectAsState(initial = authRepo.currentUser?.uid.orEmpty())
    val accessConfig by remember { accessRepo.observeAccessConfig() }
        .collectAsState(initial = AccessConfig())
    val myProfile by remember(signedInUid) { authRepo.observeMyProfile() }
        .collectAsState(initial = null)
    val isAdmin = signedInUid.isNotBlank() &&
        accessConfig.adminUid.isNotBlank() &&
        accessConfig.adminUid == signedInUid
    val myAccessStatus = myProfile?.accessStatus?.trim()?.lowercase().orEmpty()
    val isSuspended = myAccessStatus == "suspended"
    val isAccessBlocked = signedInUid.isNotBlank() &&
        !isAdmin &&
        myProfile != null &&
        (isSuspended || (accessConfig.requireApproval && myAccessStatus != "approved"))
    val pendingRequests by remember(signedInUid) {
        contactsRepo.observeIncomingRequests(signedInUid)
    }.collectAsState(initial = emptyList())

    DisposableEffect(Unit) {
        onDispose { tonePlayer.stopAll() }
    }

    LaunchedEffect(signedInUid, hideLastSeen, isAccessBlocked) {
        if (signedInUid.isNotBlank()) {
            VMFirebaseMessagingService.ensureChannel(activity)
            VMFirebaseMessagingService.syncCurrentFcmToken()
            if (!isAccessBlocked) {
                IncomingCallListenerService.start(activity)
            } else {
                IncomingCallListenerService.stop(activity)
            }
            if (hideLastSeen) {
                presenceManager.setOffline(signedInUid)
            } else {
                presenceManager.setOnline(signedInUid)
            }
        } else {
            IncomingCallListenerService.stop(activity)
        }
    }

    val incomingCall by remember(signedInUid) {
        signalingRepo.observeIncomingCall(signedInUid)
    }.collectAsState(initial = null)

    var handledCallIds by remember { mutableStateOf(setOf<String>()) }
    val activeIncoming = incomingCall?.takeIf {
        !isAccessBlocked &&
            !isInCall &&
            it.callId !in handledCallIds &&
            !HandledCallsStore.isHandled(it.callId)
    }

    LaunchedEffect(pendingAnswerCall, signedInUid, isAccessBlocked) {
        val ans = pendingAnswerCall ?: return@LaunchedEffect
        if (signedInUid.isNotBlank() && !isAccessBlocked && !HandledCallsStore.isHandled(ans.callId)) {
            handledCallIds = handledCallIds + ans.callId
            HandledCallsStore.markHandled(ans.callId)
            VMFirebaseMessagingService.cancelIncomingCallNotification(activity)
            IncomingCallListenerService.stopRingtoneOnly()
            tonePlayer.stopAll()
            scope.launch { signalingRepo.updateCallStatus(ans.callId, "accepted") }
            navController.navigate("incoming_call/${ans.callId}/${ans.chatId}/${ans.isVideo}")
        }
        onPendingAnswerConsumed()
    }

    LaunchedEffect(activeIncoming?.callId) {
        if (activeIncoming != null) {
            signalingRepo.markRinging(activeIncoming.callId)
            tonePlayer.startIncomingRingtone()
        } else {
            tonePlayer.stopAll()
        }
    }

    val startDestination = if (authRepo.currentUser != null) "chats" else "login"

    var pendingLoginEmail by remember { mutableStateOf("") }
    var pendingLoginBanner by remember { mutableStateOf<String?>(null) }
    val accountCreatedMsg = stringResource(R.string.account_created_sign_in)
    var startupUpdate by remember { mutableStateOf<ReleaseInfo?>(null) }
    var dismissedStartupCheck by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!dismissedStartupCheck) {
            AppUpdater.fetchLatestRelease().onSuccess { release ->
                val newer = AppUpdater.isNewer(
                    BuildConfig.VERSION_NAME,
                    BuildConfig.VERSION_CODE,
                    release.versionName,
                    release.versionCode
                )
                if (newer && !release.apkUrl.isNullOrBlank()) {
                    startupUpdate = release
                }
            }
        }
    }

    val navigateTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo("chats") { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    if (startupUpdate != null) {
        UpdateDialog(
            release = startupUpdate!!,
            onDismiss = {
                dismissedStartupCheck = true
                startupUpdate = null
            }
        )
    }

    if (isAccessBlocked) {
        tonePlayer.stopAll()
        VMFirebaseMessagingService.cancelIncomingCallNotification(activity)
        AccessGateScreen(
            isSuspended = isSuspended,
            onRefresh = { scope.launch { authRepo.fetchMyProfile() } },
            onSignOut = {
                IncomingCallListenerService.stop(activity)
                authRepo.signOut()
                handledCallIds = emptySet()
            }
        )
        return
    }

    if (activeIncoming != null) {
        IncomingCallOverlay(
            call = activeIncoming,
            onAccept = {
                handledCallIds = handledCallIds + activeIncoming.callId
                HandledCallsStore.markHandled(activeIncoming.callId)
                VMFirebaseMessagingService.cancelIncomingCallNotification(activity)
                IncomingCallListenerService.stopRingtoneOnly()
                tonePlayer.stopAll()
                scope.launch { signalingRepo.updateCallStatus(activeIncoming.callId, "accepted") }
                navController.navigate("incoming_call/${activeIncoming.callId}/${activeIncoming.chatId}/${activeIncoming.isVideo}")
            },
            onDecline = {
                handledCallIds = handledCallIds + activeIncoming.callId
                HandledCallsStore.markHandled(activeIncoming.callId)
                VMFirebaseMessagingService.cancelIncomingCallNotification(activity)
                IncomingCallListenerService.stopRingtoneOnly()
                tonePlayer.stopAll()
                signalingRepo.endCallImmediately(activeIncoming.callId, "declined")
            }
        )
    }

    NavHost(navController = navController, startDestination = startDestination) {
        composable("login") {
            LoginScreen(
                activity = activity,
                prefs = prefs,
                authRepo = authRepo,
                initialEmail = pendingLoginEmail,
                infoBanner = pendingLoginBanner,
                onSignedIn = { needsHandle ->
                    pendingLoginBanner = null
                    val dest = if (needsHandle) "profile_setup" else "chats"
                    navController.navigate(dest) {
                        popUpTo("login") { inclusive = true }
                    }
                },
                onOpenSignUp = {
                    pendingLoginBanner = null
                    navController.navigate("signup")
                }
            )
        }
        composable("signup") {
            SignUpScreen(
                authRepo = authRepo,
                onBack = { navController.popBackStack() },
                onAccountCreated = { createdEmail ->
                    pendingLoginEmail = createdEmail
                    pendingLoginBanner = accountCreatedMsg
                    navController.popBackStack("login", inclusive = false)
                }
            )
        }
        composable("profile_setup") {
            ProfileSetupScreen(
                authRepo = authRepo,
                onBack = {
                    authRepo.signOut()
                    navController.navigate("login") {
                        popUpTo(0) { inclusive = true }
                    }
                },
                onDone = {
                    navController.navigate("chats") {
                        popUpTo("profile_setup") { inclusive = true }
                    }
                }
            )
        }
        composable("edit_profile") {
            EditProfileScreen(
                authRepo = authRepo,
                onBack = { navController.popBackStack() }
            )
        }
        composable("appearance_settings") {
            AppearanceSettingsScreen(
                prefs = prefs,
                onBack = { navController.popBackStack() }
            )
        }
        composable("privacy_settings") {
            PrivacySettingsScreen(
                prefs = prefs,
                onBack = { navController.popBackStack() }
            )
        }
        composable("user_guide") {
            UserGuideScreen(onBack = { navController.popBackStack() })
        }
        composable("admin_panel") {
            AdminPanelScreen(
                ownerUid = signedInUid,
                accessRepo = accessRepo,
                presenceManager = presenceManager,
                onBack = { navController.popBackStack() }
            )
        }
        composable("chats") {
            val chatRestricted = stringResource(R.string.feature_restricted_chat)
            ChatsListScreen(
                currentUid = signedInUid,
                chatRepo = chatRepo,
                contactsRepo = contactsRepo,
                onOpenTab = navigateTab,
                onOpenChat = { chatId ->
                    if (!isAdmin && myProfile != null && myProfile?.allowChat == false) {
                        Toast.makeText(activity, chatRestricted, Toast.LENGTH_SHORT).show()
                    } else {
                        navController.navigate("chat/$chatId")
                    }
                },
                pendingRequestsCount = pendingRequests.size
            )
        }
        composable("calls") {
            val callRestricted = stringResource(R.string.feature_restricted_call)
            val videoRestricted = stringResource(R.string.feature_restricted_video)
            CallHistoryScreen(
                authRepo = authRepo,
                contactsRepo = contactsRepo,
                onOpenTab = navigateTab,
                onStartCall = { chatId, isVideo ->
                    val blocked = !isAdmin && myProfile != null && (
                        if (isVideo) myProfile?.allowVideo == false else myProfile?.allowCall == false
                    )
                    if (blocked) {
                        Toast.makeText(activity, if (isVideo) videoRestricted else callRestricted, Toast.LENGTH_SHORT).show()
                    } else {
                        navController.navigate("call/$chatId/$isVideo")
                    }
                }
            )
        }
        composable("contacts") {
            val chatRestricted = stringResource(R.string.feature_restricted_chat)
            val callRestricted = stringResource(R.string.feature_restricted_call)
            val videoRestricted = stringResource(R.string.feature_restricted_video)
            ContactsScreen(
                authRepo = authRepo,
                contactsRepo = contactsRepo,
                onOpenTab = navigateTab,
                onOpenChat = { chatId ->
                    if (!isAdmin && myProfile != null && myProfile?.allowChat == false) {
                        Toast.makeText(activity, chatRestricted, Toast.LENGTH_SHORT).show()
                    } else {
                        navController.navigate("chat/$chatId")
                    }
                },
                onStartCall = { chatId, isVideo ->
                    val blocked = !isAdmin && myProfile != null && (
                        if (isVideo) myProfile?.allowVideo == false else myProfile?.allowCall == false
                    )
                    if (blocked) {
                        Toast.makeText(activity, if (isVideo) videoRestricted else callRestricted, Toast.LENGTH_SHORT).show()
                    } else {
                        navController.navigate("call/$chatId/$isVideo")
                    }
                }
            )
        }
        composable("chat/{chatId}") { backStack ->
            val chatId = backStack.arguments?.getString("chatId") ?: return@composable
            val uid = authRepo.currentUser?.uid ?: ""
            val callRestricted = stringResource(R.string.feature_restricted_call)
            val videoRestricted = stringResource(R.string.feature_restricted_video)
            ChatScreen(
                chatId = chatId,
                currentUid = uid,
                chatRepo = chatRepo,
                hideReadReceipts = hideReadReceipts,
                onBack = { navController.popBackStack() },
                onStartCall = { isVideo ->
                    val blocked = !isAdmin && myProfile != null && (
                        if (isVideo) myProfile?.allowVideo == false else myProfile?.allowCall == false
                    )
                    if (blocked) {
                        Toast.makeText(activity, if (isVideo) videoRestricted else callRestricted, Toast.LENGTH_SHORT).show()
                    } else {
                        navController.navigate("call/$chatId/$isVideo")
                    }
                }
            )
        }
        composable("call/{chatId}/{isVideo}") { backStack ->
            val chatId = backStack.arguments?.getString("chatId") ?: return@composable
            val isVideo = backStack.arguments?.getString("isVideo")?.toBoolean() ?: false
            val uid = authRepo.currentUser?.uid ?: ""
            val name = authRepo.currentUser?.displayName.orEmpty().ifBlank { authRepo.currentUser?.email.orEmpty() }
            val peerTitle by chatRepo.observeChatTitle(chatId, uid).collectAsState(initial = "")
            val targetPeerUid = chatId.split("_").firstOrNull { it.isNotBlank() && it != uid }.orEmpty()
            AudioCallScreen(
                chatId = chatId,
                callerUid = uid,
                callerName = name,
                peerName = peerTitle.ifBlank { stringResource(R.string.app_name) },
                isVideo = isVideo,
                signalingRepo = signalingRepo,
                peerUid = targetPeerUid,
                onEndCall = {
                    val cur = navController.currentBackStackEntry?.destination?.route.orEmpty()
                    if (cur.startsWith("call/") || cur.startsWith("incoming_call/")) {
                        navController.popBackStack()
                    }
                }
            )
        }
        composable("incoming_call/{callId}/{chatId}/{isVideo}") { backStack ->
            val callId = backStack.arguments?.getString("callId") ?: return@composable
            val chatId = backStack.arguments?.getString("chatId") ?: return@composable
            val isVideo = backStack.arguments?.getString("isVideo")?.toBoolean() ?: false
            val uid = authRepo.currentUser?.uid ?: ""
            val name = authRepo.currentUser?.displayName.orEmpty().ifBlank { authRepo.currentUser?.email.orEmpty() }
            val peerTitle by chatRepo.observeChatTitle(chatId, uid).collectAsState(initial = "")
            AudioCallScreen(
                chatId = chatId,
                callerUid = uid,
                callerName = name,
                peerName = peerTitle.ifBlank { stringResource(R.string.app_name) },
                isVideo = isVideo,
                signalingRepo = signalingRepo,
                incomingCallId = callId,
                onEndCall = {
                    val cur = navController.currentBackStackEntry?.destination?.route.orEmpty()
                    if (cur.startsWith("call/") || cur.startsWith("incoming_call/")) {
                        navController.popBackStack()
                    }
                }
            )
        }
        composable("settings") {
            SettingsScreen(
                prefs = prefs,
                authRepo = authRepo,
                onOpenTab = navigateTab,
                onOpenAppearance = { navController.navigate("appearance_settings") },
                onOpenPrivacy = { navController.navigate("privacy_settings") },
                onOpenGuide = { navController.navigate("user_guide") },
                onEditProfile = { navController.navigate("edit_profile") },
                isAdmin = isAdmin,
                onOpenAdminPanel = { navController.navigate("admin_panel") },
                onSignedOut = {
                    IncomingCallListenerService.stop(activity)
                    pendingLoginBanner = null
                    handledCallIds = emptySet()
                    navController.navigate("login") {
                        popUpTo(0) { inclusive = true }
                    }
                }
            )
        }
    }
}

@Composable
private fun IncomingCallOverlay(
    call: IncomingCall,
    onAccept: () -> Unit,
    onDecline: () -> Unit
) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (call.isVideo) Icons.Default.Videocam else Icons.Default.Call,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Text(
                    text = call.callerName.ifBlank { stringResource(R.string.app_name) },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(if (call.isVideo) R.string.incoming_call_video else R.string.incoming_call_audio),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally)
                ) {
                    FilledTonalButton(
                        onClick = onDecline,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        ),
                        modifier = Modifier.height(44.dp).weight(1f)
                    ) {
                        Icon(Icons.Default.CallEnd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.decline_call))
                    }
                    Button(
                        onClick = onAccept,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                        modifier = Modifier.height(44.dp).weight(1f)
                    ) {
                        Icon(
                            imageVector = if (call.isVideo) Icons.Default.Videocam else Icons.Default.Call,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.answer_call))
                    }
                }
            }
        }
    }
}
