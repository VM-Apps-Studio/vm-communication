package com.vmapps.communication.transfer

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class VoiceMessagePayload(
    val durationSec: Int,
    val base64Data: String
)

/**
 * Lightweight, zero-dependency Voice Note recorder & codec helper.
 * Uses AAC-LC mono 24 kbps (.m4a): ~180 KB/minute -> 2-min max fits safely under Firestore's 1 MB document limit.
 */
object VoiceNoteHelper {
    const val MAX_DURATION_SEC = 120
    const val MAX_RAW_BYTES = 550 * 1024 // ~550 KB raw -> ~733 KB Base64 (well under 1 MB Firestore limit)
    private const val MESSAGE_PREFIX = "[VM_VOICE_NOTE]"

    fun formatDuration(seconds: Int): String {
        val safe = seconds.coerceAtLeast(0)
        return String.format(Locale.US, "%d:%02d", safe / 60, safe % 60)
    }

    fun isVoiceMessage(text: String): Boolean = text.startsWith(MESSAGE_PREFIX)

    fun extractSummaryLabel(text: String): String? {
        val parsed = parseVoiceMessage(text) ?: return null
        return "🎤 ${formatDuration(parsed.durationSec)}"
    }

    fun encodeFileToMessage(file: File, durationSec: Int): Result<String> = runCatching {
        require(file.exists() && file.length() > 0L) { "Empty voice note" }
        require(file.length() <= MAX_RAW_BYTES) { "Voice note too large" }
        val bytes = file.readBytes()
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val safeDur = durationSec.coerceIn(1, MAX_DURATION_SEC)
        "$MESSAGE_PREFIX\ndur: $safeDur\ndata: $b64"
    }

    fun parseVoiceMessage(text: String): VoiceMessagePayload? {
        if (!text.startsWith(MESSAGE_PREFIX)) return null
        var dur = 0
        var data = ""
        for (line in text.lines().drop(1)) {
            when {
                line.startsWith("dur:") -> dur = line.removePrefix("dur:").trim().toIntOrNull() ?: 0
                line.startsWith("data:") -> data = line.removePrefix("data:").trim()
            }
        }
        if (data.isBlank()) return null
        return VoiceMessagePayload(durationSec = dur.coerceAtLeast(1), base64Data = data)
    }

    suspend fun decodeToCacheFile(context: Context, key: String, base64Data: String): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeKey = key.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "vn_${base64Data.hashCode()}" }
                val dir = File(context.cacheDir, "voice_notes").apply { mkdirs() }
                val outFile = File(dir, "$safeKey.m4a")
                if (!outFile.exists() || outFile.length() == 0L) {
                    val bytes = Base64.decode(base64Data, Base64.DEFAULT)
                    outFile.writeBytes(bytes)
                }
                outFile
            }
        }
}

class VoiceNoteRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    var isRecording: Boolean = false
        private set
    var isPaused: Boolean = false
        private set

    fun start(): Result<File> = runCatching {
        cancel()
        val dir = File(context.cacheDir, "voice_rec").apply { mkdirs() }
        val file = File(dir, "vn_${System.currentTimeMillis()}.m4a")
        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        mr.setAudioSource(MediaRecorder.AudioSource.MIC)
        mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        mr.setAudioChannels(1)
        mr.setAudioSamplingRate(16_000)
        mr.setAudioEncodingBitRate(24_000)
        mr.setMaxDuration(VoiceNoteHelper.MAX_DURATION_SEC * 1000)
        mr.setOutputFile(file.absolutePath)
        mr.prepare()
        mr.start()
        recorder = mr
        outputFile = file
        isRecording = true
        isPaused = false
        file
    }

    fun pause() {
        if (isRecording && !isPaused) {
            runCatching {
                recorder?.pause()
                isPaused = true
            }
        }
    }

    fun resume() {
        if (isRecording && isPaused) {
            runCatching {
                recorder?.resume()
                isPaused = false
            }
        }
    }

    fun stopAndKeepFile(): File? {
        val file = outputFile
        val mr = recorder
        recorder = null
        isRecording = false
        isPaused = false
        if (mr != null) {
            runCatching { mr.stop() }
            runCatching { mr.reset() }
            runCatching { mr.release() }
        }
        return file?.takeIf { it.exists() && it.length() > 0L }
    }

    fun cancel() {
        val file = stopAndKeepFile()
        outputFile = null
        runCatching { file?.delete() }
    }
}

class VoiceNotePlayer {
    private var player: MediaPlayer? = null
    var activeKey: String? = null
        private set

    fun play(
        key: String,
        file: File,
        onPreparedDuration: (Int) -> Unit = {},
        onComplete: () -> Unit = {},
        onError: () -> Unit = {}
    ) {
        stop()
        runCatching {
            val mp = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnPreparedListener {
                    val durSec = (it.duration / 1000).coerceAtLeast(1)
                    onPreparedDuration(durSec)
                    it.start()
                }
                setOnCompletionListener {
                    stop()
                    onComplete()
                }
                setOnErrorListener { _, _, _ ->
                    stop()
                    onError()
                    true
                }
                prepareAsync()
            }
            player = mp
            activeKey = key
        }.onFailure {
            stop()
            onError()
        }
    }

    fun currentPositionMs(): Int = runCatching { player?.currentPosition ?: 0 }.getOrDefault(0)
    fun durationMs(): Int = runCatching { player?.duration ?: 0 }.getOrDefault(0)
    fun isPlaying(): Boolean = runCatching { player?.isPlaying == true }.getOrDefault(false)

    fun stop() {
        val mp = player
        player = null
        activeKey = null
        if (mp != null) {
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.release() }
        }
    }
}
