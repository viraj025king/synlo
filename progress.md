# Synlo Progress Summary

## Already Built & Verified
- **v3.0.0 (`versionCode = 22`)**: Wave 1 + Wave 2 flagship upgrade across `backend/` and `android/`.
- **v3.0.1 (`versionCode = 23`)**: Fixed startup `FragmentActivity.validateRequestPermissionsRequestCode` crash and hardened Room/service startup.
- **v3.0.2 (`versionCode = 24`)**: Removed biometric auth and chat lock cleanly.
- **v3.0.3 (`versionCode = 25`) — Final Hardening, Play Protect Readiness, Notification Auto-Clear Cycle & UI Polish**:
  - **Backend Hardening (`backend/main.py`, `backend/database.py`)**:
    - Enforced Bearer token authentication on `GET /api/chats/{room_code}/messages` for `DM-` and `GRP-` rooms (prevented `viewer_id` spoofing) and on `POST /api/messages/{message_id}/delete` for non-anonymous messages (prevented `actor_id` spoofing).
    - Added room-access checks in `open_view_once_message` and `delete_message_for_user`.
    - Hardened `_fetch_link_preview_sync` against IPv6/DNS-rebinding/redirect SSRF using `socket.getaddrinfo` + `_SafeRedirectHandler`.
    - Hardened `ws_user_channel` and `ws_chat` against malformed JSON, payload oversize, invalid integer durations, and `reader_id` spoofing.
    - Added security headers middleware (`X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`), safe 500 error responses, strict `vid_*` media ID validation, FCM token clearing on logout, and cleanup of `group_members`/`stories`/`story_views` on account deletion.
  - **Android & Play Protect Hardening**:
    - Set `android:allowBackup="false"`, `android:usesCleartextTraffic="false"`, and added `res/xml/network_security_config.xml` enforcing HTTPS-only with system trust anchors.
    - Removed deprecated `SCREEN_BRIGHT_WAKE_LOCK` from `SynloFirebaseMessagingService.kt` and added logged-out early guards on push events.
    - Hardened `SynloApi.kt` (`fetchMessages` HTTP status & JSON safety, `uploadVideoFile` pre-read size guard, HTTPS normalization, `fetchLinkPreview` URL validation) and `MainActivity.kt` (GitHub release URL prefix guard on OTA update launch, deep-link handle length cap).
  - **Notification Bar Auto-Clear Cycle**:
    - Added `SynloNotificationService.clearAllAlertNotifications(context)` preserving only the foreground service (`FG_NOTIF_ID = 4041`) and active calls (`CALL_NOTIF_ID = 9091`).
    - Wired auto-clear on `SynloApplication.onStart`, `MainActivity.onResume`, `MainActivity.onWindowFocusChanged`, and `MainActivity.onNewIntent`, and suppressed redundant status-bar DM notifications while `isAppInForeground == true`, repeating cleanly for every new background notification cycle.
  - **UI Polishing**:
    - Auto-refreshing `Lockscreen` and `Battery` permission badges on `ON_RESUME` in Settings (`Anytime Calls & Alerts`).
    - Multi-line (`maxLines = 2`) status pill so messages aren't truncated.
    - Single-line ellipsis protection on `UID` and `Copy @handle` chips and an emerald update indicator dot on the Settings gear icon.
  - **Builds & Verification**:
    - `python -m py_compile backend\main.py backend\database.py`: Passed.
    - `.\gradlew.bat assembleDebug --no-daemon`: **BUILD SUCCESSFUL**.
    - `.\gradlew.bat assembleRelease --no-daemon` + `.\gradlew.bat --stop`: **BUILD SUCCESSFUL** (no Gradle daemons running).
    - Verified signed split APKs (`Synlo-v3.0.3-arm64-v8a-Release.apk` and `Synlo-v3.0.3-armeabi-v7a-Release.apk`) with `apksigner` and `aapt2`.
  - **Play Protect Appeal Dossier**: Created `PLAY_PROTECT_APPEAL.md` with exact certificate fingerprints, APK SHA-256 hashes, permission justifications, and copy-paste appeal text.

## Exact Next Tasks (Final Steps Before Leaving for 1 Week)
1. Push updated `backend/` (`main.py`, `database.py`) to GitHub / deploy to Render.
2. Create GitHub Release **`v3.0.3`** on `viraj025king/synlo` and upload `Synlo-v3.0.3-arm64-v8a-Release.apk` and `Synlo-v3.0.3-armeabi-v7a-Release.apk`.
3. Submit the Google Play Protect Appeal using the text and checksums in `PLAY_PROTECT_APPEAL.md`.
