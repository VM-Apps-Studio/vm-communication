# VM Communication (v1.0.2)

Clean, fast, ad-free global audio/video calling and real-time chat app (`com.vmapps.communication`).

## What's new in v1.0.2
- **QR Code & Invite Link** in `ContactsScreen` (`QrCodeGenerator` using ZXing).
- **Advanced Chat Actions**: Reply, Emoji Reactions, Delete for me, Delete for everyone, Edit metadata.
- **Realtime Presence & Typing** (`PresenceManager` using Firebase RTDB `onDisconnect`).
- **Privacy Settings**: Hide last seen & read receipts in `SettingsScreen`.
- Fixed XML escaping in `values/strings.xml` permanently.

## Commands
```bash
ship-app vm-communication latest:vm-communication -m "v1.0.2: QR invite, chat actions, presence and privacy"
```
