package com.vmapps.communication.chat

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.vmapps.communication.data.ChatMessage
import com.vmapps.communication.data.ChatSummary
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.util.UUID

class ChatRepository(private val db: FirebaseFirestore = FirebaseFirestore.getInstance()) {

    /**
     * Streams all chats that include `uid` in `members`, sorted newest-first client-side
     * so no composite Firestore index is required.
     */
    fun observeMyChats(uid: String): Flow<List<ChatSummary>> = callbackFlow {
        if (uid.isBlank()) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val listener = db.collection("chats")
            .whereArrayContains("members", uid)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = snap?.documents
                    ?.mapNotNull { doc ->
                        val hiddenFor = (doc.get("hiddenBy") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
                        if (uid in hiddenFor) return@mapNotNull null
                        val unreadMap = doc.get("unreadBy") as? Map<*, *>
                        val myUnread = (unreadMap?.get(uid) as? Number)?.toInt() ?: 0
                        doc.toObject(ChatSummary::class.java)?.copy(id = doc.id, unreadCount = myUnread)
                    }
                    ?.sortedByDescending { it.updatedAt }
                    ?: emptyList()
                trySend(list)
            }
        awaitClose { listener.remove() }
    }

    /**
     * Observes the human-readable peer display name for a 1-to-1 chat header.
     */
    fun observeChatTitle(chatId: String, currentUid: String): Flow<String> = callbackFlow {
        if (chatId.isBlank()) {
            trySend("")
            close()
            return@callbackFlow
        }
        val listener = db.collection("chats").document(chatId)
            .addSnapshotListener { snap, _ ->
                if (snap == null || !snap.exists()) {
                    trySend("")
                    return@addSnapshotListener
                }
                val members = (snap.get("members") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
                val otherUid = members.firstOrNull { it != currentUid }
                val storedTitle = snap.getString("title").orEmpty()
                if (!otherUid.isNullOrBlank()) {
                    db.collection("users").document(otherUid).get()
                        .addOnSuccessListener { userDoc ->
                            val peerName = userDoc.getString("name").orEmpty()
                                .ifBlank { userDoc.getString("handle").orEmpty().let { if (it.isNotBlank()) "@$it" else "" } }
                            trySend(peerName.ifBlank { storedTitle })
                        }
                        .addOnFailureListener { trySend(storedTitle) }
                } else {
                    trySend(storedTitle)
                }
            }
        awaitClose { listener.remove() }
    }

    fun observeMessages(chatId: String): Flow<List<ChatMessage>> = callbackFlow {
        val listener = db.collection("chats").document(chatId)
            .collection("messages")
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .limitToLast(100)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = snap?.documents?.mapNotNull { doc ->
                    doc.toObject(ChatMessage::class.java)?.copy(id = doc.id)
                } ?: emptyList()
                trySend(list)
            }
        awaitClose { listener.remove() }
    }

    suspend fun sendMessage(
        chatId: String,
        senderId: String,
        text: String,
        replyToText: String? = null
    ): Result<Unit> = runCatching {
        val clean = text.trim()
        require(clean.isNotEmpty())
        val msg = ChatMessage(
            clientId = UUID.randomUUID().toString(),
            senderId = senderId,
            text = clean,
            replyToText = replyToText,
            createdAt = System.currentTimeMillis(),
            deliveryState = "sent"
        )
        db.collection("chats").document(chatId)
            .collection("messages")
            .document(msg.clientId)
            .set(msg)
            .await()
        val otherUid = chatId.split("_").firstOrNull { it.isNotBlank() && it != senderId }
        val updates = mutableMapOf<String, Any>(
            "lastMessage" to (
                com.vmapps.communication.transfer.VoiceNoteHelper.extractSummaryLabel(clean)
                    ?: com.vmapps.communication.transfer.GoogleDriveShareHelper.parseDriveMessage(clean)?.let { "📎 ${it.fileName}" }
                    ?: clean
                ),
            "updatedAt" to msg.createdAt,
            "unreadBy.$senderId" to 0,
            "hiddenBy" to emptyList<String>()
        )
        if (!otherUid.isNullOrBlank()) {
            updates["unreadBy.$otherUid"] = FieldValue.increment(1)
        }
        db.collection("chats").document(chatId)
            .update(updates)
            .await()
    }

    suspend fun editMessage(chatId: String, messageId: String, newText: String): Result<Unit> = runCatching {
        db.collection("chats").document(chatId)
            .collection("messages").document(messageId)
            .update(mapOf("text" to newText.trim(), "editedAt" to System.currentTimeMillis()))
            .await()
    }

    suspend fun deleteForEveryone(chatId: String, messageId: String): Result<Unit> = runCatching {
        db.collection("chats").document(chatId)
            .collection("messages").document(messageId)
            .update(mapOf("text" to "", "deletedForEveryone" to true))
            .await()
    }

    suspend fun deleteForMe(chatId: String, messageId: String, uid: String): Result<Unit> = runCatching {
        db.collection("chats").document(chatId)
            .collection("messages").document(messageId)
            .update("deletedFor", FieldValue.arrayUnion(uid))
            .await()
    }

    suspend fun toggleReaction(chatId: String, messageId: String, uid: String, emoji: String): Result<Unit> = runCatching {
        db.collection("chats").document(chatId)
            .collection("messages").document(messageId)
            .update("reactions.$uid", emoji)
            .await()
    }

    suspend fun deleteChatsForMe(chatIds: Collection<String>, uid: String): Result<Unit> = runCatching {
        if (uid.isBlank()) return@runCatching
        val clean = chatIds.filter { it.isNotBlank() }.distinct()
        if (clean.isEmpty()) return@runCatching
        val batch = db.batch()
        clean.forEach { chatId ->
            val ref = db.collection("chats").document(chatId)
            batch.update(ref, mapOf("hiddenBy" to FieldValue.arrayUnion(uid), "unreadBy.$uid" to 0))
        }
        batch.commit().await()
    }

    suspend fun markChatRead(chatId: String, uid: String, sendReadReceipt: Boolean = true) {
        if (chatId.isBlank() || uid.isBlank()) return
        runCatching {
            val updates = mutableMapOf<String, Any>("unreadBy.$uid" to 0)
            if (sendReadReceipt) {
                updates["lastReadAt.$uid"] = System.currentTimeMillis()
            }
            db.collection("chats").document(chatId)
                .update(updates)
                .await()
        }
    }

    fun observePeerLastReadAt(chatId: String, peerUid: String): Flow<Long> = callbackFlow {
        if (chatId.isBlank() || peerUid.isBlank()) {
            trySend(0L)
            close()
            return@callbackFlow
        }
        val listener = db.collection("chats").document(chatId)
            .addSnapshotListener { snap, _ ->
                val map = snap?.get("lastReadAt") as? Map<*, *>
                val ts = (map?.get(peerUid) as? Number)?.toLong() ?: 0L
                trySend(ts)
            }
        awaitClose { listener.remove() }
    }
}
