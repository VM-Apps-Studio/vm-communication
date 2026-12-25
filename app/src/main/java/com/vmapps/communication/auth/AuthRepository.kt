package com.vmapps.communication.auth

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import com.vmapps.communication.data.UserProfile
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

    suspend fun claimHandleAndSaveProfile(name: String, handleRaw: String, about: String): Result<Unit> = runCatching {
        val uid = auth.currentUser?.uid ?: error("Not signed in")
        val handle = handleRaw.trim().lowercase().replace(Regex("[^a-z0-9._]"), "")
        require(handle.length >= 3) { "Handle too short" }

        db.runTransaction { tx ->
            val handleRef = db.collection("handles").document(handle)
            if (tx.get(handleRef).exists()) {
                error("Handle already taken")
            }
            tx.set(handleRef, mapOf("uid" to uid))
            val profile = UserProfile(uid = uid, handle = handle, name = name.trim(), about = about.trim())
            tx.set(db.collection("users").document(uid), profile)
        }.await()
    }

    suspend fun signInWithGoogle(idToken: String): Result<Unit> = runCatching {
        val cred = GoogleAuthProvider.getCredential(idToken, null)
        auth.signInWithCredential(cred).await()
    }

    fun signOut() = auth.signOut()
}
