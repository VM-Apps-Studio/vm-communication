package com.vmapps.communication.data

data class UserProfile(
    val uid: String = "",
    val handle: String = "",
    val name: String = "",
    val photoUrl: String = "",
    val about: String = "",
    val hideLastSeen: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

data class ChatSummary(
    val id: String = "",
    val title: String = "",
    val members: List<String> = emptyList(),
    val lastMessage: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

data class ChatMessage(
    val id: String = "",
    val clientId: String = "",
    val senderId: String = "",
    val text: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val editedAt: Long? = null,
    val deliveryState: String = "sent"
)
