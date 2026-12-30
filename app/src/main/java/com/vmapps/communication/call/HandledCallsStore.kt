package com.vmapps.communication.call

import android.content.Context
import android.content.SharedPreferences

/**
 * Process-surviving store of call IDs that this device already handled, answered, declined, or ended.
 * Prevents stale Firestore call documents from ever re-ringing or auto-redialing across restarts.
 */
object HandledCallsStore {
    private const val PREFS_NAME = "vm_handled_calls"
    private const val KEY_IDS = "ids"
    private const val MAX_STORED = 80

    private val lock = Any()
    private val memoryIds = LinkedHashSet<String>()
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        synchronized(lock) {
            if (prefs != null) return
            val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = sp
            val saved = sp.getStringSet(KEY_IDS, emptySet()).orEmpty()
            memoryIds.addAll(saved)
        }
    }

    fun markHandled(callId: String) {
        if (callId.isBlank()) return
        synchronized(lock) {
            memoryIds.remove(callId)
            memoryIds.add(callId)
            while (memoryIds.size > MAX_STORED) {
                val first = memoryIds.firstOrNull() ?: break
                memoryIds.remove(first)
            }
            prefs?.edit()?.putStringSet(KEY_IDS, memoryIds.toSet())?.apply()
        }
    }

    fun isHandled(callId: String): Boolean {
        if (callId.isBlank()) return true
        synchronized(lock) {
            return callId in memoryIds
        }
    }

    fun clear() {
        synchronized(lock) {
            memoryIds.clear()
            prefs?.edit()?.remove(KEY_IDS)?.apply()
        }
    }
}
