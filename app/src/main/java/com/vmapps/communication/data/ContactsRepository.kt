package com.vmapps.communication.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

class ContactsRepository(
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance()
) {
    private val myUid get() = auth.currentUser?.uid

    suspend fun findUserByHandle(handleRaw: String): Result<UserProfile?> = runCatching {
        val clean = handleRaw.trim().lowercase().removePrefix("@").replace(Regex("[^a-z0-9._]"), "")
        if (clean.length < 3) return@runCatching null
        val handleSnap = db.collection("handles").document(clean).get().await()
        if (!handleSnap.exists()) return@runCatching null
        val uid = handleSnap.getString("uid") ?: return@runCatching null
        val userSnap = db.collection("users").document(uid).get().await()
        userSnap.toObject(UserProfile::class.java)?.copy(uid = uid)
    }

    private suspend fun verifyApprovalGate(myUid: String, otherUid: String) {
        val cfgSnap = runCatching { db.collection("app_config").document("access").get().await() }.getOrNull()
        val requireApproval = cfgSnap?.getBoolean("requireApproval") ?: false
        val adminUid = cfgSnap?.getString("adminUid").orEmpty().trim()
        if (!requireApproval) return

        val myStatus = db.collection("users").document(myUid).get().await()
            .getString("accessStatus")?.trim()?.lowercase().orEmpty().ifBlank { "pending" }
        if (myUid != adminUid && myStatus != "approved") {
            error("Your account is waiting for owner approval.")
        }
        val otherStatus = db.collection("users").document(otherUid).get().await()
            .getString("accessStatus")?.trim()?.lowercase().orEmpty().ifBlank { "pending" }
        if (otherUid != adminUid && otherStatus != "approved") {
            error("This user is still waiting for owner approval.")
        }
    }

    suspend fun sendFriendRequest(target: UserProfile): Result<Unit> = runCatching {
        val uid = myUid ?: error("Not signed in")
        if (target.uid == uid) error("Cannot add yourself")
        verifyApprovalGate(uid, target.uid)
        val myProfile = db.collection("users").document(uid).get().await()
            .toObject(UserProfile::class.java)
            ?: UserProfile(uid = uid, name = auth.currentUser?.displayName.orEmpty(), handle = "")
        val reqEntry = ContactEntry(
            otherUid = uid,
            handle = myProfile.handle,
            name = myProfile.name.ifBlank { myProfile.handle },
            state = "pending"
        )
        db.collection("users").document(target.uid)
            .collection("requests").document(uid)
            .set(reqEntry, SetOptions.merge())
            .await()
    }

    fun observeIncomingRequests(explicitUid: String? = null): Flow<List<ContactEntry>> = callbackFlow {
        val uid = explicitUid?.takeIf { it.isNotBlank() } ?: myUid
        if (uid == null) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val listener = db.collection("users").document(uid)
            .collection("requests")
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = snap?.documents?.mapNotNull { doc ->
                    doc.toObject(ContactEntry::class.java)?.copy(otherUid = doc.id)
                } ?: emptyList()
                trySend(list)
            }
        awaitClose { listener.remove() }
    }

    fun observeMyContacts(): Flow<List<ContactEntry>> = callbackFlow {
        val uid = myUid
        if (uid == null) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val listener = db.collection("users").document(uid)
            .collection("contacts")
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = snap?.documents?.mapNotNull { doc ->
                    doc.toObject(ContactEntry::class.java)?.copy(otherUid = doc.id)
                } ?: emptyList()
                trySend(list)
            }
        awaitClose { listener.remove() }
    }

    suspend fun acceptRequest(entry: ContactEntry): Result<Unit> = runCatching {
        val uid = myUid ?: error("Not signed in")
        verifyApprovalGate(uid, entry.otherUid)
        val myProfile = db.collection("users").document(uid).get().await()
            .toObject(UserProfile::class.java)
            ?: UserProfile(uid = uid, name = auth.currentUser?.displayName.orEmpty())

        val acceptedForMe = entry.copy(state = "accepted")
        val acceptedForOther = ContactEntry(
            otherUid = uid,
            handle = myProfile.handle,
            name = myProfile.name.ifBlank { myProfile.handle },
            state = "accepted"
        )
        db.collection("users").document(uid).collection("contacts").document(entry.otherUid)
            .set(acceptedForMe).await()
        db.collection("users").document(entry.otherUid).collection("contacts").document(uid)
            .set(acceptedForOther).await()
        db.collection("users").document(uid).collection("requests").document(entry.otherUid)
            .delete().await()
    }

    suspend fun declineRequest(entry: ContactEntry): Result<Unit> = runCatching {
        val uid = myUid ?: error("Not signed in")
        db.collection("users").document(uid).collection("requests").document(entry.otherUid)
            .delete().await()
    }

    suspend fun openOrCreateDirectChat(otherUid: String, otherName: String): Result<String> = runCatching {
        val uid = myUid ?: error("Not signed in")
        val chatId = listOf(uid, otherUid).sorted().joinToString("_")
        val chatRef = db.collection("chats").document(chatId)
        val snap = chatRef.get().await()
        if (!snap.exists()) {
            chatRef.set(
                mapOf(
                    "id" to chatId,
                    "title" to otherName,
                    "members" to listOf(uid, otherUid),
                    "lastMessage" to "",
                    "updatedAt" to System.currentTimeMillis()
                )
            ).await()
        }
        chatId
    }

    /**
     * Streams live UserProfile updates (name, @handle, WebP photoUrl) for the given peer UIDs
     * so renaming or changing a profile photo updates everywhere immediately.
     */
    fun observeUserProfiles(uids: Collection<String>): Flow<Map<String, UserProfile>> = callbackFlow {
        val clean = uids.filter { it.isNotBlank() }.distinct()
        if (clean.isEmpty()) {
            trySend(emptyMap())
            close()
            return@callbackFlow
        }
        val map = mutableMapOf<String, UserProfile>()
        val registrations = clean.map { targetUid ->
            db.collection("users").document(targetUid)
                .addSnapshotListener { snap, err ->
                    if (err != null) return@addSnapshotListener
                    if (snap != null && snap.exists()) {
                        snap.toObject(UserProfile::class.java)?.copy(uid = targetUid)?.let { prof ->
                            map[targetUid] = prof
                            trySend(map.toMap())
                        }
                    }
                }
        }
        awaitClose { registrations.forEach { it.remove() } }
    }

    suspend fun deleteContacts(otherUids: Collection<String>): Result<Unit> = runCatching {
        val uid = myUid ?: error("Not signed in")
        val clean = otherUids.filter { it.isNotBlank() }.distinct()
        if (clean.isEmpty()) return@runCatching
        val batch = db.batch()
        clean.forEach { targetUid ->
            batch.delete(db.collection("users").document(uid).collection("contacts").document(targetUid))
        }
        batch.commit().await()
    }

    suspend fun blockUser(entry: ContactEntry): Result<Unit> = runCatching {
        val uid = myUid ?: error("Not signed in")
        val blocked = entry.copy(state = "blocked")
        db.collection("users").document(uid).collection("blocked").document(entry.otherUid)
            .set(blocked, SetOptions.merge()).await()
        db.collection("users").document(uid).collection("contacts").document(entry.otherUid)
            .delete().await()
    }

    suspend fun unblockUser(otherUid: String): Result<Unit> = runCatching {
        val uid = myUid ?: error("Not signed in")
        db.collection("users").document(uid).collection("blocked").document(otherUid)
            .delete().await()
    }

    fun observeBlockedUsers(): Flow<List<ContactEntry>> = callbackFlow {
        val uid = myUid
        if (uid == null) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val listener = db.collection("users").document(uid)
            .collection("blocked")
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = snap?.documents?.mapNotNull { doc ->
                    doc.toObject(ContactEntry::class.java)?.copy(otherUid = doc.id)
                } ?: emptyList()
                trySend(list)
            }
        awaitClose { listener.remove() }
    }
}
