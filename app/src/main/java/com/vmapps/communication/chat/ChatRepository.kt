package com.vmapps.communication.chat

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.vmapps.communication.data.ChatMessage
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.util.UUID

class ChatRepository(private val db: FirebaseFirestore = FirebaseFirestore.getInstance()) {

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
        db.collection("chats").document(chatId)
            .update(mapOf("lastMessage" to clean, "updatedAt" to msg.createdAt))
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
}
