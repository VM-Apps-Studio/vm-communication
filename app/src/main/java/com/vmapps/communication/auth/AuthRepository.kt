package com.vmapps.communication.auth

import android.app.Activity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.OAuthProvider
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.vmapps.communication.data.UserProfile
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

class AuthRepository(
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance()
) {
    val currentUser get() = auth.currentUser

    suspend fun signInEmail(email: String, password: String): Result<Unit> = runCatching {
        auth.signInWithEmailAndPassword(email.trim(), password).await()
    }

    suspend fun signUpEmail(email: String, password: String): Result<Unit> = runCatching {
        auth.createUserWithEmailAndPassword(email.trim(), password).await()
    }

    suspend fun sendPasswordReset(email: String): Result<Unit> = runCatching {
        auth.sendPasswordResetEmail(email.trim()).await()
    }

    suspend fun fetchMyProfile(): Result<UserProfile?> = runCatching {
        val uid = auth.currentUser?.uid ?: return@runCatching null
        val snap = db.collection("users").document(uid).get().await()
        if (!snap.exists()) null else snap.toObject(UserProfile::class.java)
    }

    fun observeMyProfile(): Flow<UserProfile?> = callbackFlow {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            trySend(null)
            close()
            return@callbackFlow
        }
        val reg = db.collection("users").document(uid)
            .addSnapshotListener { snap, err ->
                if (err != null) return@addSnapshotListener
                trySend(if (snap != null && snap.exists()) snap.toObject(UserProfile::class.java) else null)
            }
        awaitClose { reg.remove() }
    }

    suspend fun updatePhotoUrl(photoUrl: String): Result<Unit> = runCatching {
        val user = auth.currentUser ?: error("Not signed in")
        db.collection("users").document(user.uid)
            .set(mapOf("photoUrl" to photoUrl), SetOptions.merge())
            .await()
    }

    suspend fun claimHandleAndSaveProfile(name: String, handleRaw: String, about: String): Result<Unit> = runCatching {
        val user = auth.currentUser ?: error("Not signed in")
        val uid = user.uid
        val cleanName = name.trim()
        val handle = handleRaw.trim().lowercase().replace(Regex("[^a-z0-9._]"), "")
        require(handle.length >= 3) { "Handle must be at least 3 characters" }

        db.runTransaction { tx ->
            val handleRef = db.collection("handles").document(handle)
            val existing = tx.get(handleRef)
            if (existing.exists() && existing.getString("uid") != uid) {
                error("Handle @$handle is already taken")
            }
            tx.set(handleRef, mapOf("uid" to uid))
            val profile = UserProfile(uid = uid, handle = handle, name = cleanName, about = about.trim())
            tx.set(db.collection("users").document(uid), profile)
        }.await()

        runCatching {
            val req = UserProfileChangeRequest.Builder().setDisplayName(cleanName).build()
            user.updateProfile(req).await()
        }
    }

    suspend fun updateProfile(name: String, about: String): Result<Unit> = runCatching {
        val user = auth.currentUser ?: error("Not signed in")
        val cleanName = name.trim()
        db.collection("users").document(user.uid)
            .set(mapOf("name" to cleanName, "about" to about.trim()), SetOptions.merge())
            .await()
        runCatching {
            val req = UserProfileChangeRequest.Builder().setDisplayName(cleanName).build()
            user.updateProfile(req).await()
        }
    }

    suspend fun signInWithGoogle(idToken: String): Result<Unit> = runCatching {
        val cred = GoogleAuthProvider.getCredential(idToken, null)
        auth.signInWithCredential(cred).await()
    }

    suspend fun signInWithGoogleOAuth(activity: Activity): Result<Unit> = runCatching {
        val provider = OAuthProvider.newBuilder("google.com").apply {
            scopes = listOf("email", "profile")
            addCustomParameter("prompt", "select_account")
        }
        val pending = auth.pendingAuthResult
        if (pending != null) {
            pending.await()
        } else {
            auth.startActivityForSignInWithProvider(activity, provider.build()).await()
        }
    }


    suspend fun isHandleAvailable(handleRaw: String): Result<Boolean> = runCatching {
        val handle = handleRaw.trim().lowercase().replace(Regex("[^a-z0-9._]"), "")
        if (handle.length < 3) return@runCatching false
        val snap = db.collection("handles").document(handle).get().await()
        !snap.exists()
    }

    suspend fun updateProfileWithHandle(name: String, handleRaw: String, about: String): Result<String> = runCatching {
        val user = auth.currentUser ?: error("Not signed in")
        val uid = user.uid
        val cleanName = name.trim()
        val newHandle = handleRaw.trim().lowercase().replace(Regex("[^a-z0-9._]"), "")
        require(cleanName.isNotBlank()) { "Name is required" }
        require(newHandle.length >= 3) { "Handle must be at least 3 characters" }

        db.runTransaction { tx ->
            val userRef = db.collection("users").document(uid)
            val userSnap = tx.get(userRef)
            val oldHandle = userSnap.getString("handle").orEmpty().trim().lowercase()

            if (newHandle != oldHandle) {
                val newRef = db.collection("handles").document(newHandle)
                val existing = tx.get(newRef)
                if (existing.exists() && existing.getString("uid") != uid) {
                    error("HANDLE_TAKEN")
                }
                tx.set(newRef, mapOf("uid" to uid))
                if (oldHandle.isNotBlank()) {
                    tx.delete(db.collection("handles").document(oldHandle))
                }
            }

            tx.set(
                userRef,
                mapOf(
                    "uid" to uid,
                    "handle" to newHandle,
                    "name" to cleanName,
                    "about" to about.trim()
                ),
                SetOptions.merge()
            )
        }.await()

        runCatching {
            val req = UserProfileChangeRequest.Builder().setDisplayName(cleanName).build()
            user.updateProfile(req).await()
        }
        newHandle
    }

    fun signOut() = auth.signOut()

    fun observeCurrentUid(): Flow<String> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { fa ->
            trySend(fa.currentUser?.uid.orEmpty())
        }
        auth.addAuthStateListener(listener)
        trySend(auth.currentUser?.uid.orEmpty())
        awaitClose { auth.removeAuthStateListener(listener) }
    }
}
