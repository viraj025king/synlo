# Synlo R8 / ProGuard Rules

# Keep app classes used via AndroidManifest / reflection
-keep class com.synlo.app.** { *; }
-keepclassmembers class com.synlo.app.** { *; }

# WebRTC (io.getstream:stream-webrtc-android / org.webrtc)
-keep class org.webrtc.** { *; }
-keepclassmembers class org.webrtc.** { *; }
-dontwarn org.webrtc.**

# OkHttp / Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Room & SQLite
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keep @androidx.room.Dao interface *
-dontwarn androidx.room.paging.**

# Kotlinx Serialization / Gson / Retrofit (if present)
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keepclassmembers,allowshrinking,allowobfuscation class * {
    @kotlinx.serialization.Serializable <fields>;
}
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
-dontwarn retrofit2.**
-dontwarn com.google.gson.**
-dontwarn kotlinx.serialization.**

# Google Tink (crypto)
-keep class com.google.crypto.tink.** { *; }
-dontwarn com.google.crypto.tink.**
-dontwarn com.google.errorprone.annotations.**

# Firebase Messaging
-keep class com.google.firebase.** { *; }
-dontwarn com.google.firebase.**

# Media3 Transformer / Effect
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# Biometric & ZXing QR
-keep class androidx.biometric.** { *; }
-dontwarn androidx.biometric.**
-keep class com.google.zxing.** { *; }
-dontwarn com.google.zxing.**
