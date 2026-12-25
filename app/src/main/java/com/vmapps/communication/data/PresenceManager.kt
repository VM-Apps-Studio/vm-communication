package com.vmapps.communication.data

import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue

class PresenceManager(
    private val rtdb: FirebaseDatabase = FirebaseDatabase.getInstance()
) {
    fun setOnline(uid: String) {
        val ref = rtdb.getReference("presence").child(uid)
        ref.setValue(mapOf("online" to true, "lastSeen" to ServerValue.TIMESTAMP))
        ref.onDisconnect().setValue(mapOf("online" to false, "lastSeen" to ServerValue.TIMESTAMP))
    }

    fun setTyping(chatId: String, uid: String, typing: Boolean) {
        val ref = rtdb.getReference("typing").child(chatId).child(uid)
        ref.setValue(typing)
        if (typing) {
            ref.onDisconnect().setValue(false)
        }
    }
}
