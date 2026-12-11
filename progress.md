# Synlo Progress Summary

## Already Built & Verified
- **v3.0.0 (`versionCode = 22`)**: Wave 1 + Wave 2 flagship upgrade across `backend/` (groups, stories/moods, chat prefs, view-once, edit, pin banner, link preview) and `android/` (Room DB v4, Compose UI, Biometric Vault, QR cards, Media3 video compression, `SynloSfx`, rich notifications).
- **v3.0.1 (`versionCode = 23`) — Startup Crash Fix**:
  - **Root cause fixed**: `androidx.biometric:biometric:1.1.0` transitively pulled in legacy `androidx.fragment:fragment:1.2.5`, whose `FragmentActivity.validateRequestPermissionsRequestCode(int)` threw `IllegalArgumentException: Can only use lower 16 bits for requestCode` when `activity-compose:1.9.3` launched `permissionLauncher` on app startup.
  - **Fixes applied**:
    - Pinned `androidx.fragment:fragment-ktx:1.8.5` in `android/app/build.gradle.kts` and bumped `versionCode = 23`, `versionName = "3.0.1"`.
    - Filtered startup `permissionLauncher` in `MainActivity.kt` to only ungranted runtime permissions and guarded `notifPermLauncher`, `syncDashboardToRoom`, `uploadPublicKey`, and `openChatRoom` Room operations with `runCatching`.
    - Removed the duplicate "Premium Sound Effects" card in Settings (`MainActivity.kt`) and deduplicated `LazyColumn`/`LazyRow` list keys (`MainActivity.kt`, `SynloWaveFeatures.kt`).
    - Guarded `startForegroundService` / `startService` calls in `SynloNotificationService.kt` with `runCatching`.
  - **Builds & Verification**:
    - `.\gradlew.bat assembleDebug --no-daemon`: **BUILD SUCCESSFUL**
    - `.\gradlew.bat assembleRelease --no-daemon` + `.\gradlew.bat --stop`: **BUILD SUCCESSFUL** (no Gradle daemons running)
    - Packaged and verified `G:\Synlo\Synlo-v3.0.1-arm64-v8a-Release.apk` and `G:\Synlo\Synlo-v3.0.1-armeabi-v7a-Release.apk`.

## Exact Next Task
1. Commit and push the `v3.0.1` source fixes to `origin/main`.
2. Create a GitHub Release tagged **`v3.0.1`** on `viraj025king/synlo` and upload both `Synlo-v3.0.1-arm64-v8a-Release.apk` and `Synlo-v3.0.1-armeabi-v7a-Release.apk` as release assets so devices can update from `v3.0.0` / earlier versions.
