package com.synlo.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

enum class SynloSfxType(val fileName: String, val isCallTone: Boolean = false) {
    MSG_SENT("sfx_msg_sent_v1.wav", false),
    MSG_RECEIVED_IN_CHAT("sfx_msg_recv_v1.wav", false),
    NEW_UNREAD_ALERT("sfx_unread_chime_v1.wav", false),
    VOICE_SEND("sfx_voice_send_v1.wav", false),
    VOICE_CANCEL("sfx_voice_cancel_v1.wav", false),
    REACTION_POP("sfx_react_pop_v1.wav", false),
    CALL_RINGBACK("sfx_call_ringback_v1.wav", true),
    CALL_CONNECTED("sfx_call_connect_v1.wav", true),
    CALL_ENDED("sfx_call_ended_v1.wav", true),
    VIDEO_UPGRADE_PING("sfx_video_req_v1.wav", true)
}

object SynloSfx {
    private const val SAMPLE_RATE = 44100
    private const val PREF_KEY = "sfx_enabled"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var initialized = false
    @Volatile
    private var initializing = false

    private var uiPool: SoundPool? = null
    private var callPool: SoundPool? = null
    private val soundIds = ConcurrentHashMap<SynloSfxType, Int>()
    private val loadedIds = ConcurrentHashMap<Int, Boolean>()
    private val lastPlayTimes = ConcurrentHashMap<SynloSfxType, Long>()

