package com.vmapps.communication.transfer

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class DriveUploadResult(
    val fileId: String,
    val fileName: String,
    val sizeBytes: Long,
    val shareUrl: String
)

data class DriveMessagePayload(
    val fileName: String,
    val sizeLabel: String,
    val url: String
)

/**
 * Lightweight, R8-safe Google Drive REST v3 helper using only `drive.file` scope.
 * Uses resumable upload so large files stream safely without OOM errors.
 * Zero Firebase server storage is used.
 */
object GoogleDriveShareHelper {
    const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"
    const val FOLDER_NAME = "VM Communication"
    private const val MESSAGE_PREFIX = "[VM_DRIVE_FILE]"
    private const val CHUNK_BUFFER_BYTES = 512 * 1024 // 512 KB stream buffer

    fun formatDriveMessage(fileName: String, sizeBytes: Long, url: String): String {
        val safeName = fileName.replace("\n", " ").trim()
        return "$MESSAGE_PREFIX\nname: $safeName\nsize: ${formatFileSize(sizeBytes)}\nurl: $url"
    }

    fun parseDriveMessage(text: String): DriveMessagePayload? {
        if (!text.startsWith(MESSAGE_PREFIX)) return null
        val lines = text.lines()
        var name = ""
        var size = ""
        var url = ""
        for (line in lines.drop(1)) {
            when {
                line.startsWith("name:") -> name = line.removePrefix("name:").trim()
                line.startsWith("size:") -> size = line.removePrefix("size:").trim()
                line.startsWith("url:") -> url = line.removePrefix("url:").trim()
            }
        }
        if (url.isBlank() || !url.startsWith("https://")) return null
        return DriveMessagePayload(
            fileName = name.ifBlank { "Shared File" },
            sizeLabel = size,
            url = url
        )
    }

    suspend fun uploadAndShare(
        context: Context,
        accessToken: String,
        fileUri: Uri,
        fileName: String,
        mimeType: String,
        sizeBytes: Long,
        onProgress: (Int) -> Unit
    ): Result<DriveUploadResult> = withContext(Dispatchers.IO) {
        runCatching {
            val folderId = findOrCreateFolder(accessToken)
            val uploadUrl = startResumableSession(accessToken, fileName, mimeType, sizeBytes, folderId)
            val (fileId, webViewLink) = streamFileToSession(context, uploadUrl, fileUri, mimeType, sizeBytes, onProgress)
            makeReaderAnyone(accessToken, fileId)
            val finalUrl = webViewLink.ifBlank { "https://drive.google.com/file/d/$fileId/view" }
            DriveUploadResult(
                fileId = fileId,
                fileName = fileName,
                sizeBytes = sizeBytes,
                shareUrl = finalUrl
            )
        }
    }

    private fun findOrCreateFolder(accessToken: String): String? {
        return runCatching {
            val query = URLEncoder.encode(
                "name = '$FOLDER_NAME' and mimeType = 'application/vnd.google-apps.folder' and trashed = false",
                "UTF-8"
            )
            val searchUrl = URL("https://www.googleapis.com/drive/v3/files?q=$query&fields=files(id,name)&pageSize=1")
            val conn = (searchUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 15_000
                setRequestProperty("Authorization", "Bearer $accessToken")
            }
            if (conn.responseCode in 200..299) {
                val body = conn.readBody()
                val files = JSONObject(body).optJSONArray("files")
                if (files != null && files.length() > 0) {
                    return files.getJSONObject(0).getString("id")
                }
            }
            conn.disconnect()

            val createUrl = URL("https://www.googleapis.com/drive/v3/files?fields=id")
            val createConn = (createUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 15_000
                readTimeout = 15_000
                setRequestProperty("Authorization", "Bearer $accessToken")
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
            val meta = JSONObject()
                .put("name", FOLDER_NAME)
                .put("mimeType", "application/vnd.google-apps.folder")
            OutputStreamWriter(createConn.outputStream, Charsets.UTF_8).use {
                it.write(meta.toString())
            }
            if (createConn.responseCode in 200..299) {
                JSONObject(createConn.readBody()).optString("id").takeIf { it.isNotBlank() }
            } else null
        }.getOrNull()
    }

    private fun startResumableSession(
        accessToken: String,
        fileName: String,
        mimeType: String,
        sizeBytes: Long,
        folderId: String?
    ): String {
        val url = URL("https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable&fields=id,name,webViewLink")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 20_000
            readTimeout = 20_000
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("X-Upload-Content-Type", mimeType)
            if (sizeBytes > 0L) {
                setRequestProperty("X-Upload-Content-Length", sizeBytes.toString())
            }
        }
        val meta = JSONObject().put("name", fileName)
        if (!folderId.isNullOrBlank()) {
            meta.put("parents", JSONArray().put(folderId))
        }
        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use {
            it.write(meta.toString())
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            val err = conn.readError()
            conn.disconnect()
            error("Drive session failed ($code): $err")
        }
        val location = conn.getHeaderField("Location").orEmpty()
        conn.disconnect()
        if (location.isBlank()) error("Missing Drive upload URL")
        return location
    }

    private fun streamFileToSession(
        context: Context,
        uploadUrl: String,
        fileUri: Uri,
        mimeType: String,
        sizeBytes: Long,
        onProgress: (Int) -> Unit
    ): Pair<String, String> {
        val conn = (URL(uploadUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"
            doOutput = true
            connectTimeout = 30_000
            readTimeout = 120_000
            setRequestProperty("Content-Type", mimeType)
            if (sizeBytes > 0L) {
                setFixedLengthStreamingMode(sizeBytes)
            } else {
                setChunkedStreamingMode(CHUNK_BUFFER_BYTES)
            }
        }
        val input = context.contentResolver.openInputStream(fileUri)
            ?: error("Could not read selected file")
        var sent = 0L
        var lastPct = -1
        input.use { stream ->
            conn.outputStream.use { out ->
                val buf = ByteArray(CHUNK_BUFFER_BYTES)
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    out.write(buf, 0, read)
                    sent += read
                    if (sizeBytes > 0L) {
                        val pct = ((sent * 100L) / sizeBytes).toInt().coerceIn(0, 99)
                        if (pct != lastPct) {
                            lastPct = pct
                            onProgress(pct)
                        }
                    }
                }
                out.flush()
            }
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            val err = conn.readError()
            conn.disconnect()
            error("Drive upload failed ($code): $err")
        }
        val body = conn.readBody()
        conn.disconnect()
        val json = JSONObject(body)
        val fileId = json.getString("id")
        val link = json.optString("webViewLink", "")
        onProgress(100)
        return fileId to link
    }

    private fun makeReaderAnyone(accessToken: String, fileId: String) {
        val permUrl = URL("https://www.googleapis.com/drive/v3/files/$fileId/permissions")
        val conn = (permUrl.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }
        val body = JSONObject()
            .put("role", "reader")
            .put("type", "anyone")
        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use {
            it.write(body.toString())
        }
        val code = conn.responseCode
        conn.disconnect()
        if (code !in 200..299) {
            error("Could not share Drive file ($code)")
        }
    }

    private fun HttpURLConnection.readBody(): String {
        val stream = inputStream ?: return ""
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
    }

    private fun HttpURLConnection.readError(): String {
        val stream = errorStream ?: return ""
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText().take(240) }
    }
}
