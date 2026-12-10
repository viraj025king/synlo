package com.synlo.app

import android.content.Context
import android.util.Base64
import com.google.crypto.tink.HybridDecrypt
import com.google.crypto.tink.HybridEncrypt
import com.google.crypto.tink.InsecureSecretKeyAccess
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.TinkJsonProtoKeysetFormat
import com.google.crypto.tink.hybrid.HybridConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import org.json.JSONObject
import java.nio.charset.StandardCharsets

data class DecryptedPayload(
    val content: String,
    val imageData: String,
    val audioData: String = "",
    val audioDurationMs: Long = 0L,
    val audioWaveform: String = "",
    val replyToId: String = "",
    val replyToSender: String = "",
    val replyToPreview: String = ""
)

object SynloCrypto {

    private const val ENVELOPE_PREFIX = "synlo_e2ee:v1:"
    private const val PREF_FILE = "synlo_tink_prefs"

    @Volatile
    private var configRegistered = false

    private fun ensureConfig() {
        if (!configRegistered) {
            synchronized(this) {
                if (!configRegistered) {
                    HybridConfig.register()
                    configRegistered = true
                }
            }
        }
    }

    private fun getOrCreateKeysetHandle(context: Context, userId: String): KeysetHandle {
        ensureConfig()
        val safeId = userId.ifBlank { "default" }
        val keysetName = "synlo_hybrid_keyset_$safeId"
        val masterKeyUri = "android-keystore://synlo_master_key_$safeId"
        val template = runCatching {
            KeyTemplates.get("DHKEM_X25519_HKDF_SHA256_HKDF_SHA256_AES_128_GCM")
        }.getOrElse {
            KeyTemplates.get("ECIES_P256_HKDF_HMAC_SHA256_AES128_GCM")
        }
        return AndroidKeysetManager.Builder()
            .withSharedPref(context.applicationContext, keysetName, PREF_FILE)
            .withKeyTemplate(template)
            .withMasterKeyUri(masterKeyUri)
            .build()
            .keysetHandle
    }

    fun getOrCreatePublicKey(context: Context, userId: String): String {
        if (userId.isBlank()) return ""
        return runCatching {
            val handle = getOrCreateKeysetHandle(context, userId)
            val pubHandle = handle.publicKeysetHandle
            val json = TinkJsonProtoKeysetFormat.serializeKeyset(pubHandle, InsecureSecretKeyAccess.get())
            Base64.encodeToString(json.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)
        }.getOrDefault("")
    }

    private fun parsePublicKeyHandle(encodedPublicKey: String): KeysetHandle? {
        if (encodedPublicKey.isBlank()) return null
        return runCatching {
            val json = String(Base64.decode(encodedPublicKey, Base64.DEFAULT), StandardCharsets.UTF_8)
            TinkJsonProtoKeysetFormat.parseKeyset(json, InsecureSecretKeyAccess.get())
        }.getOrNull()
    }

    fun isEncryptedEnvelope(rawContent: String): Boolean =
        rawContent.startsWith(ENVELOPE_PREFIX)

    fun encryptForPeerAndSelf(
        context: Context,
        myUserId: String,
        peerPublicKeyEncoded: String,
        plaintext: String,
        imageData: String = "",
        audioData: String = "",
        audioDurationMs: Long = 0L,
        audioWaveform: String = "",
        replyToId: String = "",
        replyToSender: String = "",
        replyToPreview: String = ""
    ): String? {
        if (myUserId.isBlank() || peerPublicKeyEncoded.isBlank()) return null
        return runCatching {
            ensureConfig()
            val peerHandle = parsePublicKeyHandle(peerPublicKeyEncoded) ?: return null
            val myPubHandle = getOrCreateKeysetHandle(context, myUserId).publicKeysetHandle

            val innerObj = JSONObject()
                .put("t", plaintext)
                .put("i", imageData)
            if (audioData.isNotBlank()) {
                innerObj.put("a", audioData)
                innerObj.put("ad", audioDurationMs)
                innerObj.put("aw", audioWaveform)
            }
            if (replyToId.isNotBlank()) {
                innerObj.put("ri", replyToId)
                innerObj.put("rs", replyToSender)
                innerObj.put("rp", replyToPreview)
            }
            val innerJson = innerObj
                .toString()
                .toByteArray(StandardCharsets.UTF_8)

            val aad = "synlo_v1".toByteArray(StandardCharsets.UTF_8)
            val peerEnc = peerHandle.getPrimitive(HybridEncrypt::class.java)
            val myEnc = myPubHandle.getPrimitive(HybridEncrypt::class.java)

            val peerCipherB64 = Base64.encodeToString(peerEnc.encrypt(innerJson, aad), Base64.NO_WRAP)
            val selfCipherB64 = Base64.encodeToString(myEnc.encrypt(innerJson, aad), Base64.NO_WRAP)

            val envelope = JSONObject()
                .put("v", 1)
                .put("peer", peerCipherB64)
                .put("self", selfCipherB64)
                .toString()
            ENVELOPE_PREFIX + Base64.encodeToString(envelope.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)
        }.getOrNull()
    }

    fun decryptEnvelope(
        context: Context,
        myUserId: String,
        rawContent: String
    ): DecryptedPayload? {
        if (!isEncryptedEnvelope(rawContent) || myUserId.isBlank()) return null
        return runCatching {
            ensureConfig()
            val envB64 = rawContent.removePrefix(ENVELOPE_PREFIX)
            val envJson = JSONObject(String(Base64.decode(envB64, Base64.DEFAULT), StandardCharsets.UTF_8))
            val aad = "synlo_v1".toByteArray(StandardCharsets.UTF_8)
            val dec = getOrCreateKeysetHandle(context, myUserId).getPrimitive(HybridDecrypt::class.java)

            val candidates = listOf(envJson.optString("peer", ""), envJson.optString("self", ""))
                .filter { it.isNotBlank() }

            for (cB64 in candidates) {
                val plainBytes = runCatching {
                    dec.decrypt(Base64.decode(cB64, Base64.DEFAULT), aad)
                }.getOrNull()
                if (plainBytes != null) {
                    val inner = JSONObject(String(plainBytes, StandardCharsets.UTF_8))
                    return DecryptedPayload(
                        content = inner.optString("t", ""),
                        imageData = inner.optString("i", ""),
                        audioData = inner.optString("a", ""),
                        audioDurationMs = inner.optLong("ad", 0L),
                        audioWaveform = inner.optString("aw", ""),
                        replyToId = inner.optString("ri", ""),
                        replyToSender = inner.optString("rs", ""),
                        replyToPreview = inner.optString("rp", "")
                    )
                }
            }
            null
        }.getOrNull()
    }
}
