package com.vmapps.communication.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

data class UpdateInfo(val versionName: String, val versionCode: Int, val apkUrl: String)

object UpdateChecker {
    private const val VERSIONS_URL =
        "https://raw.githubusercontent.com/VM-Apps-Studio/vm-app-releases/main/versions.json"
    private val client = OkHttpClient()

    suspend fun checkLatest(currentVersionCode: Int): UpdateInfo? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(VERSIONS_URL).build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext null
                val body = res.body?.string() ?: return@withContext null
                val json = JSONObject(body)
                val appObj = json.optJSONObject("vm-communication") ?: return@withContext null
                val code = appObj.optInt("versionCode", 0)
                if (code > currentVersionCode) {
                    UpdateInfo(
                        versionName = appObj.optString("versionName", ""),
                        versionCode = code,
                        apkUrl = appObj.optString("apkUrl", "")
                    )
                } else null
            }
        }.getOrNull()
    }
}
