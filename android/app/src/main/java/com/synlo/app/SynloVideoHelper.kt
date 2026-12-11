package com.synlo.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import kotlin.coroutines.resume

data class CompressedVideoPayload(
    val compressedFile: File,
    val thumbDataUrl: String,
    val durationMs: Long
)

object SynloVideoHelper {
    private const val MAX_OUTPUT_BYTES = 5_800_000L

    @OptIn(UnstableApi::class)
    suspend fun compressVideoForChat(
        context: Context,
        inputUri: Uri,
        onProgress: (Float) -> Unit = {}
    ): Result<CompressedVideoPayload> {
        val appCtx = context.applicationContext
        val rawMeta = withContext(Dispatchers.IO) { extractMetaAndThumb(appCtx, inputUri) }
        val outFile = File(appCtx.cacheDir, "synlo_tx_${System.currentTimeMillis()}.mp4")

        val transcodeErr = transcodeWithMedia3(appCtx, inputUri, outFile, onProgress)
        val finalFile = if (transcodeErr == null && outFile.exists() && outFile.length() > 1024L) {
            outFile
        } else {
            runCatching { outFile.delete() }
            val fallbackCopied = withContext(Dispatchers.IO) { copyRawIfSmallEnough(appCtx, inputUri, outFile) }
            if (fallbackCopied) outFile else {
                val msg = transcodeErr ?: "Could not compress selected video"
                return Result.failure(IllegalStateException(msg))
            }
        }

        if (finalFile.length() > MAX_OUTPUT_BYTES) {
            runCatching { finalFile.delete() }
            return Result.failure(IllegalStateException("Video is too long even after compression (max ~5.5 MB)."))
        }

        val finalMeta = if (rawMeta.second > 0L && rawMeta.first.isNotBlank()) {
            rawMeta
        } else {
            withContext(Dispatchers.IO) { extractMetaAndThumbFromFile(finalFile) }
        }

        onProgress(1f)
        return Result.success(
            CompressedVideoPayload(
                compressedFile = finalFile,
                thumbDataUrl = finalMeta.first,
                durationMs = finalMeta.second
            )
        )
    }

    @OptIn(UnstableApi::class)
    private suspend fun transcodeWithMedia3(
        appCtx: Context,
        inputUri: Uri,
        outFile: File,
        onProgress: (Float) -> Unit
    ): String? = suspendCancellableCoroutine { cont ->
        val mainHandler = Handler(Looper.getMainLooper())
        mainHandler.post {
            var finished = false
            var transformer: Transformer? = null
            var progressRunnable: Runnable? = null

            fun finishOnce(err: String?) {
                if (finished) return
                finished = true
                progressRunnable?.let { mainHandler.removeCallbacks(it) }
                if (cont.isActive) cont.resume(err)
            }

            try {
                val videoSettings = VideoEncoderSettings.Builder()
                    .setBitrate(850_000)
                    .build()
                val encoderFactory = DefaultEncoderFactory.Builder(appCtx)
                    .setRequestedVideoEncoderSettings(videoSettings)
                    .build()

                val presentation = Presentation.createForHeight(480)
                val editedItem = EditedMediaItem.Builder(MediaItem.fromUri(inputUri))
                    .setEffects(Effects(emptyList(), listOf(presentation)))
                    .build()

                val built = Transformer.Builder(appCtx)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setEncoderFactory(encoderFactory)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: androidx.media3.transformer.Composition, exportResult: ExportResult) {
                            finishOnce(null)
                        }

                        override fun onError(
                            composition: androidx.media3.transformer.Composition,
                            exportResult: ExportResult,
                            exportException: ExportException
                        ) {
                            finishOnce(exportException.localizedMessage ?: "Compression failed")
                        }
                    })
                    .build()

                transformer = built
                built.start(editedItem, outFile.absolutePath)

