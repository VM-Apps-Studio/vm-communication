package com.vmapps.communication.ui.navigation

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.vmapps.communication.BuildConfig
import com.vmapps.communication.R
import com.vmapps.communication.auth.AuthRepository
import com.vmapps.communication.call.CallSignalingRepository
import com.vmapps.communication.chat.ChatRepository
import com.vmapps.communication.data.ContactsRepository
import com.vmapps.communication.data.PreferencesManager
import com.vmapps.communication.data.PresenceManager
import com.vmapps.communication.service.VMFirebaseMessagingService
import com.vmapps.communication.ui.components.UpdateDialog
import com.vmapps.communication.ui.screens.*
import com.vmapps.communication.update.AppUpdater
import com.vmapps.communication.update.ReleaseInfo

@Composable
fun AppNavHost(prefs: PreferencesManager, activity: ComponentActivity) {
    val navController = rememberNavController()
    val authRepo = remember { AuthRepository() }
    val chatRepo = remember { ChatRepository() }
    val contactsRepo = remember { ContactsRepository() }
    val signalingRepo = remember { CallSignalingRepository() }
    val presenceManager = remember { PresenceManager() }
    val hideLastSeen by prefs.hideLastSeenFlow.collectAsState(initial = false)
    val signedInUid = authRepo.currentUser?.uid

    LaunchedEffect(signedInUid, hideLastSeen) {
        if (!signedInUid.isNullOrBlank()) {
            VMFirebaseMessagingService.ensureChannel(activity)
            VMFirebaseMessagingService.syncCurrentFcmToken()
            if (hideLastSeen) {
                presenceManager.setOffline(signedInUid)
            } else {
                presenceManager.setOnline(signedInUid)
            }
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
        composable("chats") {
            val uid = authRepo.currentUser?.uid ?: ""
            ChatsListScreen(
                currentUid = uid,
                chatRepo = chatRepo,
                contactsRepo = contactsRepo,
                onOpenTab = navigateTab,
                onOpenChat = { chatId -> navController.navigate("chat/$chatId") }
            )
        }
        composable("calls") {
            CallHistoryScreen(
                authRepo = authRepo,
                contactsRepo = contactsRepo,
                onOpenTab = navigateTab,
                onStartCall = { chatId, isVideo -> navController.navigate("call/$chatId/$isVideo") }
            )
        }
        composable("contacts") {
            ContactsScreen(
                authRepo = authRepo,
                contactsRepo = contactsRepo,
                onOpenTab = navigateTab,
                onOpenChat = { chatId -> navController.navigate("chat/$chatId") }
            )
        }
        composable("chat/{chatId}") { backStack ->
            val chatId = backStack.arguments?.getString("chatId") ?: return@composable
            val uid = authRepo.currentUser?.uid ?: ""
            ChatScreen(
                chatId = chatId,
                currentUid = uid,
                chatRepo = chatRepo,
                onBack = { navController.popBackStack() },
                onStartCall = { isVideo -> navController.navigate("call/$chatId/$isVideo") }
            )
        }
        composable("call/{chatId}/{isVideo}") { backStack ->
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
                onEndCall = { navController.popBackStack() }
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
                onSignedOut = {
                    pendingLoginBanner = null
                    navController.navigate("login") {
                        popUpTo(0) { inclusive = true }
                    }
                }
            )
        }
    }
}
