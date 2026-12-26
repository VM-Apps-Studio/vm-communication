package com.vmapps.communication.call

import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

data class SdpPayload(
    val type: String,
    val sdp: String
)

data class IceCandidatePayload(
    val sdpMid: String,
    val sdpMLineIndex: Int,
    val sdp: String
)

class CallSignalingRepository(
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance()
) {
    suspend fun startCall(
        chatId: String,
        callerUid: String,
        callerName: String,
        isVideo: Boolean,
        peerUid: String = ""
    ): Result<String> = runCatching {
        val docRef = db.collection("calls").document()
        val participants = listOfNotNull(
            callerUid.takeIf { it.isNotBlank() },
            peerUid.takeIf { it.isNotBlank() }
        ).distinct()
        val payload = mapOf(
            "callId" to docRef.id,
            "chatId" to chatId,
            "callerId" to callerUid,
            "callerUid" to callerUid,
            "callerName" to callerName,
            "participantIds" to participants,
            "isVideo" to isVideo,
            "status" to "ringing",
            "createdAt" to System.currentTimeMillis()
        )
        docRef.set(payload).await()
        docRef.id
    }

    suspend fun updateCallStatus(callId: String, status: String) {
        if (callId.isBlank()) return
        runCatching {
            db.collection("calls").document(callId)
                .update("status", status, "updatedAt", System.currentTimeMillis())
                .await()
        }
    }

    fun observeCallStatus(callId: String): Flow<String> = callbackFlow {
        if (callId.isBlank()) {
            trySend("ringing")
            close()
            return@callbackFlow
        }
        val listener = db.collection("calls").document(callId)
            .addSnapshotListener { snap, _ ->
                val status = snap?.getString("status") ?: "ringing"
                trySend(status)
            }
        awaitClose { listener.remove() }
    }

    suspend fun sendOffer(callId: String, type: String, sdp: String) {
        if (callId.isBlank()) return
        runCatching {
            db.collection("calls").document(callId)
                .update(
                    "offer", mapOf("type" to type, "sdp" to sdp),
                    "updatedAt", System.currentTimeMillis()
                )
                .await()
        }
    }

    suspend fun sendAnswer(callId: String, type: String, sdp: String) {
        if (callId.isBlank()) return
        runCatching {
            db.collection("calls").document(callId)
                .update(
                    "answer", mapOf("type" to type, "sdp" to sdp),
                    "status", "connected",
                    "updatedAt", System.currentTimeMillis()
                )
                .await()
        }
    }

    fun observeOffer(callId: String): Flow<SdpPayload?> = callbackFlow {
        if (callId.isBlank()) {
            close()
            return@callbackFlow
        }
        val listener = db.collection("calls").document(callId)
            .addSnapshotListener { snap, _ ->
                val map = snap?.get("offer") as? Map<*, *>
                val type = map?.get("type") as? String
                val sdp = map?.get("sdp") as? String
                if (!type.isNullOrBlank() && !sdp.isNullOrBlank()) {
                    trySend(SdpPayload(type, sdp))
                }
            }
        awaitClose { listener.remove() }
    }

    fun observeAnswer(callId: String): Flow<SdpPayload?> = callbackFlow {
        if (callId.isBlank()) {
            close()
            return@callbackFlow
        }
        val listener = db.collection("calls").document(callId)
            .addSnapshotListener { snap, _ ->
                val map = snap?.get("answer") as? Map<*, *>
                val type = map?.get("type") as? String
                val sdp = map?.get("sdp") as? String
                if (!type.isNullOrBlank() && !sdp.isNullOrBlank()) {
                    trySend(SdpPayload(type, sdp))
                }
            }
        awaitClose { listener.remove() }
    }

    suspend fun addIceCandidate(callId: String, isCaller: Boolean, candidate: IceCandidatePayload) {
        if (callId.isBlank()) return
        val col = if (isCaller) "offerCandidates" else "answerCandidates"
        runCatching {
            db.collection("calls").document(callId)
                .collection(col)
                .add(
                    mapOf(
                        "sdpMid" to candidate.sdpMid,
                        "sdpMLineIndex" to candidate.sdpMLineIndex,
                        "sdp" to candidate.sdp
                    )
                )
                .await()
        }
    }

    fun observeIceCandidates(callId: String, fromCaller: Boolean): Flow<IceCandidatePayload> = callbackFlow {
        if (callId.isBlank()) {
            close()
            return@callbackFlow
        }
        val col = if (fromCaller) "offerCandidates" else "answerCandidates"
        val listener = db.collection("calls").document(callId)
            .collection(col)
            .addSnapshotListener { snap, _ ->
                snap?.documentChanges
                    ?.filter { it.type == DocumentChange.Type.ADDED }
                    ?.forEach { change ->
                        val doc = change.document
                        val sdp = doc.getString("sdp") ?: return@forEach
                        val sdpMid = doc.getString("sdpMid") ?: ""
                        val index = (doc.getLong("sdpMLineIndex") ?: 0L).toInt()
                        trySend(IceCandidatePayload(sdpMid, index, sdp))
                    }
            }
        awaitClose { listener.remove() }
    }

    /**
     * Loads optional TURN relay credentials from Firestore `app_config/webrtc`
     * so TURN can be enabled or rotated anytime without rebuilding the app.
     */
    suspend fun fetchTurnConfig(): TurnServerConfig = runCatching {
        val doc = db.collection("app_config").document("webrtc").get().await()
        val urls = (doc.get("turnUrls") as? List<*>)?.mapNotNull { it as? String }?.filter { it.isNotBlank() }.orEmpty()
        val user = doc.getString("turnUsername").orEmpty()
        val pass = doc.getString("turnCredential").orEmpty()
        TurnServerConfig(urls = urls, username = user, credential = pass)
    }.getOrDefault(TurnServerConfig())
}
