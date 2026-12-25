# VM Communication (v1.1.2)

Clean, fast, ad-free global audio/video calling and real-time chat app (`com.vmapps.communication`).

## What's new in v1.1.2
- Wired `VM_KEYSTORE_BASE64`, `VM_KEYSTORE_PASSWORD`, `VM_KEY_ALIAS`, and `VM_KEY_PASSWORD` into both `build-apk.yml` and `publish-release.yml`.
- Added release `signingConfigs` in `app/build.gradle.kts` so signed release APKs are built and uploaded as `vm-communication-release`.
- Bumped `versionCode` to `6` and `versionName` to `1.1.2`.

## Commands
```bash
ship-app vm-communication latest:vm-communication -m "v1.1.2: wire VM_KEYSTORE secrets and release signing"
```
