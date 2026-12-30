package com.vmapps.communication.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.auth.FirebaseAuth
import com.vmapps.communication.call.CallSignalingRepository
import com.vmapps.communication.call.HandledCallsStore
import kotlinx.coroutines.launch

class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        HandledCallsStore.init(context)
        when (intent.action) {
            ACTION_DECLINE_CALL -> {
                val callId = intent.getStringExtra(EXTRA_CALL_ID).orEmpty()
                if (callId.isNotBlank()) {
                    HandledCallsStore.markHandled(callId)
                    CallSignalingRepository().endCallImmediately(callId, "declined")
                }
                runCatching {
                    NotificationManagerCompat.from(context).cancel(VMFirebaseMessagingService.CALL_NOTIF_ID)
                }
                IncomingCallListenerService.stopRingtoneOnly()
            }
            com.vmapps.communication.transfer.P2pFileTransferService.ACTION_DECLINE_OFFER -> {
                val transferId = intent.getStringExtra(com.vmapps.communication.transfer.P2pFileTransferService.EXTRA_TRANSFER_ID).orEmpty()
                if (transferId.isNotBlank()) {
                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                        com.vmapps.communication.transfer.FileTransferSignalingRepository().updateStatus(transferId, "declined")
                    }
                }
                runCatching {
                    NotificationManagerCompat.from(context).cancel(com.vmapps.communication.transfer.P2pFileTransferService.FT_OFFER_NOTIF_ID)
                }
            }
            Intent.ACTION_BOOT_COMPLETED -> {
                if (FirebaseAuth.getInstance().currentUser != null) {
                    IncomingCallListenerService.start(context)
                }
            }
        }
    }

    companion object {
        const val ACTION_DECLINE_CALL = "com.vmapps.communication.ACTION_DECLINE_CALL"
        const val ACTION_ANSWER_CALL = "com.vmapps.communication.ACTION_ANSWER_CALL"
        const val EXTRA_CALL_ID = "extra_call_id"
        const val EXTRA_CHAT_ID = "extra_chat_id"
        const val EXTRA_IS_VIDEO = "extra_is_video"
        const val EXTRA_CALLER_NAME = "extra_caller_name"
    }
}
