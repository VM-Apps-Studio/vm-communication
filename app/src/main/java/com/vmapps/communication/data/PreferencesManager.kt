package com.vmapps.communication.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "vm_comm_prefs")

class PreferencesManager(private val context: Context) {
    private val darkModeKey = booleanPreferencesKey("dark_mode")
    private val languageKey = stringPreferencesKey("language")
    private val hideLastSeenKey = booleanPreferencesKey("hide_last_seen")
    private val hideReadReceiptsKey = booleanPreferencesKey("hide_read_receipts")

    val darkModeFlow: Flow<Boolean> = context.dataStore.data.map { it[darkModeKey] ?: false }
    val languageFlow: Flow<String> = context.dataStore.data.map { it[languageKey] ?: "hi" }
    val hideLastSeenFlow: Flow<Boolean> = context.dataStore.data.map { it[hideLastSeenKey] ?: false }
    val hideReadReceiptsFlow: Flow<Boolean> = context.dataStore.data.map { it[hideReadReceiptsKey] ?: false }

    suspend fun setDarkMode(enabled: Boolean) {
        context.dataStore.edit { it[darkModeKey] = enabled }
    }

    suspend fun setLanguage(lang: String) {
        context.dataStore.edit { it[languageKey] = lang }
    }

    suspend fun setHideLastSeen(enabled: Boolean) {
        context.dataStore.edit { it[hideLastSeenKey] = enabled }
    }

    suspend fun setHideReadReceipts(enabled: Boolean) {
        context.dataStore.edit { it[hideReadReceiptsKey] = enabled }
    }
}
