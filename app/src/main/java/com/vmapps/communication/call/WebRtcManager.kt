package com.vmapps.communication.call

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.vmapps.communication.util.AppLog
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpParameters
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule

data class TurnServerConfig(
    val urls: List<String> = emptyList(),
    val username: String = "",
    val credential: String = ""
)

/**
 * Crash-safe lazy WebRTC manager for 1-to-1 audio & video calls.
 * - Buffers remote ICE candidates until remote SDP is applied.
 * - Tracks userMicEnabled, userSpeakerOn, and isFrontCamera so routes survive focus/OEM resets.
 * - Uses verified setCommunicationDevice() return values with safe fallback to isSpeakerphoneOn.
 */
class WebRtcManager(
    private val context: Context,
    private var turnConfig: TurnServerConfig = TurnServerConfig()
) {
    var eglBase: EglBase? = null
        private set

    var initError: String? = null
        private set

    private val audioManager by lazy {
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }

    private var peerConnectionFactory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var videoCapturer: CameraVideoCapturer? = null
    private var audioSource: AudioSource? = null
    private var videoSource: VideoSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var localVideoTrack: VideoTrack? = null
    private var remoteVideoTrack: VideoTrack? = null
    private var localVideoSink: SurfaceViewRenderer? = null
    private var remoteVideoSink: SurfaceViewRenderer? = null

    private var remoteDescriptionSet = false
    private val pendingIceLock = Any()
    private val pendingRemoteIce = mutableListOf<IceCandidate>()

    private var initialized = false
    private var audioFocusRequest: AudioFocusRequest? = null
    private var lastReportedState: PeerConnection.IceConnectionState? = null
    private var released = false
    private var userMicEnabled = true
    private var userSpeakerOn = false
    private var isFrontCamera = true
    private val mainHandler = Handler(Looper.getMainLooper())

    fun ensureInitialized(): Boolean {
        if (released) return false
        if (initialized && peerConnectionFactory != null) return true
        return try {
            val egl = eglBase ?: EglBase.create().also { eglBase = it }

            val initOptions = PeerConnectionFactory.InitializationOptions
                .builder(context.applicationContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
            PeerConnectionFactory.initialize(initOptions)

            val voiceAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val audioDeviceModule = JavaAudioDeviceModule
                .builder(context.applicationContext)
                .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                .setAudioAttributes(voiceAttrs)
                .setUseHardwareAcousticEchoCanceler(true)
                .setUseHardwareNoiseSuppressor(true)
                .setUseStereoInput(false)
                .setUseStereoOutput(false)
                .setUseLowLatency(true)
                .createAudioDeviceModule()

            val encoderFactory = DefaultVideoEncoderFactory(egl.eglBaseContext, true, false)
            val decoderFactory = DefaultVideoDecoderFactory(egl.eglBaseContext)

            peerConnectionFactory = PeerConnectionFactory.builder()
                .setAudioDeviceModule(audioDeviceModule)
                .setVideoEncoderFactory(encoderFactory)
                .setVideoDecoderFactory(decoderFactory)
                .createPeerConnectionFactory()

            runCatching { audioDeviceModule.release() }
            initialized = true
            initError = null
            true
        } catch (t: Throwable) {
            initError = t.localizedMessage ?: t.javaClass.simpleName
            AppLog.e("WebRTC", "Init failed: $initError", t)
            initialized = false
            false
        }
    }

    fun updateTurnConfig(config: TurnServerConfig) {
        if (config.urls.isNotEmpty()) {
            turnConfig = config
        }
    }

    private fun buildIceServers(): List<PeerConnection.IceServer> {
        val servers = mutableListOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun2.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer()
        )
        if (turnConfig.urls.isNotEmpty() && turnConfig.username.isNotBlank()) {
            servers += PeerConnection.IceServer.builder(turnConfig.urls)
                .setUsername(turnConfig.username)
                .setPassword(turnConfig.credential)
                .createIceServer()
        }
        return servers
    }

    fun restartIce(onOfferCreated: (SessionDescription) -> Unit = {}) {
        val pc = peerConnection ?: return
        runCatching {
            pc.restartIce()
            val constraints = MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (localVideoTrack != null) "true" else "false"))
            }
            pc.createOffer(object : SimpleSdpObserver() {
                override fun onCreateSuccess(sdp: SessionDescription?) {
                    if (sdp == null) return
                    val tuned = SessionDescription(sdp.type, tuneOpusSdp(sdp.description))
                    runCatching {
                        pc.setLocalDescription(object : SimpleSdpObserver() {
                            override fun onSetSuccess() {
                                mainHandler.post { onOfferCreated(tuned) }
                            }
                        }, tuned)
                    }
                }
            }, constraints)
        }
    }

    fun startLocalMedia(isVideo: Boolean, localSink: SurfaceViewRenderer? = null) {
        if (!ensureInitialized()) return
        val factory = peerConnectionFactory ?: return
        val egl = eglBase ?: return

        userSpeakerOn = isVideo
        requestVoiceAudioFocus()
        runCatching {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            applyAudioRoute(userSpeakerOn)
        }

        if (localAudioTrack == null) {
            runCatching {
                val audioConstraints = MediaConstraints().apply {
                    // Near-field voice tuning: engage strong AEC + NS + Highpass, disable aggressive legacy AGC
                    // so distant 5-10m room voices and background hum are NOT amplified into the call.
                    mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation2", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("googDAEchoCancellation", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "false"))
                    mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl2", "false"))
                    mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression2", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("googHighpassFilter", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("googTypingNoiseDetection", "true"))
                }
                audioSource = factory.createAudioSource(audioConstraints)
                localAudioTrack = factory.createAudioTrack("vm_audio_track", audioSource).apply {
                    setEnabled(userMicEnabled)
                }
            }
        }

        if (isVideo && localVideoTrack == null) {
            runCatching {
                val capturer = createCameraCapturer() ?: return@runCatching
                videoCapturer = capturer
                surfaceTextureHelper = SurfaceTextureHelper.create("CaptureThread", egl.eglBaseContext)
                videoSource = factory.createVideoSource(capturer.isScreencast)
                capturer.initialize(surfaceTextureHelper, context.applicationContext, videoSource!!.capturerObserver)
                // Balanced 640x480@24fps prevents camera/MediaCodec thermal freeze across mixed Android chipsets
                val vgaStarted = runCatching { capturer.startCapture(640, 480, 24) }.isSuccess
                if (!vgaStarted) {
                    runCatching { capturer.startCapture(480, 360, 20) }
                }
                localVideoTrack = factory.createVideoTrack("vm_video_track", videoSource).apply {
                    setEnabled(true)
                }
            }
        }

        if (localSink != null) {
            attachLocalSink(localSink)
        } else {
            localVideoSink?.let { sink ->
                runCatching { localVideoTrack?.addSink(sink) }
            }
        }
    }

    private fun requestVoiceAudioFocus() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                    .setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener { focus ->
                        if (focus == AudioManager.AUDIOFOCUS_GAIN && !released) {
                            runCatching {
                                audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                                localAudioTrack?.setEnabled(userMicEnabled)
                                applyAudioRoute(userSpeakerOn)
                            }
                        }
                    }
                    .build()
                audioFocusRequest = req
                audioManager.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(null, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            }
        }
    }

    fun attachLocalSink(sink: SurfaceViewRenderer) {
        val old = localVideoSink
        if (old != null && old !== sink) {
            runCatching { localVideoTrack?.removeSink(old) }
        }
        localVideoSink = sink
        runCatching {
            sink.setMirror(isFrontCamera)
            localVideoTrack?.removeSink(sink)
            localVideoTrack?.addSink(sink)
        }
    }

    fun detachLocalSink(sink: SurfaceViewRenderer) {
        runCatching { localVideoTrack?.removeSink(sink) }
        if (localVideoSink === sink) localVideoSink = null
    }

    fun attachRemoteSink(sink: SurfaceViewRenderer) {
        val old = remoteVideoSink
        if (old != null && old !== sink) {
            runCatching { remoteVideoTrack?.removeSink(old) }
        }
        remoteVideoSink = sink
        runCatching {
            remoteVideoTrack?.removeSink(sink)
            remoteVideoTrack?.addSink(sink)
        }
    }

    fun detachRemoteSink(sink: SurfaceViewRenderer) {
        runCatching { remoteVideoTrack?.removeSink(sink) }
        if (remoteVideoSink === sink) remoteVideoSink = null
    }

    private fun createCameraCapturer(): CameraVideoCapturer? = runCatching {
        val enumerator = Camera2Enumerator(context.applicationContext)
        val frontName = enumerator.deviceNames.firstOrNull { enumerator.isFrontFacing(it) }
        val backName = enumerator.deviceNames.firstOrNull { enumerator.isBackFacing(it) }
        val chosen = frontName ?: backName ?: return null
        isFrontCamera = (chosen == frontName)
        enumerator.createCapturer(chosen, null)
    }.getOrNull()

    fun createPeerConnection(
        onIceCandidate: (IceCandidate) -> Unit,
        onConnectionStateChange: (PeerConnection.IceConnectionState) -> Unit,
        onRemoteVideoTrack: (VideoTrack) -> Unit = {}
    ) {
        if (!ensureInitialized()) return
        val factory = peerConnectionFactory ?: return
        if (peerConnection != null) return

        val rtcConfig = PeerConnection.RTCConfiguration(buildIceServers()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.ENABLED
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        runCatching {
            val pc = factory.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
                override fun onSignalingChange(state: PeerConnection.SignalingState?) = Unit

                override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                    if (state == null || state == lastReportedState) return
                    if (lastReportedState == PeerConnection.IceConnectionState.CONNECTED && state == PeerConnection.IceConnectionState.CHECKING) {
                        return
                    }
                    lastReportedState = state
                    if (state == PeerConnection.IceConnectionState.CONNECTED || state == PeerConnection.IceConnectionState.COMPLETED) {
                        mainHandler.post {
                            if (!released) {
                                runCatching {
                                    audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                                    applyAudioRoute(userSpeakerOn)
                                }
                            }
                            onConnectionStateChange(state)
                        }
                    } else {
                        mainHandler.post { onConnectionStateChange(state) }
                    }
                }

                override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                    val mapped = when (newState) {
                        PeerConnection.PeerConnectionState.CONNECTED -> PeerConnection.IceConnectionState.CONNECTED
                        PeerConnection.PeerConnectionState.DISCONNECTED -> PeerConnection.IceConnectionState.DISCONNECTED
                        PeerConnection.PeerConnectionState.CLOSED -> PeerConnection.IceConnectionState.CLOSED
                        else -> return
                    }
                    if (mapped == lastReportedState) return
                    lastReportedState = mapped
                    mainHandler.post { onConnectionStateChange(mapped) }
                }

                override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
                override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) = Unit

                override fun onIceCandidate(candidate: IceCandidate?) {
                    if (candidate != null) mainHandler.post { onIceCandidate(candidate) }
                }

                override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit

                override fun onAddStream(stream: MediaStream?) {
                    stream?.audioTracks?.forEach { runCatching { it.setEnabled(true) } }
                    val track = stream?.videoTracks?.firstOrNull() ?: return
                    remoteVideoTrack = track
                    runCatching { track.setEnabled(true) }
                    remoteVideoSink?.let { sink ->
                        runCatching {
                            track.removeSink(sink)
                            track.addSink(sink)
                        }
                    }
                    mainHandler.post { onRemoteVideoTrack(track) }
                }

                override fun onRemoveStream(stream: MediaStream?) = Unit
                override fun onDataChannel(channel: DataChannel?) = Unit
                override fun onRenegotiationNeeded() = Unit

                override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                    val track = receiver?.track()
                    if (track is AudioTrack) {
                        runCatching {
                            track.setEnabled(true)
                            track.setVolume(1.0)
                        }
                    } else if (track is VideoTrack) {
                        remoteVideoTrack = track
                        runCatching { track.setEnabled(true) }
                        remoteVideoSink?.let { runCatching { track.addSink(it) } }
                        mainHandler.post { onRemoteVideoTrack(track) }
                    }
                }
            })

            localAudioTrack?.let { track ->
                val sender = pc?.addTrack(track, listOf("vm_stream"))
                runCatching {
                    val params = sender?.parameters
                    if (params != null && params.encodings.isNotEmpty()) {
                        params.encodings[0].maxBitrateBps = 36_000
                        sender.parameters = params
                    }
                }
            }
            localVideoTrack?.let { track ->
                val sender = pc?.addTrack(track, listOf("vm_stream"))
                runCatching {
                    val params = sender?.parameters
                    if (params != null && params.encodings.isNotEmpty()) {
                        params.encodings[0].minBitrateBps = 120_000
                        params.encodings[0].maxBitrateBps = 1_100_000
                        params.encodings[0].maxFramerate = 24
                        params.degradationPreference = RtpParameters.DegradationPreference.MAINTAIN_FRAMERATE
                        sender.parameters = params
                    }
                }
            }
            peerConnection = pc
        }
    }

    fun createOffer(onSdpCreated: (SessionDescription) -> Unit) {
        val pc = peerConnection ?: return
        runCatching {
            val constraints = MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (localVideoTrack != null) "true" else "false"))
            }
            pc.createOffer(object : SimpleSdpObserver() {
                override fun onCreateSuccess(sdp: SessionDescription?) {
                    if (sdp == null) return
                    val tuned = SessionDescription(sdp.type, tuneOpusSdp(sdp.description))
                    runCatching {
                        pc.setLocalDescription(object : SimpleSdpObserver() {
                            override fun onSetSuccess() {
                                onSdpCreated(tuned)
                            }
                        }, tuned)
                    }
                }
            }, constraints)
        }
    }

    fun createAnswer(onSdpCreated: (SessionDescription) -> Unit) {
        val pc = peerConnection ?: return
        runCatching {
            val constraints = MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (localVideoTrack != null) "true" else "false"))
            }
            pc.createAnswer(object : SimpleSdpObserver() {
                override fun onCreateSuccess(sdp: SessionDescription?) {
                    if (sdp == null) return
                    val tuned = SessionDescription(sdp.type, tuneOpusSdp(sdp.description))
                    runCatching {
                        pc.setLocalDescription(object : SimpleSdpObserver() {
                            override fun onSetSuccess() {
                                onSdpCreated(tuned)
                            }
                        }, tuned)
                    }
                }
            }, constraints)
        }
    }

    fun setRemoteDescription(type: String, sdp: String, onSet: () -> Unit = {}) {
        val pc = peerConnection ?: return
        val sdpType = runCatching {
            SessionDescription.Type.fromCanonicalForm(type.lowercase())
        }.getOrNull() ?: return
        runCatching {
            pc.setRemoteDescription(object : SimpleSdpObserver() {
                override fun onSetSuccess() {
                    val toFlush = synchronized(pendingIceLock) {
                        remoteDescriptionSet = true
                        pendingRemoteIce.toList().also { pendingRemoteIce.clear() }
                    }
                    toFlush.forEach { candidate ->
                        runCatching { pc.addIceCandidate(candidate) }
                    }
                    onSet()
                }
            }, SessionDescription(sdpType, sdp))
        }
    }

    fun addRemoteIceCandidate(sdpMid: String, sdpMLineIndex: Int, sdp: String) {
        if (sdp.isBlank()) return
        val candidate = IceCandidate(sdpMid, sdpMLineIndex, sdp)
        val shouldBuffer = synchronized(pendingIceLock) {
            if (!remoteDescriptionSet) {
                pendingRemoteIce.add(candidate)
                true
            } else {
                false
            }
        }
        if (!shouldBuffer) {
            runCatching { peerConnection?.addIceCandidate(candidate) }
        }
    }

    fun setMicEnabled(enabled: Boolean) {
        userMicEnabled = enabled
        runCatching { localAudioTrack?.setEnabled(enabled) }
    }

    fun setVideoEnabled(enabled: Boolean) {
        runCatching { localVideoTrack?.setEnabled(enabled) }
    }

    fun switchCamera(onSwitched: (Boolean) -> Unit = {}) {
        val capturer = videoCapturer ?: return
        runCatching {
            capturer.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
                override fun onCameraSwitchDone(isFront: Boolean) {
                    isFrontCamera = isFront
                    mainHandler.post {
                        runCatching { localVideoSink?.setMirror(isFront) }
                        onSwitched(isFront)
                    }
                }

                override fun onCameraSwitchError(errorDescription: String?) {
                    AppLog.e("WebRTC", "Camera switch failed: $errorDescription")
                }
            })
        }
    }

    fun setSpeakerphoneOn(enabled: Boolean) {
        userSpeakerOn = enabled
        applyAudioRoute(enabled)
    }

    private fun applyAudioRoute(speakerOn: Boolean) {
        runCatching {
            if (audioManager.mode != AudioManager.MODE_IN_COMMUNICATION) {
                audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val targetType = if (speakerOn) {
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                } else {
                    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                }
                val device = audioManager.availableCommunicationDevices.firstOrNull { it.type == targetType }
                var routed = false
                if (device != null) {
                    routed = audioManager.setCommunicationDevice(device)
                }
                if (!routed) {
                    if (!speakerOn) {
                        runCatching { audioManager.clearCommunicationDevice() }
                    }
                    @Suppress("DEPRECATION")
                    audioManager.isSpeakerphoneOn = speakerOn
                }
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = speakerOn
            }
        }
    }

    private fun tuneOpusSdp(sdp: String): String {
        val lines = sdp.split("\r\n").toMutableList()
        var opusPayload: String? = null
        val rtpmapRegex = Regex("^a=rtpmap:(\\d+)\\s+opus/48000", RegexOption.IGNORE_CASE)
        for (line in lines) {
            val m = rtpmapRegex.find(line)
            if (m != null) {
                opusPayload = m.groupValues[1]
                break
            }
        }
        if (opusPayload == null) return sdp
        val fmtpPrefix = "a=fmtp:$opusPayload "
        val params = "useinbandfec=1;usedtx=1;stereo=0;sprop-stereo=0;maxaveragebitrate=32000;maxplaybackrate=16000"
        val idx = lines.indexOfFirst { it.startsWith(fmtpPrefix) }
        if (idx >= 0) {
            var existing = lines[idx]
            for (kv in params.split(";")) {
                val key = kv.substringBefore("=")
                if (!existing.contains("$key=")) {
                    existing += ";$kv"
                } else {
                    existing = existing.replace(Regex("$key=[^;\\s]+"), kv)
                }
            }
            lines[idx] = existing
        } else {
            val rtpIdx = lines.indexOfFirst { it.startsWith("a=rtpmap:$opusPayload ") }
            if (rtpIdx >= 0) {
                lines.add(rtpIdx + 1, "$fmtpPrefix$params")
            }
        }
        return lines.joinToString("\r\n")
    }

    fun release() {
        if (released) return
        released = true
        synchronized(pendingIceLock) {
            pendingRemoteIce.clear()
            remoteDescriptionSet = false
        }
        remoteVideoTrack = null
        localVideoSink = null
        remoteVideoSink = null
        runCatching { videoCapturer?.stopCapture() }
        runCatching { videoCapturer?.dispose() }
        videoCapturer = null
        runCatching { localVideoTrack?.dispose() }
        localVideoTrack = null
        runCatching { localAudioTrack?.dispose() }
        localAudioTrack = null
        runCatching { videoSource?.dispose() }
        videoSource = null
        runCatching { audioSource?.dispose() }
        audioSource = null
        runCatching { surfaceTextureHelper?.dispose() }
        surfaceTextureHelper = null
        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        peerConnection = null
        runCatching { peerConnectionFactory?.dispose() }
        peerConnectionFactory = null
        runCatching { eglBase?.release() }
        eglBase = null
        runCatching {
            audioManager.mode = AudioManager.MODE_NORMAL
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
                audioFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(null)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = false
            }
        }
    }

    private open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription?) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String?) { AppLog.e("WebRTC", "SDP create failed: $error") }
        override fun onSetFailure(error: String?) { AppLog.e("WebRTC", "SDP set failed: $error") }
    }
}
