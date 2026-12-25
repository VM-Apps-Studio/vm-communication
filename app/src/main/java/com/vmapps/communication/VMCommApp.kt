package com.vmapps.communication

import android.app.Application
import android.util.LruCache

class VMCommApp : Application() {
    val avatarCache = LruCache<String, String>(64)

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    companion object {
        lateinit var instance: VMCommApp
            private set
    }
}
