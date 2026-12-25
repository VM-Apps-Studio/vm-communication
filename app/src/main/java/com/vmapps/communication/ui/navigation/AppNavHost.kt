package com.vmapps.communication.ui.navigation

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
fun AppNavHost(prefs: PreferencesManager) {
    val navController = rememberNavController()
    val authRepo = remember { AuthRepository() }
    val chatRepo = remember { ChatRepository() }
    val startDestination = if (authRepo.currentUser != null) "chats" else "login"

    NavHost(navController = navController, startDestination = startDestination) {
        composable("login") {
            LoginScreen(authRepo = authRepo) {
                navController.navigate("profile_setup") {
                    popUpTo("login") { inclusive = true }
                }
            }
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
                onOpenSettings = { navController.navigate("settings") },
                onOpenChat = { chatId -> navController.navigate("chat/$chatId") }
            )
        }
        composable("chat/{chatId}") { backStack ->
            val chatId = backStack.arguments?.getString("chatId") ?: return@composable
            val uid = authRepo.currentUser?.uid ?: ""
            ChatScreen(chatId = chatId, currentUid = uid, chatRepo = chatRepo)
        }
        composable("settings") {
            SettingsScreen(prefs = prefs, authRepo = authRepo) {
                navController.navigate("login") {
                    popUpTo(0) { inclusive = true }
                }
            }
        }
    }
}
