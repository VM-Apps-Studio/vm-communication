package com.vmapps.communication.ui.navigation

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.vmapps.communication.auth.AuthRepository
import com.vmapps.communication.chat.ChatRepository
import com.vmapps.communication.data.PreferencesManager
import com.vmapps.communication.ui.screens.*

@Composable
fun AppNavHost(prefs: PreferencesManager, activity: ComponentActivity) {
    val navController = rememberNavController()
    val authRepo = remember { AuthRepository() }
    val chatRepo = remember { ChatRepository() }
    val startDestination = if (authRepo.currentUser != null) "chats" else "login"

    val navigateTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo("chats") { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    NavHost(navController = navController, startDestination = startDestination) {
        composable("login") {
            LoginScreen(
                activity = activity,
                authRepo = authRepo,
                onSuccess = {
                    navController.navigate("profile_setup") {
                        popUpTo("login") { inclusive = true }
                    }
                },
                onPreviewUi = {
                    navController.navigate("chats")
                }
            )
        }
        composable("profile_setup") {
            ProfileSetupScreen(authRepo = authRepo) {
                navController.navigate("chats") {
                    popUpTo("profile_setup") { inclusive = true }
                }
            }
        }
        composable("chats") {
            ChatsListScreen(
                onOpenTab = navigateTab,
                onOpenChat = { chatId -> navController.navigate("chat/$chatId") }
            )
        }
        composable("calls") {
            CallHistoryScreen(
                onOpenTab = navigateTab,
                onStartAudioCall = { peer -> navController.navigate("audio_call/$peer") }
            )
        }
        composable("audio_call/{peerName}") { backStack ->
            val peerName = backStack.arguments?.getString("peerName") ?: "Call"
            AudioCallScreen(
                peerName = peerName,
                onEndCall = { navController.popBackStack() }
            )
        }
        composable("contacts") {
            ContactsScreen(onOpenTab = navigateTab)
        }
        composable("chat/{chatId}") { backStack ->
            val chatId = backStack.arguments?.getString("chatId") ?: return@composable
            val uid = authRepo.currentUser?.uid ?: ""
            ChatScreen(
                chatId = chatId,
                currentUid = uid,
                chatRepo = chatRepo,
                onBack = { navController.popBackStack() }
            )
        }
        composable("settings") {
            SettingsScreen(
                prefs = prefs,
                authRepo = authRepo,
                onOpenTab = navigateTab,
                onSignedOut = {
                    navController.navigate("login") {
                        popUpTo(0) { inclusive = true }
                    }
                }
            )
        }
    }
}
