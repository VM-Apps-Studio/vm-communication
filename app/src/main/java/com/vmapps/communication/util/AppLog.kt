package com.vmapps.communication.util

import android.util.Log
import com.vmapps.communication.BuildConfig

/**
 * Debug-only lightweight logger so diagnostics remain visible during live
 * testing without leaking internal details in release builds.
 */
object AppLog {
    private const val TAG = "VMComm"

    fun d(scope: String, msg: String) {
        if (BuildConfig.DEBUG) Log.d("$TAG/$scope", msg)
    }

    fun e(scope: String, msg: String, err: Throwable? = null) {
        if (BuildConfig.DEBUG) {
            if (err != null) Log.e("$TAG/$scope", msg, err) else Log.e("$TAG/$scope", msg)
        }
    }
}
