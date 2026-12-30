package com.vmapps.communication.service

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.firebase.auth.FirebaseAuth
import com.vmapps.communication.MainActivity
import com.vmapps.communication.R
import com.vmapps.communication.call.CallSignalingRepository
import com.vmapps.communication.call.CallTonePlayer
import com.vmapps.communication.call.HandledCallsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Lightweight Foreground Service keeping incoming call signaling alive when the app is closed or locked.
 * Works on the free Firebase Spark plan with zero Cloud Functions billing required.
 */
class IncomingCallListenerService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var watchJob: Job? = null
    private var fileWatchJob: Job? = null
    private var lastOfferId: String = ""
    private var tonePlayer: CallTonePlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastNotifiedCallId: String = ""

    override fun onCreate() {
        super.onCreate()
        HandledCallsStore.init(this)
        VMFirebaseMessagingService.ensureChannel(this)
        tonePlayer = CallTonePlayer(this)
        activeInstance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundQuietly()
        val uid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        if (uid.isBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }
        startWatching(uid)
        return START_STICKY
    }

    private fun startForegroundQuietly() {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            9001,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, VMFirebaseMessagingService.SERVICE_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.bg_listener_status))
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pi)
            .build()

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    VMFirebaseMessagingService.SERVICE_NOTIF_ID,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(VMFirebaseMessagingService.SERVICE_NOTIF_ID, notif)
            }
        }
    }

    private fun startWatching(uid: String) {
        if (fileWatchJob?.isActive != true) {
            val ftRepo = com.vmapps.communication.transfer.FileTransferSignalingRepository()
            fileWatchJob = serviceScope.launch {
                ftRepo.observeIncomingOffer(uid).collectLatest { offer ->
                    if (offer != null && offer.transferId != lastOfferId) {
                        lastOfferId = offer.transferId
                        com.vmapps.communication.transfer.P2pFileTransferService.showIncomingOfferNotification(
                            this@IncomingCallListenerService,
                            offer
                        )
                    } else if (offer == null) {
                        lastOfferId = ""
                    }
                }
            }
        }
        if (watchJob?.isActive == true) return
        val repo = CallSignalingRepository()
        watchJob = serviceScope.launch {
            repo.observeIncomingCall(uid).collectLatest { incoming ->
                if (incoming != null && !HandledCallsStore.isHandled(incoming.callId)) {
                    if (lastNotifiedCallId != incoming.callId) {
                        lastNotifiedCallId = incoming.callId
                        repo.markRinging(incoming.callId)
                        acquireWakeBriefly()
                        VMFirebaseMessagingService.showIncomingCallNotification(
                            context = this@IncomingCallListenerService,
                            callId = incoming.callId,
                            chatId = incoming.chatId,
                            callerName = incoming.callerName,
                            isVideo = incoming.isVideo
                        )
                        if (!isAppInForeground) {
                            tonePlayer?.startIncomingRingtone()
                        }
                    }
                } else {
                    if (lastNotifiedCallId.isNotBlank()) {
                        lastNotifiedCallId = ""
                        VMFirebaseMessagingService.cancelIncomingCallNotification(this@IncomingCallListenerService)
                        tonePlayer?.stopAll()
                    }
                }
            }
        }
    }

    private fun acquireWakeBriefly() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            if (wakeLock?.isHeld == true) wakeLock?.release()
            @Suppress("DEPRECATION")
            wakeLock = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "vmcomm:incoming_call"
            ).apply {
                acquire(15_000L)
            }
        }
    }

    override fun onDestroy() {
        activeInstance = null
        watchJob?.cancel()
        fileWatchJob?.cancel()
        tonePlayer?.stopAll()
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        VMFirebaseMessagingService.cancelIncomingCallNotification(this)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        @Volatile
        var isAppInForeground: Boolean = false

        @Volatile
        private var activeInstance: IncomingCallListenerService? = null

        fun stopRingtoneOnly() {
            activeInstance?.tonePlayer?.stopAll()
        }

        fun start(context: Context) {
            runCatching {
                val intent = Intent(context, IncomingCallListenerService::class.java)
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, IncomingCallListenerService::class.java))
            }
        }
    }
}
