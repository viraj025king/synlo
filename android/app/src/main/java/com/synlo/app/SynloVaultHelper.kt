package com.synlo.app

import android.graphics.Bitmap
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

object SynloVaultHelper {
    fun authenticateVault(
        activity: FragmentActivity,
        title: String = "Unlock Synlo Vault",
        subtitle: String = "Verify fingerprint, face, or device PIN",
        onSuccess: () -> Unit,
        onError: (String) -> Unit = {}
    ) {
        val manager = BiometricManager.from(activity)
        val authenticators = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        }
        val canAuth = manager.canAuthenticate(authenticators)
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val devOnly = manager.canAuthenticate(BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                if (devOnly != BiometricManager.BIOMETRIC_SUCCESS) {
                    onError("Set up a fingerprint, face unlock, or screen lock in phone settings to guard Locked Chats.")
                    return
                }
            } else {
                onError("Set up fingerprint or screen lock in phone settings to use Locked Chats.")
                return
            }
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON
                    ) {
                        onError(errString.toString())
                    }
                }
            }
        )

        val builder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(authenticators)
        } else {
            builder.setNegativeButtonText("Cancel")
        }
        prompt.authenticate(builder.build())
    }

    fun generateQrBitmap(
        content: String,
        sizePx: Int = 512,
        foregroundArgb: Int = 0xFF0F172A.toInt(),
        backgroundArgb: Int = 0xFFFFFFFF.toInt()
    ): Bitmap? {
        if (content.isBlank()) return null
        return runCatching {
            val hints = mapOf(
                EncodeHintType.MARGIN to 1
            )
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val pixels = IntArray(sizePx * sizePx)
            for (y in 0 until sizePx) {
                val offset = y * sizePx
                for (x in 0 until sizePx) {
                    pixels[offset + x] = if (matrix.get(x, y)) foregroundArgb else backgroundArgb
                }
            }
            Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
            }
        }.getOrNull()
    }
}
