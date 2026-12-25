package com.vmapps.communication.call

enum class CallState {
    IDLE,
    CALLING,
    RINGING,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    ENDED
}

object CallConfig {
    const val RING_TIMEOUT_MS = 45_000L
}
