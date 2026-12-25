package com.vmapps.communication.data

data class UserProfile(
    val uid: String = "",
    val handle: String = "",
    val name: String = "",
    val photoUrl: String = "",
    val about: String = "",
    val hideLastSeen: Boolean = false,
    val hideReadReceipts: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

data class ContactEntry(
    val otherUid: String = "",
    val handle: String = "",
    val name: String = "",
    val state: String = "pending"
)

data class ChatSummary(
    val id: String = "",
    val title: String = "",
    val members: List<String> = emptyList(),
    val lastMessage: String = "",
    val unreadCount: Int = 0,
    val updatedAt: Long = System.currentTimeMillis()
)

data class ChatMessage(
    val id: String = "",
    val clientId: String = "",
    val senderId: String = "",
    val text: String = "",
    val replyToText: String? = null,
    val reactions: Map<String, String> = emptyMap(),
    val createdAt: Long = System.currentTimeMillis(),
    val editedAt: Long? = null,
    val deletedForEveryone: Boolean = false,
    val deletedFor: List<String> = emptyList(),
    val deliveryState: String = "sent"
)

data class CallRecord(
    val id: String = "",
    val peerName: String = "",
    val peerHandle: String = "",
    val direction: String = "outgoing", // incoming, outgoing, missed
    val type: String = "audio",
    val durationSec: Int = 0,
    val startedAt: Long = System.currentTimeMillis()
)
