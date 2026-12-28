package com.vmapps.communication.data

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

data class AccessConfig(
    val requireApproval: Boolean = false,
    val adminUid: String = ""
)

data class UserAccessRecord(
    val uid: String = "",
    val name: String = "",
    val handle: String = "",
    val photoUrl: String = "",
    val accessStatus: String = "pending",
    val allowChat: Boolean = true,
    val allowCall: Boolean = true,
    val allowVideo: Boolean = true,
    val createdAt: Long = 0L
)

class AccessControlRepository(
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance()
) {
    fun observeAccessConfig(): Flow<AccessConfig> = callbackFlow {
        val listener = db.collection("app_config").document("access")
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    trySend(AccessConfig())
                    return@addSnapshotListener
                }
                if (snap == null || !snap.exists()) {
                    trySend(AccessConfig())
                    return@addSnapshotListener
                }
                trySend(
                    AccessConfig(
                        requireApproval = snap.getBoolean("requireApproval") ?: false,
                        adminUid = snap.getString("adminUid").orEmpty().trim()
                    )
                )
            }
        awaitClose { listener.remove() }
    }

    suspend fun setRequireApproval(enabled: Boolean): Result<Unit> = runCatching {
        db.collection("app_config").document("access")
            .set(mapOf("requireApproval" to enabled), SetOptions.merge())
            .await()
    }

    fun observeAllUsers(): Flow<List<UserAccessRecord>> = callbackFlow {
        val listener = db.collection("users")
            .addSnapshotListener { snap, err ->
                if (err != null || snap == null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = snap.documents.map { doc ->
                    UserAccessRecord(
                        uid = doc.id,
                        name = doc.getString("name").orEmpty(),
                        handle = doc.getString("handle").orEmpty(),
                        photoUrl = doc.getString("photoUrl").orEmpty(),
                        accessStatus = doc.getString("accessStatus")?.lowercase().orEmpty().ifBlank { "pending" },
                        allowChat = doc.getBoolean("allowChat") ?: true,
                        allowCall = doc.getBoolean("allowCall") ?: true,
                        allowVideo = doc.getBoolean("allowVideo") ?: true,
                        createdAt = doc.getLong("createdAt") ?: 0L
                    )
                }.sortedWith(
                    compareBy<UserAccessRecord> {
                        when (it.accessStatus) {
                            "pending" -> 0
                            "approved" -> 1
                            else -> 2
                        }
                    }.thenBy { it.name.lowercase() }
                )
                trySend(list)
            }
        awaitClose { listener.remove() }
    }

    suspend fun updateUserAccess(
        uid: String,
        status: String,
        allowChat: Boolean,
        allowCall: Boolean,
        allowVideo: Boolean
    ): Result<Unit> = runCatching {
        db.collection("users").document(uid)
            .set(
                mapOf(
                    "accessStatus" to status,
                    "allowChat" to allowChat,
                    "allowCall" to allowCall,
                    "allowVideo" to allowVideo
                ),
                SetOptions.merge()
            )
            .await()
    }

    suspend fun bulkUpdateStatus(
        uids: List<String>,
        status: String,
        allowChat: Boolean,
        allowCall: Boolean,
        allowVideo: Boolean
    ): Result<Unit> = runCatching {
        if (uids.isEmpty()) return@runCatching
        val payload = mapOf(
            "accessStatus" to status,
            "allowChat" to allowChat,
            "allowCall" to allowCall,
            "allowVideo" to allowVideo
        )
        uids.chunked(400).forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { uid ->
                batch.set(db.collection("users").document(uid), payload, SetOptions.merge())
            }
            batch.commit().await()
        }
    }

    suspend fun bulkSetVideo(uids: List<String>, allowVideo: Boolean): Result<Unit> = runCatching {
        if (uids.isEmpty()) return@runCatching
        uids.chunked(400).forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { uid ->
                batch.set(
                    db.collection("users").document(uid),
                    mapOf("allowVideo" to allowVideo),
                    SetOptions.merge()
                )
            }
            batch.commit().await()
        }
    }

    suspend fun deleteUserProfiles(users: List<UserAccessRecord>): Result<Unit> = runCatching {
        if (users.isEmpty()) return@runCatching
        users.chunked(200).forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { user ->
                batch.delete(db.collection("users").document(user.uid))
            }
            batch.commit().await()
        }
        // Best-effort handle cleanup for stale profiles owned by deleted UID
        users.forEach { user ->
            val h = user.handle.trim().lowercase()
            if (h.isNotBlank()) {
                runCatching {
                    val handleRef = db.collection("handles").document(h)
                    val snap = handleRef.get().await()
                    if (snap.exists() && snap.getString("uid") == user.uid) {
                        handleRef.delete().await()
                    }
                }
            }
        }
    }
}
