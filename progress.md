# Synlo Progress Summary

## Already Built & Verified
- **v3.0.0 (`versionCode = 22`)**: Wave 1 + Wave 2 flagship upgrade across `backend/` and `android/`.
- **v3.0.1 (`versionCode = 23`)**: Fixed startup `FragmentActivity.validateRequestPermissionsRequestCode` crash and hardened Room/service startup.
- **v3.0.2 (`versionCode = 24`) — Biometric & Chat Lock Removal**:
  - Removed `SynloVaultHelper.kt` (moved `generateQrBitmap` into `SynloWaveFeatures.kt`), `androidx.biometric:biometric:1.1.0`, `androidx.fragment:fragment-ktx:1.8.5`, `FingerprintIcon`, `USE_BIOMETRIC`/`USE_FINGERPRINT` permissions, and `Biometric` ProGuard rules.
  - Reverted `MainActivity` back to `ComponentActivity()`.
  - Removed `isLocked` / `is_locked` and Privacy Vault UI/logic across `MainActivity.kt`, `SynloWaveFeatures.kt`, `SynloApi.kt`, `SynloRepository.kt`, `SynloNotificationService.kt`, `SynloDatabase.kt` (upgraded to `version = 5` with `MIGRATION_4_5`), `backend/main.py`, and `backend/database.py`.
  - **Builds & Verification**:
    - `python -m py_compile` on `backend/main.py` & `backend/database.py`: Passed.
    - `.\gradlew.bat assembleDebug --no-daemon`: **BUILD SUCCESSFUL**.
    - `.\gradlew.bat assembleRelease --no-daemon` + `.\gradlew.bat --stop`: **BUILD SUCCESSFUL** (no Gradle daemons running).
    - Verified signed split APKs (`Synlo-v3.0.2-arm64-v8a-Release.apk`, `Synlo-v3.0.2-armeabi-v7a-Release.apk`) with `apksigner` and `aapt2`.

## Exact Next Task
1. Create a GitHub Release tagged **`v3.0.2`** on `viraj025king/synlo` and upload `Synlo-v3.0.2-arm64-v8a-Release.apk` and `Synlo-v3.0.2-armeabi-v7a-Release.apk` so devices install the clean biometric-free build.
