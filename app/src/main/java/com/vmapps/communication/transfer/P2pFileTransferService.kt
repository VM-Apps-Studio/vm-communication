package com.vmapps.communication.transfer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.vmapps.communication.MainActivity
import com.vmapps.communication.R
import com.vmapps.communication.call.CallSignalingRepository
import com.vmapps.communication.call.IceCandidatePayload
import com.vmapps.communication.call.TurnServerConfig
import com.vmapps.communication.service.VMFirebaseMessagingService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

class P2pFileTransferService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val signaling = FileTransferSignalingRepository()
    private val callRepo = CallSignalingRepository()

    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var dataChannel: DataChannel? = null
    private var outputStream: OutputStream? = null
    private var currentTransferId: String = ""
    private var cancelled = AtomicBoolean(false)
    private val pendingIce = mutableListOf<IceCandidate>()
    private var remoteDescSet = false

    override fun onCreate() {
        super.onCreate()
        ensureTransferChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent.action) {
            ACTION_CANCEL -> {
                cancelled.set(true)
                val id = currentTransferId
                if (id.isNotBlank()) {
                    scope.launch {
                        signaling.updateStatus(id, "cancelled")
                        signaling.cleanupTransfer(id)
                    }
                }
                _progressFlow.value = _progressFlow.value?.copy(status = "cancelled")
                releaseAll()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SEND -> {
                val transferId = intent.getStringExtra(EXTRA_TRANSFER_ID).orEmpty()
                val uriStr = intent.getStringExtra(EXTRA_FILE_URI).orEmpty()
                val fileName = intent.getStringExtra(EXTRA_FILE_NAME).orEmpty()
                val sizeBytes = intent.getLongExtra(EXTRA_SIZE_BYTES, 0L)
                if (transferId.isBlank() || uriStr.isBlank()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                currentTransferId = transferId
                startForegroundProgress(fileName, 0, true)
                scope.launch {
                    runSender(transferId, Uri.parse(uriStr), fileName, sizeBytes)
                }
            }
            ACTION_RECEIVE -> {
                val transferId = intent.getStringExtra(EXTRA_TRANSFER_ID).orEmpty()
                val fileName = intent.getStringExtra(EXTRA_FILE_NAME).orEmpty()
                val mimeType = intent.getStringExtra(EXTRA_MIME_TYPE) ?: "application/octet-stream"
                val sizeBytes = intent.getLongExtra(EXTRA_SIZE_BYTES, 0L)
                if (transferId.isBlank()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                currentTransferId = transferId
                startForegroundProgress(fileName, 0, false)
                scope.launch {
                    runReceiver(transferId, fileName, mimeType, sizeBytes)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundProgress(fileName: String, percent: Int, isOutgoing: Boolean) {
        val cancelIntent = Intent(this, P2pFileTransferService::class.java).apply {
            action = ACTION_CANCEL
        }
        val cancelPi = PendingIntent.getService(
            this,
            8801,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPi = PendingIntent.getActivity(
            this,
            8802,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val label = getString(if (isOutgoing) R.string.ft_sending else R.string.ft_receiving, fileName, percent)
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.ft_title))
            .setContentText(label)
            .setProgress(100, percent, percent == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPi)
            .addAction(0, getString(R.string.cancel), cancelPi)
            .build()

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIF_ID, notif)
            }
        }
    }

    private fun updateNotification(fileName: String, percent: Int, isOutgoing: Boolean) {
        if (!VMFirebaseMessagingService.hasPostNotificationPerm(this)) return
        val label = getString(if (isOutgoing) R.string.ft_sending else R.string.ft_receiving, fileName, percent)
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.ft_title))
            .setContentText(label)
            .setProgress(100, percent, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        runCatching { NotificationManagerCompat.from(this).notify(NOTIF_ID, notif) }
    }

    private fun showFinishedNotification(title: String, body: String) {
        if (!VMFirebaseMessagingService.hasPostNotificationPerm(this)) return
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(this).notify(NOTIF_DONE_ID, notif) }
    }

    private fun initPeerConnection(turn: TurnServerConfig, transferId: String, isSender: Boolean): PeerConnection? {
        val initOpts = PeerConnectionFactory.InitializationOptions.builder(applicationContext)
            .setEnableInternalTracer(false)
            .createInitializationOptions()
        PeerConnectionFactory.initialize(initOpts)
        factory = PeerConnectionFactory.builder().createPeerConnectionFactory()

        val iceServers = mutableListOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer()
        )
        if (turn.urls.isNotEmpty() && turn.username.isNotBlank()) {
            iceServers += PeerConnection.IceServer.builder(turn.urls)
                .setUsername(turn.username)
                .setPassword(turn.credential)
                .createIceServer()
        }
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.ENABLED
        }
        return factory?.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onSignalingChange(p0: PeerConnection.SignalingState?) = Unit
            override fun onIceConnectionChange(p0: PeerConnection.IceConnectionState?) = Unit
            override fun onIceConnectionReceivingChange(p0: Boolean) = Unit
            override fun onIceGatheringChange(p0: PeerConnection.IceGatheringState?) = Unit
            override fun onIceCandidate(cand: IceCandidate?) {
                if (cand != null) {
                    scope.launch {
                        signaling.addIce(transferId, isSender, IceCandidatePayload(cand.sdpMid ?: "", cand.sdpMLineIndex, cand.sdp))
                    }
                }
            }
            override fun onIceCandidatesRemoved(p0: Array<out IceCandidate>?) = Unit
            override fun onAddStream(p0: MediaStream?) = Unit
            override fun onRemoveStream(p0: MediaStream?) = Unit
            override fun onDataChannel(dc: DataChannel?) {
                if (!isSender && dc != null) {
                    dataChannel = dc
                }
            }
            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(p0: RtpReceiver?, p1: Array<out MediaStream>?) = Unit
        })
    }

    private suspend fun runSender(transferId: String, fileUri: Uri, fileName: String, sizeBytes: Long) {
        _progressFlow.value = TransferProgress(transferId, fileName, sizeBytes, 0L, true, "connecting")
        try {
            val turn = callRepo.fetchTurnConfig()
            val pc = initPeerConnection(turn, transferId, true) ?: error("PeerConnection failed")
            peerConnection = pc

            val dcInit = DataChannel.Init().apply { ordered = true }
            val dc = pc.createDataChannel("vm_file", dcInit)
            dataChannel = dc

            var startedStreaming = AtomicBoolean(false)
            dc.registerObserver(object : DataChannel.Observer {
                override fun onBufferedAmountChange(p0: Long) = Unit
                override fun onStateChange() {
                    if (dc.state() == DataChannel.State.OPEN && startedStreaming.compareAndSet(false, true)) {
                        scope.launch { streamFileOut(transferId, dc, fileUri, fileName, sizeBytes) }
                    }
                }
                override fun onMessage(buf: DataChannel.Buffer?) = Unit
            })

            pc.createOffer(object : SimpleSdp() {
                override fun onCreateSuccess(sdp: SessionDescription?) {
                    if (sdp == null) return
                    pc.setLocalDescription(object : SimpleSdp() {
                        override fun onSetSuccess() {
                            scope.launch { signaling.sendSdp(transferId, true, sdp.type.canonicalForm(), sdp.description) }
                        }
                    }, sdp)
                }
            }, org.webrtc.MediaConstraints())

            scope.launch {
                signaling.observeStatus(transferId).collect { st ->
                    if (st == "declined" || st == "cancelled") {
                        cancelled.set(true)
                        _progressFlow.value = _progressFlow.value?.copy(status = st)
                        showFinishedNotification(getString(R.string.ft_title), getString(R.string.ft_declined))
                        releaseAll()
                        stopSelf()
                    }
                }
            }
            scope.launch {
                signaling.observeIce(transferId, fromSender = false).collect { ice ->
                    val c = IceCandidate(ice.sdpMid, ice.sdpMLineIndex, ice.sdp)
                    synchronized(pendingIce) {
                        if (!remoteDescSet) pendingIce.add(c) else pc.addIceCandidate(c)
                    }
                }
            }
            scope.launch {
                signaling.observeSdp(transferId, fromSender = false).collect { ans ->
                    if (ans != null && !remoteDescSet) {
                        pc.setRemoteDescription(object : SimpleSdp() {
                            override fun onSetSuccess() {
                                val flush = synchronized(pendingIce) {
                                    remoteDescSet = true
                                    pendingIce.toList().also { pendingIce.clear() }
                                }
                                flush.forEach { pc.addIceCandidate(it) }
                            }
                        }, SessionDescription(SessionDescription.Type.ANSWER, ans.sdp))
                    }
                }
            }
        } catch (t: Throwable) {
            _progressFlow.value = TransferProgress(transferId, fileName, sizeBytes, 0L, true, "failed", error = t.localizedMessage.orEmpty())
            showFinishedNotification(getString(R.string.ft_failed), fileName)
            releaseAll()
            stopSelf()
        }
    }

    private suspend fun streamFileOut(
        transferId: String,
        dc: DataChannel,
        uri: Uri,
        fileName: String,
        sizeBytes: Long
    ) {
        try {
            val md = MessageDigest.getInstance("SHA-256")
            var sent = 0L
            var lastPct = -1
            _progressFlow.value = TransferProgress(transferId, fileName, sizeBytes, 0L, true, "transferring")

            contentResolver.openInputStream(uri)?.use { input ->
                val buf = ByteArray(P2pTransferConfig.CHUNK_SIZE)
                while (!cancelled.get()) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    while (dc.bufferedAmount() > P2pTransferConfig.MAX_BUFFER_BYTES && !cancelled.get()) {
                        delay(20L)
                    }
                    if (cancelled.get()) break
                    val bb = ByteBuffer.wrap(buf, 0, read)
                    md.update(buf, 0, read)
                    dc.send(DataChannel.Buffer(bb, true))
                    sent += read
                    val pct = if (sizeBytes > 0L) ((sent * 100L) / sizeBytes).toInt().coerceIn(0, 100) else 0
                    if (pct != lastPct) {
                        lastPct = pct
                        _progressFlow.value = TransferProgress(transferId, fileName, sizeBytes, sent, true, "transferring")
                        updateNotification(fileName, pct, true)
                    }
                }
            } ?: error("Cannot open file")

            if (!cancelled.get()) {
                val digestHex = md.digest().joinToString("") { "%02x".format(it) }
                val doneMarker = "DONE:$digestHex".toByteArray(Charsets.UTF_8)
                dc.send(DataChannel.Buffer(ByteBuffer.wrap(doneMarker), false))
                delay(600L)
                _progressFlow.value = TransferProgress(transferId, fileName, sizeBytes, sent, true, "completed")
                signaling.updateStatus(transferId, "completed")
                signaling.cleanupTransfer(transferId)
                showFinishedNotification(getString(R.string.ft_sent_done), fileName)
            }
        } catch (t: Throwable) {
            _progressFlow.value = TransferProgress(transferId, fileName, sizeBytes, 0L, true, "failed", error = t.localizedMessage.orEmpty())
            showFinishedNotification(getString(R.string.ft_failed), fileName)
        } finally {
            releaseAll()
            stopSelf()
        }
    }

    private suspend fun runReceiver(transferId: String, fileName: String, mimeType: String, sizeBytes: Long) {
        _progressFlow.value = TransferProgress(transferId, fileName, sizeBytes, 0L, false, "connecting")
        try {
            signaling.updateStatus(transferId, "accepted")
            val (outStream, savedLabel) = createDownloadStream(fileName, mimeType)
            outputStream = outStream
            val md = MessageDigest.getInstance("SHA-256")
            var received = 0L
            var lastPct = -1

            val turn = callRepo.fetchTurnConfig()
            val pc = initPeerConnection(turn, transferId, false) ?: error("PeerConnection failed")
            peerConnection = pc

            // Wait for incoming DataChannel from observer
            scope.launch {
                while (dataChannel == null && !cancelled.get()) {
                    delay(100L)
                }
                val dc = dataChannel ?: return@launch
                dc.registerObserver(object : DataChannel.Observer {
                    override fun onBufferedAmountChange(p0: Long) = Unit
                    override fun onStateChange() = Unit
                    override fun onMessage(buffer: DataChannel.Buffer?) {
                        if (buffer == null || cancelled.get()) return
                        val data = ByteArray(buffer.data.remaining())
                        buffer.data.get(data)
                        if (!buffer.binary) {
                            val text = String(data, Charsets.UTF_8)
                            if (text.startsWith("DONE:")) {
                                scope.launch {
                                    runCatching { outputStream?.flush(); outputStream?.close() }
                                    outputStream = null
                                    _progressFlow.value = TransferProgress(
                                        transferId, fileName, sizeBytes, received, false, "completed", savedLocation = savedLabel
                                    )
                                    showFinishedNotification(getString(R.string.ft_received_done), "$fileName ($savedLabel)")
                                    signaling.cleanupTransfer(transferId)
                                    releaseAll()
                                    stopSelf()
                                }
                            }
                            return
                        }
                        runCatching {
                            outputStream?.write(data)
                            md.update(data)
                            received += data.size
                            val pct = if (sizeBytes > 0L) ((received * 100L) / sizeBytes).toInt().coerceIn(0, 100) else 0
                            if (pct != lastPct) {
                                lastPct = pct
                                _progressFlow.value = TransferProgress(transferId, fileName, sizeBytes, received, false, "transferring")
                                updateNotification(fileName, pct, false)
                            }
                        }
                    }
                })
            }

            scope.launch {
                signaling.observeIce(transferId, fromSender = true).collect { ice ->
                    val c = IceCandidate(ice.sdpMid, ice.sdpMLineIndex, ice.sdp)
                    synchronized(pendingIce) {
                        if (!remoteDescSet) pendingIce.add(c) else pc.addIceCandidate(c)
                    }
                }
            }
            scope.launch {
                signaling.observeSdp(transferId, fromSender = true).collect { offer ->
                    if (offer != null && !remoteDescSet) {
                        pc.setRemoteDescription(object : SimpleSdp() {
                            override fun onSetSuccess() {
                                val flush = synchronized(pendingIce) {
                                    remoteDescSet = true
                                    pendingIce.toList().also { pendingIce.clear() }
                                }
                                flush.forEach { pc.addIceCandidate(it) }
                                pc.createAnswer(object : SimpleSdp() {
                                    override fun onCreateSuccess(ans: SessionDescription?) {
                                        if (ans == null) return
                                        pc.setLocalDescription(object : SimpleSdp() {
                                            override fun onSetSuccess() {
                                                scope.launch { signaling.sendSdp(transferId, false, ans.type.canonicalForm(), ans.description) }
                                            }
                                        }, ans)
                                    }
                                }, org.webrtc.MediaConstraints())
                            }
                        }, SessionDescription(SessionDescription.Type.OFFER, offer.sdp))
                    }
                }
            }
        } catch (t: Throwable) {
            _progressFlow.value = TransferProgress(transferId, fileName, sizeBytes, 0L, false, "failed", error = t.localizedMessage.orEmpty())
            showFinishedNotification(getString(R.string.ft_failed), fileName)
            releaseAll()
            stopSelf()
        }
    }

    private fun createDownloadStream(fileName: String, mimeType: String): Pair<OutputStream, String> {
        val safeName = fileName.map { if (it in "/\\:*?\"<>|") '_' else it }.joinToString("").ifBlank { "vm_file_${System.currentTimeMillis()}" }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType.ifBlank { "application/octet-stream" })
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/VM Communication")
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create download file")
            val stream = contentResolver.openOutputStream(uri) ?: error("Could not open download stream")
            stream to "Downloads/VM Communication"
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "VM Communication")
            dir.mkdirs()
            val outFile = File(dir, safeName)
            FileOutputStream(outFile) to "Downloads/VM Communication"
        }
    }

    private fun releaseAll() {
        runCatching { outputStream?.close() }
        outputStream = null
        runCatching { dataChannel?.close() }
        runCatching { dataChannel?.dispose() }
        dataChannel = null
        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        peerConnection = null
        runCatching { factory?.dispose() }
        factory = null
    }

    override fun onDestroy() {
        releaseAll()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private open class SimpleSdp : SdpObserver {
        override fun onCreateSuccess(p0: SessionDescription?) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(p0: String?) = Unit
        override fun onSetFailure(p0: String?) = Unit
    }

    companion object {
        const val CHANNEL_ID = "vm_comm_file_transfer"
        const val NOTIF_ID = 7101
        const val NOTIF_DONE_ID = 7102
        const val FT_OFFER_NOTIF_ID = 7103

        const val ACTION_SEND = "com.vmapps.communication.FT_SEND"
        const val ACTION_RECEIVE = "com.vmapps.communication.FT_RECEIVE"
        const val ACTION_CANCEL = "com.vmapps.communication.FT_CANCEL"
        const val ACTION_DECLINE_OFFER = "com.vmapps.communication.FT_DECLINE_OFFER"

        const val EXTRA_TRANSFER_ID = "extra_transfer_id"
        const val EXTRA_FILE_URI = "extra_file_uri"
        const val EXTRA_FILE_NAME = "extra_file_name"
        const val EXTRA_MIME_TYPE = "extra_mime_type"
        const val EXTRA_SIZE_BYTES = "extra_size_bytes"

        private val _progressFlow = MutableStateFlow<TransferProgress?>(null)
        val progressFlow: StateFlow<TransferProgress?> = _progressFlow.asStateFlow()

        fun clearProgress() {
            _progressFlow.value = null
        }

        fun ensureTransferChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.ft_title),
                    NotificationManager.IMPORTANCE_HIGH
                )
                mgr.createNotificationChannel(ch)
            }
        }

        fun startSend(context: Context, transferId: String, fileUri: Uri, fileName: String, sizeBytes: Long) {
            val intent = Intent(context, P2pFileTransferService::class.java).apply {
                action = ACTION_SEND
                putExtra(EXTRA_TRANSFER_ID, transferId)
                putExtra(EXTRA_FILE_URI, fileUri.toString())
                putExtra(EXTRA_FILE_NAME, fileName)
                putExtra(EXTRA_SIZE_BYTES, sizeBytes)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun startReceive(context: Context, offer: FileTransferOffer) {
            val intent = Intent(context, P2pFileTransferService::class.java).apply {
                action = ACTION_RECEIVE
                putExtra(EXTRA_TRANSFER_ID, offer.transferId)
                putExtra(EXTRA_FILE_NAME, offer.fileName)
                putExtra(EXTRA_MIME_TYPE, offer.mimeType)
                putExtra(EXTRA_SIZE_BYTES, offer.sizeBytes)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun showIncomingOfferNotification(context: Context, offer: FileTransferOffer) {
            ensureTransferChannel(context)
            if (!VMFirebaseMessagingService.hasPostNotificationPerm(context)) return

            val acceptIntent = Intent(context, P2pFileTransferService::class.java).apply {
                action = ACTION_RECEIVE
                putExtra(EXTRA_TRANSFER_ID, offer.transferId)
                putExtra(EXTRA_FILE_NAME, offer.fileName)
                putExtra(EXTRA_MIME_TYPE, offer.mimeType)
                putExtra(EXTRA_SIZE_BYTES, offer.sizeBytes)
            }
            val acceptPi = PendingIntent.getService(
                context,
                offer.transferId.hashCode(),
                acceptIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val declineIntent = Intent(context, com.vmapps.communication.service.CallActionReceiver::class.java).apply {
                action = ACTION_DECLINE_OFFER
                putExtra(EXTRA_TRANSFER_ID, offer.transferId)
            }
            val declinePi = PendingIntent.getBroadcast(
                context,
                offer.transferId.hashCode() + 1,
                declineIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val body = context.getString(
                R.string.ft_incoming_body,
                offer.senderName.ifBlank { context.getString(R.string.app_name) },
                offer.fileName,
                formatFileSize(offer.sizeBytes)
            )
            val notif = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(context.getString(R.string.ft_incoming_title))
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setTimeoutAfter(60_000L)
                .addAction(0, context.getString(R.string.decline), declinePi)
                .addAction(0, context.getString(R.string.accept), acceptPi)
                .build()
            runCatching { NotificationManagerCompat.from(context).notify(FT_OFFER_NOTIF_ID, notif) }
        }
    }
}
