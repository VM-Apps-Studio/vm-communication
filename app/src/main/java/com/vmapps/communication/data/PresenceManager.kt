package com.vmapps.communication.data

import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

class PresenceManager(
    private val rtdb: FirebaseDatabase = FirebaseDatabase.getInstance()
) {
    fun setOnline(uid: String) {
        runCatching {
            val ref = rtdb.getReference("presence").child(uid)
            ref.setValue(mapOf("online" to true, "lastSeen" to ServerValue.TIMESTAMP))
            ref.onDisconnect().setValue(mapOf("online" to false, "lastSeen" to ServerValue.TIMESTAMP))
        }
    }

    fun setOffline(uid: String) {
        runCatching {
            val ref = rtdb.getReference("presence").child(uid)
            ref.setValue(mapOf("online" to false, "lastSeen" to ServerValue.TIMESTAMP))
        }
    }

    fun setTyping(chatId: String, uid: String, typing: Boolean) {
        runCatching {
            val ref = rtdb.getReference("typing").child(chatId).child(uid)
            ref.setValue(typing)
            if (typing) {
                ref.onDisconnect().setValue(false)
            }
        }
    }

    fun observeOnline(uid: String): Flow<Pair<Boolean, Long>> = callbackFlow {
        val ref = runCatching { rtdb.getReference("presence").child(uid) }.getOrNull()
        if (ref == null) {
            trySend(false to 0L)
            close()
            return@callbackFlow
        }
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val online = snapshot.child("online").getValue(Boolean::class.java) ?: false
                val lastSeen = snapshot.child("lastSeen").getValue(Long::class.java) ?: 0L
                trySend(online to lastSeen)
            }
            override fun onCancelled(error: DatabaseError) {
                trySend(false to 0L)
            }
        }
        ref.addValueEventListener(listener)
        awaitClose { ref.removeEventListener(listener) }
    }

    fun observeOnlineMap(uids: Collection<String>): Flow<Map<String, Boolean>> = callbackFlow {
        val clean = uids.filter { it.isNotBlank() }.distinct()
        if (clean.isEmpty()) {
            trySend(emptyMap())
            close()
            return@callbackFlow
        }
        val state = mutableMapOf<String, Boolean>()
        val attached = clean.mapNotNull { uid ->
            val ref = runCatching { rtdb.getReference("presence").child(uid) }.getOrNull() ?: return@mapNotNull null
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val online = snapshot.child("online").getValue(Boolean::class.java) ?: false
                    state[uid] = online
                    trySend(state.toMap())
                }
                override fun onCancelled(error: DatabaseError) = Unit
            }
            ref.addValueEventListener(listener)
            ref to listener
        }
        awaitClose { attached.forEach { (ref, listener) -> ref.removeEventListener(listener) } }
    }


    fun observePresenceDetailsMap(uids: Collection<String>): Flow<Map<String, Pair<Boolean, Long>>> = callbackFlow {
        val clean = uids.filter { it.isNotBlank() }.distinct()
        if (clean.isEmpty()) {
            trySend(emptyMap())
            close()
            return@callbackFlow
        }
        val state = mutableMapOf<String, Pair<Boolean, Long>>()
        val attached = clean.mapNotNull { uid ->
            val ref = runCatching { rtdb.getReference("presence").child(uid) }.getOrNull() ?: return@mapNotNull null
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val online = snapshot.child("online").getValue(Boolean::class.java) ?: false
                    val lastSeen = snapshot.child("lastSeen").getValue(Long::class.java) ?: 0L
                    state[uid] = online to lastSeen
                    trySend(state.toMap())
                }
                override fun onCancelled(error: DatabaseError) = Unit
            }
            ref.addValueEventListener(listener)
            ref to listener
        }
        awaitClose { attached.forEach { (ref, listener) -> ref.removeEventListener(listener) } }
    }

    fun observeTyping(chatId: String, otherUid: String): Flow<Boolean> = callbackFlow {
        val ref = runCatching { rtdb.getReference("typing").child(chatId).child(otherUid) }.getOrNull()
        if (ref == null) {
            trySend(false)
            close()
            return@callbackFlow
        }
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                trySend(snapshot.getValue(Boolean::class.java) ?: false)
            }
            override fun onCancelled(error: DatabaseError) {
                trySend(false)
            }
        }
        ref.addValueEventListener(listener)
        awaitClose { ref.removeEventListener(listener) }
    }
}
