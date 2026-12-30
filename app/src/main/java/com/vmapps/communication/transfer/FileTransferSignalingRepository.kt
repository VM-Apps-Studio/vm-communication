package com.vmapps.communication.transfer

import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.FirebaseFirestore
import com.vmapps.communication.call.IceCandidatePayload
import com.vmapps.communication.call.SdpPayload
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

/**
 * Tiny Firestore signaling layer for zero-storage P2P file transfers.
 * Only offer metadata and WebRTC SDP/ICE pass through Firestore; zero file bytes are ever stored on any server.
 */
class FileTransferSignalingRepository(
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance()
) {
    suspend fun createTransferOffer(
        chatId: String,
        senderUid: String,
        senderName: String,
        receiverUid: String,
        fileName: String,
        mimeType: String,
        sizeBytes: Long
    ): Result<String> = runCatching {
        val ref = db.collection("fileTransfers").document()
        val payload = mapOf(
            "transferId" to ref.id,
            "chatId" to chatId,
            "senderUid" to senderUid,
            "senderName" to senderName,
            "receiverUid" to receiverUid,
            "participantIds" to listOf(senderUid, receiverUid).distinct(),
            "fileName" to fileName,
            "mimeType" to mimeType,
            "sizeBytes" to sizeBytes,
            "status" to "pending",
            "createdAt" to System.currentTimeMillis()
        )
        ref.set(payload).await()
        ref.id
    }

    fun observeIncomingOffer(myUid: String): Flow<FileTransferOffer?> = callbackFlow {
        if (myUid.isBlank()) {
            trySend(null)
            close()
            return@callbackFlow
        }
        val listener = db.collection("fileTransfers")
            .whereEqualTo("receiverUid", myUid)
            .addSnapshotListener { snap, err ->
                if (err != null || snap == null) {
                    trySend(null)
                    return@addSnapshotListener
                }
                val cutoff = System.currentTimeMillis() - P2pTransferConfig.STALE_OFFER_MS
                val offer = snap.documents
                    .mapNotNull { doc ->
                        val status = doc.getString("status")?.lowercase().orEmpty()
                        val createdAt = doc.getLong("createdAt") ?: 0L
                        if (status == "pending" && createdAt >= cutoff) {
                            FileTransferOffer(
                                transferId = doc.id,
                                chatId = doc.getString("chatId").orEmpty(),
                                senderUid = doc.getString("senderUid").orEmpty(),
                                senderName = doc.getString("senderName").orEmpty(),
                                receiverUid = doc.getString("receiverUid").orEmpty(),
                                fileName = doc.getString("fileName").orEmpty(),
                                mimeType = doc.getString("mimeType") ?: "application/octet-stream",
                                sizeBytes = doc.getLong("sizeBytes") ?: 0L,
                                status = status,
                                createdAt = createdAt
                            )
                        } else null
                    }
                    .maxByOrNull { it.createdAt }
                trySend(offer)
            }
        awaitClose { listener.remove() }
    }

    suspend fun updateStatus(transferId: String, status: String) {
        if (transferId.isBlank()) return
        runCatching {
            db.collection("fileTransfers").document(transferId)
                .update("status", status, "updatedAt", System.currentTimeMillis())
                .await()
        }
    }

    fun observeStatus(transferId: String): Flow<String> = callbackFlow {
        if (transferId.isBlank()) {
            close()
            return@callbackFlow
        }
        val listener = db.collection("fileTransfers").document(transferId)
            .addSnapshotListener { snap, _ ->
                if (snap == null || !snap.exists()) {
                    trySend("ended")
                    return@addSnapshotListener
                }
                trySend(snap.getString("status")?.lowercase().orEmpty())
            }
        awaitClose { listener.remove() }
    }

    suspend fun sendSdp(transferId: String, isSender: Boolean, type: String, sdp: String) {
        if (transferId.isBlank()) return
        val field = if (isSender) "offer" else "answer"
        runCatching {
            db.collection("fileTransfers").document(transferId)
                .update(field, mapOf("type" to type, "sdp" to sdp), "updatedAt", System.currentTimeMillis())
                .await()
        }
    }

    fun observeSdp(transferId: String, fromSender: Boolean): Flow<SdpPayload?> = callbackFlow {
        if (transferId.isBlank()) {
            close()
            return@callbackFlow
        }
        val field = if (fromSender) "offer" else "answer"
        val listener = db.collection("fileTransfers").document(transferId)
            .addSnapshotListener { snap, _ ->
                val map = snap?.get(field) as? Map<*, *>
                val type = map?.get("type") as? String
                val sdp = map?.get("sdp") as? String
                if (!type.isNullOrBlank() && !sdp.isNullOrBlank()) {
                    trySend(SdpPayload(type, sdp))
                }
            }
        awaitClose { listener.remove() }
    }

    suspend fun addIce(transferId: String, isSender: Boolean, candidate: IceCandidatePayload) {
        if (transferId.isBlank()) return
        val col = if (isSender) "offerCandidates" else "answerCandidates"
        runCatching {
            db.collection("fileTransfers").document(transferId)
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

    fun observeIce(transferId: String, fromSender: Boolean): Flow<IceCandidatePayload> = callbackFlow {
        if (transferId.isBlank()) {
            close()
            return@callbackFlow
        }
        val col = if (fromSender) "offerCandidates" else "answerCandidates"
        val listener = db.collection("fileTransfers").document(transferId)
            .collection(col)
            .addSnapshotListener { snap, _ ->
                snap?.documentChanges
                    ?.filter { it.type == DocumentChange.Type.ADDED }
                    ?.forEach { change ->
                        val doc = change.document
                        val sdp = doc.getString("sdp") ?: return@forEach
                        val mid = doc.getString("sdpMid") ?: ""
                        val idx = (doc.getLong("sdpMLineIndex") ?: 0L).toInt()
                        trySend(IceCandidatePayload(mid, idx, sdp))
                    }
            }
        awaitClose { listener.remove() }
    }

    suspend fun cleanupTransfer(transferId: String) {
        if (transferId.isBlank()) return
        runCatching {
            val docRef = db.collection("fileTransfers").document(transferId)
            for (sub in listOf("offerCandidates", "answerCandidates")) {
                val snap = docRef.collection(sub).get().await()
                snap.documents.forEach { d -> runCatching { d.reference.delete().await() } }
            }
            docRef.delete().await()
        }
    }
}