                val holder = ProgressHolder()
                val poll = object : Runnable {
                    override fun run() {
                        if (finished) return
                        runCatching {
                            val state = built.getProgress(holder)
                            if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                                onProgress((holder.progress / 100f).coerceIn(0.02f, 0.96f))
                            }
                        }
                        mainHandler.postDelayed(this, 180L)
                    }
                }
                progressRunnable = poll
                mainHandler.postDelayed(poll, 180L)

                cont.invokeOnCancellation {
                    mainHandler.post {
                        finished = true
                        progressRunnable?.let { mainHandler.removeCallbacks(it) }
                        runCatching { transformer?.cancel() }
                        runCatching { outFile.delete() }
                    }
                }
            } catch (t: Throwable) {
                finishOnce(t.localizedMessage ?: "Transcoder unavailable")
            }
        }
    }

    private fun copyRawIfSmallEnough(context: Context, uri: Uri, dest: File): Boolean {
        val rawSize = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        if (rawSize > MAX_OUTPUT_BYTES) return false
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { output ->
                    val copied = input.copyTo(output)
                    copied in 1024L..MAX_OUTPUT_BYTES
                }
            } ?: false
        }.getOrDefault(false)
    }

    private fun extractMetaAndThumb(context: Context, uri: Uri): Pair<String, Long> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            extractThumbAndDuration(retriever)
        } catch (_: Throwable) {
            "" to 0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun extractMetaAndThumbFromFile(file: File): Pair<String, Long> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            extractThumbAndDuration(retriever)
        } catch (_: Throwable) {
            "" to 0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun extractThumbAndDuration(retriever: MediaMetadataRetriever): Pair<String, Long> {
        val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            ?: retriever.frameAtTime
            ?: return "" to durationMs
        val maxDim = 360f
        val scale = minOf(maxDim / frame.width.coerceAtLeast(1), maxDim / frame.height.coerceAtLeast(1), 1f)
        val w = (frame.width * scale).toInt().coerceAtLeast(1)
        val h = (frame.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(frame, w, h, true)
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 64, baos)
        if (scaled != frame) scaled.recycle()
        frame.recycle()
        val dataUrl = "data:image/jpeg;base64," + Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        return dataUrl to durationMs
    }

    suspend fun ensureVideoCached(context: Context, videoUrl: String): File? = withContext(Dispatchers.IO) {
        if (videoUrl.isBlank()) return@withContext null
        val cacheDir = File(context.applicationContext.cacheDir, "synlo_media").apply { mkdirs() }
        val fileKey = videoUrl.substringAfterLast('/').replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .ifBlank { videoUrl.hashCode().toString() }
        val finalFile = File(cacheDir, if (fileKey.endsWith(".mp4")) fileKey else "$fileKey.mp4")
        if (finalFile.exists() && finalFile.length() > 1024L) {
            return@withContext finalFile
        }
        val tmpFile = File(cacheDir, "${finalFile.name}.tmp")
        val fullUrl = SynloApi.absoluteMediaUrl(videoUrl)
        val req = Request.Builder().url(fullUrl).get().build()
        return@withContext runCatching {
            SynloApi.mediaHttpClient().newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body ?: return@use null
                body.byteStream().use { input ->
                    tmpFile.outputStream().use { out ->
                        input.copyTo(out)
                    }
                }
                if (tmpFile.exists() && tmpFile.length() > 512L) {
                    if (finalFile.exists()) finalFile.delete()
                    tmpFile.renameTo(finalFile)
                    finalFile
                } else {
                    tmpFile.delete()
                    null
                }
            }
        }.getOrNull()
    }

    suspend fun saveVideoToGallery(context: Context, file: File): Boolean = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext false
        val name = "Synlo_${System.currentTimeMillis()}.mp4"
        return@withContext try {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Synlo")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(file).use { input -> input.copyTo(out) }
            } ?: return@withContext false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            true
        } catch (_: Throwable) {
            false
        }
    }
}
