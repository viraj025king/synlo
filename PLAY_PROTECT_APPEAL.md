# Google Play Protect Appeal & Verification Dossier — Synlo (`com.synlo.app`)

Use the details below when submitting the **Google Play Protect App Appeal Form** (<https://support.google.com/googleplay/android-developer/contact/protectappeals>) or developer review response.

---

## 1. App & Build Identification

- **App Name:** Synlo
- **Package Name (`applicationId`):** `com.synlo.app`
- **Version:** `3.0.3` (`versionCode = 25`)
- **Min SDK / Target SDK:** Android 7.0 (`minSdk = 24`) / Android 15 (`targetSdk = 35`)
- **Developer / Signer Name:** Viraj Shahi (`CN=Viraj Shahi, OU=Synlo, O=Synlo, L=Sri Vijaya Puram, ST=Andaman and Nicobar Islands, C=IN`)
- **Signing Certificate SHA-256:** `240cffe8e5dadf63f27b6c5f90aa98f53fbcd65645064e7989302372569bde7d`
- **Signing Certificate SHA-1:** `0eb55ddca6b87a6fe9710b3155d12885c3e698e1`
- **Official Distribution URL:** `https://github.com/viraj025king/synlo/releases`

### Release APK File Checksums (v3.0.3)
- **`Synlo-v3.0.3-arm64-v8a-Release.apk`**
  - Size: `16,030,190` bytes
  - SHA-256: `443E7B7E8A3DE5ED2E56265AAA29283603CCD0C380A3AB01F93293E12050A1E8`
- **`Synlo-v3.0.3-armeabi-v7a-Release.apk`**
  - Size: `11,063,170` bytes
  - SHA-256: `9D3D9F1DEC51778A96B1E61C370E712C497DF6FC202DD593C7464DC40C5BFFAA`

---

## 2. Copy-Paste Appeal Statement (For Google Play Protect Form)

> **Subject:** False Positive Play Protect Appeal for Synlo (`com.synlo.app` v3.0.3)
>
> **App Overview:**
> Synlo (`com.synlo.app`) is a private, user-consented messaging, group chat, and WebRTC voice/video calling application built with Jetpack Compose, Google Tink end-to-end encryption, Firebase Cloud Messaging, and WebRTC.
>
> **Distribution & Updates:**
> Synlo is distributed transparently via our official GitHub Releases repository (`https://github.com/viraj025king/synlo/releases`). The app does **not** request `REQUEST_INSTALL_PACKAGES`, does **not** silently download or install APKs, and does **not** load dynamic code (`DexClassLoader` / remote executable payloads). When a newer release is available, the user is explicitly shown release notes and directed to the official GitHub Release URL in their system browser.
>
> **Why Every Manifest Permission Is Used (All User-Facing & Necessary):**
> - `INTERNET` / `ACCESS_NETWORK_STATE`: Encrypted HTTPS REST and WSS WebSocket messaging/calling with `synlo.onrender.com`, plus FCM push delivery. Cleartext HTTP traffic is explicitly disabled (`android:usesCleartextTraffic="false"` and `network_security_config.xml`).
> - `CAMERA` / `RECORD_AUDIO` / `MODIFY_AUDIO_SETTINGS`: Requested strictly at runtime via `ActivityResultContracts` only when the user initiates/answers a WebRTC call or records a voice note.
> - `POST_NOTIFICATIONS` / `VIBRATE`: Requested at runtime on Android 13+ to display incoming message alerts and call notifications.
> - `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_DATA_SYNC`: Runs only while the app is actively connected or handling a live call, and automatically disconnects when backgrounded if Firebase push wake is active (unless the user explicitly toggles background reliability in Settings).
> - `USE_FULL_SCREEN_INTENT` / `WAKE_LOCK`: Used exclusively for incoming real-time voice/video call ringing on the lock screen (with deprecated screen wake locks removed; using standard `showWhenLocked`, `turnScreenOn`, and short `PARTIAL_WAKE_LOCK`).
>
> **Security & Privacy Protections:**
> - End-to-end hybrid encryption via Google Tink (`DHKEM_X25519` / `ECIES_P256`) backed by Android Keystore (`synlo_tink_prefs`), with `android:allowBackup="false"` so keys and session tokens cannot be extracted via ADB or unencrypted backups.
> - All non-launcher services and receivers (`SynloNotificationService`, `SynloFirebaseMessagingService`, `SynloDirectReplyReceiver`) are explicitly `android:exported="false"`.
> - Users can permanently delete their account and associated server data directly inside Settings (`DELETE /api/auth/account`).
> - Code is minified and shrunk cleanly with R8 (`isMinifyEnabled = true`, `isShrinkResources = true`) with no obfuscated droppers, spyware, adware, accessibility abuse, SMS/call-log scraping, or background data harvesting.
>
> Please review and clear the Play Protect warning for `com.synlo.app` (v3.0.3, `versionCode 25`, certificate SHA-256 `240cffe8e5dadf63f27b6c5f90aa98f53fbcd65645064e7989302372569bde7d`). Thank you.

---

## 3. Pre-Submission Checklist for You

1. **Tag & Publish `v3.0.3` on GitHub (`viraj025king/synlo`)** and upload:
   - `Synlo-v3.0.3-arm64-v8a-Release.apk`
   - `Synlo-v3.0.3-armeabi-v7a-Release.apk`
2. **Deploy `backend/`** (`backend/main.py`, `backend/database.py`) to Render so all API & WebSocket hardening is live.
3. **Ensure the download link you submit in the Play Protect appeal** matches the public `v3.0.3` GitHub Release URL (`https://github.com/viraj025king/synlo/releases/tag/v3.0.3`) and upload/link the exact APK matching the SHA-256 above.
4. **Never change signing keystores** — keep using the same release keystore (`SHA-256: 240cffe8e5dadf63f27b6c5f90aa98f53fbcd65645064e7989302372569bde7d`) for all future updates so Play Protect reputation builds on the same certificate.