    fun isEnabled(context: Context): Boolean {
        return context.getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE)
            .getBoolean(PREF_KEY, true)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean(PREF_KEY, enabled)
            .apply()
    }

    fun init(context: Context) {
        if (initialized || initializing) return
        synchronized(this) {
            if (initialized || initializing) return
            initializing = true
        }
        val appCtx = context.applicationContext
        scope.launch {
            try {
                val uPool = SoundPool.Builder()
                    .setMaxStreams(4)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .build()

                val cPool = SoundPool.Builder()
                    .setMaxStreams(3)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .build()

                val onLoad = SoundPool.OnLoadCompleteListener { _, sampleId, status ->
                    if (status == 0) loadedIds[sampleId] = true
                }
                uPool.setOnLoadCompleteListener(onLoad)
                cPool.setOnLoadCompleteListener(onLoad)

                uiPool = uPool
                callPool = cPool

                val dir = File(appCtx.cacheDir, "synlo_sfx_v2").apply { mkdirs() }
                SynloSfxType.entries.forEach { sfx ->
                    val wav = File(dir, sfx.fileName)
                    if (!wav.exists() || wav.length() < 512L) {
                        writeWavFile(wav, synthesizeSamples(sfx))
                    }
                    val targetPool = if (sfx.isCallTone) cPool else uPool
                    val sid = targetPool.load(wav.absolutePath, 1)
                    if (sid > 0) soundIds[sfx] = sid
                }
                initialized = true
            } catch (_: Throwable) {
            } finally {
                initializing = false
            }
        }
    }

    fun play(context: Context, sfx: SynloSfxType, volume: Float = 0.85f) {
        val appCtx = context.applicationContext
        if (!isEnabled(appCtx)) return
        if (!initialized) {
            init(appCtx)
            return
        }
        val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val ringer = am?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        if (!sfx.isCallTone && ringer != AudioManager.RINGER_MODE_NORMAL) {
            return
        }
        if (sfx.isCallTone && ringer == AudioManager.RINGER_MODE_SILENT) {
            return
        }

        val now = System.currentTimeMillis()
        val minCooldownMs = if (sfx == SynloSfxType.CALL_RINGBACK) 900L else 65L
        val prev = lastPlayTimes[sfx] ?: 0L
        if ((now - prev) < minCooldownMs) return
        lastPlayTimes[sfx] = now

        val sid = soundIds[sfx] ?: return
        if (loadedIds[sid] != true) return
        val pool = if (sfx.isCallTone) callPool else uiPool ?: return
        val vol = volume.coerceIn(0.05f, 1.0f)
        mainHandler.post {
            runCatching { pool?.play(sid, vol, vol, 1, 0, 1.0f) }
        }
    }

    private fun synthesizeSamples(sfx: SynloSfxType): ShortArray {
        return when (sfx) {
            SynloSfxType.MSG_SENT -> renderSweep(
                durSec = 0.078,
                fStart = 520.0,
                fEnd = 1020.0,
                gain = 0.34,
                decayRate = 34.0,
                secondHarmonic = 0.22
            )

            SynloSfxType.MSG_RECEIVED_IN_CHAT -> renderTwoNote(
                t1Dur = 0.055, f1 = 783.99, h1 = 0.25, d1 = 28.0,
                gap = 0.015,
                t2Dur = 0.085, f2 = 1046.50, h2 = 0.22, d2 = 20.0,
                gain = 0.38
            )

            SynloSfxType.NEW_UNREAD_ALERT -> renderTwoNote(
                t1Dur = 0.115, f1 = 1046.50, h1 = 0.28, d1 = 18.0,
                gap = 0.005,
                t2Dur = 0.180, f2 = 1318.51, h2 = 0.26, d2 = 13.5,
                gain = 0.50
            )

            SynloSfxType.VOICE_SEND -> renderTwoNote(
                t1Dur = 0.052, f1 = 587.33, h1 = 0.20, d1 = 26.0,
                gap = 0.010,
                t2Dur = 0.085, f2 = 880.00, h2 = 0.24, d2 = 20.0,
                gain = 0.40
            )

            SynloSfxType.VOICE_CANCEL -> renderSweep(
                durSec = 0.105,
                fStart = 460.0,
                fEnd = 220.0,
                gain = 0.34,
                decayRate = 24.0,
                secondHarmonic = 0.14
            )

            SynloSfxType.REACTION_POP -> renderSweep(
                durSec = 0.048,
                fStart = 360.0,
                fEnd = 960.0,
                gain = 0.40,
                decayRate = 48.0,
                secondHarmonic = 0.18
            )

            SynloSfxType.CALL_RINGBACK -> renderRingback(durSec = 0.68, gain = 0.30)

            SynloSfxType.CALL_CONNECTED -> renderTwoNote(
                t1Dur = 0.075, f1 = 523.25, h1 = 0.24, d1 = 22.0,
                gap = 0.012,
                t2Dur = 0.115, f2 = 783.99, h2 = 0.24, d2 = 16.0,
                gain = 0.42
            )

            SynloSfxType.CALL_ENDED -> renderThreeNote(
                f1 = 587.33, f2 = 493.88, f3 = 392.00,
                noteDur = 0.095, gap = 0.018, gain = 0.48
            )

            SynloSfxType.VIDEO_UPGRADE_PING -> renderTwoNote(
                t1Dur = 0.085, f1 = 783.99, h1 = 0.28, d1 = 20.0,
                gap = 0.012,
                t2Dur = 0.130, f2 = 1174.66, h2 = 0.26, d2 = 14.0,
                gain = 0.44
            )
        }
    }

    private fun renderSweep(
        durSec: Double,
        fStart: Double,
        fEnd: Double,
        gain: Double,
        decayRate: Double,
        secondHarmonic: Double
    ): ShortArray {
        val n = (SAMPLE_RATE * durSec).toInt().coerceAtLeast(1)
        val out = ShortArray(n)
        var phase = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / SAMPLE_RATE
            val progress = (t / durSec).coerceIn(0.0, 1.0)
            val freq = fStart + (fEnd - fStart) * progress
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val env = min(1.0, t / 0.004) * min(1.0, (durSec - t) / 0.010) * exp(-t * decayRate)
            val sig = (1.0 - secondHarmonic) * sin(phase) + secondHarmonic * sin(phase * 2.0)
            out[i] = (32767.0 * gain * env * sig).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun renderTwoNote(
        t1Dur: Double, f1: Double, h1: Double, d1: Double,
        gap: Double,
        t2Dur: Double, f2: Double, h2: Double, d2: Double,
        gain: Double
    ): ShortArray {
        val totalDur = t1Dur + gap + t2Dur
        val n = (SAMPLE_RATE * totalDur).toInt().coerceAtLeast(1)
        val out = ShortArray(n)
        for (i in 0 until n) {
            val t = i.toDouble() / SAMPLE_RATE
            val sample = when {
                t < t1Dur -> {
                    val env = min(1.0, t / 0.005) * min(1.0, (t1Dur - t) / 0.008) * exp(-t * d1)
                    val s = (1.0 - h1) * sin(2.0 * PI * f1 * t) + h1 * sin(2.0 * PI * f1 * 2.0 * t)
                    env * s
                }
                t >= t1Dur + gap -> {
                    val lt = t - (t1Dur + gap)
                    val rem = totalDur - t
                    val env = min(1.0, lt / 0.005) * min(1.0, rem / 0.015) * exp(-lt * d2)
                    val s = (1.0 - h2) * sin(2.0 * PI * f2 * lt) + h2 * sin(2.0 * PI * f2 * 1.5 * lt)
                    env * s
                }
                else -> 0.0
            }
            out[i] = (32767.0 * gain * sample).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun renderThreeNote(
        f1: Double, f2: Double, f3: Double,
        noteDur: Double, gap: Double, gain: Double
    ): ShortArray {
        val step = noteDur + gap
        val totalDur = step * 2.0 + noteDur + 0.03
        val n = (SAMPLE_RATE * totalDur).toInt().coerceAtLeast(1)
        val out = ShortArray(n)
        val freqs = doubleArrayOf(f1, f2, f3)
        for (i in 0 until n) {
            val t = i.toDouble() / SAMPLE_RATE
            val idx = (t / step).toInt().coerceIn(0, 2)
            val lt = t - idx * step
            val dur = if (idx == 2) noteDur + 0.03 else noteDur
            if (lt < dur) {
                val env = min(1.0, lt / 0.005) * min(1.0, (dur - lt) / 0.012) * exp(-lt * 16.0)
                val f = freqs[idx]
                val sig = 0.78 * sin(2.0 * PI * f * lt) + 0.22 * sin(2.0 * PI * f * 2.0 * lt)
                out[i] = (32767.0 * gain * env * sig).toInt().coerceIn(-32767, 32767).toShort()
            }
        }
        return out
    }

    private fun renderRingback(durSec: Double, gain: Double): ShortArray {
        val n = (SAMPLE_RATE * durSec).toInt().coerceAtLeast(1)
        val out = ShortArray(n)
        for (i in 0 until n) {
            val t = i.toDouble() / SAMPLE_RATE
            val fadeIn = min(1.0, t / 0.035)
            val fadeOut = min(1.0, (durSec - t) / 0.045)
            val env = fadeIn * fadeOut
            val s = 0.55 * sin(2.0 * PI * 440.0 * t) + 0.45 * sin(2.0 * PI * 480.0 * t)
            out[i] = (32767.0 * gain * env * s).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun writeWavFile(file: File, samples: ShortArray) {
        val dataBytes = samples.size * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataBytes)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1.toShort()) // PCM
            putShort(1.toShort()) // Mono
            putInt(SAMPLE_RATE)
            putInt(SAMPLE_RATE * 2)
            putShort(2.toShort())
            putShort(16.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataBytes)
        }.array()

        val pcmBuf = ByteBuffer.allocate(dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { pcmBuf.putShort(it) }

        FileOutputStream(file).use { out ->
            out.write(header)
            out.write(pcmBuf.array())
        }
    }
}
