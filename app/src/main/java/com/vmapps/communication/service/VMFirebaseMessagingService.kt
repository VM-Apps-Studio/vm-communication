package com.vmapps.communication.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.vmapps.communication.MainActivity
import com.vmapps.communication.R
import com.vmapps.communication.call.HandledCallsStore

class VMFirebaseMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        saveTokenForCurrentUser(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        HandledCallsStore.init(this)
        val data = message.data
        val msgType = data["type"].orEmpty()
        if (msgType == "incoming_call" || msgType == "call") {
            val callId = data["callId"].orEmpty()
            val chatId = data["chatId"].orEmpty()
            val callerName = data["callerName"].orEmpty().ifBlank { getString(R.string.app_name) }
            val isVideo = data["isVideo"]?.toBoolean() ?: false
            if (callId.isNotBlank() && !HandledCallsStore.isHandled(callId)) {
                com.vmapps.communication.call.CallSignalingRepository().markRinging(callId)
                showIncomingCallNotification(this, callId, chatId, callerName, isVideo)
            }
            return
        }

        val title = message.notification?.title
            ?: data["title"]
            ?: getString(R.string.app_name)
        val body = message.notification?.body
            ?: data["body"]
            ?: return

        showNotification(this, title, body)
    }

    private fun showNotification(context: Context, title: String, body: String) {
        ensureChannel(context)
        if (!hasPostNotificationPerm(context)) return

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        runCatching {
            NotificationManagerCompat.from(context)
                .notify((System.currentTimeMillis() and 0x7fffffff).toInt(), notification)
        }
    }

    companion object {
        const val CHANNEL_ID = "vm_comm_messages"
        const val CALL_CHANNEL_ID = "vm_comm_incoming_calls"
        const val SERVICE_CHANNEL_ID = "vm_comm_bg_listener"
        const val CALL_NOTIF_ID = 7001
        const val SERVICE_NOTIF_ID = 7002

        fun hasPostNotificationPerm(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else true
        }

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                val msgChannel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.notif_channel_messages),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    enableVibration(true)
                }
                val ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                val callAudio = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val callChannel = NotificationChannel(
                    CALL_CHANNEL_ID,
                    context.getString(R.string.notif_channel_calls),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 800, 400, 800)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setSound(ringtoneUri, callAudio)
                }
                val serviceChannel = NotificationChannel(
                    SERVICE_CHANNEL_ID,
                    context.getString(R.string.notif_channel_service),
                    NotificationManager.IMPORTANCE_MIN
                ).apply {
                    setShowBadge(false)
                }
                mgr.createNotificationChannels(listOf(msgChannel, callChannel, serviceChannel))
            }
        }

        fun showIncomingCallNotification(
            context: Context,
            callId: String,
            chatId: String,
            callerName: String,
            isVideo: Boolean
        ) {
            ensureChannel(context)
            if (!hasPostNotificationPerm(context)) return

            val fullScreenIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(CallActionReceiver.EXTRA_CALL_ID, callId)
                putExtra(CallActionReceiver.EXTRA_CHAT_ID, chatId)
                putExtra(CallActionReceiver.EXTRA_IS_VIDEO, isVideo)
                putExtra(CallActionReceiver.EXTRA_CALLER_NAME, callerName)
            }
            val fullScreenPi = PendingIntent.getActivity(
                context,
                callId.hashCode(),
                fullScreenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val answerIntent = Intent(context, MainActivity::class.java).apply {
                action = CallActionReceiver.ACTION_ANSWER_CALL
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(CallActionReceiver.EXTRA_CALL_ID, callId)
                putExtra(CallActionReceiver.EXTRA_CHAT_ID, chatId)
                putExtra(CallActionReceiver.EXTRA_IS_VIDEO, isVideo)
                putExtra(CallActionReceiver.EXTRA_CALLER_NAME, callerName)
            }
            val answerPi = PendingIntent.getActivity(
                context,
                callId.hashCode() + 1,
                answerIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val declineIntent = Intent(context, CallActionReceiver::class.java).apply {
                action = CallActionReceiver.ACTION_DECLINE_CALL
                putExtra(CallActionReceiver.EXTRA_CALL_ID, callId)
            }
            val declinePi = PendingIntent.getBroadcast(
                context,
                callId.hashCode() + 2,
                declineIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val bodyText = context.getString(
                if (isVideo) R.string.incoming_call_video else R.string.incoming_call_audio
            )
            val notification = NotificationCompat.Builder(context, CALL_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(callerName.ifBlank { context.getString(R.string.app_name) })
                .setContentText(bodyText)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setAutoCancel(false)
                .setTimeoutAfter(35_000L)
                .setContentIntent(fullScreenPi)
                .setFullScreenIntent(fullScreenPi, true)
                .addAction(0, context.getString(R.string.decline_call), declinePi)
                .addAction(0, context.getString(R.string.answer_call), answerPi)
                .build()

            notification.flags = notification.flags or Notification.FLAG_INSISTENT
            runCatching {
                NotificationManagerCompat.from(context).notify(CALL_NOTIF_ID, notification)
            }
        }

        fun cancelIncomingCallNotification(context: Context) {
            runCatching {
                NotificationManagerCompat.from(context).cancel(CALL_NOTIF_ID)
            }
        }

        fun syncCurrentFcmToken() {
            runCatching {
                FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                    if (!token.isNullOrBlank()) saveTokenForCurrentUser(token)
                }
            }
        }

        private fun saveTokenForCurrentUser(token: String) {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
            val db = FirebaseFirestore.getInstance()
            runCatching {
                db.collection("users").document(uid)
                    .collection("deviceTokens").document(token)
                    .set(mapOf("updatedAt" to System.currentTimeMillis()))
            }
            runCatching {
                db.collection("users").document(uid)
                    .update("fcmToken", token, "fcmUpdatedAt", System.currentTimeMillis())
            }
        }
    }
}
