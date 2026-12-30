package com.vmapps.communication

import android.app.Application
import android.util.LruCache
import com.vmapps.communication.call.HandledCallsStore
import com.vmapps.communication.service.VMFirebaseMessagingService

class VMCommApp : Application() {
    val avatarCache = LruCache<String, String>(64)

    override fun onCreate() {
        super.onCreate()
        instance = this
        HandledCallsStore.init(this)
        VMFirebaseMessagingService.ensureChannel(this)
    }

    companion object {
        lateinit var instance: VMCommApp
            private set
    }
}
