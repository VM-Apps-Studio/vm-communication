package com.vmapps.communication.call

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentChange
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.launch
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

data class CallHistoryEntry(
    val callId: String,
    val chatId: String,
    val peerUid: String,
    val peerName: String,
    val isVideo: Boolean,
    val isOutgoing: Boolean,
    val status: String,
    val createdAt: Long
)

data class IncomingCall(
    val callId: String,
    val chatId: String,
    val callerUid: String,
    val callerName: String,
    val isVideo: Boolean,
    val createdAt: Long
)

class CallSignalingRepository(
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance()
) {
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Fire-and-forget termination that survives screen dismissal/Back press so the call never stays stuck "ringing".
     */
    private fun isTerminalStatus(status: String): Boolean {
        return status == "ended" || status == "declined" || status == "missed"
    }

    fun endCallImmediately(callId: String, status: String = "ended") {
        if (callId.isBlank()) return
        HandledCallsStore.markHandled(callId)
        repoScope.launch {
            runCatching {
                db.collection("calls").document(callId)
                    .update("status", status, "updatedAt", System.currentTimeMillis())
                    .await()
            }
        }
    }
    suspend fun startCall(
        chatId: String,
        callerUid: String,
        callerName: String,
        isVideo: Boolean,
        peerUid: String = ""
    ): Result<String> = runCatching {
        // Resolve peerUid from chats/{chatId}.members if caller did not pass it explicitly
        var resolvedPeer = peerUid
        if (resolvedPeer.isBlank() && chatId.isNotBlank()) {
            runCatching {
                val chatSnap = db.collection("chats").document(chatId).get().await()
                val members = (chatSnap.get("members") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
                resolvedPeer = members.firstOrNull { it != callerUid }.orEmpty()
            }
            if (resolvedPeer.isBlank()) {
                resolvedPeer = chatId.split("_").firstOrNull { it.isNotBlank() && it != callerUid }.orEmpty()
            }
        }
        // Close any leftover calling/ringing calls created by this caller to prevent phantom re-ringing
        if (callerUid.isNotBlank()) {
            runCatching {
                val staleSnap = db.collection("calls")
                    .whereEqualTo("callerUid", callerUid)
                    .get()
                    .await()
                val nowMs = System.currentTimeMillis()
                staleSnap.documents.forEach { d ->
                    val st = d.getString("status")?.lowercase().orEmpty()
                    if (st == "calling" || st == "ringing") {
                        d.reference.update("status", "ended", "updatedAt", nowMs)
                    }
                }
            }
        }
        val docRef = db.collection("calls").document()
        HandledCallsStore.markHandled(docRef.id)
        val participants = listOfNotNull(
            callerUid.takeIf { it.isNotBlank() },
            resolvedPeer.takeIf { it.isNotBlank() }
        ).distinct()
        val payload = mapOf(
            "callId" to docRef.id,
            "chatId" to chatId,
            "callerId" to callerUid,
            "callerUid" to callerUid,
            "callerName" to callerName,
            "participantIds" to participants,
            "isVideo" to isVideo,
            "status" to "calling",
            "createdAt" to System.currentTimeMillis()
        )
        docRef.set(payload).await()
        if (resolvedPeer.isNotBlank()) {
            triggerCallPush(
                peerUid = resolvedPeer,
                callId = docRef.id,
                chatId = chatId,
                callerName = callerName,
                isVideo = isVideo
            )
        }
        docRef.id
    }

    private fun triggerCallPush(
        peerUid: String,
        callId: String,
        chatId: String,
        callerName: String,
        isVideo: Boolean
    ) {
        repoScope.launch {
            runCatching {
                val cfgDoc = db.collection("app_config").document("push").get().await()
                val workerUrl = cfgDoc.getString("workerUrl")?.trim()?.trimEnd('/').orEmpty()
                if (workerUrl.isBlank()) return@runCatching

                val peerDoc = db.collection("users").document(peerUid).get().await()
                val targetToken = peerDoc.getString("fcmToken")?.trim().orEmpty()
                if (targetToken.isBlank()) return@runCatching

                val idToken = FirebaseAuth.getInstance().currentUser
                    ?.getIdToken(false)?.await()?.token.orEmpty()
                if (idToken.isBlank()) return@runCatching

                val body = JSONObject().apply {
                    put("targetToken", targetToken)
                    put("callId", callId)
                    put("chatId", chatId)
                    put("callerName", callerName.ifBlank { "Incoming Call" })
                    put("isVideo", isVideo)
                }.toString()

                val conn = (URL("$workerUrl/v1/push/call").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 8000
                    readTimeout = 8000
                    setRequestProperty("Authorization", "Bearer $idToken")
                    setRequestProperty("Content-Type", "application/json")
                }
                try {
                    conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                    conn.responseCode
                } finally {
                    conn.disconnect()
                }
            }
        }
    }

    /**
     * Globally listens for fresh ringing calls addressed to `myUid` (no composite index needed).
     */
    fun observeIncomingCall(myUid: String): Flow<IncomingCall?> = callbackFlow {
        if (myUid.isBlank()) {
            trySend(null)
            close()
            return@callbackFlow
        }
        val listener = db.collection("calls")
            .whereArrayContains("participantIds", myUid)
            .addSnapshotListener { snap, err ->
                if (err != null || snap == null) {
                    trySend(null)
                    return@addSnapshotListener
                }
                val cutoff = System.currentTimeMillis() - 35_000L
                val incoming = snap.documents
                    .mapNotNull { doc ->
                        if (HandledCallsStore.isHandled(doc.id)) return@mapNotNull null
                        val status = doc.getString("status")?.lowercase().orEmpty()
                        val caller = doc.getString("callerId") ?: doc.getString("callerUid").orEmpty()
                        val createdAt = doc.getLong("createdAt") ?: 0L
                        if ((status == "calling" || status == "ringing") && caller.isNotBlank() && caller != myUid && createdAt >= cutoff) {
                            IncomingCall(
                                callId = doc.id,
                                chatId = doc.getString("chatId").orEmpty(),
                                callerUid = caller,
                                callerName = doc.getString("callerName").orEmpty(),
                                isVideo = doc.getBoolean("isVideo") ?: false,
                                createdAt = createdAt
                            )
                        } else null
                    }
                    .maxByOrNull { it.createdAt }
                trySend(incoming)
            }
        awaitClose { listener.remove() }
    }

    suspend fun updateCallStatus(callId: String, status: String) {
        if (callId.isBlank()) return
        runCatching {
            val docRef = db.collection("calls").document(callId)
            if (!isTerminalStatus(status.lowercase())) {
                val cur = docRef.get().await().getString("status")?.lowercase().orEmpty()
                if (isTerminalStatus(cur)) return@runCatching
            }
            docRef.update("status", status, "updatedAt", System.currentTimeMillis()).await()
        }
    }


    /**
     * Called by receiver ONLY once their phone is actively showing the incoming call & ringing.
     * Caller waits for "ringing" before playing ringback tone (true WhatsApp/phone behavior).
     */
    fun markRinging(callId: String) {
        if (callId.isBlank()) return
        repoScope.launch {
            runCatching {
                val docRef = db.collection("calls").document(callId)
                val snap = docRef.get().await()
                if (snap.getString("status")?.lowercase() == "calling") {
                    docRef.update("status", "ringing", "updatedAt", System.currentTimeMillis()).await()
                }
            }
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
                val status = snap?.getString("status").orEmpty()
                trySend(status)
            }
        awaitClose { listener.remove() }
    }

    suspend fun sendOffer(callId: String, type: String, sdp: String) {
        if (callId.isBlank()) return
        runCatching {
            db.collection("calls").document(callId)
                .update(
                    "offer", mapOf("type" to type, "sdp" to sdp, "ts" to System.currentTimeMillis()),
                    "updatedAt", System.currentTimeMillis()
                )
                .await()
        }
    }

    suspend fun sendAnswer(callId: String, type: String, sdp: String) {
        if (callId.isBlank()) return
        runCatching {
            val docRef = db.collection("calls").document(callId)
            val snap = docRef.get().await()
            val cur = snap.getString("status")?.lowercase().orEmpty()
            if (cur == "ended" || cur == "declined" || cur == "missed") return@runCatching
            docRef.update(
                "answer", mapOf("type" to type, "sdp" to sdp, "ts" to System.currentTimeMillis()),
                "status", "accepted",
                "updatedAt", System.currentTimeMillis()
            ).await()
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

    fun observeCallHistory(myUid: String): Flow<List<CallHistoryEntry>> = callbackFlow {
        if (myUid.isBlank()) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val listener = db.collection("calls")
            .whereArrayContains("participantIds", myUid)
            .addSnapshotListener { snap, err ->
                if (err != null || snap == null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = snap.documents.mapNotNull { doc ->
                    val hiddenFor = (doc.get("hiddenBy") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
                    if (myUid in hiddenFor) return@mapNotNull null
                    val caller = doc.getString("callerId") ?: doc.getString("callerUid").orEmpty()
                    val participants = (doc.get("participantIds") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
                    val peerUid = participants.firstOrNull { it != myUid }.orEmpty()
                    val callerName = doc.getString("callerName").orEmpty()
                    CallHistoryEntry(
                        callId = doc.id,
                        chatId = doc.getString("chatId").orEmpty(),
                        peerUid = peerUid,
                        peerName = if (caller != myUid) callerName else "",
                        isVideo = doc.getBoolean("isVideo") ?: false,
                        isOutgoing = caller == myUid,
                        status = doc.getString("status").orEmpty(),
                        createdAt = doc.getLong("createdAt") ?: 0L
                    )
                }.sortedByDescending { it.createdAt }
                trySend(list)
            }
        awaitClose { listener.remove() }
    }

    suspend fun deleteCallLogsForMe(callIds: Collection<String>, myUid: String): Result<Unit> = runCatching {
        if (myUid.isBlank()) return@runCatching
        val clean = callIds.filter { it.isNotBlank() }.distinct()
        if (clean.isEmpty()) return@runCatching
        val batch = db.batch()
        clean.forEach { callId ->
            batch.update(db.collection("calls").document(callId), "hiddenBy", FieldValue.arrayUnion(myUid))
        }
        batch.commit().await()
    }

    suspend fun fetchTurnConfig(): TurnServerConfig = runCatching {
        val doc = db.collection("app_config").document("webrtc").get().await()
        val urls = (doc.get("turnUrls") as? List<*>)?.mapNotNull { it as? String }?.filter { it.isNotBlank() }.orEmpty()
        val user = doc.getString("turnUsername").orEmpty()
        val pass = doc.getString("turnCredential").orEmpty()
        TurnServerConfig(urls = urls, username = user, credential = pass)
    }.getOrDefault(TurnServerConfig())
}
