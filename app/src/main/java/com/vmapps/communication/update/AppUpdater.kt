package com.vmapps.communication.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.vmapps.communication.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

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
    private const val GITHUB_RELEASES_LIST_API =
        "https://api.github.com/repos/VM-Apps-Studio/vm-app-releases/releases?per_page=30"

    private const val APP_KEY = "vm-communication"
    private const val TAG_PREFIX = "vm-communication-v"
    private const val PREFS_NAME = "vm_comm_updater"
    private const val KEY_PENDING_APK_PATH = "pending_apk_path"
    private const val MIN_VALID_APK_BYTES = 100_000L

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

    private fun pickNewer(first: ReleaseInfo?, second: ReleaseInfo?): ReleaseInfo? {
        if (first == null) return second
        if (second == null) return first
        val firstHasUrl = !first.apkUrl.isNullOrBlank()
        val secondHasUrl = !second.apkUrl.isNullOrBlank()
        if (firstHasUrl && !secondHasUrl) return first
        if (!firstHasUrl && secondHasUrl) return second
        return if (
            isNewer(first.versionName, first.versionCode, second.versionName, second.versionCode)
        ) second else first
    }

    suspend fun fetchLatestRelease(): Result<ReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            var sharedError: Throwable? = null
            var githubError: Throwable? = null

            val sharedResult = runCatching { fetchFromSharedRegistry() }
                .onFailure { sharedError = it }
                .getOrNull()

            // Always cross-check vm-app-releases API when registry is missing, lacks apkUrl,
            // or is not newer than the currently installed build (avoids stale CDN / race conditions).
            val sharedIsActionable = sharedResult != null &&
                sharedResult.versionName.isNotBlank() &&
                !sharedResult.apkUrl.isNullOrBlank()
            val sharedIsNewer = sharedIsActionable && isNewer(
                BuildConfig.VERSION_NAME,
                BuildConfig.VERSION_CODE,
                sharedResult!!.versionName,
                sharedResult.versionCode
            )

            val githubResult = if (!sharedIsNewer) {
                runCatching { fetchFromGitHubReleases() }
                    .onFailure { githubError = it }
                    .getOrNull()
            } else null

            val best = pickNewer(
                sharedResult?.takeIf { it.versionName.isNotBlank() },
                githubResult?.takeIf { it.versionName.isNotBlank() }
            )

            best ?: throw (githubError ?: sharedError ?: IllegalStateException("No release info found"))
        }
    }

    private fun fetchFromSharedRegistry(): ReleaseInfo? {
        val bustedUrl = "$SHARED_VERSIONS_URL?t=${System.currentTimeMillis()}"
        val conn = (URL(bustedUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("User-Agent", "VM-Communication/${BuildConfig.VERSION_NAME}")
            setRequestProperty("Cache-Control", "no-cache, no-store, must-revalidate")
            setRequestProperty("Pragma", "no-cache")
            connectTimeout = 10000
            readTimeout = 10000
            useCaches = false
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                error("Registry HTTP $code")
            }
            val root = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val entry = root.optJSONObject(APP_KEY)
                ?: root.optJSONObject("com.vmapps.communication")
                ?: return null
            val vName = entry.optString("versionName", entry.optString("version", "")).removePrefix("v").trim()
            val vCode = entry.optInt("versionCode", entry.optInt("build", 0))
            val apkUrl = entry.optString("apkUrl", entry.optString("downloadUrl", "")).trim().takeIf { it.isNotBlank() }
            val notes = entry.optString("notes", entry.optString("changelog", ""))
            return ReleaseInfo(vName, vCode, apkUrl, notes)
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchFromGitHubReleases(): ReleaseInfo {
        val bustedUrl = "$GITHUB_RELEASES_LIST_API&t=${System.currentTimeMillis()}"
        val conn = (URL(bustedUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "VM-Communication/${BuildConfig.VERSION_NAME}")
            setRequestProperty("Cache-Control", "no-cache, no-store, must-revalidate")
            setRequestProperty("Pragma", "no-cache")
            connectTimeout = 12000
            readTimeout = 12000
            useCaches = false
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                error("GitHub API HTTP $code")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val releases = JSONArray(body)
            var newest: ReleaseInfo? = null
            val buildRegex = Regex("""\bBuild\s+(\d+)\b""", RegexOption.IGNORE_CASE)

            for (i in 0 until releases.length()) {
                val item = releases.optJSONObject(i) ?: continue
                if (item.optBoolean("draft", false)) continue
                val tag = item.optString("tag_name", "").trim()
                if (!tag.startsWith(TAG_PREFIX, ignoreCase = true)) continue

                val vName = tag.substring(TAG_PREFIX.length).removePrefix("v").trim()
                if (vName.isBlank()) continue
                val notes = item.optString("body", "")
                val parsedCode = buildRegex.find(notes)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

                val assets = item.optJSONArray("assets")
                var apkUrl: String? = null
                if (assets != null) {
                    for (j in 0 until assets.length()) {
                        val asset = assets.optJSONObject(j) ?: continue
                        val name = asset.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = asset.optString("browser_download_url", "").trim().takeIf { it.isNotBlank() }
                            break
                        }
                    }
                }
                val candidate = ReleaseInfo(vName, parsedCode, apkUrl, notes)
                newest = pickNewer(newest, candidate)
            }
            return newest ?: error("No $APP_KEY release found in vm-app-releases")
        } finally {
            conn.disconnect()
        }
    }

    private fun updatesDir(context: Context): File {
        val dir = File(context.filesDir, "updates")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun cleanupObsoleteApks(context: Context) {
        val dirs = listOf(File(context.filesDir, "updates"), File(context.cacheDir, "updates"))
        val codeRegex = Regex("""-b(\d+)\.apk""")
        for (dir in dirs) {
            if (!dir.exists()) continue
            dir.listFiles()?.forEach { file ->
                val name = file.name
                if (!name.endsWith(".apk") && !name.endsWith(".apk.part")) return@forEach
                val matchCode = codeRegex.find(name)?.groupValues?.getOrNull(1)?.toIntOrNull()
                if (matchCode == null || matchCode <= BuildConfig.VERSION_CODE) {
                    runCatching { file.delete() }
                }
            }
        }
    }

    fun targetApkFile(context: Context, release: ReleaseInfo): File {
        val safeVer = release.versionName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val codeSuffix = if (release.versionCode > 0) "-b${release.versionCode}" else ""
        return File(updatesDir(context), "vm-communication-$safeVer$codeSuffix.apk")
    }

    private fun extractVersionCode(pkgInfo: android.content.pm.PackageInfo): Long {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.versionCode.toLong()
        }
    }

    fun getValidCachedApk(context: Context, release: ReleaseInfo): File? {
        val file = targetApkFile(context, release)
        if (!file.exists() || file.length() < MIN_VALID_APK_BYTES) return null
        val info = runCatching {
            context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
        }.getOrNull() ?: return null
        if (info.packageName != context.packageName) return null
        if (release.versionCode > 0 && extractVersionCode(info) < release.versionCode.toLong()) {
            return null
        }
        return file
    }

    suspend fun downloadApkAtomic(
        context: Context,
        release: ReleaseInfo,
        onProgress: (DownloadProgress) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            cleanupObsoleteApks(context)
            getValidCachedApk(context, release)?.let {
                onProgress(DownloadProgress(100, it.length(), it.length()))
                return@runCatching it
            }
            val urlStr = release.apkUrl ?: error("No APK URL available")
            val finalFile = targetApkFile(context, release)
            val partFile = File(finalFile.parentFile, "${finalFile.name}.part")
            if (partFile.exists()) partFile.delete()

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
                    setRequestProperty("Cache-Control", "no-cache")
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
            if (
                pkgInfo == null ||
                pkgInfo.packageName != context.packageName ||
                (release.versionCode > 0 && extractVersionCode(pkgInfo) < release.versionCode.toLong())
            ) {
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
        if (!canRequestPackageInstalls(context)) {
            Thread { cleanupObsoleteApks(context.applicationContext) }.start()
            return false
        }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val path = prefs.getString(KEY_PENDING_APK_PATH, null)
        if (path == null) {
            Thread { cleanupObsoleteApks(context.applicationContext) }.start()
            return false
        }
        val file = File(path)
        prefs.edit().remove(KEY_PENDING_APK_PATH).apply()
        if (file.exists() && file.length() >= MIN_VALID_APK_BYTES) {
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
