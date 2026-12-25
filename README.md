# VM Communication (v1.1.0)

Clean, fast, ad-free global audio/video calling and real-time chat app (`com.vmapps.communication`).

## What's new in v1.1.0
- Added **CallHistoryScreen** and **AudioCallScreen** (mute, speaker, end call controls).
- Added **CallState** state machine (`IDLE`, `CALLING`, `RINGING`, `CONNECTING`, `CONNECTED`, `RECONNECTING`, `ENDED`) with 45s ring timeout.
- Added `/v1/livekit/token` route in Cloudflare Worker (`/server/src/index.ts`).
- Updated `firestore.rules` and `firestore.indexes.json` for `calls` collection.
- Added audio/call permissions in `AndroidManifest.xml` (`RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS`, `FOREGROUND_SERVICE`, `USE_FULL_SCREEN_INTENT`).

## Commands
```bash
ship-app vm-communication latest:vm-communication -m "v1.1.0: audio call UI, call history, call state machine and LiveKit token endpoint"
```
