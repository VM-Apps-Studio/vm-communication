package com.vmapps.communication.update

import android.content.Context
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import com.vmapps.communication.BuildConfig
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class DownloadProgress(
    val percent: Int,
    val downloadedBytes: Long,
    val totalBytes: Long
)

data class ReleaseInfo(
    val versionName: String,
    val versionCode: Int,
    val apkUrl: String?,
    val notes: String
)

object AppUpdater {
    private const val SHARED_VERSIONS_URL =
        "https://raw.githubusercontent.com/VM-Apps-Studio/vm-app-releases/main/versions.json"
    private const val GITHUB_RELEASES_API =
        "https://api.github.com/repos/VM-Apps-Studio/vm-communication/releases/latest"

    private const val APP_KEY = "vm-communication"
    private const val PREFS_NAME = "vm_comm_updater"
    private const val KEY_PENDING_APK_PATH = "pending_apk_path"

    fun isNewer(
        currentVersionName: String,
        currentVersionCode: Int,
        latestVersionName: String,
        latestVersionCode: Int
    ): Boolean {
        if (latestVersionCode > 0 && currentVersionCode > 0) {
            if (latestVersionCode != currentVersionCode) return latestVersionCode > currentVersionCode
        }
        val a = currentVersionName.removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
        val b = latestVersionName.removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
        val max = maxOf(a.size, b.size)
        for (i in 0 until max) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (y > x) return true
            if (y < x) return false
        }
        return false
    }

    suspend fun fetchLatestRelease(): Result<ReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val sharedResult = runCatching { fetchFromSharedRegistry() }.getOrNull()
            if (sharedResult != null && sharedResult.versionName.isNotBlank()) {
                return@runCatching sharedResult
            }
            fetchFromGitHubApi()
        }
    }

    private fun fetchFromSharedRegistry(): ReleaseInfo? {
        val conn = (URL(SHARED_VERSIONS_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("User-Agent", "VM-Communication/${BuildConfig.VERSION_NAME}")
            connectTimeout = 10000
            readTimeout = 10000
            useCaches = false
        }
        if (conn.responseCode !in 200..299) return null
        val root = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        val entry = root.optJSONObject(APP_KEY)
            ?: root.optJSONObject("com.vmapps.communication")
            ?: return null
        val vName = entry.optString("versionName", entry.optString("version", "")).removePrefix("v")
        val vCode = entry.optInt("versionCode", entry.optInt("build", 0))
        val apkUrl = entry.optString("apkUrl", entry.optString("downloadUrl", "")).takeIf { it.isNotBlank() }
        val notes = entry.optString("notes", entry.optString("changelog", ""))
        return ReleaseInfo(vName, vCode, apkUrl, notes)
    }

    private fun fetchFromGitHubApi(): ReleaseInfo {
        val conn = (URL(GITHUB_RELEASES_API).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "VM-Communication/${BuildConfig.VERSION_NAME}")
            connectTimeout = 12000
            readTimeout = 12000
        }
        if (conn.responseCode == 404) {
            return ReleaseInfo(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, null, "")
        }
        if (conn.responseCode !in 200..299) {
            error("HTTP ${conn.responseCode}")
        }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val json = JSONObject(body)
        val tag = json.optString("tag_name", "").removePrefix("v")
        val notes = json.optString("body", "")
        val assets = json.optJSONArray("assets")
        var apkUrl: String? = null
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val item = assets.getJSONObject(i)
                val name = item.optString("name", "")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    apkUrl = item.optString("browser_download_url", "").takeIf { it.isNotBlank() }
                    break
                }
            }
        }
        return ReleaseInfo(tag, 0, apkUrl, notes)
    }

    private fun updatesDir(context: Context): File {
        val dir = File(context.cacheDir, "updates")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun targetApkFile(context: Context, release: ReleaseInfo): File {
        val safeVer = release.versionName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val codeSuffix = if (release.versionCode > 0) "-b${release.versionCode}" else ""
        return File(updatesDir(context), "vm-communication-$safeVer$codeSuffix.apk")
    }

    fun getValidCachedApk(context: Context, release: ReleaseInfo): File? {
        val file = targetApkFile(context, release)
        if (!file.exists() || file.length() < 100_000L) return null
        val info = runCatching {
            context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
        }.getOrNull()
        return if (info != null && info.packageName == context.packageName) file else null
    }

    suspend fun downloadApkAtomic(
        context: Context,
        release: ReleaseInfo,
        onProgress: (DownloadProgress) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            getValidCachedApk(context, release)?.let {
                onProgress(DownloadProgress(100, it.length(), it.length()))
                return@runCatching it
            }
            val urlStr = release.apkUrl ?: error("No APK URL available")
            val finalFile = targetApkFile(context, release)
            val partFile = File(finalFile.parentFile, "${finalFile.name}.part")
            if (partFile.exists()) partFile.delete()

            // Follow redirects explicitly while preserving headers so GitHub CDN starts fast
            var currentUrl = urlStr
            var conn: HttpURLConnection? = null
            var redirects = 0
            while (true) {
                coroutineContext.ensureActive()
                val nextConn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "VM-Communication/${BuildConfig.VERSION_NAME}")
                    setRequestProperty("Accept", "application/octet-stream, */*")
                    setRequestProperty("Accept-Encoding", "identity")
                    connectTimeout = 12000
                    readTimeout = 20000
                    useCaches = false
                }
                val code = nextConn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val location = nextConn.getHeaderField("Location")
                    nextConn.disconnect()
                    if (location.isNullOrBlank() || redirects >= 5) {
                        error("Redirect failed (HTTP $code)")
                    }
                    currentUrl = URL(URL(currentUrl), location).toString()
                    redirects++
                    continue
                }
                if (code !in 200..299) {
                    nextConn.disconnect()
                    error("Download failed (HTTP $code)")
                }
                conn = nextConn
                break
            }

            val activeConn = conn
            val total = activeConn.contentLengthLong
            var downloaded = 0L
            var lastEmitMs = 0L
            onProgress(DownloadProgress(0, 0L, total))

            try {
                activeConn.inputStream.use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (lastEmitMs == 0L || now - lastEmitMs >= 100L) {
                                lastEmitMs = now
                                val pct = if (total > 0) ((downloaded * 100L) / total).toInt().coerceIn(0, 99) else 0
                                onProgress(DownloadProgress(pct, downloaded, total))
                            }
                        }
                        output.flush()
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                if (partFile.exists()) partFile.delete()
                activeConn.disconnect()
                throw e
            } finally {
                activeConn.disconnect()
            }

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }

            val pkgInfo = context.packageManager.getPackageArchiveInfo(finalFile.absolutePath, 0)
            if (pkgInfo == null || pkgInfo.packageName != context.packageName) {
                finalFile.delete()
                error("Downloaded APK failed verification")
            }
            onProgress(DownloadProgress(100, finalFile.length(), finalFile.length()))
            finalFile
        }
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else true
    }

    fun openInstallPermissionSettings(context: Context, pendingApk: File) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PENDING_APK_PATH, pendingApk.absolutePath)
            .apply()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    fun resumePendingInstallIfAllowed(context: Context): Boolean {
        if (!canRequestPackageInstalls(context)) return false
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val path = prefs.getString(KEY_PENDING_APK_PATH, null) ?: return false
        val file = File(path)
        prefs.edit().remove(KEY_PENDING_APK_PATH).apply()
        if (file.exists() && file.length() > 100_000L) {
            installApk(context, file)
            return true
        }
        return false
    }

    fun clearPendingInstall(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_PENDING_APK_PATH)
            .apply()
    }

    fun installApk(context: Context, file: File) {
        clearPendingInstall(context)
        val appCtx = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Thread {
                val started = runCatching { installViaSession(appCtx, file) }.getOrDefault(false)
                if (!started) {
                    runCatching { installViaActionView(appCtx, file) }
                }
            }.start()
            return
        }
        installViaActionView(appCtx, file)
    }

    private fun installViaSession(context: Context, file: File): Boolean {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(file.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                setRequestUpdateOwnership(true)
            }
        }
        val sessionId = installer.createSession(params)
        val session = installer.openSession(sessionId)
        try {
            session.openWrite("vm_update.apk", 0, file.length()).use { out ->
                file.inputStream().use { input ->
                    input.copyTo(out)
                }
                session.fsync(out)
            }
            val callbackIntent = Intent(context, AppInstallReceiver::class.java)
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = PendingIntent.getBroadcast(context, sessionId, callbackIntent, flags)
            session.commit(pendingIntent.intentSender)
            return true
        } catch (t: Throwable) {
            runCatching { session.abandon() }
            return false
        } finally {
            runCatching { session.close() }
        }
    }

    private fun installViaActionView(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
