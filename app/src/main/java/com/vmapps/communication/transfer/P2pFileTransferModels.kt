package com.vmapps.communication.transfer

object P2pTransferConfig {
    const val MAX_FILE_SIZE_BYTES = 100L * 1024L * 1024L // 100 MB
    const val CHUNK_SIZE = 16 * 1024 // 16 KB safe WebRTC SCTP chunk
    const val MAX_BUFFER_BYTES = 1_048_576L // 1 MB backpressure limit
    const val STALE_OFFER_MS = 60_000L
}

data class FileTransferOffer(
    val transferId: String = "",
    val chatId: String = "",
    val senderUid: String = "",
    val senderName: String = "",
    val receiverUid: String = "",
    val fileName: String = "",
    val mimeType: String = "application/octet-stream",
    val sizeBytes: Long = 0L,
    val status: String = "pending",
    val createdAt: Long = 0L
)

data class TransferProgress(
    val transferId: String = "",
    val fileName: String = "",
    val sizeBytes: Long = 0L,
    val transferredBytes: Long = 0L,
    val isOutgoing: Boolean = true,
    val status: String = "connecting", // connecting, transferring, completed, failed, cancelled
    val savedLocation: String = "",
    val error: String = ""
) {
    val percent: Int
        get() = if (sizeBytes <= 0L) 0 else ((transferredBytes * 100L) / sizeBytes).toInt().coerceIn(0, 100)
}

fun formatFileSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(java.util.Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format(java.util.Locale.US, "%.1f MB", mb)
}
