# VM Communication (v1.0.1)

Clean, fast, ad-free global audio/video calling and real-time chat app (`com.vmapps.communication`).

## What's new in v1.0.1
- `.github/workflows/build-apk.yml` now falls back to a temporary placeholder `google-services.json` when the `GOOGLE_SERVICES_JSON` GitHub Secret is not set yet, so you can build and preview the UI APK right away.
- Added bilingual **Hindi / English live switch** in Settings (saved in DataStore).
- Added **ContactsScreen** and a **Preview App UI (No Login)** button on LoginScreen to test screens before attaching real Firebase.

## Commands
```bash
ship-app vm-communication latest:vm-communication -m "v1.0.1: temp firebase fallback, language switch, contacts screen and UI preview"
```
