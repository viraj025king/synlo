package com.synlo.app

import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.PlaybackParams
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import java.io.File
import androidx.core.view.WindowCompat
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.zIndex

import androidx.compose.foundation.combinedClickable

import androidx.compose.foundation.ExperimentalFoundationApi

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.util.LruCache
import androidx.paging.compose.collectAsLazyPagingItems
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.gestures.detectTapGestures
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.WebSocket
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import android.app.NotificationManager
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager

private data class NotificationNavTarget(
    val openRoomCode: String = "",
    val openRoomTitle: String = "",
    val openIncomingCall: Boolean = false,
    val acceptIncomingCall: Boolean = false,
    val addFriendHandle: String = "",
    val seq: Long = 0L
)

class MainActivity : androidx.fragment.app.FragmentActivity() {
    private var navTrigger by mutableStateOf<NotificationNavTarget?>(null)

    private fun parseNotificationIntent(intent: Intent?) {
        if (intent == null) return
        val roomCode = intent.getStringExtra("open_room_code").orEmpty().trim()
        val roomTitle = intent.getStringExtra("open_room_title").orEmpty().trim()
        val incomingCall = intent.getBooleanExtra("open_incoming_call", false)
        val acceptCall = intent.getBooleanExtra("accept_incoming_call", false)
        val dataUri = intent.data
        val qrHandle = if (dataUri != null && dataUri.scheme == "synlo" && dataUri.host == "add") {
            dataUri.getQueryParameter("u").orEmpty().ifBlank {
                dataUri.getQueryParameter("uid").orEmpty()
            }.trim()
        } else ""
        if (roomCode.isNotBlank() || incomingCall || acceptCall || qrHandle.isNotBlank()) {
            navTrigger = NotificationNavTarget(
                openRoomCode = roomCode,
                openRoomTitle = roomTitle,
                openIncomingCall = incomingCall || acceptCall,
                acceptIncomingCall = acceptCall,
                addFriendHandle = qrHandle,
                seq = System.nanoTime()
            )
            intent.removeExtra("open_room_code")
            intent.removeExtra("open_room_title")
            intent.removeExtra("open_incoming_call")
            intent.removeExtra("accept_incoming_call")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        parseNotificationIntent(intent)
        setContent {
            SynloMobileApp(
                notificationNav = navTrigger,
                onConsumeNotificationNav = { navTrigger = null }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        parseNotificationIntent(intent)
    }
}

private val BgVoid: Color @Composable get() = SynloTheme.colors.bgVoid
private val BgGlass: Color @Composable get() = SynloTheme.colors.bgGlass
private val BgCard: Color @Composable get() = SynloTheme.colors.bgCard
private val BgElevated: Color @Composable get() = SynloTheme.colors.bgElevated
private val BorderGlass: Color @Composable get() = SynloTheme.colors.borderGlass
private val BorderGlow: Color @Composable get() = SynloTheme.colors.borderGlow
private val IndigoCore: Color @Composable get() = SynloTheme.colors.accentPrimary
private val VioletGlow: Color @Composable get() = SynloTheme.colors.accentSecondary
private val CyanNeon: Color @Composable get() = SynloTheme.colors.accentTertiary
private val EmeraldLive: Color @Composable get() = SynloTheme.colors.emeraldLive
private val PurpleSeen: Color @Composable get() = SynloTheme.colors.seenTick
private val TickGray: Color @Composable get() = SynloTheme.colors.deliveredTick
private val DangerRed: Color @Composable get() = SynloTheme.colors.dangerRed
private val DangerSoft: Color @Composable get() = SynloTheme.colors.dangerSoft
private val TextPrimary: Color @Composable get() = SynloTheme.colors.textPrimary
private val TextSecondary: Color @Composable get() = SynloTheme.colors.textSecondary
private val TextMuted: Color @Composable get() = SynloTheme.colors.textMuted
private val OnAccent: Color @Composable get() = SynloTheme.colors.onAccent

private val BrandGradient: Brush @Composable get() = SynloTheme.colors.brandGradient
private val LightCatcherBorder: Brush @Composable get() = SynloTheme.colors.lightCatcherBorder

@Composable
private fun avatarBrushFor(seed: String): Brush = SynloTheme.colors.avatarBrushFor(seed)

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText(label, text))
}

private fun currentClockHHmm(): String {
    return try {
        SimpleDateFormat("h:mm a", Locale.US).format(Date()).lowercase(Locale.US)
    } catch (_: Exception) {
        ""
    }
}

private fun formatMessageClockLocal(raw: String): String {
    val clean = raw.trim()
    if (clean.isEmpty()) return ""
    // Already 12-hour formatted (e.g. "3:41 pm")
    if (Regex("^\\d{1,2}:\\d{2}\\s*[ap]m$", RegexOption.IGNORE_CASE).matches(clean)) {
        return clean.replace(Regex("\\s+"), " ").lowercase(Locale.US)
    }
    // Plain 24-hour "HH:mm" (e.g. "13:41")
    if (clean.length == 5 && clean[2] == ':') {
        return try {
            val parsed = SimpleDateFormat("HH:mm", Locale.US).parse(clean)
            if (parsed != null) SimpleDateFormat("h:mm a", Locale.US).format(parsed).lowercase(Locale.US) else clean
        } catch (_: Exception) {
            clean
        }
    }
    val normalized = clean
        .replace(" ", "T")
        .replace(Regex("\\.\\d+"), "")
        .replace("+00:00", "Z")
        .let { if (it.contains("T") && !it.endsWith("Z") && !Regex("[+-]\\d{2}:\\d{2}$").containsMatchIn(it)) "${it}Z" else it }
    return try {
        val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val parsed = parser.parse(normalized)
        if (parsed != null) {
            SimpleDateFormat("h:mm a", Locale.US).apply {
                timeZone = TimeZone.getDefault()
            }.format(parsed).lowercase(Locale.US)
        } else {
            val tPart = if ("T" in clean) clean.substringAfter("T") else clean
            val hhmm = if (tPart.length >= 5) tPart.take(5) else ""
            if (hhmm.length == 5 && hhmm[2] == ':') formatMessageClockLocal(hhmm) else hhmm
        }
    } catch (_: Exception) {
        val tPart = if ("T" in clean) clean.substringAfter("T") else clean
        val hhmm = if (tPart.length >= 5) tPart.take(5) else ""
        if (hhmm.length == 5 && hhmm[2] == ':') {
            try {
                val p = SimpleDateFormat("HH:mm", Locale.US).parse(hhmm)
                if (p != null) SimpleDateFormat("h:mm a", Locale.US).format(p).lowercase(Locale.US) else hhmm
            } catch (_: Exception) {
                hhmm
            }
        } else hhmm
    }
}

private fun splitClockAndMeridiem(formatted: String): Pair<String, String> {
    val clean = formatted.trim()
    val lower = clean.lowercase(Locale.US)
    return when {
        lower.endsWith(" am") -> clean.dropLast(3).trim() to "am"
        lower.endsWith(" pm") -> clean.dropLast(3).trim() to "pm"
        lower.endsWith("am") && clean.length > 2 -> clean.dropLast(2).trim() to "am"
        lower.endsWith("pm") && clean.length > 2 -> clean.dropLast(2).trim() to "pm"
        else -> clean to ""
    }
}

internal fun Modifier.bouncyClick(
    enabled: Boolean = true,
    pressedScale: Float = 0.96f,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val haptics = LocalHapticFeedback.current
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "pressScale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled
        ) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        }
}

private data class ReplyPreview(
    val id: String,
    val sender: String,
    val preview: String
)

private fun parseReactionEntries(reactionsJson: String): List<Pair<String, List<String>>> {
    if (reactionsJson.isBlank() || reactionsJson == "{}") return emptyList()
    return runCatching {
        val obj = JSONObject(reactionsJson)
        val out = mutableListOf<Pair<String, List<String>>>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val emoji = keys.next()
            val arr = obj.optJSONArray(emoji) ?: continue
            val users = List(arr.length()) { idx -> arr.optString(idx, "") }.filter { it.isNotBlank() }
            if (users.isNotEmpty()) out.add(emoji to users)
        }
        out
    }.getOrDefault(emptyList())
}

private fun parseWaveformBars(rawCsv: String, count: Int = 26): List<Float> {
    val parsed = rawCsv.split(",").mapNotNull { it.trim().toIntOrNull()?.coerceIn(10, 100) }
    if (parsed.isEmpty()) {
        return List(count) { idx ->
            val wave = kotlin.math.abs(sin((idx + 1) * 0.65)).toFloat()
            (0.24f + wave * 0.68f).coerceIn(0.18f, 1f)
        }
    }
    return List(count) { idx ->
        val srcIdx = (idx * parsed.size) / count
        (parsed[srcIdx.coerceIn(0, parsed.lastIndex)] / 100f).coerceIn(0.16f, 1f)
    }
}

private fun downsampleWaveformCsv(samples: List<Int>, targetCount: Int = 26): String {
    if (samples.isEmpty()) return ""
    val out = List(targetCount) { idx ->
        val start = (idx * samples.size) / targetCount
        val end = (((idx + 1) * samples.size) / targetCount).coerceAtLeast(start + 1).coerceAtMost(samples.size)
        var peak = 12
        for (i in start until end) {
            if (samples[i] > peak) peak = samples[i]
        }
        peak.coerceIn(12, 100)
    }
    return out.joinToString(",")
}

internal fun formatVoiceDuration(ms: Long): String {
    val secs = (ms / 1000L).coerceAtLeast(0L)
    return String.format(Locale.US, "%d:%02d", secs / 60L, secs % 60L)
}

@Suppress("DEPRECATION")
@Composable
private fun RichMessageText(
    rawText: String,
    textColor: Color = Color.White,
    linkColor: Color = CyanNeon,
    fontSize: androidx.compose.ui.unit.TextUnit = 14.sp,
    lineHeight: androidx.compose.ui.unit.TextUnit = 19.sp,
    onDoubleTap: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null
) {
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val normalized = remember(rawText) {
        rawText.lines().joinToString("\n") { line ->
            when {
                line.startsWith("> ") -> "▎ " + line.removePrefix("> ")
                line.startsWith("- ") -> "• " + line.removePrefix("- ")
                line.startsWith("* ") && !line.startsWith("**") -> "• " + line.removePrefix("* ")
                else -> line
            }
        }
    }
    val codeBg = SynloTheme.colors.bgCard.copy(alpha = 0.45f)
    val annotated = remember(normalized, textColor, linkColor, codeBg) {
        androidx.compose.ui.text.buildAnnotatedString {
            val tokenRegex = Regex(
                """(https?://[^\s)]+)|(\*\*\*(.+?)\*\*\*)|(\*\*(.+?)\*\*)|(__(.+?)__)|(\*(.+?)\*)|(_(.+?)_)|(~~(.+?)~~)|(`([^`]+)`)|(?<![A-Za-z0-9_])(@[A-Za-z0-9_]{2,24})"""
            )
            var lastIndex = 0
            for (match in tokenRegex.findAll(normalized)) {
                if (match.range.first > lastIndex) {
                    append(normalized.substring(lastIndex, match.range.first))
                }
                val url = match.groups[1]?.value
                val boldItalic = match.groups[3]?.value
                val bold = match.groups[5]?.value
                val underline = match.groups[7]?.value
                val italicStar = match.groups[9]?.value
                val italicUnder = match.groups[11]?.value
                val strike = match.groups[13]?.value
                val code = match.groups[15]?.value
                val mention = match.groups[16]?.value

                when {
                    url != null -> {
                        pushStringAnnotation(tag = "URL", annotation = url)
                        pushStyle(
                            androidx.compose.ui.text.SpanStyle(
                                color = linkColor,
                                textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                                fontWeight = FontWeight.Medium
                            )
                        )
                        append(url)
                        pop()
                        pop()
                    }
                    boldItalic != null -> {
                        pushStyle(
                            androidx.compose.ui.text.SpanStyle(
                                fontWeight = FontWeight.Bold,
                                fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                            )
                        )
                        append(boldItalic)
                        pop()
                    }
                    bold != null -> {
                        pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Bold))
                        append(bold)
                        pop()
                    }
                    underline != null -> {
                        pushStyle(
                            androidx.compose.ui.text.SpanStyle(
                                textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline
                            )
                        )
                        append(underline)
                        pop()
                    }
                    italicStar != null || italicUnder != null -> {
                        pushStyle(
                            androidx.compose.ui.text.SpanStyle(
                                fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                            )
                        )
                        append(italicStar ?: italicUnder ?: "")
                        pop()
                    }
                    strike != null -> {
                        pushStyle(
                            androidx.compose.ui.text.SpanStyle(
                                textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough
                            )
                        )
                        append(strike)
                        pop()
                    }
                    code != null -> {
                        pushStyle(
                            androidx.compose.ui.text.SpanStyle(
                                fontFamily = FontFamily.Monospace,
                                background = codeBg,
                                color = linkColor
                            )
                        )
                        append(" $code ")
                        pop()
                    }
                    mention != null -> {
                        pushStyle(
                            androidx.compose.ui.text.SpanStyle(
                                color = linkColor,
                                fontWeight = FontWeight.Bold
                            )
                        )
                        append(mention)
                        pop()
                    }
                }
                lastIndex = match.range.last + 1
            }
            if (lastIndex < normalized.length) {
                append(normalized.substring(lastIndex))
            }
        }
    }

    var textLayoutResult by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
    Text(
        text = annotated,
        style = TextStyle(color = textColor, fontSize = fontSize, lineHeight = lineHeight),
        onTextLayout = { textLayoutResult = it },
        modifier = Modifier.pointerInput(annotated, onLongPress, onDoubleTap) {
            detectTapGestures(
                onDoubleTap = { onDoubleTap?.invoke() },
                onLongPress = { onLongPress?.invoke() },
                onTap = { tapOffset ->
                    val layout = textLayoutResult ?: return@detectTapGestures
                    val offset = layout.getOffsetForPosition(tapOffset)
                    annotated.getStringAnnotations(tag = "URL", start = offset, end = offset)
                        .firstOrNull()?.let { span ->
                            runCatching { uriHandler.openUri(span.item) }
                        }
                }
            )
        }
    )
}

@Composable
private fun synloFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    focusedLabelColor = CyanNeon,
    unfocusedLabelColor = TextMuted,
    focusedPlaceholderColor = TextMuted,
    unfocusedPlaceholderColor = TextMuted,
    focusedBorderColor = CyanNeon,
    unfocusedBorderColor = BorderGlass,
    cursorColor = CyanNeon,
    focusedContainerColor = BgElevated.copy(alpha = 0.85f),
    unfocusedContainerColor = BgElevated.copy(alpha = 0.65f)
)

@Composable
private fun NebulaBackground() {
    val palette = SynloTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawWithCache {
                val glowAlpha1 = if (palette.isDark) 0.24f else 0.14f
                val glowAlpha2 = if (palette.isDark) 0.16f else 0.10f
                val c1 = Offset(size.width * 0.22f, size.height * 0.12f)
                val r1 = size.width * 0.85f
                val brush1 = Brush.radialGradient(
                    colors = listOf(palette.accentPrimary.copy(alpha = glowAlpha1), Color.Transparent),
                    center = c1,
                    radius = r1
                )
                val c2 = Offset(size.width * 0.82f, size.height * 0.78f)
                val r2 = size.width * 0.90f
                val brush2 = Brush.radialGradient(
                    colors = listOf(palette.accentTertiary.copy(alpha = glowAlpha2), Color.Transparent),
                    center = c2,
                    radius = r2
                )
                val arcColor1 = (if (palette.isDark) Color.White else palette.accentPrimary).copy(alpha = 0.045f)
                val arcColor2 = palette.accentTertiary.copy(alpha = 0.05f)
                val arcStroke = Stroke(width = 1.dp.toPx())
                onDrawBehind {
                    drawRect(color = palette.bgVoid)
                    drawCircle(brush = brush1, radius = r1, center = c1)
                    drawCircle(brush = brush2, radius = r2, center = c2)
                    drawCircle(color = arcColor1, radius = size.width * 0.62f, center = Offset(size.width * 0.92f, size.height * 0.16f), style = arcStroke)
                    drawCircle(color = arcColor2, radius = size.width * 0.78f, center = Offset(size.width * 0.10f, size.height * 0.88f), style = arcStroke)
                }
            }
    )
}

@Composable
private fun GradientActionButton(
    text: String,
    loading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    danger: Boolean = false
) {
    val palette = SynloTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val haptics = LocalHapticFeedback.current
    val scale by animateFloatAsState(
        targetValue = if (isPressed && !loading && enabled) 0.965f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "ctaScale"
    )
    val bgBrush = when {
        danger -> Brush.linearGradient(listOf(palette.dangerRed, palette.dangerRed.copy(alpha = 0.82f)))
        !enabled -> SolidColor(palette.bgElevated)
        else -> palette.brandGradient
    }
    val fgColor = when {
        danger -> Color.White
        enabled -> palette.onAccent
        else -> palette.textMuted
    }
    Box(
        modifier = modifier
            .height(50.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(16.dp))
            .background(bgBrush)
            .border(
                width = 1.dp,
                brush = if (enabled) palette.lightCatcherBorder else SolidColor(palette.borderGlass),
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled && !loading
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 18.dp)
        ) {
            if (loading) {
                CircularProgressIndicator(
                    color = fgColor,
                    strokeWidth = 2.2.dp,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(10.dp))
            }
            Text(
                text = text,
                color = fgColor,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun MessageTicksIcon(state: DeliveryState) {
    val tickColor by animateColorAsState(
        targetValue = if (state == DeliveryState.SEEN) PurpleSeen else TickGray.copy(alpha = 0.78f),
        animationSpec = tween(220),
        label = "tickColor"
    )
    val strokeW = 1.65.dp
    if (state == DeliveryState.SENT) {
        // Single gray tick: sent from this device
        Canvas(modifier = Modifier.size(width = 13.dp, height = 10.dp)) {
            val w = size.width
            val h = size.height
            val p = Path().apply {
                moveTo(w * 0.16f, h * 0.56f)
                lineTo(w * 0.42f, h * 0.84f)
                lineTo(w * 0.88f, h * 0.22f)
            }
            drawPath(
                path = p,
                color = tickColor,
                style = Stroke(width = strokeW.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    } else {
        // Double tick: gray for DELIVERED (received), purple for SEEN
        Canvas(modifier = Modifier.size(width = 17.dp, height = 10.dp)) {
            val w = size.width
            val h = size.height
            val first = Path().apply {
                moveTo(w * 0.06f, h * 0.56f)
                lineTo(w * 0.27f, h * 0.84f)
                lineTo(w * 0.62f, h * 0.22f)
            }
            val second = Path().apply {
                moveTo(w * 0.36f, h * 0.56f)
                lineTo(w * 0.57f, h * 0.84f)
                lineTo(w * 0.94f, h * 0.22f)
            }
            val style = Stroke(width = strokeW.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawPath(first, color = tickColor, style = style)
            drawPath(second, color = tickColor, style = style)
        }
    }
}

@Composable
private fun SynloMobileApp(
    notificationNav: NotificationNavTarget? = null,
    onConsumeNotificationNav: () -> Unit = {}
) {
    val context = LocalContext.current
    val view = LocalView.current
    val prefs = remember { context.getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE) }
    var activeThemeId by remember {
        mutableStateOf(prefs.getString("app_theme_id", SynloThemes.ObsidianNeon.id).orEmpty())
    }
    val activePalette = remember(activeThemeId) { SynloThemes.byId(activeThemeId) }
    SideEffect {
        val window = (view.context as? android.app.Activity)?.window
        if (window != null) {
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !activePalette.isDark
        }
    }
    ProvideSynloTheme(palette = activePalette) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    var booting by remember { mutableStateOf(true) }
    var bootText by remember { mutableStateOf("Initializing encrypted channel...") }
    var bootProgress by remember { mutableFloatStateOf(0.28f) }

    var token by remember { mutableStateOf(prefs.getString("token", "").orEmpty()) }
    val anonId = remember {
        prefs.getString("anon_id", null) ?: ("anon_" + UUID.randomUUID().toString().take(8)).also {
            prefs.edit().putString("anon_id", it).apply()
        }
    }

    var user by remember { mutableStateOf<UserProfile?>(null) }
    var friends by remember { mutableStateOf<List<FriendItem>>(emptyList()) }
    var groups by remember { mutableStateOf<List<GroupItem>>(emptyList()) }
    var stories by remember { mutableStateOf<List<StoryItem>>(emptyList()) }
    var deepAddHandle by remember { mutableStateOf("") }
    val notifPermLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(user?.id, token) {
        val uid = user?.id.orEmpty()
        if (uid.isNotBlank() && token.isNotBlank()) {
            if (android.os.Build.VERSION.SDK_INT >= 33 &&
                androidx.core.content.ContextCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.POST_NOTIFICATIONS
                ) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                notifPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
            SynloNotificationService.start(context, uid, token)
            SynloApplication.syncFcmToken(context, token, uid)
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                val pubKey = SynloCrypto.getOrCreatePublicKey(context, uid)
                if (pubKey.isNotBlank()) {
                    SynloApi.uploadPublicKey(token, pubKey)
                }
            }
        }
    }
    var unseen by remember { mutableStateOf<List<UnseenItem>>(emptyList()) }
    val preloadedChats = remember { mutableStateMapOf<String, List<ChatMessage>>() }
    val locallyReadRooms = remember {
        mutableStateMapOf<String, Long>().apply {
            val raw = prefs.getString("read_rooms_json", "{}") ?: "{}"
            runCatching {
                val obj = JSONObject(raw)
                obj.keys().forEach { k -> put(k, obj.optLong(k, 0L)) }
            }
        }
    }
    val lastReadMsgIds = remember {
        mutableStateMapOf<String, String>().apply {
            val raw = prefs.getString("read_msg_ids_json", "{}") ?: "{}"
            runCatching {
                val obj = JSONObject(raw)
                obj.keys().forEach { k -> put(k, obj.optString(k, "")) }
            }
        }
    }
    fun markRoomReadPersisted(roomCode: String, lastMsgId: String? = null) {
        val now = System.currentTimeMillis()
        locallyReadRooms[roomCode] = now
        val obj = JSONObject()
        locallyReadRooms.forEach { (k, v) -> obj.put(k, v) }
        val ed = prefs.edit().putString("read_rooms_json", obj.toString())
        if (!lastMsgId.isNullOrBlank()) {
            lastReadMsgIds[roomCode] = lastMsgId
            val idObj = JSONObject()
            lastReadMsgIds.forEach { (k, v) -> idObj.put(k, v) }
            ed.putString("read_msg_ids_json", idObj.toString())
        }
        ed.apply()
    }
    val callManager = remember { SynloCallHolder.get(context.applicationContext) }
    val activityWindow = (context as? android.app.Activity)?.window
    DisposableEffect(callManager.phase) {
        if (callManager.phase != CallPhase.IDLE) {
            activityWindow?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activityWindow?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose { }
    }
    val repository = remember { SynloRepository.get(context.applicationContext) }
    val roomConversations by repository.observeDirectConversations().collectAsState(initial = emptyList())
    var pendingCallRequest by remember { mutableStateOf<Triple<String, String, Boolean>?>(null) }
    val callPermLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val audioOk = grants[android.Manifest.permission.RECORD_AUDIO] == true ||
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val camOk = grants[android.Manifest.permission.CAMERA] == true ||
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val req = pendingCallRequest
        pendingCallRequest = null
        if (req != null) {
            when (req.first) {
                "__VIDEO_UPGRADE_REQ__" -> {
                    if (camOk) callManager.requestVideoUpgrade()
                    else android.widget.Toast.makeText(context, "Camera permission is required for video", android.widget.Toast.LENGTH_SHORT).show()
                }
                "__VIDEO_UPGRADE_ACCEPT__" -> {
                    if (camOk) callManager.respondToVideoUpgrade(true)
                    else {
                        callManager.respondToVideoUpgrade(false)
                        android.widget.Toast.makeText(context, "Camera permission is required for video", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
                "__ACCEPT__" -> {
                    if (audioOk) callManager.acceptIncomingCall()
                    else android.widget.Toast.makeText(context, "Microphone permission is required for calls", android.widget.Toast.LENGTH_SHORT).show()
                }
                else -> {
                    if (audioOk) {
                        val ok = callManager.startOutgoingCall(req.first, req.second, req.third)
                        if (!ok) {
                            run { val uid = user?.id.orEmpty(); val tok = prefs.getString("token", "").orEmpty(); if (uid.isNotBlank() && tok.isNotBlank()) SynloNotificationService.start(context, uid, tok) }
                            android.widget.Toast.makeText(context, "Connecting call server... tap call again in 2s", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        android.widget.Toast.makeText(context, "Microphone permission is required for calls", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    fun requestCallStart(targetId: String, targetName: String, isVideo: Boolean) {
        val isUpgradeAction = targetId == "__VIDEO_UPGRADE_REQ__" || targetId == "__VIDEO_UPGRADE_ACCEPT__"
        if (targetId != "__ACCEPT__" && !isUpgradeAction && callManager.phase != CallPhase.IDLE && callManager.phase != CallPhase.ENDED) {
            android.widget.Toast.makeText(context, "A call is already in progress", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val needed = mutableListOf<String>()
        if (!isUpgradeAction) needed.add(android.Manifest.permission.RECORD_AUDIO)
        if (isVideo || isUpgradeAction) needed.add(android.Manifest.permission.CAMERA)
        val missing = needed.filter {
            androidx.core.content.ContextCompat.checkSelfPermission(context, it) != android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            when (targetId) {
                "__VIDEO_UPGRADE_REQ__" -> callManager.requestVideoUpgrade()
                "__VIDEO_UPGRADE_ACCEPT__" -> callManager.respondToVideoUpgrade(true)
                "__ACCEPT__" -> callManager.acceptIncomingCall()
                else -> {
                    val ok = callManager.startOutgoingCall(targetId, targetName, isVideo)
                    if (!ok) {
                        run { val uid = user?.id.orEmpty(); val tok = prefs.getString("token", "").orEmpty(); if (uid.isNotBlank() && tok.isNotBlank()) SynloNotificationService.start(context, uid, tok) }
                        android.widget.Toast.makeText(context, "Connecting call server... tap call again in 2s", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }
        } else {
            pendingCallRequest = Triple(targetId, targetName, isVideo)
            callPermLauncher.launch(missing.toTypedArray())
        }
    }



    var activeChat by remember { mutableStateOf<ActiveChatTarget?>(null) }
    var showCallsHub by remember { mutableStateOf(false) }
    var messages by remember { mutableStateOf<List<ChatMessage>>(emptyList()) }
    var onlineCount by remember { mutableIntStateOf(1) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var availableUpdate by remember { mutableStateOf<AppUpdateInfo?>(null) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var checkingUpdate by remember { mutableStateOf(false) }

    suspend fun runUpdateCheck(manual: Boolean) {
        if (checkingUpdate) return
        checkingUpdate = true
        try {
            val found = SynloApi.checkForAppUpdate(BuildConfig.VERSION_NAME)
            if (found != null) {
                availableUpdate = found
                val skippedVer = prefs.getString("skipped_update_version", "").orEmpty()
                if (manual || skippedVer != found.versionName) {
                    showUpdateDialog = true
                }
            } else if (manual) {
                statusMessage = "You're on the latest version (v${BuildConfig.VERSION_NAME})"
            }
        } finally {
            checkingUpdate = false
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            runUpdateCheck(manual = false)
            delay(6 * 60 * 60_000L)
        }
    }
    var wsRef by remember { mutableStateOf<WebSocket?>(null) }
    var peerTypingName by remember { mutableStateOf<String?>(null) }
    var typingClearJob by remember { mutableStateOf<Job?>(null) }
    var chatConnectJob by remember { mutableStateOf<Job?>(null) }

    fun emitTypingSignal(isTyping: Boolean) {
        runCatching {
            wsRef?.send(JSONObject().put("type", "typing").put("is_typing", isTyping).toString())
        }
    }

    fun closeActiveChatSocket(reason: String) {
        emitTypingSignal(false)
        typingClearJob?.cancel()
        typingClearJob = null
        peerTypingName = null
        chatConnectJob?.cancel()
        chatConnectJob = null
        wsRef?.close(1000, reason)
        wsRef = null
        activeChat = null
        CurrentForegroundRoom.activeRoomCode = null
    }

    fun clearSessionLocalState(closeReason: String) {
        closeActiveChatSocket(closeReason)
        showCallsHub = false
        CurrentForegroundRoom.activeRoomCode = null
        token = ""
        user = null
        friends = emptyList()
        groups = emptyList()
        stories = emptyList()
        unseen = emptyList()
        preloadedChats.clear()
        locallyReadRooms.clear()
        lastReadMsgIds.clear()
        SynloNotificationService.stop(context)
        prefs.edit()
            .remove("token")
            .remove("cached_user_json")
            .remove("cached_friends_json")
            .remove("read_rooms_json")
            .remove("read_msg_ids_json")
            .remove("seen_push_keys")
            .apply()
        scope.launch {
            repository.clearSession()
        }
    }

    var addingFriend by remember { mutableStateOf(false) }
    var openingAnonInbox by remember { mutableStateOf(false) }
    var unseenBusy by remember { mutableStateOf(false) }
    var deletingAccount by remember { mutableStateOf(false) }

    LaunchedEffect(statusMessage) {
        if (statusMessage != null) {
            delay(3600)
            statusMessage = null
        }
    }

    LaunchedEffect(user?.id) {
        val myUid = user?.id.orEmpty()
        if (myUid.isBlank()) return@LaunchedEffect
        SynloLiveBus.incomingDm.collect { alert ->
            if (activeChat?.code != alert.roomCode) {
                repository.recordBackgroundPushAlert(alert, myUid)
                val existing = preloadedChats[alert.roomCode].orEmpty()
                val alreadyPresent = existing.takeLast(5).any {
                    (alert.messageId.isNotBlank() && it.id == alert.messageId) ||
                        (it.senderId == alert.senderId && it.content.trim() == alert.preview.trim())
                }
                if (!alreadyPresent) {
                    locallyReadRooms.remove(alert.roomCode)
                    SynloSfx.play(context, SynloSfxType.NEW_UNREAD_ALERT)
                    val synthetic = ChatMessage(
                        id = alert.messageId.ifBlank { "push_${System.currentTimeMillis()}" },
                        roomCode = alert.roomCode,
                        senderId = alert.senderId,
                        senderName = alert.senderName,
                        content = alert.preview,
                        imageData = "",
                        createdAt = alert.createdAt.ifBlank { java.time.Instant.now().toString() },
                        deliveryState = DeliveryState.DELIVERED
                    )
                    preloadedChats[alert.roomCode] = existing + synthetic
                }
            }
        }
    }

    fun applyPreloadedDashboard(dash: PreloadedDashboard) {
        val cachedUid = prefs.getString("cached_uid_${dash.user.id}", "").orEmpty()
        val resolvedUid = dash.user.uid.ifBlank { cachedUid }
        val ed = prefs.edit()
        if (resolvedUid.isNotBlank()) {
            ed.putString("cached_uid_${dash.user.id}", resolvedUid)
        }
        if (dash.user.id.isNotBlank() && token.isNotBlank()) {
            ed.putString("notif_user_id", dash.user.id).putString("notif_token", token)
        }
        val effectiveUser = if (dash.user.uid.isBlank() && resolvedUid.isNotBlank()) {
            dash.user.copy(uid = resolvedUid)
        } else {
            dash.user
        }
        runCatching {
            ed.putString(
                "cached_user_json",
                JSONObject()
                    .put("id", effectiveUser.id)
                    .put("username", effectiveUser.username)
                    .put("displayName", effectiveUser.displayName)
                    .put("uid", effectiveUser.uid)
                    .put("bio", effectiveUser.bio)
                    .put("avatarData", effectiveUser.avatarData)
                    .put("publicKey", effectiveUser.publicKey)
                    .toString()
            )
            val fArr = org.json.JSONArray()
            dash.friends.forEach { fr ->
                fArr.put(
                    JSONObject()
                        .put("friendId", fr.friendId)
                        .put("username", fr.username)
                        .put("displayName", fr.displayName)
                        .put("dmRoomCode", fr.dmRoomCode)
                        .put("uid", fr.uid)
                        .put("bio", fr.bio)
                        .put("avatarData", fr.avatarData)
                        .put("publicKey", fr.publicKey)
                )
            }
            ed.putString("cached_friends_json", fArr.toString())
        }
        ed.apply()
        user = effectiveUser
        friends = dash.friends
        groups = dash.groups
        unseen = dash.unseen
        if (token.isNotBlank()) {
            scope.launch { stories = SynloApi.fetchStories(token) }
        }
        val myInitId = dash.user.id
        dash.roomMessages.forEach { (code, msgs) ->
            if (msgs.isNotEmpty() || !preloadedChats.containsKey(code)) {
                val savedLastId = lastReadMsgIds[code]
                val lastIdx = if (!savedLastId.isNullOrBlank()) msgs.indexOfLast { it.id == savedLastId } else -1
                preloadedChats[code] = when {
                    lastIdx >= 0 -> msgs.mapIndexed { idx, m ->
                        if (idx <= lastIdx && m.senderId != myInitId) m.copy(deliveryState = DeliveryState.SEEN) else m
                    }
                    locallyReadRooms.containsKey(code) -> msgs.map { m ->
                        if (m.senderId != myInitId) m.copy(deliveryState = DeliveryState.SEEN) else m
                    }
                    else -> msgs
                }
            }
        }
        scope.launch {
            repository.syncDashboardToRoom(
                dash = dash,
                activeRoomCode = activeChat?.code,
                readRooms = locallyReadRooms.toMap(),
                lastReadMsgIds = lastReadMsgIds.toMap()
            )
        }
    }

    fun sendReadReceipt(ws: WebSocket?, myUserId: String) {
        if (ws == null || myUserId.isBlank()) return
        try {
            val readPayload = JSONObject()
                .put("type", "read")
                .put("reader_id", myUserId)
            ws.send(readPayload.toString())
        } catch (_: Exception) {
        }
    }

    fun openChatRoom(target: ActiveChatTarget) {
        closeActiveChatSocket("switch")
        activeChat = target
        CurrentForegroundRoom.activeRoomCode = target.code
        onlineCount = 1

        // Instant zero-latency render from preloaded cache
        markRoomReadPersisted(target.code, preloadedChats[target.code]?.lastOrNull()?.id)
        val myOpenId = if (target.isAnon) anonId else user?.id.orEmpty()
        val cached = preloadedChats[target.code].orEmpty().map { msg ->
            if (msg.senderId != myOpenId && msg.deliveryState != DeliveryState.SEEN) {
                msg.copy(deliveryState = DeliveryState.SEEN)
            } else {
                msg
            }
        }
        preloadedChats[target.code] = cached
        messages = cached

        val myCurrentId = if (target.isAnon) anonId else user?.id.orEmpty()

        scope.launch {
            if (target.isAnon) {
                repository.ensureAnonConversation(target.code, target.title)
            } else if (!target.senderId.isNullOrBlank()) {
                val peerId = target.senderId
                val cachedPk = repository.getConversationByPeerId(peerId)?.peerPublicKey.orEmpty()
                if (cachedPk.isBlank() && token.isNotBlank()) {
                    val fetchedPk = SynloApi.fetchPeerPublicKey(token, peerId)
                    if (fetchedPk.isNotBlank()) {
                        repository.updatePeerPublicKey(peerId, fetchedPk)
                    }
                }
            }
            repository.markRoomRead(target.code, myCurrentId)
            try {
                val fresh = SynloApi.fetchMessages(
                    roomCode = target.code,
                    token = if (target.isAnon) "" else token,
                    viewerId = myCurrentId,
                    limit = 150
                )
                repository.syncRoomMessagesFromServer(
                    roomCode = target.code,
                    fresh = fresh,
                    myId = myCurrentId,
                    isActiveRoom = activeChat?.code == target.code
                )
                if (activeChat?.code == target.code) {
                    val optimisticPending = messages.filter {
                        it.senderId == myCurrentId && it.deliveryState == DeliveryState.SENT
                    }
                    val merged = fresh.map { serverMsg ->
                        val existing = messages.find { it.id == serverMsg.id }
                        if (serverMsg.senderId != myCurrentId ||
                            serverMsg.deliveryState == DeliveryState.SEEN ||
                            existing?.deliveryState == DeliveryState.SEEN
                        ) {
                            serverMsg.copy(deliveryState = DeliveryState.SEEN)
                        } else {
                            serverMsg
                        }
                    } + optimisticPending
                    messages = merged
                    preloadedChats[target.code] = merged
                    markRoomReadPersisted(target.code, merged.lastOrNull()?.id)
                }
            } catch (_: Exception) {
            }

            val query = if (target.isAnon) {
                "anon_id=${URLEncoder.encode(anonId, "UTF-8")}&anon_name=${URLEncoder.encode(user?.displayName ?: "Guest", "UTF-8")}"
            } else {
                "token=${URLEncoder.encode(token, "UTF-8")}"
            }

            chatConnectJob = scope.launch {
                while (isActive && activeChat?.code == target.code) {
                    val closedSignal = CompletableDeferred<Unit>()
                    var socketHolder: WebSocket? = null
                    val ws = SynloApi.connectRoomWs(
                        roomCode = target.code,
                        query = query,
                        onOpen = {
                            scope.launch {
                                sendReadReceipt(socketHolder, myCurrentId)
                                repository.markRoomRead(target.code, myCurrentId)
                                // Flush any messages queued while socket was offline
                                val pending = repository.getPendingLocalMessages(target.code)
                                pending.forEach { msg ->
                                    val wireText = msg.ciphertext.ifBlank { msg.content }
                                    val wireImg = if (msg.ciphertext.isNotBlank()) "" else msg.imageData
                                    val wireAudio = if (msg.ciphertext.isNotBlank()) "" else msg.audioData
                                    val retryPayload = JSONObject()
                                        .put("type", "message")
                                        .put("content", wireText)
                                        .put("image_data", wireImg)
                                        .put("client_nonce", msg.clientNonce)
                                    if (msg.audioData.isNotBlank()) {
                                        retryPayload.put("msg_kind", "voice")
                                        retryPayload.put("audio_data", wireAudio)
                                        retryPayload.put("audio_duration_ms", msg.audioDurationMs)
                                        retryPayload.put("audio_waveform", msg.audioWaveform)
                                    }
                                    if (msg.videoUrl.isNotBlank()) {
                                        retryPayload.put("msg_kind", "video")
                                        retryPayload.put("video_url", msg.videoUrl)
                                        retryPayload.put("video_thumb", msg.videoThumb)
                                        retryPayload.put("video_duration_ms", msg.videoDurationMs)
                                    }
                                    if (msg.ciphertext.isBlank() && msg.replyToId.isNotBlank()) {
                                        retryPayload.put("reply_to_id", msg.replyToId)
                                        retryPayload.put("reply_to_sender", msg.replyToSender)
                                        retryPayload.put("reply_to_preview", msg.replyToPreview)
                                    }
                                    socketHolder?.send(retryPayload.toString())
                                }
                            }
                        },
                        onMessage = { incoming ->
                            scope.launch {
                                val isActiveRoom = activeChat?.code == target.code
                                val isMine = incoming.senderId == myCurrentId
                                if (!isMine) {
                                    typingClearJob?.cancel()
                                    peerTypingName = null
                                }
                                repository.recordIncomingWsMessage(
                                    roomCode = target.code,
                                    incoming = incoming,
                                    myId = myCurrentId,
                                    isActiveRoom = isActiveRoom,
                                    onlineCount = onlineCount
                                )
                                if (isActiveRoom) {
                                    val resolvedState = when {
                                        !isMine -> DeliveryState.SEEN
                                        incoming.deliveryState == DeliveryState.SEEN -> DeliveryState.SEEN
                                        isMine && onlineCount > 1 -> DeliveryState.SEEN
                                        else -> DeliveryState.DELIVERED
                                    }
                                    val confirmedMsg = incoming.copy(deliveryState = resolvedState)

                                    val updatedList = if (isMine) {
                                        val matchIdx = messages.indexOfFirst {
                                            it.senderId == myCurrentId &&
                                                it.deliveryState == DeliveryState.SENT &&
                                                ((incoming.clientNonce.isNotEmpty() && it.clientNonce == incoming.clientNonce) ||
                                                    (it.content == incoming.content && it.imageData == incoming.imageData))
                                        }
                                        if (matchIdx >= 0) {
                                            messages.toMutableList().apply { set(matchIdx, confirmedMsg) }
                                        } else if (messages.none { it.id == confirmedMsg.id }) {
                                            messages + confirmedMsg
                                        } else {
                                            messages
                                        }
                                    } else {
                                        sendReadReceipt(socketHolder, myCurrentId)
                                        if (messages.none { it.id == confirmedMsg.id }) {
                                            SynloSfx.play(context, SynloSfxType.MSG_RECEIVED_IN_CHAT)
                                            messages + confirmedMsg
                                        } else messages
                                    }
                                    messages = updatedList
                                    preloadedChats[target.code] = updatedList
                                    markRoomReadPersisted(target.code, confirmedMsg.id)
                                }
                            }
                        },
                        onPresence = { count ->
                            scope.launch {
                                if (activeChat?.code == target.code) {
                                    onlineCount = count
                                    if (count > 1) {
                                        sendReadReceipt(socketHolder, myCurrentId)
                                        repository.markOutgoingSeen(target.code, myCurrentId)
                                        val markedSeen = messages.map { m ->
                                            if (m.senderId == myCurrentId && m.deliveryState != DeliveryState.SENT) {
                                                m.copy(deliveryState = DeliveryState.SEEN)
                                            } else {
                                                m
                                            }
                                        }
                                        messages = markedSeen
                                        preloadedChats[target.code] = markedSeen
                                    }
                                }
                            }
                        },
                        onSeenReceipt = { readerId ->
                            scope.launch {
                                if (activeChat?.code == target.code && readerId != myCurrentId) {
                                    repository.markOutgoingSeen(target.code, myCurrentId)
                                    val markedSeen = messages.map { m ->
                                        if (m.senderId == myCurrentId && m.deliveryState != DeliveryState.SENT) {
                                            m.copy(deliveryState = DeliveryState.SEEN)
                                        } else {
                                            m
                                        }
                                    }
                                    messages = markedSeen
                                    preloadedChats[target.code] = markedSeen
                                }
                            }
                        },
                        onMessageDeleted = { deletedId ->
                            scope.launch {
                                repository.markDeleted(deletedId, "all", target.code)
                                if (activeChat?.code == target.code) {
                                    val updated = messages.map { m ->
                                        if (m.id == deletedId) {
                                            m.copy(content = "", imageData = "", deletedForAll = true)
                                        } else {
                                            m
                                        }
                                    }
                                    messages = updated
                                    preloadedChats[target.code] = updated
                                }
                            }
                        },
                        onTyping = { cid, senderName, isTyping ->
                            if (cid != myCurrentId) {
                                scope.launch {
                                    if (activeChat?.code == target.code) {
                                        typingClearJob?.cancel()
                                        if (isTyping) {
                                            peerTypingName = senderName.ifBlank { target.title }
                                            typingClearJob = scope.launch {
                                                delay(4500L)
                                                peerTypingName = null
                                            }
                                        } else {
                                            peerTypingName = null
                                        }
                                    }
                                }
                            }
                        },
                        onReaction = { messageId, reactionsJson ->
                            scope.launch {
                                repository.updateMessageReactions(messageId, reactionsJson)
                                if (activeChat?.code == target.code) {
                                    val updated = messages.map { m ->
                                        if (m.id == messageId) m.copy(reactionsJson = reactionsJson) else m
                                    }
                                    messages = updated
                                    preloadedChats[target.code] = updated
                                }
                            }
                        },
                        onMessageEdited = { messageId, editedContent, editedAt ->
                            scope.launch {
                                repository.updateMessageEdited(messageId, editedContent, editedAt)
                                if (activeChat?.code == target.code) {
                                    val updated = messages.map { m ->
                                        if (m.id == messageId) m.copy(content = editedContent, editedAt = editedAt) else m
                                    }
                                    messages = updated
                                    preloadedChats[target.code] = updated
                                }
                            }
                        },
                        onViewOnceOpened = { messageId ->
                            scope.launch {
                                repository.markViewOnceOpenedLocal(messageId)
                                if (activeChat?.code == target.code) {
                                    val updated = messages.map { m ->
                                        if (m.id == messageId) m.copy(imageData = "", audioData = "", videoUrl = "", viewOnceOpened = true) else m
                                    }
                                    messages = updated
                                    preloadedChats[target.code] = updated
                                }
                            }
                        },
                        onRoomPinned = { pinnedId, pinnedPreview ->
                            scope.launch {
                                repository.updatePinnedBannerLocal(target.code, pinnedId, pinnedPreview)
                                val cur = activeChat
                                if (cur != null && cur.code == target.code) {
                                    activeChat = cur.copy(pinnedMessageId = pinnedId, pinnedPreview = pinnedPreview)
                                }
                            }
                        },
                        onClosed = {
                            closedSignal.complete(Unit)
                        }
                    )
                    socketHolder = ws
                    wsRef = ws
                    try {
                        closedSignal.await()
                    } finally {
                        if (wsRef === ws) wsRef = null
                        ws.close(1000, "loop_exit")
                    }
                    if (isActive && activeChat?.code == target.code) {
                        delay(2500L)
                    }
                }
            }
        }
    }

    LaunchedEffect(notificationNav?.seq, booting, user?.id, friends, unseen) {
        val nav = notificationNav ?: return@LaunchedEffect
        if (nav.addFriendHandle.isNotBlank() && !booting && user != null) {
            deepAddHandle = nav.addFriendHandle
            onConsumeNotificationNav()
            return@LaunchedEffect
        }
        if (nav.openIncomingCall) {
            callManager.setMinimizedState(false)
            if (nav.acceptIncomingCall && callManager.phase == CallPhase.INCOMING_RINGING) {
                requestCallStart("__ACCEPT__", "", callManager.isVideoCall)
            }
            onConsumeNotificationNav()
            return@LaunchedEffect
        }
        val roomCode = nav.openRoomCode
        if (!booting && user != null && roomCode.isNotBlank()) {
            val matchedFriend = friends.find { it.dmRoomCode.equals(roomCode, ignoreCase = true) }
            val matchedUnseen = unseen.find { it.dmRoomCode.equals(roomCode, ignoreCase = true) }
            val target = when {
                matchedFriend != null -> ActiveChatTarget(
                    code = matchedFriend.dmRoomCode,
                    title = matchedFriend.displayName,
                    badge = "@${matchedFriend.username}",
                    isAnon = false,
                    isUnseen = false,
                    senderId = matchedFriend.friendId,
                    avatarData = matchedFriend.avatarData
                )
                matchedUnseen != null -> ActiveChatTarget(
                    code = matchedUnseen.dmRoomCode,
                    title = matchedUnseen.displayName,
                    badge = "@${matchedUnseen.username}",
                    isAnon = false,
                    isUnseen = true,
                    senderId = matchedUnseen.senderId,
                    avatarData = matchedUnseen.avatarData
                )
                else -> ActiveChatTarget(
                    code = roomCode,
                    title = nav.openRoomTitle.ifBlank { "Chat" },
                    badge = "",
                    isAnon = false
                )
            }
            showCallsHub = false
            openChatRoom(target)
            onConsumeNotificationNav()
        }
    }

    LaunchedEffect(Unit) {
        SynloSfx.init(context.applicationContext)
        val neededPermissions = buildList {
            add(Manifest.permission.INTERNET)
            add(Manifest.permission.ACCESS_NETWORK_STATE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
                add(Manifest.permission.READ_MEDIA_IMAGES)
            } else {
                add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }.toTypedArray()
        permissionLauncher.launch(neededPermissions)

        if (token.isNotBlank()) {
            val cachedUserObj = runCatching {
                val rawU = prefs.getString("cached_user_json", "").orEmpty()
                if (rawU.isBlank()) null else JSONObject(rawU)
            }.getOrNull()
            if (cachedUserObj != null && cachedUserObj.optString("id", "").isNotBlank()) {
                user = UserProfile(
                    id = cachedUserObj.optString("id", ""),
                    username = cachedUserObj.optString("username", ""),
                    displayName = cachedUserObj.optString("displayName", ""),
                    uid = cachedUserObj.optString("uid", ""),
                    bio = cachedUserObj.optString("bio", ""),
                    avatarData = cachedUserObj.optString("avatarData", ""),
                    publicKey = cachedUserObj.optString("publicKey", "")
                )
                runCatching {
                    val rawF = prefs.getString("cached_friends_json", "[]").orEmpty()
                    val arr = org.json.JSONArray(rawF)
                    friends = List(arr.length()) { idx ->
                        val o = arr.getJSONObject(idx)
                        FriendItem(
                            friendId = o.optString("friendId", ""),
                            username = o.optString("username", ""),
                            displayName = o.optString("displayName", ""),
                            dmRoomCode = o.optString("dmRoomCode", ""),
                            uid = o.optString("uid", ""),
                            bio = o.optString("bio", ""),
                            avatarData = o.optString("avatarData", ""),
                            publicKey = o.optString("publicKey", "")
                        )
                    }
                }
                bootText = "Opening workspace..."
                bootProgress = 1.0f
                delay(180)
                booting = false
                scope.launch {
                    for (attempt in 1..15) {
                        try {
                            val dash = SynloApi.preloadDashboardData(token)
                            applyPreloadedDashboard(dash)
                            break
                        } catch (e: Exception) {
                            val msg = e.message.orEmpty()
                            if (msg.contains("log in", ignoreCase = true) || msg.contains("401")) {
                                clearSessionLocalState("expired")
                                break
                            }
                            delay(1500)
                        }
                    }
                }
            } else {
                bootText = "Waking up Synlo core..."
                bootProgress = 0.30f
                for (attempt in 1..25) {
                    try {
                        SynloApi.checkHealth()
                        bootText = "Preloading chats & rooms..."
                        bootProgress = 0.72f
                        break
                    } catch (_: Exception) {
                        bootProgress = (0.30f + attempt * 0.02f).coerceAtMost(0.65f)
                        bootText = if (attempt > 2) "Connecting to cloud..." else "Waking up Synlo core..."
                        delay(800)
                    }
                }
                try {
                    bootText = "Preloading chats & rooms..."
                    bootProgress = 0.85f
                    val dash = SynloApi.preloadDashboardData(token)
                    applyPreloadedDashboard(dash)
                    bootProgress = 1.0f
                    delay(90)
                } catch (_: Exception) {
                    token = ""
                    SynloNotificationService.stop(context)
                    prefs.edit().remove("token").apply()
                }
                booting = false
            }
        } else {
            bootProgress = 1.0f
            delay(160)
            booting = false
        }
    }

    // Background sync keeps inbox and room caches warm (paused during active WS chats or calls)
    LaunchedEffect(user?.id, token) {
        while (user != null && token.isNotBlank()) {
            delay(12_000)
            if (activeChat != null || callManager.phase != CallPhase.IDLE) continue
            try {
                val dash = SynloApi.preloadDashboardData(token)
                applyPreloadedDashboard(dash)
            } catch (_: Exception) {
            }
        }
    }

    val screenStage = when {
        booting -> "boot"
        activeChat != null -> "chat"
        showCallsHub && user != null -> "calls"
        user != null -> "inbox"
        else -> "auth"
    }

    Box(modifier = Modifier.fillMaxSize()) {
        NebulaBackground()

        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            AnimatedContent(
                targetState = screenStage,
                transitionSpec = {
                    if (targetState == "chat" || initialState == "chat") {
                        (slideInHorizontally(tween(240)) { if (targetState == "chat") it / 3 else -it / 3 } + fadeIn(tween(200)))
                            .togetherWith(slideOutHorizontally(tween(200)) { if (targetState == "chat") -it / 4 else it / 4 } + fadeOut(tween(170)))
                    } else {
                        fadeIn(tween(240)).togetherWith(fadeOut(tween(180)))
                    }
                },
                label = "screenTransition"
            ) { stage ->
                when (stage) {
                    "boot" -> BootScreen(bootText = bootText, progress = bootProgress)
                    "chat" -> {
                        val currentTarget = activeChat
                        if (currentTarget != null) {
                            val myId = if (currentTarget.isAnon) anonId else user?.id.orEmpty()
                            val myName = user?.displayName ?: "Guest"
                            BackHandler {
                                closeActiveChatSocket("back")
                            }
                            val pagedMessagesFlow = remember(currentTarget.code) {
                                repository.pagedMessages(currentTarget.code)
                            }
                            ChatScreen(
                                target = currentTarget,
                                myId = myId,
                                authToken = if (currentTarget.isAnon) "" else token,
                                pagedMessagesFlow = pagedMessagesFlow,
                                onlineCount = onlineCount,
                                peerTypingName = peerTypingName,
                                unseenBusy = unseenBusy,
                                friends = friends,
                                groups = groups,
                                onTypingChanged = { emitTypingSignal(it) },
                                onToast = { statusMessage = it },
                                onTargetUpdated = { activeChat = it },
                                onGroupUpdated = { groups = it },
                                onToggleFriendPrefs = { fId, pin, arch, mute, lock ->
                                    if (token.isNotBlank()) {
                                        scope.launch {
                                            val res = SynloApi.updateFriendChatPrefs(token, fId, pin, arch, mute, lock)
                                            if (res.isSuccess) {
                                                runCatching {
                                                    val dash = SynloApi.preloadDashboardData(token)
                                                    applyPreloadedDashboard(dash)
                                                }
                                                val fUpdated = friends.firstOrNull { it.friendId == fId }
                                                val cur = activeChat
                                                if (cur != null && cur.senderId == fId && fUpdated != null) {
                                                    activeChat = cur.copy(
                                                        isPinned = pin ?: cur.isPinned,
                                                        isArchived = arch ?: cur.isArchived,
                                                        isMuted = mute ?: cur.isMuted,
                                                        isLocked = lock ?: cur.isLocked
                                                    )
                                                }
                                            } else {
                                                statusMessage = res.exceptionOrNull()?.message ?: "Could not update preference"
                                            }
                                        }
                                    }
                                },
                                onForwardToRoom = { destCode, destTitle, fwdMsg ->
                                    scope.launch {
                                        val ok = SynloApi.sendQuickReplyAndRead(token, destCode, fwdMsg.content.ifBlank { if (fwdMsg.imageData.isNotBlank()) "[Photo]" else "[Media]" }, myId)
                                        if (!ok && wsRef != null && destCode == currentTarget.code) {
                                            wsRef?.send(JSONObject().put("type", "message").put("content", fwdMsg.content).put("image_data", fwdMsg.imageData).put("is_forwarded", true).toString())
                                        }
                                        statusMessage = "Forwarded to $destTitle"
                                    }
                                },
                                onDeleteMessage = { msg, mode ->
                                    val updated = if (mode == "all") {
                                        messages.map { item ->
                                            if (item.id == msg.id) {
                                                item.copy(content = "", imageData = "", videoUrl = "", videoThumb = "", deletedForAll = true)
                                            } else {
                                                item
                                            }
                                        }
                                    } else {
                                        messages.filterNot { it.id == msg.id }
                                    }
                                    messages = updated
                                    preloadedChats[currentTarget.code] = updated
                                    scope.launch {
                                        repository.markDeleted(msg.id, mode, currentTarget.code)
                                    }
                                    if (!msg.id.startsWith("local_")) {
                                        scope.launch {
                                            val ok = SynloApi.deleteMessage(
                                                messageId = msg.id,
                                                mode = mode,
                                                token = if (currentTarget.isAnon) "" else token,
                                                actorId = myId
                                            )
                                            if (!ok) {
                                                statusMessage = "Could not delete message on server"
                                            }
                                        }
                                    }
                                },
                                onBack = {
                                    closeActiveChatSocket("back")
                                },
                                onReactMessage = { msg, emoji ->
                                    if (!msg.id.startsWith("local_") && !msg.deletedForAll) {
                                        val sentOk = runCatching {
                                            wsRef?.send(
                                                JSONObject()
                                                    .put("type", "reaction")
                                                    .put("message_id", msg.id)
                                                    .put("emoji", emoji)
                                                    .toString()
                                            ) ?: false
                                        }.getOrDefault(false)
                                        if (!sentOk) {
                                            statusMessage = "Reconnecting — tap reaction again in a moment"
                                        } else {
                                            SynloSfx.play(context, SynloSfxType.REACTION_POP)
                                        }
                                    }
                                },
                                onSend = { text, imageData, audioData, audioDurationMs, audioWaveform, reply, videoUrl, videoThumb, videoDurationMs, isViewOnce, isForwarded ->
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    SynloSfx.play(
                                        context,
                                        if (audioData.isNotBlank()) SynloSfxType.VOICE_SEND else SynloSfxType.MSG_SENT
                                    )
                                    val nonce = UUID.randomUUID().toString()
                                    val clockNow = currentClockHHmm()
                                    val repId = reply?.id.orEmpty()
                                    val repSender = reply?.sender.orEmpty()
                                    val repPreview = reply?.preview.orEmpty()
                                    // 1. Append immediately to Room + memory with single tick (SENT)
                                    val optimisticMsg = ChatMessage(
                                        id = "local_$nonce",
                                        roomCode = currentTarget.code,
                                        senderId = myId,
                                        senderName = myName,
                                        content = text,
                                        imageData = imageData,
                                        createdAt = clockNow,
                                        deliveryState = DeliveryState.SENT,
                                        clientNonce = nonce,
                                        replyToId = repId,
                                        replyToSender = repSender,
                                        replyToPreview = repPreview,
                                        audioData = audioData,
                                        audioDurationMs = audioDurationMs,
                                        audioWaveform = audioWaveform,
                                        videoUrl = videoUrl,
                                        videoThumb = videoThumb,
                                        videoDurationMs = videoDurationMs,
                                        viewOnce = isViewOnce,
                                        isForwarded = isForwarded
                                    )
                                    val updated = messages + optimisticMsg
                                    messages = updated
                                    preloadedChats[currentTarget.code] = updated
                                    scope.launch {
                                        var linkJson = ""
                                        if (!isViewOnce && text.contains("http", ignoreCase = true)) {
                                            val matchedUrl = Regex("https?://[^\\s)]+").find(text)?.value
                                            if (matchedUrl != null) {
                                                val lp = SynloApi.fetchLinkPreview(matchedUrl)
                                                if (lp != null) {
                                                    linkJson = JSONObject()
                                                        .put("url", lp.url)
                                                        .put("title", lp.title)
                                                        .put("description", lp.description)
                                                        .put("site_name", lp.siteName)
                                                        .toString()
                                                }
                                            }
                                        }
                                        repository.insertOptimisticOutgoing(
                                            id = optimisticMsg.id,
                                            roomCode = currentTarget.code,
                                            senderId = myId,
                                            senderName = myName,
                                            content = text,
                                            ciphertext = "",
                                            imageData = imageData,
                                            createdAt = clockNow,
                                            nonce = nonce,
                                            replyToId = repId,
                                            replyToSender = repSender,
                                            replyToPreview = repPreview,
                                            audioData = audioData,
                                            audioDurationMs = audioDurationMs,
                                            audioWaveform = audioWaveform,
                                            videoUrl = videoUrl,
                                            videoThumb = videoThumb,
                                            videoDurationMs = videoDurationMs,
                                            isForwarded = isForwarded,
                                            viewOnce = isViewOnce,
                                            linkPreviewJson = linkJson
                                        )

                                        val payload = JSONObject()
                                            .put("type", "message")
                                            .put("content", text)
                                            .put("image_data", imageData)
                                            .put("client_nonce", nonce)
                                            .put("view_once", isViewOnce)
                                            .put("is_forwarded", isForwarded)
                                        if (linkJson.isNotBlank()) {
                                            payload.put("link_preview_json", linkJson)
                                        }
                                        if (audioData.isNotBlank()) {
                                            payload.put("msg_kind", "voice")
                                            payload.put("audio_data", audioData)
                                            payload.put("audio_duration_ms", audioDurationMs)
                                            payload.put("audio_waveform", audioWaveform)
                                        }
                                        if (videoUrl.isNotBlank()) {
                                            payload.put("msg_kind", "video")
                                            payload.put("video_url", videoUrl)
                                            payload.put("video_thumb", videoThumb)
                                            payload.put("video_duration_ms", videoDurationMs)
                                        }
                                        if (repId.isNotBlank()) {
                                            payload.put("reply_to_id", repId)
                                            payload.put("reply_to_sender", repSender)
                                            payload.put("reply_to_preview", repPreview)
                                        }
                                        val sentOk = wsRef?.send(payload.toString()) ?: false
                                        if (!sentOk) {
                                            statusMessage = "Connection interrupted — message queued locally"
                                        }
                                    }
                                },
                                onStartCall = { isVideo ->
                                    val peerId = activeChat?.senderId.orEmpty()
                                    val peerTitle = activeChat?.title ?: "Friend"
                                    if (peerId.isNotBlank()) requestCallStart(peerId, peerTitle, isVideo)
                                },
                                onUnseenAction = { action ->
                                    val target = activeChat ?: return@ChatScreen
                                    val senderId = target.senderId ?: return@ChatScreen
                                    if (unseenBusy) return@ChatScreen
                                    unseenBusy = true
                                    scope.launch {
                                        try {
                                            val (f, un) = SynloApi.unseenAction(token, senderId, action)
                                            friends = f
                                            unseen = un
                                            if (action == "save") {
                                                activeChat = target.copy(isUnseen = false)
                                                statusMessage = "Saved to Friends"
                                            } else {
                                                closeActiveChatSocket(action)
                                                statusMessage = if (action == "block") "User blocked" else "Request ignored"
                                            }
                                        } catch (_: Exception) {
                                            statusMessage = "Action failed — try again"
                                        } finally {
                                            unseenBusy = false
                                        }
                                    }
                                }
                            )
                        }
                    }
                    "calls" -> {
                        val currentUser = user
                        if (currentUser != null) {
                            BackHandler { showCallsHub = false }
                            CallsHubScreen(
                                friends = friends,
                                callHistory = callManager.callHistory,
                                onBack = { showCallsHub = false },
                                onStartCall = { friendId, friendName, isVideo ->
                                    requestCallStart(friendId, friendName, isVideo)
                                }
                            )
                        }
                    }
                    "inbox" -> {
                    



    if (showUpdateDialog && availableUpdate != null) {
        val upd = availableUpdate!!
        val sizeMbLabel = if (upd.apkSizeBytes > 0L) {
            String.format(Locale.US, "%.1f MB", upd.apkSizeBytes / (1024f * 1024f))
        } else {
            ""
        }
        val targetDownloadUrl = upd.directApkUrl.ifBlank { upd.releaseHtmlUrl }
        var downloadStarted by remember(upd.versionName) { mutableStateOf(false) }

        fun launchApkDownload() {
            runCatching {
                val browserIntent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse(targetDownloadUrl)
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(browserIntent)
                downloadStarted = true
            }.onFailure {
                statusMessage = "Could not open browser to download update"
            }
        }

        Dialog(onDismissRequest = { showUpdateDialog = false }) {
            Surface(
                color = BgCard,
                shape = RoundedCornerShape(26.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, LightCatcherBorder, RoundedCornerShape(26.dp))
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = if (downloadStarted) "Almost Done" else "Update Ready • v${upd.versionName}",
                        color = CyanNeon,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (!downloadStarted) {
                        Text(
                            text = if (sizeMbLabel.isNotEmpty())
                                "You are on v${BuildConfig.VERSION_NAME}. Tap below to download the new $sizeMbLabel update — Synlo picked the right file for your phone."
                            else
                                "You are on v${BuildConfig.VERSION_NAME}. Tap below to download the latest Synlo update.",
                            color = TextSecondary,
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )
                        Surface(
                            color = BgElevated,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, BorderGlass, RoundedCornerShape(14.dp))
                        ) {
                            Text(
                                text = upd.releaseNotes.take(320),
                                color = TextPrimary,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                        GradientActionButton(
                            text = if (sizeMbLabel.isNotEmpty()) "Update Now ($sizeMbLabel)" else "Update Now",
                            loading = false,
                            onClick = { launchApkDownload() },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = { showUpdateDialog = false }) {
                                Text("Remind Later", color = TextSecondary, fontSize = 12.sp)
                            }
                            TextButton(
                                onClick = {
                                    prefs.edit().putString("skipped_update_version", upd.versionName).apply()
                                    showUpdateDialog = false
                                }
                            ) {
                                Text("Skip v${upd.versionName}", color = TextMuted, fontSize = 12.sp)
                            }
                        }
                    } else {
                        Text(
                            text = "Follow these 2 quick taps in your browser:",
                            color = TextSecondary,
                            fontSize = 13.sp
                        )
                        Surface(
                            color = BgElevated,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, BorderGlow, RoundedCornerShape(14.dp))
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "1. Tap Download (or Download anyway) if your browser asks.",
                                    color = TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "2. When finished, tap Open at the bottom, then tap Update.",
                                    color = TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                        Button(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }.onFailure {
                                    statusMessage = "Check your Downloads app or browser notification bar"
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = IndigoCore, contentColor = OnAccent),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            DownloadIcon(tint = OnAccent, size = 15.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Open Downloads Folder", fontWeight = FontWeight.Bold, color = OnAccent)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = { launchApkDownload() }) {
                                Text("Download Again", color = CyanNeon, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            TextButton(onClick = { showUpdateDialog = false }) {
                                Text("Done", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }

    val currentUser = user
                        if (currentUser != null) {
                            InboxScreen(
                                onOpenCalls = { showCallsHub = true },
                                user = currentUser,
                                token = token,
                                friends = friends,
                                groups = groups,
                                stories = stories,
                                unseen = unseen,
                                roomConversations = roomConversations,
                                preloadedChats = preloadedChats,
                                deepAddHandle = deepAddHandle,
                                onClearDeepAdd = { deepAddHandle = "" },
                                onStoriesUpdated = { stories = it },
                                onGroupsUpdated = { groups = it },
                                onUserUpdated = { user = it },
                                onToggleFriendPrefs = { fId, pin, arch, mute, lock ->
                                    if (token.isNotBlank()) {
                                        scope.launch {
                                            val res = SynloApi.updateFriendChatPrefs(token, fId, pin, arch, mute, lock)
                                            if (res.isSuccess) {
                                                runCatching {
                                                    val dash = SynloApi.preloadDashboardData(token)
                                                    applyPreloadedDashboard(dash)
                                                }
                                            } else {
                                                statusMessage = res.exceptionOrNull()?.message ?: "Could not update preference"
                                            }
                                        }
                                    }
                                },
                                onReplyStory = { targetUserId, _, textReply ->
                                    val fr = friends.firstOrNull { it.friendId == targetUserId }
                                    if (fr != null && token.isNotBlank()) {
                                        scope.launch {
                                            SynloApi.sendQuickReplyAndRead(token, fr.dmRoomCode, "Story reply: $textReply", currentUser.id)
                                            statusMessage = "Replied to @${fr.username}"
                                        }
                                    }
                                },
                                availableUpdate = availableUpdate,
                                checkingUpdate = checkingUpdate,
                                activeThemeId = activeThemeId,
                                onSelectTheme = { chosenId ->
                                    activeThemeId = chosenId
                                    prefs.edit().putString("app_theme_id", chosenId).apply()
                                },
                                onShowUpdateDialog = { showUpdateDialog = true },
                                onCheckForUpdates = {
                                    scope.launch { runUpdateCheck(manual = true) }
                                },
                                addingFriend = addingFriend,
                                openingAnon = openingAnonInbox,
                                deletingAccount = deletingAccount,
                                onToast = { statusMessage = it },
                                onAddFriend = { friendHandle, onSuccessClose ->
                                    if (addingFriend) return@InboxScreen
                                    addingFriend = true
                                    scope.launch {
                                        try {
                                            val (f, un) = SynloApi.addFriend(token, friendHandle)
                                            friends = f
                                            unseen = un
                                            f.find { it.username.equals(friendHandle.trimStart('@'), ignoreCase = true) || it.uid == friendHandle.trim() }?.let { added ->
                                                preloadedChats[added.dmRoomCode] = try {
                                                    SynloApi.fetchMessages(added.dmRoomCode)
                                                } catch (_: Exception) {
                                                    emptyList()
                                                }
                                            }
                                            onSuccessClose()
                                            statusMessage = "Added @$friendHandle"
                                        } catch (e: Exception) {
                                            statusMessage = e.message ?: "User not found"
                                        } finally {
                                            addingFriend = false
                                        }
                                    }
                                },
                                onOpenFriend = { f ->
                                    openChatRoom(
                                        ActiveChatTarget(
                                            code = f.dmRoomCode,
                                            title = f.displayName,
                                            badge = "@${f.username}",
                                            isAnon = false,
                                            isUnseen = false,
                                            senderId = f.friendId,
                                            avatarData = f.avatarData,
                                            isGroup = false,
                                            pinnedMessageId = f.pinnedMessageId,
                                            pinnedPreview = f.pinnedPreview,
                                            peerMood = f.moodText,
                                            peerIsOnline = f.isOnline,
                                            peerLastSeen = f.lastSeenAt,
                                            isMuted = f.isMuted,
                                            isPinned = f.isPinned,
                                            isArchived = f.isArchived,
                                            isLocked = f.isLocked,
                                            peerBio = f.bio,
                                            peerUid = f.uid
                                        )
                                    )
                                },
                                onOpenGroup = { g ->
                                    openChatRoom(
                                        ActiveChatTarget(
                                            code = g.code,
                                            title = g.name,
                                            badge = "${g.memberCount} members",
                                            isAnon = false,
                                            isUnseen = false,
                                            senderId = g.createdBy,
                                            avatarData = g.avatarData,
                                            isGroup = true,
                                            pinnedMessageId = g.pinnedMessageId,
                                            pinnedPreview = g.pinnedPreview
                                        )
                                    )
                                },
                                onOpenUnseen = { u ->
                                    openChatRoom(
                                        ActiveChatTarget(
                                            code = u.dmRoomCode,
                                            title = u.displayName,
                                            badge = "@${u.username}",
                                            isAnon = false,
                                            isUnseen = true,
                                            senderId = u.senderId,
                                            avatarData = u.avatarData
                                        )
                                    )
                                },
                                onOpenAnon = { code, onSuccessClose ->
                                    if (openingAnonInbox) return@InboxScreen
                                    openingAnonInbox = true
                                    scope.launch {
                                        try {
                                            val (roomCode, initialMsgs) = SynloApi.openAnonRoom(code)
                                            preloadedChats[roomCode] = initialMsgs
                                            onSuccessClose()
                                            openChatRoom(
                                                ActiveChatTarget(
                                                    code = roomCode,
                                                    title = "Anonymous Room",
                                                    badge = roomCode,
                                                    isAnon = true
                                                )
                                            )
                                        } catch (_: Exception) {
                                            statusMessage = "Could not open room"
                                        } finally {
                                            openingAnonInbox = false
                                        }
                                    }
                                },
                                onUpdateProfile = { newUsername, newBio, newAvatarData, onDone ->
                                    scope.launch {
                                        try {
                                            val updated = SynloApi.updateProfile(token, newUsername, newBio, newAvatarData)
                                            if (updated.uid.isNotBlank()) {
                                                prefs.edit().putString("cached_uid_${updated.id}", updated.uid).apply()
                                            }
                                            user = updated
                                            onDone(null)
                                        } catch (e: Exception) {
                                            onDone(e.message ?: "Failed to update profile")
                                        }
                                    }
                                },
                                onDeleteAccount = { onSuccessClose ->
                                    if (deletingAccount || token.isBlank()) return@InboxScreen
                                    deletingAccount = true
                                    scope.launch {
                                        try {
                                            SynloApi.deleteAccount(token)
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            clearSessionLocalState("account_deleted")
                                            onSuccessClose()
                                            statusMessage = "Account permanently deleted"
                                        } catch (e: Exception) {
                                            statusMessage = e.message ?: "Could not delete account"
                                        } finally {
                                            deletingAccount = false
                                        }
                                    }
                                },
                                onLogout = {
                                    clearSessionLocalState("logout")
                                    statusMessage = "Signed out"
                                }
                            )
                        }
                    }
                    else -> AuthEntryScreen(
                        onPreloadedLoginSuccess = { newToken, dash ->
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            token = newToken
                            prefs.edit().putString("token", newToken).apply()
                            applyPreloadedDashboard(dash)
                        },
                        onNotify = { statusMessage = it },
                        onOpenAnon = { code, setBusy ->
                            setBusy(true)
                            scope.launch {
                                try {
                                    val (roomCode, initialMsgs) = SynloApi.openAnonRoom(code)
                                    preloadedChats[roomCode] = initialMsgs
                                    openChatRoom(
                                        ActiveChatTarget(
                                            code = roomCode,
                                            title = "Anonymous Room",
                                            badge = roomCode,
                                            isAnon = true
                                        )
                                    )
                                } catch (_: Exception) {
                                    statusMessage = "Could not open room"
                                } finally {
                                    setBusy(false)
                                }
                            }
                        }
                    )
                }
            }

            AnimatedVisibility(
                visible = statusMessage != null,
                enter = slideInVertically(tween(240)) { -it } + fadeIn(tween(200)),
                exit = slideOutVertically(tween(200)) { -it } + fadeOut(tween(180)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                if (statusMessage != null) {
                    Surface(
                        color = BgCard,
                        shape = RoundedCornerShape(99.dp),
                        modifier = Modifier
                            .border(1.dp, BorderGlow, RoundedCornerShape(99.dp))
                            .bouncyClick { statusMessage = null }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SparkleIcon(tint = CyanNeon, size = 14.dp)
                            Text(
                                text = statusMessage.orEmpty(),
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        BackHandler(enabled = callManager.phase == CallPhase.CONNECTED && !callManager.isMinimized) {
            callManager.setMinimizedState(true)
        }
        SynloCallOverlay(
            callManager = callManager,
            onAcceptWithPermissions = {
                requestCallStart("__ACCEPT__", "", callManager.isVideoCall)
            },
            onRequestVideoUpgrade = {
                requestCallStart("__VIDEO_UPGRADE_REQ__", "", true)
            },
            onRespondVideoUpgrade = { accept ->
                if (accept) {
                    requestCallStart("__VIDEO_UPGRADE_ACCEPT__", "", true)
                } else {
                    callManager.respondToVideoUpgrade(false)
                }
            }
        )
    }
    }
}

@Composable
private fun FullScreenImagePreviewDialog(
    bitmap: Bitmap,
    title: String = "Photo",
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        var showHud by remember { mutableStateOf(true) }
        var zoomScale by remember(bitmap) { mutableFloatStateOf(1f) }
        var panOffset by remember(bitmap) { mutableStateOf(Offset.Zero) }
        var savedConfirm by remember { mutableStateOf(false) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { showHud = !showHud },
                        onDoubleTap = {
                            if (zoomScale > 1.05f) {
                                zoomScale = 1f
                                panOffset = Offset.Zero
                            } else {
                                zoomScale = 2.5f
                            }
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (zoomScale * zoom).coerceIn(1f, 5f)
                        zoomScale = nextScale
                        if (nextScale > 1.02f) {
                            val maxOffsetX = (size.width * (nextScale - 1f)) / 2f
                            val maxOffsetY = (size.height * (nextScale - 1f)) / 2f
                            panOffset = Offset(
                                x = (panOffset.x + pan.x).coerceIn(-maxOffsetX, maxOffsetX),
                                y = (panOffset.y + pan.y).coerceIn(-maxOffsetY, maxOffsetY)
                            )
                        } else {
                            panOffset = Offset.Zero
                        }
                    }
                }
        ) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = title,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = zoomScale,
                        scaleY = zoomScale,
                        translationX = panOffset.x,
                        translationY = panOffset.y
                    ),
                contentScale = ContentScale.Fit
            )

            if (showHud) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.72f))
                        .statusBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            color = Color.White.copy(alpha = 0.14f),
                            shape = CircleShape,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .clickable { onDismiss() }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                CloseIcon(tint = Color.White, size = 16.dp)
                            }
                        }
                        Column {
                            Text(
                                text = title,
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (zoomScale > 1.05f) String.format(Locale.US, "%.1fx zoom • Double-tap to reset", zoomScale) else "Pinch or double-tap to zoom",
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 11.sp
                            )
                        }
                    }

                    Button(
                        onClick = {
                            try {
                                val filename = "Synlo_${System.currentTimeMillis()}.jpg"
                                val values = ContentValues().apply {
                                    put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                        put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Synlo")
                                    }
                                }
                                val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                                if (uri != null) {
                                    context.contentResolver.openOutputStream(uri)?.use { out ->
                                        bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
                                    }
                                    savedConfirm = true
                                    Toast.makeText(context, "Saved to Gallery (Pictures/Synlo)", Toast.LENGTH_SHORT).show()
                                }
                            } catch (e: Exception) {
                                Toast.makeText(context, "Save failed: ${e.message}", Toast.LENGTH_SHORT).show()
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (savedConfirm) EmeraldLive else IndigoCore,
                            contentColor = OnAccent
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        if (savedConfirm) {
                            CheckIcon(tint = OnAccent, size = 14.dp)
                        } else {
                            DownloadIcon(tint = OnAccent, size = 14.dp)
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (savedConfirm) "Saved" else "Save to Gallery",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = OnAccent
                        )
                    }
                }

                if (zoomScale > 1.05f) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 20.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .clickable {
                                zoomScale = 1f
                                panOffset = Offset.Zero
                            }
                    ) {
                        Text(
                            text = "Reset Zoom (${String.format(Locale.US, "%.1fx", zoomScale)})",
                            color = CyanNeon,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FullScreenVideoPlayerDialog(
    videoUrl: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var localFile by remember(videoUrl) { mutableStateOf<File?>(null) }
    var loadError by remember(videoUrl) { mutableStateOf(false) }
    var savedConfirm by remember(videoUrl) { mutableStateOf(false) }

    LaunchedEffect(videoUrl) {
        loadError = false
        val f = SynloVideoHelper.ensureVideoCached(context, videoUrl)
        if (f != null && f.exists()) {
            localFile = f
        } else {
            loadError = true
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            val readyFile = localFile
            when {
                loadError -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Could not load video", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        TextButton(onClick = onDismiss) {
                            Text("Close", color = CyanNeon, fontSize = 13.sp)
                        }
                    }
                }
                readyFile == null -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(color = CyanNeon, strokeWidth = 2.5.dp, modifier = Modifier.size(34.dp))
                        Text("Loading compressed video...", color = Color(0xFFCBD5E1), fontSize = 13.sp)
                    }
                }
                else -> {
                    androidx.compose.ui.viewinterop.AndroidView(
                        factory = { ctx ->
                            android.widget.VideoView(ctx).apply {
                                val ctrl = android.widget.MediaController(ctx)
                                ctrl.setAnchorView(this)
                                setMediaController(ctrl)
                                setVideoPath(readyFile.absolutePath)
                                setOnPreparedListener { mp ->
                                    mp.isLooping = false
                                    start()
                                }
                            }
                        },
                        onRelease = { vv -> runCatching { vv.stopPlayback() } },
                        modifier = Modifier
                            .fillMaxSize()
                            .align(Alignment.Center)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.72f))
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        color = Color.White.copy(alpha = 0.14f),
                        shape = CircleShape,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .clickable { onDismiss() }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            CloseIcon(tint = Color.White, size = 16.dp)
                        }
                    }
                    Text("Video", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }

                if (readyFile != null) {
                    Button(
                        onClick = {
                            scope.launch {
                                val ok = SynloVideoHelper.saveVideoToGallery(context, readyFile)
                                if (ok) savedConfirm = true
                                android.widget.Toast.makeText(
                                    context,
                                    if (ok) "Video saved to Movies/Synlo" else "Could not save video",
                                    android.widget.Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (savedConfirm) EmeraldLive else IndigoCore,
                            contentColor = OnAccent
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        if (savedConfirm) CheckIcon(tint = OnAccent, size = 14.dp)
                        else DownloadIcon(tint = OnAccent, size = 14.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (savedConfirm) "Saved" else "Save",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = OnAccent
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SynloAvatar(
    avatarData: String,
    seed: String,
    initial: String,
    sizeDp: Int,
    cornerRadiusDp: Int = -1,
    textSizeSp: Int = 16,
    modifier: Modifier = Modifier,
    enablePreview: Boolean = false,
    previewTitle: String = "Profile Photo"
) {
    val shape = if (cornerRadiusDp < 0) CircleShape else RoundedCornerShape(cornerRadiusDp.dp)
    val bmp = rememberDecodedDataUrlBitmap(avatarData)
    var showPreview by remember { mutableStateOf(false) }
    if (showPreview && bmp != null) {
        FullScreenImagePreviewDialog(
            bitmap = bmp,
            title = previewTitle,
            onDismiss = { showPreview = false }
        )
    }
    val clickMod = if (enablePreview && bmp != null) {
        Modifier.clickable { showPreview = true }
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .size(sizeDp.dp)
            .clip(shape)
            .background(avatarBrushFor(seed))
            .then(clickMod),
        contentAlignment = Alignment.Center
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Avatar",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = initial.ifBlank { "S" },
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = textSizeSp.sp
            )
        }
    }
}

@Composable
private fun BootScreen(bootText: String, progress: Float) {
    val infiniteTransition = rememberInfiniteTransition(label = "boot")
    val outerAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(2000, easing = LinearEasing)),
        label = "outerOrbit"
    )
    val innerAngle by infiniteTransition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing)),
        label = "innerOrbit"
    )
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "haloPulse"
    )
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(260, easing = FastOutSlowInEasing),
        label = "progress"
    )

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Surface(
            color = BgGlass,
            shape = RoundedCornerShape(30.dp),
            modifier = Modifier
                .padding(horizontal = 28.dp)
                .fillMaxWidth()
                .border(1.dp, LightCatcherBorder, RoundedCornerShape(30.dp))
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 26.dp, vertical = 34.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(modifier = Modifier.size(104.dp), contentAlignment = Alignment.Center) {
                    val bootPalette = SynloTheme.colors
                    Box(
                        modifier = Modifier
                            .size(92.dp)
                            .scale(pulseScale)
                            .clip(CircleShape)
                            .background(bootPalette.accentPrimary.copy(alpha = 0.25f))
                    )
                    Canvas(modifier = Modifier.size(96.dp).rotate(outerAngle)) {
                        drawArc(
                            brush = Brush.sweepGradient(listOf(bootPalette.accentPrimary, bootPalette.accentTertiary, Color.Transparent)),
                            startAngle = 0f,
                            sweepAngle = 240f,
                            useCenter = false,
                            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                    Canvas(modifier = Modifier.size(76.dp).rotate(innerAngle)) {
                        drawArc(
                            brush = Brush.sweepGradient(listOf(bootPalette.accentTertiary, bootPalette.accentSecondary, Color.Transparent)),
                            startAngle = 90f,
                            sweepAngle = 210f,
                            useCenter = false,
                            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                    BrandHexBadge(sizeDp = 54)
                }

                Spacer(Modifier.height(18.dp))
                Text("SYNLO", color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 3.sp)
                Spacer(Modifier.height(6.dp))
                Text(bootText, color = TextSecondary, fontSize = 13.sp)
                Spacer(Modifier.height(22.dp))
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(99.dp)),
                    color = CyanNeon,
                    trackColor = BgElevated
                )
            }
        }
    }
}

@Composable
private fun OtpSegmentedDisplay(code: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        for (i in 0 until 6) {
            val ch = code.getOrNull(i)?.toString() ?: ""
            val active = i == code.length
            Surface(
                color = BgElevated,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
                    .border(
                        width = if (active) 1.5.dp else 1.dp,
                        color = if (active) CyanNeon else if (ch.isNotEmpty()) IndigoCore else BorderGlass,
                        shape = RoundedCornerShape(14.dp)
                    )
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = if (ch.isNotEmpty()) ch else "•",
                        color = if (ch.isNotEmpty()) TextPrimary else TextMuted,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }



}

@Composable
private fun AuthEntryScreen(
    onPreloadedLoginSuccess: (String, PreloadedDashboard) -> Unit,
    onNotify: (String) -> Unit,
    onOpenAnon: (String, (Boolean) -> Unit) -> Unit
) {
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    var identifier by remember { mutableStateOf("") }
    var contact by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var challengeId by remember { mutableStateOf<String?>(null) }
    var otpCode by remember { mutableStateOf("") }
    var anonCode by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var submitStatusLabel by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            BrandHexBadge(sizeDp = 50)
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Synlo", color = TextPrimary, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                    Surface(
                        color = CyanNeon.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(99.dp),
                        modifier = Modifier.border(1.dp, CyanNeon.copy(alpha = 0.4f), RoundedCornerShape(99.dp))
                    ) {
                        Text(
                            text = "LIVE",
                            color = CyanNeon,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                Text("Encrypted friend channels & ephemeral rooms", color = TextMuted, fontSize = 13.sp)
            }
        }

        Spacer(Modifier.height(22.dp))

        Surface(
            color = BgGlass,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, LightCatcherBorder, RoundedCornerShape(16.dp))
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(5.dp)
            ) {
                val tabs = listOf("Log In", "Sign Up", "Guest Room")
                tabs.forEachIndexed { idx, label ->
                    val selected = tab == idx
                    val pillBg by animateColorAsState(
                        targetValue = if (selected) IndigoCore else Color.Transparent,
                        animationSpec = tween(220),
                        label = "tabBg"
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(pillBg)
                            .bouncyClick(enabled = !submitting) { tab = idx },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = if (selected) OnAccent else TextSecondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        Surface(
            color = BgCard,
            shape = RoundedCornerShape(26.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, LightCatcherBorder, RoundedCornerShape(26.dp))
        ) {
            AnimatedContent(
                targetState = Pair(tab, challengeId != null),
                transitionSpec = { fadeIn(tween(200)).togetherWith(fadeOut(tween(150))) },
                label = "authFormTransition"
            ) { (currentTab, isOtpStep) ->
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    when (currentTab) {
                        2 -> {
                            Text("Instant Anonymous Room", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = "Enter an existing 6-character code or leave blank to generate a fresh room.",
                                color = TextMuted,
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            )
                            OutlinedTextField(
                                value = anonCode,
                                onValueChange = { anonCode = it.uppercase().take(9) },
                                label = { Text("Room Code") },
                                placeholder = { Text("Auto-generate if empty") },
                                singleLine = true,
                                enabled = !submitting,
                                colors = synloFieldColors(),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            GradientActionButton(
                                text = "Enter Room",
                                loading = submitting,
                                onClick = { onOpenAnon(anonCode) { submitting = it } },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        1 -> {
                            if (isOtpStep) {
                                Text("Verify Your Email", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    text = "Enter the 6-digit verification code sent to your inbox.",
                                    color = TextMuted,
                                    fontSize = 12.sp
                                )
                                OtpSegmentedDisplay(code = otpCode)
                                OutlinedTextField(
                                    value = otpCode,
                                    onValueChange = { otpCode = it.filter { ch -> ch.isDigit() }.take(6) },
                                    label = { Text("6-Digit Code") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                    singleLine = true,
                                    enabled = !submitting,
                                    colors = synloFieldColors(),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                GradientActionButton(
                                    text = if (submitting && submitStatusLabel.isNotEmpty()) submitStatusLabel else "Verify & Launch",
                                    loading = submitting,
                                    enabled = otpCode.length == 6,
                                    onClick = {
                                        submitting = true
                                        submitStatusLabel = "Verifying..."
                                        scope.launch {
                                            try {
                                                val (t, u) = SynloApi.verifyRegisterOtp(challengeId!!, otpCode)
                                                submitStatusLabel = "Preloading chats..."
                                                val dash = try {
                                                    SynloApi.preloadDashboardData(t)
                                                } catch (_: Exception) {
                                                    PreloadedDashboard(u, emptyList(), emptyList(), emptyMap())
                                                }
                                                challengeId = null
                                                otpCode = ""
                                                onPreloadedLoginSuccess(t, dash)
                                            } catch (e: Exception) {
                                                onNotify(e.message ?: "Invalid code")
                                            } finally {
                                                submitting = false
                                                submitStatusLabel = ""
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                TextButton(
                                    onClick = { if (!submitting) { challengeId = null; otpCode = "" } },
                                    modifier = Modifier.align(Alignment.CenterHorizontally)
                                ) {
                                    Text("Change email or details", color = TextSecondary, fontSize = 13.sp)
                                }
                            } else {
                                Text("Create Account", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                OutlinedTextField(
                                    value = contact,
                                    onValueChange = { contact = it },
                                    label = { Text("Email Address") },
                                    singleLine = true,
                                    enabled = !submitting,
                                    colors = synloFieldColors(),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = displayName,
                                    onValueChange = { displayName = it },
                                    label = { Text("Display Name") },
                                    placeholder = { Text("Optional") },
                                    singleLine = true,
                                    enabled = !submitting,
                                    colors = synloFieldColors(),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = password,
                                    onValueChange = { password = it },
                                    label = { Text("Password") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    enabled = !submitting,
                                    colors = synloFieldColors(),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                GradientActionButton(
                                    text = "Send Verification Code",
                                    loading = submitting,
                                    onClick = {
                                        submitting = true
                                        scope.launch {
                                            try {
                                                val res = SynloApi.startRegister(contact, displayName, password)
                                                challengeId = res.challengeId
                                                otpCode = ""
                                                onNotify(res.code?.let { "Code: $it" } ?: "Code sent to ${res.contactMasked}")
                                            } catch (e: Exception) {
                                                onNotify(e.message ?: "Check details")
                                            } finally {
                                                submitting = false
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                        else -> {
                            Text("Welcome Back", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            OutlinedTextField(
                                value = identifier,
                                onValueChange = { identifier = it },
                                label = { Text("Username or Email") },
                                singleLine = true,
                                enabled = !submitting,
                                colors = synloFieldColors(),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = password,
                                onValueChange = { password = it },
                                label = { Text("Password") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                enabled = !submitting,
                                colors = synloFieldColors(),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            GradientActionButton(
                                text = if (submitting && submitStatusLabel.isNotEmpty()) submitStatusLabel else "Sign In",
                                loading = submitting,
                                onClick = {
                                    submitting = true
                                    submitStatusLabel = "Signing in..."
                                    scope.launch {
                                        try {
                                            val (t, u) = SynloApi.login(identifier, password)
                                            submitStatusLabel = "Preloading chats..."
                                            val dash = try {
                                                SynloApi.preloadDashboardData(t)
                                            } catch (_: Exception) {
                                                PreloadedDashboard(u, emptyList(), emptyList(), emptyMap())
                                            }
                                            onPreloadedLoginSuccess(t, dash)
                                        } catch (e: Exception) {
                                            onNotify(e.message ?: "Could not sign in")
                                        } finally {
                                            submitting = false
                                            submitStatusLabel = ""
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InboxScreen(
    user: UserProfile,
    token: String,
    friends: List<FriendItem>,
    groups: List<GroupItem>,
    stories: List<StoryItem>,
    unseen: List<UnseenItem>,
    roomConversations: List<ConversationEntity>,
    preloadedChats: Map<String, List<ChatMessage>>,
    deepAddHandle: String = "",
    onClearDeepAdd: () -> Unit = {},
    onStoriesUpdated: (List<StoryItem>) -> Unit = {},
    onGroupsUpdated: (List<GroupItem>) -> Unit = {},
    onUserUpdated: (UserProfile) -> Unit = {},
    onToggleFriendPrefs: (friendId: String, pin: Boolean?, arch: Boolean?, mute: Boolean?, lock: Boolean?) -> Unit = { _, _, _, _, _ -> },
    onReplyStory: (userId: String, username: String, replyText: String) -> Unit = { _, _, _ -> },
    availableUpdate: AppUpdateInfo? = null,
    checkingUpdate: Boolean = false,
    activeThemeId: String = SynloThemes.ObsidianNeon.id,
    onSelectTheme: (String) -> Unit = {},
    onShowUpdateDialog: () -> Unit = {},
    onCheckForUpdates: () -> Unit = {},
    addingFriend: Boolean,
    openingAnon: Boolean,
    deletingAccount: Boolean,
    onToast: (String) -> Unit,
    onOpenCalls: () -> Unit = {},
    onAddFriend: (String, () -> Unit) -> Unit,
    onOpenFriend: (FriendItem) -> Unit,
    onOpenGroup: (GroupItem) -> Unit = {},
    onOpenUnseen: (UnseenItem) -> Unit,
    onOpenAnon: (String, () -> Unit) -> Unit,
    onUpdateProfile: (newUsername: String, newBio: String, newAvatarData: String?, onDone: (String?) -> Unit) -> Unit,
    onDeleteAccount: (() -> Unit) -> Unit,
    onLogout: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var searchQuery by remember { mutableStateOf("") }
    var showAddFriendDialog by remember { mutableStateOf(false) }
    var showAnonDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showQrCardDialog by remember { mutableStateOf(false) }
    var showGroupDialog by remember { mutableStateOf(false) }
    var showCreateStoryDialog by remember { mutableStateOf(false) }
    var showMoodDialog by remember { mutableStateOf(false) }
    var activeStoryUserId by remember { mutableStateOf<String?>(null) }
    var showArchived by remember { mutableStateOf(false) }
    var vaultUnlocked by remember { mutableStateOf(false) }
    var selectedFriendActions by remember { mutableStateOf<FriendItem?>(null) }
    var friendInput by remember { mutableStateOf("") }
    var anonCodeInput by remember { mutableStateOf("") }
    var deleteConfirmText by remember { mutableStateOf("") }
    var deleteLocalError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(deepAddHandle) {
        if (deepAddHandle.isNotBlank()) {
            friendInput = deepAddHandle
            showAddFriendDialog = true
            onClearDeepAdd()
        }
    }

    if (showQrCardDialog) {
        SynloQrCardDialog(
            user = user,
            onDismiss = { showQrCardDialog = false },
            onCopyUid = {
                copyToClipboard(context, "Synlo UID", user.uid)
                onToast("UID copied")
            }
        )
    }
    if (showCreateStoryDialog && token.isNotBlank()) {
        CreateStoryDialog(
            token = token,
            onDismiss = { showCreateStoryDialog = false },
            onCreated = { created -> onStoriesUpdated(listOf(created) + stories) },
            onToast = onToast
        )
    }
    if (showGroupDialog && token.isNotBlank()) {
        CreateOrJoinGroupDialog(
            token = token,
            friends = friends,
            onDismiss = { showGroupDialog = false },
            onDone = { details, updatedGroups ->
                onGroupsUpdated(updatedGroups)
                updatedGroups.firstOrNull { it.code == details.code }?.let { onOpenGroup(it) }
            },
            onToast = onToast
        )
    }
    if (showMoodDialog) {
        MoodPickerDialog(
            currentMood = user.moodText,
            onDismiss = { showMoodDialog = false },
            onSaveMood = { newMood ->
                if (token.isNotBlank()) {
                    scope.launch {
                        if (SynloApi.updatePrivacyMood(token, moodText = newMood)) {
                            onUserUpdated(user.copy(moodText = newMood))
                            onToast(if (newMood.isBlank()) "Mood cleared" else "Mood updated")
                        }
                    }
                }
            }
        )
    }
    val viewingUserId = activeStoryUserId
    if (viewingUserId != null) {
        val uStories = remember(stories, viewingUserId) { stories.filter { it.userId == viewingUserId } }
        if (uStories.isNotEmpty()) {
            StoryViewerDialog(
                token = token,
                myId = user.id,
                userStories = uStories,
                onDismiss = { activeStoryUserId = null },
                onViewed = { sid ->
                    if (token.isNotBlank()) {
                        scope.launch { SynloApi.markStoryViewed(token, sid) }
                        onStoriesUpdated(stories.map { if (it.id == sid) it.copy(seenByMe = true) else it })
                    }
                },
                onDeleteStory = { sid ->
                    if (token.isNotBlank()) {
                        scope.launch {
                            if (SynloApi.deleteStory(token, sid)) {
                                onStoriesUpdated(stories.filterNot { it.id == sid })
                                onToast("Story deleted")
                            }
                        }
                    }
                },
                onReplyDm = onReplyStory
            )
        } else {
            activeStoryUserId = null
        }
    }

    val selFriendMenu = selectedFriendActions
    if (selFriendMenu != null) {
        AlertDialog(
            onDismissRequest = { selectedFriendActions = null },
            containerColor = BgCard,
            titleContentColor = TextPrimary,
            shape = RoundedCornerShape(22.dp),
            title = { Text("@${selFriendMenu.username}", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            onToggleFriendPrefs(selFriendMenu.friendId, !selFriendMenu.isPinned, null, null, null)
                            selectedFriendActions = null
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        PinIcon(tint = CyanNeon, size = 15.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(if (selFriendMenu.isPinned) "Unpin Chat" else "Pin to Top (max 3)", color = TextPrimary)
                    }
                    OutlinedButton(
                        onClick = {
                            onToggleFriendPrefs(selFriendMenu.friendId, null, null, !selFriendMenu.isMuted, null)
                            selectedFriendActions = null
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        BellOffIcon(tint = CyanNeon, size = 15.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(if (selFriendMenu.isMuted) "Unmute Notifications" else "Mute Notifications", color = TextPrimary)
                    }
                    OutlinedButton(
                        onClick = {
                            onToggleFriendPrefs(selFriendMenu.friendId, null, !selFriendMenu.isArchived, null, null)
                            selectedFriendActions = null
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        ArchiveIcon(tint = CyanNeon, size = 15.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(if (selFriendMenu.isArchived) "Unarchive Chat" else "Archive Chat", color = TextPrimary)
                    }
                    OutlinedButton(
                        onClick = {
                            val act = context as? androidx.fragment.app.FragmentActivity
                            val nextLock = !selFriendMenu.isLocked
                            if (act != null) {
                                SynloVaultHelper.authenticateVault(
                                    activity = act,
                                    title = if (nextLock) "Lock @${selFriendMenu.username}" else "Unlock @${selFriendMenu.username}",
                                    subtitle = "Confirm biometrics or PIN",
                                    onSuccess = {
                                        onToggleFriendPrefs(selFriendMenu.friendId, null, null, null, nextLock)
                                        onToast(if (nextLock) "Moved to Locked Vault" else "Unlocked chat")
                                    },
                                    onError = { onToast(it) }
                                )
                            } else {
                                onToggleFriendPrefs(selFriendMenu.friendId, null, null, null, nextLock)
                            }
                            selectedFriendActions = null
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        FingerprintIcon(tint = CyanNeon, size = 15.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(if (selFriendMenu.isLocked) "Unlock from Vault" else "Lock in Privacy Vault", color = TextPrimary)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedFriendActions = null }) { Text("Close", color = CyanNeon) }
            }
        )
    }

    val filteredFriends = remember(friends, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) friends
        else friends.filter {
            it.displayName.lowercase().contains(q) || it.username.lowercase().contains(q) || it.uid.contains(q)
        }
    }

    if (showAddFriendDialog) {
        Dialog(onDismissRequest = { if (!addingFriend) showAddFriendDialog = false }) {
            Surface(
                color = BgCard,
                shape = RoundedCornerShape(26.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, LightCatcherBorder, RoundedCornerShape(26.dp))
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Add a Friend", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        TextButton(enabled = !addingFriend, onClick = { showAddFriendDialog = false }) {
                            Text("Close", color = TextSecondary)
                        }
                    }
                    Text(
                        text = "Enter your friend's @username or 8-digit UID to start a direct encrypted chat.",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = friendInput,
                        onValueChange = { friendInput = it },
                        label = { Text("@username or 8-digit UID") },
                        singleLine = true,
                        enabled = !addingFriend,
                        colors = synloFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    GradientActionButton(
                        text = "Connect Friend",
                        loading = addingFriend,
                        enabled = friendInput.trim().isNotEmpty(),
                        onClick = {
                            val target = friendInput.trim().removePrefix("@")
                            if (target.isNotEmpty()) {
                                onAddFriend(target) {
                                    friendInput = ""
                                    showAddFriendDialog = false
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    if (showAnonDialog) {
        Dialog(onDismissRequest = { if (!openingAnon) showAnonDialog = false }) {
            Surface(
                color = BgCard,
                shape = RoundedCornerShape(26.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, LightCatcherBorder, RoundedCornerShape(26.dp))
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Anonymous Room", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        TextButton(enabled = !openingAnon, onClick = { showAnonDialog = false }) {
                            Text("Close", color = TextSecondary)
                        }
                    }
                    Text(
                        text = "Join a shared room with a code or leave empty to spin up a new ephemeral room.",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = anonCodeInput,
                        onValueChange = { anonCodeInput = it.uppercase().take(9) },
                        label = { Text("Room Code (Optional)") },
                        singleLine = true,
                        enabled = !openingAnon,
                        colors = synloFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    GradientActionButton(
                        text = "Launch Room",
                        loading = openingAnon,
                        onClick = {
                            onOpenAnon(anonCodeInput) {
                                anonCodeInput = ""
                                showAnonDialog = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    if (showSettingsDialog) {
        Dialog(
            onDismissRequest = {
                if (!deletingAccount) {
                    showSettingsDialog = false
                    deleteConfirmText = ""
                    deleteLocalError = null
                }
            }
        ) {
            Surface(
                color = BgCard,
                shape = RoundedCornerShape(26.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, LightCatcherBorder, RoundedCornerShape(26.dp))
            ) {
                Column(
                    modifier = Modifier
                        .padding(20.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    val clipboard = LocalClipboardManager.current
                    var editUsername by remember(user.username) { mutableStateOf(user.username) }
                    var editBio by remember(user.bio) { mutableStateOf(user.bio) }
                    var editAvatarData by remember(user.id, user.avatarData) { mutableStateOf(user.avatarData) }
                    var loadingAvatar by remember { mutableStateOf(false) }
                    var savingProfile by remember { mutableStateOf(false) }
                    var profileMsg by remember { mutableStateOf<String?>(null) }

                    val avatarPicker = rememberLauncherForActivityResult(
                        contract = ActivityResultContracts.GetContent()
                    ) { uri ->
                        if (uri != null) {
                            loadingAvatar = true
                            profileMsg = null
                            scope.launch {
                                try {
                                    val encoded = SynloApi.uriToAvatarDataUrl(context, uri)
                                    if (encoded != null) {
                                        editAvatarData = encoded
                                        profileMsg = "Photo ready — tap Save Profile"
                                    } else {
                                        profileMsg = "Could not load selected photo"
                                    }
                                } catch (_: Exception) {
                                    profileMsg = "Could not load selected photo"
                                } finally {
                                    loadingAvatar = false
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Profile & Security", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = "@${user.username}  •  UID: ${user.uid.ifBlank { "Assigning..." }}",
                                color = CyanNeon,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        TextButton(
                            enabled = !deletingAccount,
                            onClick = {
                                showSettingsDialog = false
                                deleteConfirmText = ""
                                deleteLocalError = null
                            }
                        ) {
                            Text("Done", color = TextSecondary)
                        }
                    }

                    Surface(
                        color = BgElevated,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, BorderGlass, RoundedCornerShape(16.dp))
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                PaletteIcon(tint = CyanNeon, size = 16.dp)
                                Text(
                                    text = "Appearance & Theme",
                                    color = TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                items(SynloThemes.all, key = { "theme_${it.id}" }) { themeItem ->
                                    val selected = themeItem.id == activeThemeId
                                    Surface(
                                        color = themeItem.bgCard,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .width(120.dp)
                                            .border(
                                                width = if (selected) 1.5.dp else 1.dp,
                                                color = if (selected) themeItem.accentTertiary else themeItem.borderGlass,
                                                shape = RoundedCornerShape(14.dp)
                                            )
                                            .clip(RoundedCornerShape(14.dp))
                                            .bouncyClick { onSelectTheme(themeItem.id) }
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                Box(modifier = Modifier.size(20.dp).clip(CircleShape).background(themeItem.brandGradient))
                                                if (selected) CheckIcon(tint = themeItem.accentTertiary, size = 13.dp)
                                            }
                                            Text(themeItem.name, color = themeItem.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Surface(
                        color = BgElevated,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, BorderGlass, RoundedCornerShape(16.dp))
                    ) {
                        var hideLastSeen by remember(user.hideLastSeen) { mutableStateOf(user.hideLastSeen) }
                        var disableReceipts by remember(user.disableReadReceipts) { mutableStateOf(user.disableReadReceipts) }
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Presence & Privacy Controls", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (user.moodText.isNotBlank()) "Mood: ${user.moodText}" else "Live Mood Note: None",
                                    color = TextSecondary,
                                    fontSize = 12.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { showMoodDialog = true }) {
                                    Text("Edit Mood", color = CyanNeon, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text("Hide Online & Last Seen", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Text("Friends won't see your active timestamp", color = TextMuted, fontSize = 10.sp)
                                }
                                Switch(
                                    checked = hideLastSeen,
                                    onCheckedChange = { ch ->
                                        hideLastSeen = ch
                                        onUserUpdated(user.copy(hideLastSeen = ch))
                                        if (token.isNotBlank()) scope.launch { SynloApi.updatePrivacyMood(token, hideLastSeen = ch) }
                                    }
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text("Disable Read Receipts", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Text("Don't turn peer message ticks purple when reading", color = TextMuted, fontSize = 10.sp)
                                }
                                Switch(
                                    checked = disableReceipts,
                                    onCheckedChange = { ch ->
                                        disableReceipts = ch
                                        onUserUpdated(user.copy(disableReadReceipts = ch))
                                        if (token.isNotBlank()) scope.launch { SynloApi.updatePrivacyMood(token, disableReadReceipts = ch) }
                                    }
                                )
                            }
                        }
                    }

                    Surface(
                        color = BgElevated,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, BorderGlass, RoundedCornerShape(16.dp))
                    ) {
                        val spSfx = remember { context.getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE) }
                        var sfxEnabled by remember { mutableStateOf(SynloSfx.isEnabled(context)) }
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    SpeakerIcon(tint = CyanNeon, size = 16.dp)
                                    Column {
                                        Text(
                                            text = "Premium Sound Effects",
                                            color = TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "Message chimes, call hangup/ringback, reaction pops & voice tones",
                                            color = TextMuted,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                                Switch(
                                    checked = sfxEnabled,
                                    onCheckedChange = { checked ->
                                        sfxEnabled = checked
                                        SynloSfx.setEnabled(context, checked)
                                        spSfx.edit().putBoolean("sfx_enabled", checked).apply()
                                        if (checked) {
                                            SynloSfx.play(context, SynloSfxType.MSG_RECEIVED_IN_CHAT)
                                        }
                                    }
                                )
                            }
                            if (sfxEnabled) {
                                OutlinedButton(
                                    onClick = { SynloSfx.play(context, SynloSfxType.NEW_UNREAD_ALERT) },
                                    shape = RoundedCornerShape(11.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = BgCard,
                                        contentColor = CyanNeon
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text("Preview Notification Chime", color = CyanNeon, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }

                    Surface(
                        color = BgElevated,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, BorderGlass, RoundedCornerShape(16.dp))
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                SynloAvatar(
                                    avatarData = editAvatarData,
                                    seed = user.username,
                                    initial = user.displayName.firstOrNull()?.uppercase() ?: "S",
                                    sizeDp = 58,
                                    cornerRadiusDp = 18,
                                    textSizeSp = 22,
                                    enablePreview = true,
                                    previewTitle = user.displayName.ifBlank { user.username },
                                    modifier = Modifier.border(1.5.dp, CyanNeon.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "Profile Picture",
                                        color = TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Surface(
                                            color = IndigoCore.copy(alpha = 0.28f),
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier
                                                .border(1.dp, IndigoCore.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                                                .bouncyClick(enabled = !loadingAvatar && !savingProfile) {
                                                    avatarPicker.launch("image/*")
                                                }
                                        ) {
                                            Text(
                                                text = if (loadingAvatar) "Loading..." else if (editAvatarData.isBlank()) "Set Photo" else "Change",
                                                color = TextPrimary,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                            )
                                        }
                                        if (editAvatarData.isNotBlank()) {
                                            Surface(
                                                color = DangerRed.copy(alpha = 0.16f),
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier
                                                    .border(1.dp, DangerSoft.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                                                    .bouncyClick(enabled = !loadingAvatar && !savingProfile) {
                                                        editAvatarData = ""
                                                        profileMsg = "Photo removed — tap Save Profile"
                                                    }
                                            ) {
                                                Text(
                                                    text = "Remove",
                                                    color = DangerSoft,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "UID: ${user.uid.ifBlank { "—" }}",
                                    color = TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace
                                )
                                Surface(
                                    color = CyanNeon.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.bouncyClick(enabled = user.uid.isNotBlank()) {
                                        clipboard.setText(AnnotatedString(user.uid))
                                        profileMsg = "UID copied to clipboard"
                                    }
                                ) {
                                    Text(
                                        text = "Copy UID",
                                        color = CyanNeon,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                            OutlinedTextField(
                        value = editUsername,
                        onValueChange = { editUsername = it.replace(" ", "").lowercase(); profileMsg = null },
                        singleLine = true,
                        prefix = { Text("@", color = CyanNeon, fontWeight = FontWeight.Bold) },
                        label = { Text("Unique username") },
                        colors = synloFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                            OutlinedTextField(
                        value = editBio,
                        onValueChange = { if (it.length <= 140) editBio = it; profileMsg = null },
                        maxLines = 2,
                        label = { Text("Bio (${editBio.length}/140)") },
                        colors = synloFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                            if (profileMsg != null) {
                                Text(
                                    text = profileMsg!!,
                                    color = if (profileMsg!!.contains("saved", true) || profileMsg!!.contains("copied", true)) CyanNeon else Color(0xFFF87171),
                                    fontSize = 12.sp
                                )
                            }
                            Button(
                                enabled = !savingProfile && !loadingAvatar && editUsername.trim().length >= 3,
                                onClick = {
                                    savingProfile = true
                                    profileMsg = null
                                    val avatarPayload = if (editAvatarData != user.avatarData) editAvatarData else null
                                    onUpdateProfile(editUsername, editBio, avatarPayload) { err ->
                                        savingProfile = false
                                        profileMsg = err ?: "Profile saved"
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(if (savingProfile) "Saving..." else "Save Profile")
                            }
                        }
                    }

                    Surface(
                        color = BgElevated,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, BorderGlass, RoundedCornerShape(16.dp))
                    ) {
                        val spSfx = remember { context.getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE) }
                        var sfxEnabled by remember { mutableStateOf(SynloSfx.isEnabled(context)) }
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    SpeakerIcon(tint = CyanNeon, size = 16.dp)
                                    Column {
                                        Text(
                                            text = "Premium Sound Effects",
                                            color = TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "Message chimes, call hangup/ringback, reaction pops & voice tones",
                                            color = TextMuted,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                                Switch(
                                    checked = sfxEnabled,
                                    onCheckedChange = { checked ->
                                        sfxEnabled = checked
                                        SynloSfx.setEnabled(context, checked)
                                        spSfx.edit().putBoolean("sfx_enabled", checked).apply()
                                        if (checked) {
                                            SynloSfx.play(context, SynloSfxType.MSG_RECEIVED_IN_CHAT)
                                        }
                                    }
                                )
                            }
                            if (sfxEnabled) {
                                OutlinedButton(
                                    onClick = { SynloSfx.play(context, SynloSfxType.NEW_UNREAD_ALERT) },
                                    shape = RoundedCornerShape(11.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = BgCard,
                                        contentColor = CyanNeon
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text("Preview Notification Chime", color = CyanNeon, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }

                    Surface(
                        color = BgElevated,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, BorderGlass, RoundedCornerShape(16.dp))
                    ) {
                        val nm = remember { context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager }
                        val pm = remember { context.getSystemService(Context.POWER_SERVICE) as PowerManager }
                        val spSettings = remember { context.getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE) }
                        val fullScreenGranted = if (Build.VERSION.SDK_INT >= 34) nm.canUseFullScreenIntent() else true
                        val batteryUnrestricted = pm.isIgnoringBatteryOptimizations(context.packageName)
                        var keepBgSocket by remember { mutableStateOf(spSettings.getBoolean("keep_bg_socket", false)) }
                        var fcmSynced by remember(user.id) { mutableStateOf(spSettings.getBoolean("fcm_synced_${user.id}", false)) }
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Anytime Calls & Alerts",
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Allow lock-screen ringing and unrestricted background wake so calls arrive even when Synlo is closed or screen is off.",
                                color = TextMuted,
                                fontSize = 11.sp
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (Build.VERSION.SDK_INT >= 34) {
                                    Surface(
                                        color = if (fullScreenGranted) EmeraldLive.copy(alpha = 0.16f) else CyanNeon.copy(alpha = 0.16f),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .border(
                                                1.dp,
                                                if (fullScreenGranted) EmeraldLive.copy(alpha = 0.45f) else CyanNeon.copy(alpha = 0.45f),
                                                RoundedCornerShape(10.dp)
                                            )
                                            .bouncyClick {
                                                runCatching {
                                                    context.startActivity(
                                                        Intent(
                                                            Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                                                            Uri.parse("package:${context.packageName}")
                                                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    )
                                                }
                                            }
                                    ) {
                                        Text(
                                            text = if (fullScreenGranted) "Lockscreen: ON" else "Allow Lockscreen",
                                            color = if (fullScreenGranted) EmeraldLive else CyanNeon,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
                                        )
                                    }
                                }
                                Surface(
                                    color = if (batteryUnrestricted) EmeraldLive.copy(alpha = 0.16f) else CyanNeon.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .border(
                                            1.dp,
                                            if (batteryUnrestricted) EmeraldLive.copy(alpha = 0.45f) else CyanNeon.copy(alpha = 0.45f),
                                            RoundedCornerShape(10.dp)
                                        )
                                        .bouncyClick {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                )
                                            }
                                        }
                                ) {
                                    Text(
                                        text = if (batteryUnrestricted) "Battery: Unrestricted" else "Unrestrict Battery",
                                        color = if (batteryUnrestricted) EmeraldLive else CyanNeon,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = "Keep Live Socket in Background",
                                        color = TextPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = if (fcmSynced) "Push Wake: Active • Toggle for Xiaomi/Vivo/Oppo reliability" else "Syncing Push Wake...",
                                        color = if (fcmSynced) EmeraldLive else TextMuted,
                                        fontSize = 10.sp
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (!fcmSynced) {
                                        Surface(
                                            color = CyanNeon.copy(alpha = 0.16f),
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier
                                                .border(1.dp, CyanNeon.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                                .bouncyClick {
                                                    val tok = spSettings.getString("token", "").orEmpty()
                                                    SynloApplication.syncFcmToken(context, tok, user.id)
                                                    scope.launch {
                                                        delay(1800L)
                                                        fcmSynced = spSettings.getBoolean("fcm_synced_${user.id}", false)
                                                    }
                                                }
                                        ) {
                                            Text(
                                                text = "Sync",
                                                color = CyanNeon,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                            )
                                        }
                                    }
                                    Switch(
                                        checked = keepBgSocket,
                                        onCheckedChange = { checked ->
                                            keepBgSocket = checked
                                            spSettings.edit().putBoolean("keep_bg_socket", checked).apply()
                                            val tok = spSettings.getString("token", "").orEmpty()
                                            if (checked && tok.isNotBlank()) {
                                                SynloNotificationService.start(context, user.id, tok)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    Surface(
                        color = BgElevated,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, BorderGlass, RoundedCornerShape(14.dp))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "App Updates",
                                    color = TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (availableUpdate != null)
                                        "New v${availableUpdate.versionName} available \u2022 On v${BuildConfig.VERSION_NAME}"
                                    else
                                        "Current: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                                    color = if (availableUpdate != null) EmeraldLive else TextMuted,
                                    fontSize = 11.sp
                                )
                            }
                            Surface(
                                color = if (availableUpdate != null) EmeraldLive.copy(alpha = 0.2f) else CyanNeon.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .border(
                                        1.dp,
                                        if (availableUpdate != null) EmeraldLive.copy(alpha = 0.5f) else CyanNeon.copy(alpha = 0.45f),
                                        RoundedCornerShape(10.dp)
                                    )
                                    .bouncyClick(enabled = !checkingUpdate) {
                                        if (availableUpdate != null) {
                                            showSettingsDialog = false
                                            onShowUpdateDialog()
                                        } else {
                                            onCheckForUpdates()
                                        }
                                    }
                            ) {
                                Text(
                                    text = when {
                                        checkingUpdate -> "Checking..."
                                        availableUpdate != null -> "Update"
                                        else -> "Check"
                                    },
                                    color = if (availableUpdate != null) EmeraldLive else CyanNeon,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        color = BgElevated,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, BorderGlass, RoundedCornerShape(14.dp))
                            .bouncyClick(enabled = !deletingAccount) {
                                showSettingsDialog = false
                                onLogout()
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Sign Out of Device", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text("Log Out", color = CyanNeon, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    Surface(
                        color = DangerRed.copy(alpha = 0.11f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, DangerSoft.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Delete Account Permanently",
                                color = DangerSoft,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                            Text(
                                text = "Permanently erases your profile, sessions, friends list, and message requests. This cannot be undone.",
                                color = TextSecondary,
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            )
                            OutlinedTextField(
                                value = deleteConfirmText,
                                onValueChange = {
                                    deleteConfirmText = it
                                    deleteLocalError = null
                                },
                                label = { Text("Type DELETE to confirm") },
                                placeholder = { Text("DELETE") },
                                singleLine = true,
                                enabled = !deletingAccount,
                                colors = synloFieldColors(),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (deleteLocalError != null) {
                                Text(
                                    text = deleteLocalError!!,
                                    color = DangerSoft,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            GradientActionButton(
                                text = "Permanently Delete Account",
                                loading = deletingAccount,
                                danger = true,
                                onClick = {
                                    if (deleteConfirmText.trim().uppercase() != "DELETE") {
                                        deleteLocalError = "Type DELETE to confirm permanent deletion."
                                    } else {
                                        onDeleteAccount {
                                            showSettingsDialog = false
                                            deleteConfirmText = ""
                                            deleteLocalError = null
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }

    val convByRoom = remember(roomConversations) {
        roomConversations.associateBy { it.roomCode }
    }
    val unreadCountByRoom = remember(filteredFriends, convByRoom, preloadedChats.size, user.id) {
        filteredFriends.associate { friend ->
            val conv = convByRoom[friend.dmRoomCode]
            val count = conv?.unreadCount ?: run {
                val msgs = preloadedChats[friend.dmRoomCode].orEmpty()
                msgs.count { m ->
                    m.senderId != user.id && !m.deletedForAll && m.deliveryState != DeliveryState.SEEN
                }
            }
            friend.dmRoomCode to count
        }
    }
    val unreadChatsTotal = remember(unreadCountByRoom) {
        unreadCountByRoom.values.count { it > 0 }
    }
    val sortedFriends = remember(filteredFriends, unreadCountByRoom, convByRoom, preloadedChats.size) {
        filteredFriends.sortedWith(
            compareByDescending<FriendItem> { it.isPinned || (convByRoom[it.dmRoomCode]?.isPinned == true) }
                .thenByDescending { (unreadCountByRoom[it.dmRoomCode] ?: 0) > 0 }
                .thenByDescending { convByRoom[it.dmRoomCode]?.lastTimestamp ?: 0L }
                .thenByDescending { preloadedChats[it.dmRoomCode]?.lastOrNull()?.createdAt.orEmpty() }
        )
    }
    val lockedFriends = remember(sortedFriends, convByRoom) {
        sortedFriends.filter { it.isLocked || (convByRoom[it.dmRoomCode]?.isLocked == true) }
    }
    val archivedFriends = remember(sortedFriends, convByRoom) {
        sortedFriends.filter { (it.isArchived || (convByRoom[it.dmRoomCode]?.isArchived == true)) && !(it.isLocked || (convByRoom[it.dmRoomCode]?.isLocked == true)) }
    }
    val regularFriends = remember(sortedFriends, convByRoom) {
        sortedFriends.filter { !(it.isArchived || (convByRoom[it.dmRoomCode]?.isArchived == true)) && !(it.isLocked || (convByRoom[it.dmRoomCode]?.isLocked == true)) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (availableUpdate != null) {
                item(key = "update_pill") {
                    Surface(
                        color = IndigoCore.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, CyanNeon.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                            .bouncyClick { onShowUpdateDialog() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    SparkleIcon(tint = CyanNeon, size = 14.dp)
                                    Text(
                                        text = "Synlo v${availableUpdate.versionName} is ready",
                                        color = TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = "Tap to update in 2 simple steps",
                                    color = CyanNeon,
                                    fontSize = 11.sp
                                )
                            }
                            Surface(
                                color = IndigoCore,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = "Update",
                                    color = OnAccent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
            item {
                Surface(
                    color = BgGlass,
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, LightCatcherBorder, RoundedCornerShape(22.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier.bouncyClick {
                                    deleteConfirmText = ""
                                    deleteLocalError = null
                                    showSettingsDialog = true
                                }
                            ) {
                                SynloAvatar(
                                    avatarData = user.avatarData,
                                    seed = user.username,
                                    initial = user.displayName.firstOrNull()?.uppercase() ?: "S",
                                    sizeDp = 46,
                                    cornerRadiusDp = 15,
                                    textSizeSp = 18,
                                    modifier = Modifier.border(1.dp, LightCatcherBorder, RoundedCornerShape(15.dp))
                                )
                                Box(
                                    modifier = Modifier
                                        .size(11.dp)
                                        .align(Alignment.BottomEnd)
                                        .clip(CircleShape)
                                        .background(BgVoid)
                                        .padding(2.dp)
                                        .clip(CircleShape)
                                        .background(EmeraldLive)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                            text = "@${user.username}",
                            color = TextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (user.bio.isNotBlank()) {
                            Text(
                                text = user.bio,
                                color = TextSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 1.dp)
                            )
                        }
                        Row(
                            modifier = Modifier.padding(top = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = VioletGlow.copy(alpha = 0.26f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.bouncyClick(enabled = user.uid.isNotBlank()) {
                                    copyToClipboard(context, "Synlo UID", user.uid)
                                    onToast("Copied UID: ${user.uid}")
                                }
                            ) {
                                Text(
                                    text = "UID ${user.uid.ifBlank { "..." }}",
                                    color = TextPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    maxLines = 1
                                )
                            }
                            Surface(
                                color = CyanNeon.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.bouncyClick {
                                    copyToClipboard(context, "Synlo Handle", "@${user.username}")
                                    onToast("Copied @${user.username}")
                                }
                            ) {
                                Text(
                                    text = "Copy @handle",
                                    color = CyanNeon,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    maxLines = 1
                                )
                            }
                        }
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = BgElevated,
                                shape = RoundedCornerShape(13.dp),
                                modifier = Modifier
                                    .size(38.dp)
                                    .border(1.dp, BorderGlass, RoundedCornerShape(13.dp))
                                    .clip(RoundedCornerShape(13.dp))
                                    .bouncyClick { showQrCardDialog = true }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    QrCodeIcon(tint = CyanNeon, size = 17.dp)
                                }
                            }
                            Surface(
                                color = IndigoCore.copy(alpha = 0.24f),
                                shape = RoundedCornerShape(13.dp),
                                modifier = Modifier
                                    .size(38.dp)
                                    .border(1.dp, IndigoCore.copy(alpha = 0.55f), RoundedCornerShape(13.dp))
                                    .clip(RoundedCornerShape(13.dp))
                                    .bouncyClick { onOpenCalls() }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    PhoneIcon(tint = TextPrimary, size = 17.dp)
                                }
                            }
                            Surface(
                                color = BgElevated,
                                shape = RoundedCornerShape(13.dp),
                                modifier = Modifier
                                    .size(38.dp)
                                    .border(1.dp, LightCatcherBorder, RoundedCornerShape(13.dp))
                                    .clip(RoundedCornerShape(13.dp))
                                    .bouncyClick {
                                        deleteConfirmText = ""
                                        deleteLocalError = null
                                        showSettingsDialog = true
                                    }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    SettingsGearIcon(tint = TextPrimary)
                                }
                            }
                        }
                    }
                }
            }

            item {
                Surface(
                    color = BgGlass,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, BorderGlass, RoundedCornerShape(16.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SearchIcon(tint = TextMuted)
                        Box(modifier = Modifier.weight(1f)) {
                            if (searchQuery.isEmpty()) {
                                Text("Search friends or @handles...", color = TextMuted, fontSize = 14.sp)
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = TextStyle(color = TextPrimary, fontSize = 14.sp),
                                cursorBrush = SolidColor(CyanNeon),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            Text(
                                text = "Clear",
                                color = CyanNeon,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.bouncyClick { searchQuery = "" }
                            )
                        }
                    }
                }
            }

            if (searchQuery.isEmpty()) {
                item(key = "stories_strip") {
                    StoriesAndNotesStrip(
                        me = user,
                        friends = friends,
                        stories = stories,
                        onOpenCreateStory = { showCreateStoryDialog = true },
                        onOpenStoryUser = { uid -> activeStoryUserId = uid },
                        onOpenMoodPicker = { showMoodDialog = true }
                    )
                }
            }

            if (lockedFriends.isNotEmpty() && searchQuery.isEmpty()) {
                item(key = "locked_vault_header") {
                    Surface(
                        color = BgCard,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, BorderGlow.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                            .bouncyClick {
                                if (vaultUnlocked) {
                                    vaultUnlocked = false
                                } else {
                                    val act = context as? androidx.fragment.app.FragmentActivity
                                    if (act != null) {
                                        SynloVaultHelper.authenticateVault(
                                            activity = act,
                                            title = "Locked Chats Vault",
                                            subtitle = "Verify biometrics or PIN to reveal ${lockedFriends.size} chats",
                                            onSuccess = { vaultUnlocked = true },
                                            onError = { onToast(it) }
                                        )
                                    } else {
                                        vaultUnlocked = true
                                    }
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                FingerprintIcon(tint = CyanNeon, size = 18.dp)
                                Text(
                                    text = if (vaultUnlocked) "Locked Chats (${lockedFriends.size}) • Tap to hide" else "Locked Chats (${lockedFriends.size})",
                                    color = TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(if (vaultUnlocked) "HIDE" else "UNLOCK", color = CyanNeon, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                if (vaultUnlocked) {
                    items(lockedFriends, key = { "vault_${it.friendId}" }) { f ->
                        Surface(
                            color = BgElevated,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, BorderGlow, RoundedCornerShape(16.dp))
                                .clip(RoundedCornerShape(16.dp))
                                .bouncyClick { onOpenFriend(f) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    SynloAvatar(f.avatarData, f.username, f.displayName.firstOrNull()?.uppercase() ?: "S", 38, 12, 15)
                                    Column {
                                        Text(f.displayName, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        Text("Locked • Hold to manage", color = CyanNeon, fontSize = 11.sp)
                                    }
                                }
                                TextButton(onClick = { selectedFriendActions = f }) {
                                    Text("Manage", color = CyanNeon, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }

            if (groups.isNotEmpty()) {
                item(key = "groups_hdr") {
                    Text(
                        text = "GROUPS (${groups.size})",
                        color = TextMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                items(groups, key = { "grp_${it.code}" }) { g ->
                    val conv = convByRoom[g.code]
                    Surface(
                        color = BgCard,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, LightCatcherBorder, RoundedCornerShape(18.dp))
                            .clip(RoundedCornerShape(18.dp))
                            .bouncyClick { onOpenGroup(g) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.weight(1f)) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(15.dp))
                                        .background(IndigoCore.copy(alpha = 0.24f))
                                        .border(1.dp, CyanNeon.copy(alpha = 0.4f), RoundedCornerShape(15.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    GroupIcon(tint = CyanNeon, size = 20.dp)
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(g.name, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = conv?.lastMessage?.takeIf { it.isNotBlank() } ?: "${g.memberCount} members • ${g.code}",
                                        color = TextMuted,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if ((conv?.unreadCount ?: 0) > 0) {
                                Surface(color = IndigoCore, shape = CircleShape) {
                                    Text(
                                        text = conv!!.unreadCount.toString(),
                                        color = OnAccent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (unseen.isNotEmpty()) {
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 2.dp)
                    ) {
                        Text(
                            text = "MESSAGE REQUESTS",
                            color = CyanNeon,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                        Surface(
                            color = CyanNeon.copy(alpha = 0.18f),
                            shape = CircleShape
                        ) {
                            Text(
                                text = unseen.size.toString(),
                                color = CyanNeon,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                items(unseen, key = { it.senderId }) { req ->
                    Surface(
                        color = BgCard,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, BorderGlow, RoundedCornerShape(18.dp))
                            .clip(RoundedCornerShape(18.dp))
                            .bouncyClick { onOpenUnseen(req) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SynloAvatar(
                                avatarData = req.avatarData,
                                seed = req.username,
                                initial = req.displayName.firstOrNull()?.uppercase() ?: "?",
                                sizeDp = 42,
                                cornerRadiusDp = 14,
                                textSizeSp = 16,
                                enablePreview = true,
                                previewTitle = req.displayName
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = req.displayName,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = req.preview.ifBlank { "Sent you a message" },
                                    color = TextSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Surface(
                                color = CyanNeon.copy(alpha = 0.18f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = "REVIEW",
                                    color = CyanNeon,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.8.sp,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    Text(
                        text = "DIRECT CHANNELS (${sortedFriends.size})",
                        color = TextMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                    if (unreadChatsTotal > 0) {
                        Surface(
                            color = CyanNeon.copy(alpha = 0.18f),
                            shape = CircleShape,
                            modifier = Modifier.border(1.dp, CyanNeon.copy(alpha = 0.45f), CircleShape)
                        ) {
                            Text(
                                text = "$unreadChatsTotal UNREAD",
                                color = CyanNeon,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.6.sp,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            if (filteredFriends.isEmpty()) {
                item {
                    Surface(
                        color = BgGlass,
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, BorderGlass, RoundedCornerShape(22.dp))
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            BrandHexBadge(sizeDp = 44)
                            Text(
                                text = if (searchQuery.isEmpty()) "Your channel list is clear" else "No matching friends",
                                color = TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (searchQuery.isEmpty()) "Tap + Add Friend below or launch an Anonymous Room to start chatting." else "Try a different name or @handle.",
                                color = TextMuted,
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                items(regularFriends, key = { it.friendId }) { f ->
                    val unreadMsgsCount = unreadCountByRoom[f.dmRoomCode] ?: 0
                    val hasUnread = unreadMsgsCount > 0
                    val conv = convByRoom[f.dmRoomCode]
                    val lastCachedMsg = preloadedChats[f.dmRoomCode]?.lastOrNull()
                    val rawPreviewSubtitle = when {
                        conv != null && conv.lastMessage.isNotBlank() -> conv.lastMessage
                        lastCachedMsg == null -> "@${f.username}"
                        lastCachedMsg.deletedForAll -> "This message was deleted"
                        lastCachedMsg.audioData.isNotBlank() -> "Voice message"
                        lastCachedMsg.content.isNotBlank() -> lastCachedMsg.content
                        lastCachedMsg.imageData.isNotBlank() -> "Photo"
                        else -> "@${f.username}"
                    }
                    val previewSubtitle = if (rawPreviewSubtitle.startsWith("synlo_e2ee:v1:")) "New message" else rawPreviewSubtitle
                    val lastSenderId = conv?.lastMessageSenderId?.ifBlank { lastCachedMsg?.senderId.orEmpty() }
                        ?: lastCachedMsg?.senderId.orEmpty()
                    val lastTickState = when {
                        conv != null && conv.lastMessageSenderId.isNotBlank() ->
                            SynloRepository.statusToDeliveryState(conv.lastMessageState)
                        else -> lastCachedMsg?.deliveryState ?: DeliveryState.DELIVERED
                    }
                    val isPinnedRow = f.isPinned || (conv?.isPinned == true)
                    val isMutedRow = f.isMuted || (conv?.isMuted == true)
                    Surface(
                        color = if (hasUnread) BgElevated else BgCard,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                if (hasUnread) SolidColor(BorderGlow) else LightCatcherBorder,
                                RoundedCornerShape(18.dp)
                            )
                            .clip(RoundedCornerShape(18.dp))
                            .pointerInput(f.friendId) {
                                detectTapGestures(
                                    onTap = { onOpenFriend(f) },
                                    onLongPress = { selectedFriendActions = f }
                                )
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box {
                                SynloAvatar(
                                    avatarData = f.avatarData,
                                    seed = f.username,
                                    initial = f.displayName.firstOrNull()?.uppercase() ?: "S",
                                    sizeDp = 44,
                                    cornerRadiusDp = 15,
                                    textSizeSp = 17,
                                    enablePreview = true,
                                    previewTitle = f.displayName
                                )
                                if (f.isOnline) {
                                    Box(
                                        modifier = Modifier
                                            .size(11.dp)
                                            .align(Alignment.BottomEnd)
                                            .clip(CircleShape)
                                            .background(BgCard)
                                            .padding(2.dp)
                                            .clip(CircleShape)
                                            .background(EmeraldLive)
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(
                                        text = f.displayName,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 15.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (isPinnedRow) PinIcon(tint = CyanNeon, size = 12.dp)
                                    if (isMutedRow) BellOffIcon(tint = TextMuted, size = 12.dp)
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    if (lastSenderId == user.id) {
                                        MessageTicksIcon(state = lastTickState)
                                    }
                                    Text(
                                        text = previewSubtitle,
                                        color = if (hasUnread) TextPrimary else TextMuted,
                                        fontWeight = if (hasUnread) FontWeight.SemiBold else FontWeight.Normal,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (hasUnread) {
                                    Surface(
                                        color = IndigoCore,
                                        shape = CircleShape
                                    ) {
                                        Text(
                                            text = if (unreadMsgsCount > 99) "99+" else unreadMsgsCount.toString(),
                                            color = OnAccent,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 11.sp,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                                Surface(
                                    color = IndigoCore.copy(alpha = 0.20f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.border(1.dp, IndigoCore.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                ) {
                                    Text(
                                        text = "Open",
                                        color = CyanNeon,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (archivedFriends.isNotEmpty()) {
                item(key = "archived_toggle") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { showArchived = !showArchived }
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ArchiveIcon(tint = TextMuted, size = 14.dp)
                            Text("Archived Chats (${archivedFriends.size})", color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Text(if (showArchived) "Hide" else "Show", color = CyanNeon, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (showArchived) {
                    items(archivedFriends, key = { "arch_${it.friendId}" }) { f ->
                        Surface(
                            color = BgCard,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, BorderGlass, RoundedCornerShape(16.dp))
                                .pointerInput(f.friendId) {
                                    detectTapGestures(onTap = { onOpenFriend(f) }, onLongPress = { selectedFriendActions = f })
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(f.displayName, color = TextSecondary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                Text("Hold to unarchive", color = TextMuted, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }

        Surface(
            color = BgGlass,
            shape = RoundedCornerShape(99.dp),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 14.dp, vertical = 14.dp)
                .border(1.dp, LightCatcherBorder, RoundedCornerShape(99.dp))
        ) {
            Row(
                modifier = Modifier.padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(BrandGradient)
                        .bouncyClick { showAddFriendDialog = true }
                        .padding(horizontal = 14.dp, vertical = 11.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PlusIcon(tint = OnAccent)
                        Text(
                            text = "Friend",
                            color = OnAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(BgElevated)
                        .border(1.dp, BorderGlass, RoundedCornerShape(99.dp))
                        .bouncyClick { showGroupDialog = true }
                        .padding(horizontal = 14.dp, vertical = 11.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        GroupIcon(tint = CyanNeon, size = 15.dp)
                        Text(
                            text = "Group",
                            color = TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(BgElevated)
                        .border(1.dp, BorderGlass, RoundedCornerShape(99.dp))
                        .bouncyClick { showAnonDialog = true }
                        .padding(horizontal = 13.dp, vertical = 11.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        GhostMaskIcon(tint = CyanNeon)
                        Text(
                            text = "Anon",
                            color = TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatScreen(
    target: ActiveChatTarget,
    myId: String,
    authToken: String,
    pagedMessagesFlow: kotlinx.coroutines.flow.Flow<androidx.paging.PagingData<MessageEntity>>,
    onlineCount: Int,
    peerTypingName: String? = null,
    unseenBusy: Boolean,
    friends: List<FriendItem> = emptyList(),
    groups: List<GroupItem> = emptyList(),
    onTypingChanged: (Boolean) -> Unit = {},
    onToast: (String) -> Unit,
    onTargetUpdated: (ActiveChatTarget) -> Unit = {},
    onGroupUpdated: (List<GroupItem>) -> Unit = {},
    onToggleFriendPrefs: (friendId: String, pin: Boolean?, arch: Boolean?, mute: Boolean?, lock: Boolean?) -> Unit = { _, _, _, _, _ -> },
    onForwardToRoom: (roomCode: String, title: String, msg: ChatMessage) -> Unit = { _, _, _ -> },
    onDeleteMessage: (ChatMessage, String) -> Unit = { _, _ -> },
    onReactMessage: (ChatMessage, String) -> Unit = { _, _ -> },
    onBack: () -> Unit,
    onSend: (String, String, String, Long, String, ReplyPreview?, String, String, Long, Boolean, Boolean) -> Unit,
    onStartCall: (Boolean) -> Unit = {},
    onUnseenAction: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember { SynloRepository.get(context.applicationContext) }
    val listState = rememberLazyListState()
    val pagedItems = pagedMessagesFlow.collectAsLazyPagingItems()
    var inputText by remember { mutableStateOf("") }
    var wasTypingSent by remember(target.code) { mutableStateOf(false) }
    var pendingImages by remember { mutableStateOf<List<String>>(emptyList()) }
    var previewImageBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var previewVideoUrl by remember { mutableStateOf<String?>(null) }
    var videoUploadBusy by remember(target.code) { mutableStateOf(false) }
    var videoProgress by remember(target.code) { mutableFloatStateOf(0f) }
    var videoStageLabel by remember(target.code) { mutableStateOf("") }
    var disappearTtlMs by remember(target.code) {
        mutableLongStateOf(SynloRepository.getRoomDisappearTtlMs(context, target.code))
    }
    var showDisappearDialog by remember { mutableStateOf(false) }
    var selectedMessageForDelete by remember { mutableStateOf<ChatMessage?>(null) }
    var replyTarget by remember(target.code) { mutableStateOf<ReplyPreview?>(null) }
    var viewOnceMode by remember(target.code) { mutableStateOf(false) }
    var editTargetMsg by remember { mutableStateOf<ChatMessage?>(null) }
    var editMsgInput by remember { mutableStateOf("") }
    var forwardTargetMsg by remember { mutableStateOf<ChatMessage?>(null) }
    var viewOnceOpeningMsg by remember { mutableStateOf<ChatMessage?>(null) }
    var showProfileHubDialog by remember { mutableStateOf(false) }
    var sharedMediaList by remember { mutableStateOf<List<MessageEntity>>(emptyList()) }
    var searchBarOpen by remember(target.code) { mutableStateOf(false) }
    var searchMsgQuery by remember(target.code) { mutableStateOf("") }
    var searchMatchIds by remember(target.code) { mutableStateOf<List<String>>(emptyList()) }
    var searchMatchCursor by remember(target.code) { mutableIntStateOf(0) }
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(showProfileHubDialog, target.code) {
        if (showProfileHubDialog) {
            sharedMediaList = repo.getRoomSharedMedia(target.code)
        }
    }

    LaunchedEffect(searchBarOpen, searchMsgQuery, target.code) {
        if (searchBarOpen && searchMsgQuery.isNotBlank()) {
            val hits = repo.searchRoomMessages(target.code, searchMsgQuery)
            searchMatchIds = hits.map { it.id }
            searchMatchCursor = 0
            val firstHitId = searchMatchIds.firstOrNull()
            if (firstHitId != null) {
                for (i in 0 until pagedItems.itemCount) {
                    if (pagedItems.peek(i)?.id == firstHitId) {
                        listState.animateScrollToItem(i)
                        break
                    }
                }
            }
        } else {
            searchMatchIds = emptyList()
            searchMatchCursor = 0
        }
    }

    LaunchedEffect(target.code, disappearTtlMs) {
        while (disappearTtlMs > 0L) {
            repo.purgeExpiredTextInRoom(target.code, disappearTtlMs)
            delay(if (disappearTtlMs <= 60_000L) 5_000L else 25_000L)
        }
    }

    // Voice note recording & playback states
    var isRecordingVoice by remember(target.code) { mutableStateOf(false) }
    var recordStartMs by remember { mutableLongStateOf(0L) }
    var recordElapsedMs by remember { mutableLongStateOf(0L) }
    val recordedSamples = remember { mutableStateListOf<Int>() }
    var activeRecorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var activeRecordFile by remember { mutableStateOf<File?>(null) }

    var playingMsgId by remember(target.code) { mutableStateOf<String?>(null) }
    var isAudioPlaying by remember(target.code) { mutableStateOf(false) }
    var playProgressMs by remember(target.code) { mutableLongStateOf(0L) }
    var playDurationMs by remember(target.code) { mutableLongStateOf(0L) }
    var playbackSpeed by remember { mutableFloatStateOf(1f) }
    var activePlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    fun setReplyFor(m: ChatMessage) {
        if (m.deletedForAll) return
        val pv = when {
            m.audioData.isNotBlank() -> "Voice (${formatVoiceDuration(m.audioDurationMs)})"
            m.videoUrl.isNotBlank() -> "Video (${formatVoiceDuration(m.videoDurationMs)})"
            m.imageData.isNotBlank() && m.content.isBlank() -> "Photo"
            else -> m.content.take(90)
        }
        replyTarget = ReplyPreview(id = m.id, sender = m.senderName, preview = pv)
    }

    fun releaseVoicePlayer() {
        runCatching { activePlayer?.stop() }
        runCatching { activePlayer?.release() }
        activePlayer = null
        playingMsgId = null
        isAudioPlaying = false
        playProgressMs = 0L
        playDurationMs = 0L
    }

    fun stopVoiceRecording(send: Boolean) {
        val rec = activeRecorder
        val file = activeRecordFile
        val elapsed = (System.currentTimeMillis() - recordStartMs).coerceAtLeast(recordElapsedMs)
        val waveCsv = downsampleWaveformCsv(recordedSamples.toList())
        activeRecorder = null
        activeRecordFile = null
        isRecordingVoice = false
        recordElapsedMs = 0L
        recordedSamples.clear()
        runCatching { rec?.stop() }
        runCatching { rec?.release() }
        if (send && file != null && file.exists() && elapsed >= 450L) {
            scope.launch(Dispatchers.IO) {
                val b64 = runCatching {
                    val bytes = file.readBytes()
                    if (bytes.size > 2_400_000) null
                    else "data:audio/mp4;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
                }.getOrNull()
                runCatching { file.delete() }
                withContext(Dispatchers.Main) {
                    if (b64.isNullOrBlank()) {
                        onToast("Voice note is too long to send")
                    } else {
                        val rep = replyTarget
                        replyTarget = null
                        val vo = viewOnceMode
                        viewOnceMode = false
                        onSend("", "", b64, elapsed, waveCsv, rep, "", "", 0L, vo, false)
                    }
                }
            }
        } else {
            if (!send && rec != null) {
                SynloSfx.play(context, SynloSfxType.VOICE_CANCEL)
            }
            if (send && elapsed < 450L) onToast("Hold or record a little longer to send a voice note")
            runCatching { file?.delete() }
        }
    }

    fun startVoiceRecording() {
        if (isRecordingVoice) return
        releaseVoicePlayer()
        runCatching {
            val outFile = File(context.cacheDir, "synlo_rec_${System.currentTimeMillis()}.m4a")
            @Suppress("DEPRECATION")
            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                MediaRecorder()
            }
            rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            rec.setAudioSamplingRate(16000)
            rec.setAudioEncodingBitRate(24000)
            rec.setOutputFile(outFile.absolutePath)
            rec.prepare()
            rec.start()
            activeRecorder = rec
            activeRecordFile = outFile
            recordStartMs = System.currentTimeMillis()
            recordElapsedMs = 0L
            recordedSamples.clear()
            isRecordingVoice = true
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }.onFailure {
            onToast("Could not access microphone")
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startVoiceRecording()
        else onToast("Microphone permission is needed to send voice notes")
    }

    fun toggleVoicePlayback(m: ChatMessage) {
        if (m.audioData.isBlank()) return
        if (playingMsgId == m.id && activePlayer != null) {
            val p = activePlayer!!
            if (isAudioPlaying) {
                runCatching { p.pause() }
                isAudioPlaying = false
            } else {
                runCatching {
                    p.playbackParams = PlaybackParams().setSpeed(playbackSpeed)
                    p.start()
                }
                isAudioPlaying = true
            }
            return
        }
        releaseVoicePlayer()
        scope.launch(Dispatchers.IO) {
            val file = runCatching {
                val rawB64 = m.audioData.substringAfter("base64,", m.audioData)
                val bytes = Base64.decode(rawB64, Base64.DEFAULT)
                val cached = File(context.cacheDir, "synlo_play_${m.id.hashCode()}.m4a")
                if (!cached.exists() || cached.length() != bytes.size.toLong()) {
                    cached.writeBytes(bytes)
                }
                cached
            }.getOrNull()
            withContext(Dispatchers.Main) {
                if (file == null || !file.exists()) {
                    onToast("Unable to play voice note")
                    return@withContext
                }
                runCatching {
                    val mp = MediaPlayer().apply {
                        setDataSource(file.absolutePath)
                        prepare()
                        playbackParams = PlaybackParams().setSpeed(playbackSpeed)
                        setOnCompletionListener {
                            isAudioPlaying = false
                            playProgressMs = 0L
                            runCatching { seekTo(0) }
                        }
                        start()
                    }
                    activePlayer = mp
                    playingMsgId = m.id
                    playDurationMs = mp.duration.toLong().coerceAtLeast(m.audioDurationMs)
                    playProgressMs = 0L
                    isAudioPlaying = true
                }.onFailure {
                    onToast("Voice playback failed")
                    releaseVoicePlayer()
                }
            }
        }
    }

    fun cyclePlaybackSpeed() {
        playbackSpeed = when {
            playbackSpeed < 1.25f -> 1.5f
            playbackSpeed < 1.75f -> 2f
            else -> 1f
        }
        activePlayer?.let { p ->
            runCatching {
                val wasPlaying = p.isPlaying
                p.playbackParams = PlaybackParams().setSpeed(playbackSpeed)
                if (!wasPlaying && isAudioPlaying) isAudioPlaying = false
            }
        }
    }

    LaunchedEffect(isRecordingVoice) {
        while (isRecordingVoice) {
            recordElapsedMs = (System.currentTimeMillis() - recordStartMs).coerceAtLeast(0L)
            val amp = runCatching { activeRecorder?.maxAmplitude ?: 0 }.getOrDefault(0)
            val norm = ((amp / 320f).toInt()).coerceIn(12, 100)
            recordedSamples.add(norm)
            if (recordedSamples.size > 480) recordedSamples.removeAt(0)
            if (recordElapsedMs >= 90_000L) {
                stopVoiceRecording(send = true)
                break
            }
            delay(85L)
        }
    }

    LaunchedEffect(playingMsgId, isAudioPlaying) {
        while (playingMsgId != null && isAudioPlaying) {
            val mp = activePlayer ?: break
            runCatching {
                if (mp.isPlaying) {
                    playProgressMs = mp.currentPosition.toLong()
                    playDurationMs = mp.duration.toLong().coerceAtLeast(playDurationMs)
                }
            }
            delay(65L)
        }
    }

    DisposableEffect(target.code) {
        onDispose {
            if (isRecordingVoice) stopVoiceRecording(send = false)
            releaseVoicePlayer()
        }
    }

    LaunchedEffect(inputText, target.code) {
        if (inputText.isNotBlank()) {
            if (!wasTypingSent) {
                wasTypingSent = true
                onTypingChanged(true)
            }
            delay(2200L)
            if (wasTypingSent) {
                wasTypingSent = false
                onTypingChanged(false)
            }
        } else if (wasTypingSent) {
            wasTypingSent = false
            onTypingChanged(false)
        }
    }

    DisposableEffect(target.code) {
        onDispose {
            if (wasTypingSent) {
                onTypingChanged(false)
            }
        }
    }

    // Static presence indicator eliminates idle 60fps UI invalidation while scrolling chat
    val liveDotAlpha = 1f

    val isAtBottom by remember {
        derivedStateOf {
            pagedItems.itemCount == 0 || listState.firstVisibleItemIndex <= 1
        }
    }

    val newestMsgId = if (pagedItems.itemCount > 0) pagedItems.peek(0)?.id.orEmpty() else ""
    var hasUserScrolledUp by remember(target.code) { mutableStateOf(false) }

    LaunchedEffect(listState.isScrollInProgress, isAtBottom) {
        if (listState.isScrollInProgress && !isAtBottom) {
            hasUserScrolledUp = true
        } else if (isAtBottom) {
            hasUserScrolledUp = false
        }
    }

    val imeBottomPx = WindowInsets.ime.getBottom(LocalDensity.current)
    LaunchedEffect(imeBottomPx) {
        if (imeBottomPx > 0 && pagedItems.itemCount > 0 && !hasUserScrolledUp) {
            androidx.compose.runtime.withFrameNanos { }
            listState.scrollToItem(0)
        }
    }

    LaunchedEffect(target.code, pagedItems.itemCount, newestMsgId) {
        if (pagedItems.itemCount > 0 && isAtBottom) {
            androidx.compose.runtime.withFrameNanos { }
            listState.animateScrollToItem(0)
        }
    }

    val galleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data ?: return@rememberLauncherForActivityResult
        val pickedUris = mutableListOf<Uri>()
        val clipData = data.clipData
        if (clipData != null && clipData.itemCount > 0) {
            for (i in 0 until minOf(clipData.itemCount, 10)) {
                clipData.getItemAt(i)?.uri?.let { pickedUris.add(it) }
            }
        } else {
            data.data?.let { pickedUris.add(it) }
        }
        if (pickedUris.isNotEmpty()) {
            scope.launch {
                val videoUris = mutableListOf<Uri>()
                val imageUris = mutableListOf<Uri>()
                pickedUris.forEach { uri ->
                    val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
                    if (mime.startsWith("video/")) videoUris.add(uri)
                    else imageUris.add(uri)
                }
                if (imageUris.isNotEmpty()) {
                    val encodedList = imageUris.mapNotNull { uri ->
                        SynloApi.uriToCompressedDataUrl(context, uri)
                    }
                    if (encodedList.isNotEmpty()) {
                        pendingImages = (pendingImages + encodedList).take(10)
                    }
                }
                if (videoUris.isNotEmpty()) {
                    if (authToken.isBlank()) {
                        onToast("Please log in to send compressed videos")
                    } else if (videoUploadBusy) {
                        onToast("A video is already compressing")
                    } else {
                        val firstVideo = videoUris.first()
                        videoUploadBusy = true
                        videoProgress = 0.05f
                        videoStageLabel = "Compressing video..."
                        try {
                            val compressedRes = SynloVideoHelper.compressVideoForChat(context, firstVideo) { p ->
                                videoProgress = p * 0.72f
                            }
                            val payload = compressedRes.getOrElse { throw it }
                            videoStageLabel = "Uploading compressed video..."
                            videoProgress = 0.80f
                            val uploadedUrl = try {
                                SynloApi.uploadVideoFile(authToken, payload.compressedFile)
                            } finally {
                                runCatching { payload.compressedFile.delete() }
                            }
                            videoProgress = 1f
                            val caption = inputText.trim()
                            val rep = replyTarget
                            replyTarget = null
                            inputText = ""
                            val vo = viewOnceMode
                            viewOnceMode = false
                            onSend(caption, "", "", 0L, "", rep, uploadedUrl, payload.thumbDataUrl, payload.durationMs, vo, false)
                        } catch (t: Throwable) {
                            onToast(t.localizedMessage ?: "Could not compress/send video")
                        } finally {
                            videoUploadBusy = false
                            videoProgress = 0f
                            videoStageLabel = ""
                        }
                    }
                }
            }
        }
    }


    val msgToDelete = selectedMessageForDelete
    if (msgToDelete != null) {
        val quickEmojis = listOf("\u2764\uFE0F", "\uD83D\uDE02", "\uD83D\uDE2E", "\uD83D\uDE22", "\uD83D\uDE4F", "\uD83D\uDC4D")
        val myExistingReaction = remember(msgToDelete.reactionsJson, myId) {
            parseReactionEntries(msgToDelete.reactionsJson).firstOrNull { myId in it.second }?.first
        }
        AlertDialog(
            onDismissRequest = { selectedMessageForDelete = null },
            containerColor = BgCard,
            titleContentColor = TextPrimary,
            textContentColor = TextMuted,
            shape = RoundedCornerShape(22.dp),
            title = {
                Text(
                    text = if (msgToDelete.deletedForAll) "Message options" else "Message actions",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!msgToDelete.deletedForAll && !msgToDelete.id.startsWith("local_")) {
                        Surface(
                            color = BgElevated,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, BorderGlass, RoundedCornerShape(16.dp))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                quickEmojis.forEach { emoji ->
                                    val isChosen = myExistingReaction == emoji
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(if (isChosen) CyanNeon.copy(alpha = 0.24f) else Color.Transparent)
                                            .border(
                                                1.dp,
                                                if (isChosen) CyanNeon else Color.Transparent,
                                                CircleShape
                                            )
                                            .clickable {
                                                onReactMessage(msgToDelete, emoji)
                                                selectedMessageForDelete = null
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(text = emoji, fontSize = 20.sp)
                                    }
                                }
                            }
                        }
                    }
                    if (!msgToDelete.deletedForAll) {
                        Button(
                            onClick = {
                                setReplyFor(msgToDelete)
                                selectedMessageForDelete = null
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = IndigoCore, contentColor = OnAccent),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            ReplyArrowIcon(tint = OnAccent, size = 15.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Reply", fontWeight = FontWeight.Bold, color = OnAccent)
                        }
                        OutlinedButton(
                            onClick = {
                                forwardTargetMsg = msgToDelete
                                selectedMessageForDelete = null
                            },
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = BgElevated, contentColor = TextPrimary),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            ForwardIcon(tint = CyanNeon, size = 15.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Forward", fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        }
                        if (!target.isAnon && !msgToDelete.id.startsWith("local_") && authToken.isNotBlank()) {
                            OutlinedButton(
                                onClick = {
                                    val pinPrev = when {
                                        msgToDelete.content.isNotBlank() -> msgToDelete.content.take(120)
                                        msgToDelete.imageData.isNotBlank() -> "Photo"
                                        msgToDelete.videoUrl.isNotBlank() -> "Video"
                                        else -> "Pinned message"
                                    }
                                    scope.launch {
                                        if (SynloApi.pinRoomMessage(authToken, target.code, msgToDelete.id, pinPrev)) {
                                            repo.updatePinnedBannerLocal(target.code, msgToDelete.id, pinPrev)
                                            onTargetUpdated(target.copy(pinnedMessageId = msgToDelete.id, pinnedPreview = pinPrev))
                                            onToast("Pinned to top of chat")
                                        }
                                    }
                                    selectedMessageForDelete = null
                                },
                                colors = ButtonDefaults.outlinedButtonColors(containerColor = BgElevated, contentColor = TextPrimary),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                PinIcon(tint = CyanNeon, size = 15.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Pin to Chat", fontWeight = FontWeight.SemiBold, color = TextPrimary)
                            }
                        }
                        if (msgToDelete.senderId == myId && msgToDelete.content.isNotBlank() && !msgToDelete.id.startsWith("local_") && authToken.isNotBlank()) {
                            val ageMs = SynloRepository.parseIsoToEpochMs(msgToDelete.createdAt).let { if (it > 0L) System.currentTimeMillis() - it else 0L }
                            if (ageMs <= 900_000L) {
                                OutlinedButton(
                                    onClick = {
                                        editTargetMsg = msgToDelete
                                        editMsgInput = msgToDelete.content
                                        selectedMessageForDelete = null
                                    },
                                    colors = ButtonDefaults.outlinedButtonColors(containerColor = BgElevated, contentColor = TextPrimary),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    EditIcon(tint = CyanNeon, size = 15.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Edit Message", fontWeight = FontWeight.SemiBold, color = TextPrimary)
                                }
                            }
                        }
                        if (msgToDelete.content.isNotBlank()) {
                            OutlinedButton(
                                onClick = {
                                    copyToClipboard(context, "Message", msgToDelete.content)
                                    onToast("Message copied")
                                    selectedMessageForDelete = null
                                },
                                colors = ButtonDefaults.outlinedButtonColors(containerColor = BgElevated, contentColor = TextPrimary),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                CopyIcon(tint = TextPrimary, size = 15.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Copy text", fontWeight = FontWeight.SemiBold, color = TextPrimary)
                            }
                        }
                    }
                    if (msgToDelete.senderId == myId && !msgToDelete.deletedForAll) {
                        Button(
                            onClick = {
                                onDeleteMessage(msgToDelete, "all")
                                selectedMessageForDelete = null
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = DangerRed, contentColor = Color.White),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            TrashIcon(tint = Color.White, size = 15.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Delete for everyone", fontWeight = FontWeight.Bold, color = Color.White)
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            onDeleteMessage(msgToDelete, "me")
                            selectedMessageForDelete = null
                        },
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = BgElevated, contentColor = TextPrimary),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Delete for me", fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { selectedMessageForDelete = null }) {
                    Text("Cancel", color = CyanNeon, fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }

    viewOnceOpeningMsg?.let { voMsg ->
        ViewOnceSecureDialog(
            msg = voMsg,
            onDismissAndConsume = {
                viewOnceOpeningMsg = null
                if (voMsg.senderId != myId && !voMsg.id.startsWith("local_") && authToken.isNotBlank()) {
                    scope.launch {
                        repo.markViewOnceOpenedLocal(voMsg.id)
                        SynloApi.openViewOnceMessage(authToken, voMsg.id)
                    }
                }
            }
        )
    }

    forwardTargetMsg?.let { fMsg ->
        ForwardMessageDialog(
            friends = friends,
            groups = groups,
            onDismiss = { forwardTargetMsg = null },
            onSelectTarget = { destCode, destTitle ->
                onForwardToRoom(destCode, destTitle, fMsg)
            }
        )
    }

    editTargetMsg?.let { eMsg ->
        AlertDialog(
            onDismissRequest = { editTargetMsg = null },
            containerColor = BgCard,
            title = { Text("Edit Message", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp) },
            text = {
                OutlinedTextField(
                    value = editMsgInput,
                    onValueChange = { editMsgInput = it },
                    maxLines = 4,
                    colors = synloFieldColors(),
                    shape = RoundedCornerShape(13.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = editMsgInput.isNotBlank(),
                    onClick = {
                        val txt = editMsgInput.trim()
                        val mid = eMsg.id
                        editTargetMsg = null
                        scope.launch {
                            val res = SynloApi.editMessage(authToken, mid, txt)
                            if (res != null) {
                                repo.updateMessageEdited(mid, res.first, res.second)
                            } else {
                                onToast("Could not edit message (15 min limit)")
                            }
                        }
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editTargetMsg = null }) { Text("Cancel", color = CyanNeon) }
            }
        )
    }

    if (showProfileHubDialog) {
        ContactProfileHubDialog(
            target = target,
            token = authToken,
            myId = myId,
            friends = friends,
            groups = groups,
            sharedMediaMessages = sharedMediaList,
            onDismiss = { showProfileHubDialog = false },
            onToggleChatPref = { pin, arch, mute, lock ->
                val fId = target.senderId
                if (!fId.isNullOrBlank()) {
                    if (lock != null) {
                        val act = context as? androidx.fragment.app.FragmentActivity
                        if (act != null) {
                            SynloVaultHelper.authenticateVault(
                                activity = act,
                                title = if (lock) "Lock Chat" else "Unlock Chat",
                                subtitle = "Verify biometrics or PIN",
                                onSuccess = { onToggleFriendPrefs(fId, pin, arch, mute, lock) },
                                onError = { onToast(it) }
                            )
                        } else {
                            onToggleFriendPrefs(fId, pin, arch, mute, lock)
                        }
                    } else {
                        onToggleFriendPrefs(fId, pin, arch, mute, lock)
                    }
                }
            },
            onGroupUpdated = onGroupUpdated,
            onOpenImage = { imgData ->
                scope.launch {
                    val bmp = withContext(Dispatchers.Default) { decodeDataUrlBitmap(imgData) }
                    if (bmp != null) {
                        showProfileHubDialog = false
                        previewImageBitmap = bmp
                    }
                }
            },
            onOpenVideo = { vUrl ->
                showProfileHubDialog = false
                previewVideoUrl = vUrl
            },
            onToast = onToast
        )
    }

    previewImageBitmap?.let { bmp ->
        FullScreenImagePreviewDialog(
            bitmap = bmp,
            title = "Photo",
            onDismiss = { previewImageBitmap = null }
        )
    }

    previewVideoUrl?.let { vUrl ->
        FullScreenVideoPlayerDialog(
            videoUrl = vUrl,
            onDismiss = { previewVideoUrl = null }
        )
    }

    if (showDisappearDialog) {
        AlertDialog(
            onDismissRequest = { showDisappearDialog = false },
            containerColor = BgCard,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            shape = RoundedCornerShape(22.dp),
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TimerIcon(tint = CyanNeon, size = 18.dp)
                    Text(
                        text = "Disappearing Text",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Only text messages disappear for you after this timer ends. Photos, videos, and voice notes remain saved.",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                    SynloRepository.DISAPPEAR_OPTIONS.forEach { (ttl, label) ->
                        val selected = disappearTtlMs == ttl
                        Surface(
                            color = if (selected) IndigoCore.copy(alpha = 0.25f) else BgElevated,
                            shape = RoundedCornerShape(13.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.dp,
                                    if (selected) CyanNeon else BorderGlass,
                                    RoundedCornerShape(13.dp)
                                )
                                .clickable {
                                    disappearTtlMs = ttl
                                    SynloRepository.setRoomDisappearTtlMs(context, target.code, ttl)
                                    scope.launch { repo.purgeExpiredTextInRoom(target.code, ttl) }
                                    showDisappearDialog = false
                                    onToast(
                                        if (ttl == 0L) "Disappearing text turned off"
                                        else "Text in this chat will disappear after $label"
                                    )
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) CyanNeon else TextPrimary,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 13.sp
                                )
                                if (selected) {
                                    CheckIcon(tint = CyanNeon, size = 14.dp)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDisappearDialog = false }) {
                    Text("Close", color = CyanNeon, fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }

    val canSend = inputText.trim().isNotEmpty() || pendingImages.isNotEmpty()

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Surface(
                color = BgGlass,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .fillMaxWidth()
                    .border(1.dp, LightCatcherBorder, RoundedCornerShape(20.dp))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = BgElevated,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .size(38.dp)
                            .border(1.dp, BorderGlass, RoundedCornerShape(12.dp))
                            .bouncyClick { onBack() }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            BackArrowIcon(tint = TextPrimary)
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = !target.isAnon) { showProfileHubDialog = true }
                            .padding(vertical = 2.dp)
                    ) {
                        SynloAvatar(
                            avatarData = target.avatarData,
                            seed = target.badge,
                            initial = target.title.firstOrNull()?.uppercase() ?: "S",
                            sizeDp = 38,
                            cornerRadiusDp = 13,
                            textSizeSp = 15,
                            enablePreview = target.isAnon,
                            previewTitle = target.title
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = target.title,
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val presenceSub = remember(peerTypingName, target, onlineCount) {
                                when {
                                    !peerTypingName.isNullOrBlank() -> "typing..."
                                    target.isGroup -> "${target.badge} • $onlineCount active"
                                    onlineCount > 1 || target.peerIsOnline -> "Online"
                                    target.peerLastSeen.isNotBlank() -> formatLastSeenLabel(false, target.peerLastSeen).ifBlank { target.badge }
                                    else -> "${target.badge} • $onlineCount online"
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(if (!peerTypingName.isNullOrBlank() || onlineCount > 1 || target.peerIsOnline) EmeraldLive else TextMuted)
                                )
                                Text(
                                    text = presenceSub,
                                    color = if (!peerTypingName.isNullOrBlank() || presenceSub == "Online") EmeraldLive else CyanNeon,
                                    fontSize = 11.sp,
                                    fontWeight = if (!peerTypingName.isNullOrBlank()) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = if (searchBarOpen) CyanNeon.copy(alpha = 0.16f) else BgElevated,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .size(36.dp)
                                .border(1.dp, if (searchBarOpen) CyanNeon else BorderGlass, RoundedCornerShape(12.dp))
                                .bouncyClick {
                                    searchBarOpen = !searchBarOpen
                                    if (!searchBarOpen) searchMsgQuery = ""
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                SearchIcon(tint = if (searchBarOpen) CyanNeon else TextSecondary, size = 15.dp)
                            }
                        }
                        Surface(
                            color = if (disappearTtlMs > 0L) CyanNeon.copy(alpha = 0.16f) else BgElevated,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .height(36.dp)
                                .border(
                                    1.dp,
                                    if (disappearTtlMs > 0L) CyanNeon.copy(alpha = 0.55f) else BorderGlass,
                                    RoundedCornerShape(12.dp)
                                )
                                .bouncyClick { showDisappearDialog = true }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                TimerIcon(
                                    tint = if (disappearTtlMs > 0L) CyanNeon else TextSecondary,
                                    size = 14.dp
                                )
                                val ttlTag = SynloRepository.formatTtlShort(disappearTtlMs)
                                if (ttlTag.isNotEmpty()) {
                                    Text(
                                        text = ttlTag,
                                        color = CyanNeon,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                        if (!target.isAnon && !target.isUnseen && !target.isGroup && !target.senderId.isNullOrBlank()) {
                            Surface(
                                color = BgElevated,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .size(36.dp)
                                    .border(1.dp, BorderGlass, RoundedCornerShape(12.dp))
                                    .bouncyClick { onStartCall(false) }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    PhoneIcon(tint = TextPrimary, size = 16.dp)
                                }
                            }
                            Surface(
                                color = IndigoCore.copy(alpha = 0.25f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .size(36.dp)
                                    .border(1.dp, IndigoCore.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                                    .bouncyClick { onStartCall(true) }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    VideoCameraIcon(tint = CyanNeon, size = 16.dp)
                                }
                            }
                        }
                    }
                    if (target.isAnon) {
                        Surface(
                            color = CyanNeon.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .border(1.dp, CyanNeon.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                                .bouncyClick {
                                    copyToClipboard(context, "Synlo Room Code", target.code)
                                    onToast("Copied room code ${target.code}")
                                }
                        ) {
                            Text(
                                text = "Copy Code",
                                color = CyanNeon,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = searchBarOpen) {
                Surface(
                    color = BgCard,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .padding(horizontal = 12.dp, vertical = 3.dp)
                        .fillMaxWidth()
                        .border(1.dp, BorderGlow, RoundedCornerShape(14.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SearchIcon(tint = CyanNeon, size = 14.dp)
                        Box(modifier = Modifier.weight(1f)) {
                            if (searchMsgQuery.isEmpty()) Text("Search in chat...", color = TextMuted, fontSize = 13.sp)
                            BasicTextField(
                                value = searchMsgQuery,
                                onValueChange = { searchMsgQuery = it },
                                textStyle = TextStyle(color = TextPrimary, fontSize = 13.sp),
                                cursorBrush = SolidColor(CyanNeon),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (searchMatchIds.isNotEmpty()) {
                            Text("${searchMatchCursor + 1}/${searchMatchIds.size}", color = CyanNeon, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = "Next",
                                color = TextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clickable {
                                        val nextIdx = (searchMatchCursor + 1) % searchMatchIds.size
                                        searchMatchCursor = nextIdx
                                        val targetId = searchMatchIds[nextIdx]
                                        for (i in 0 until pagedItems.itemCount) {
                                            if (pagedItems.peek(i)?.id == targetId) {
                                                scope.launch { listState.animateScrollToItem(i) }
                                                break
                                            }
                                        }
                                    }
                                    .padding(horizontal = 4.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .clickable {
                                    searchBarOpen = false
                                    searchMsgQuery = ""
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            CloseIcon(
                                tint = TextSecondary,
                                size = 13.dp
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = target.pinnedPreview.isNotBlank()) {
                Surface(
                    color = BgCard,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .padding(horizontal = 12.dp, vertical = 3.dp)
                        .fillMaxWidth()
                        .border(1.dp, CyanNeon.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .clickable {
                            if (target.pinnedMessageId.isNotBlank()) {
                                for (i in 0 until pagedItems.itemCount) {
                                    if (pagedItems.peek(i)?.id == target.pinnedMessageId) {
                                        scope.launch { listState.animateScrollToItem(i) }
                                        break
                                    }
                                }
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PinIcon(tint = CyanNeon, size = 14.dp)
                        Text(
                            text = "Pinned: ${target.pinnedPreview}",
                            color = TextPrimary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (authToken.isNotBlank() && !target.isAnon) {
                            Text(
                                text = "Unpin",
                                color = TextMuted,
                                fontSize = 11.sp,
                                modifier = Modifier.clickable {
                                    scope.launch {
                                        if (SynloApi.pinRoomMessage(authToken, target.code, "", "")) {
                                            repo.updatePinnedBannerLocal(target.code, "", "")
                                            onTargetUpdated(target.copy(pinnedMessageId = "", pinnedPreview = ""))
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = target.isUnseen) {
                Surface(
                    color = BgCard,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .fillMaxWidth()
                        .border(1.dp, BorderGlow, RoundedCornerShape(16.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { if (!unseenBusy) onUnseenAction("save") },
                            enabled = !unseenBusy,
                            shape = RoundedCornerShape(11.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = IndigoCore, contentColor = OnAccent),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            if (unseenBusy) {
                                CircularProgressIndicator(color = OnAccent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            } else {
                                Text("Accept Friend", fontSize = 12.sp, color = OnAccent, maxLines = 1, softWrap = false)
                            }
                        }
                        OutlinedButton(
                            onClick = { if (!unseenBusy) onUnseenAction("dismiss") },
                            enabled = !unseenBusy,
                            shape = RoundedCornerShape(11.dp),
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = BgElevated, contentColor = TextPrimary),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text("Ignore", fontSize = 12.sp, color = TextPrimary, maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = { if (!unseenBusy) onUnseenAction("block") },
                            enabled = !unseenBusy,
                            shape = RoundedCornerShape(11.dp),
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = BgElevated, contentColor = DangerSoft),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text("Block", fontSize = 12.sp, color = DangerSoft, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }

            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                contentPadding = PaddingValues(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (pagedItems.itemCount == 0) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                color = BgGlass,
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier.border(1.dp, BorderGlass, RoundedCornerShape(18.dp))
                            ) {
                                Text(
                                    text = "End-to-end live session ready. Say hello!",
                                    color = TextMuted,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp)
                                )
                            }
                        }
                    }
                }
                items(
                    count = pagedItems.itemCount,
                    key = { idx -> pagedItems.peek(idx)?.id ?: "ph_$idx" }
                ) { idx ->
                    val entity = pagedItems[idx] ?: return@items
                    val m = ChatMessage(
                        id = entity.id,
                        roomCode = entity.conversationId,
                        senderId = entity.senderId,
                        senderName = entity.senderName,
                        content = entity.content,
                        imageData = entity.imageData,
                        createdAt = entity.createdAt,
                        deliveryState = SynloRepository.statusToDeliveryState(entity.status),
                        clientNonce = entity.clientNonce,
                        deletedForAll = entity.deletedForAll,
                        reactionsJson = entity.reactionsJson,
                        replyToId = entity.replyToId,
                        replyToSender = entity.replyToSender,
                        replyToPreview = entity.replyToPreview,
                        audioData = entity.audioData,
                        audioDurationMs = entity.audioDurationMs,
                        audioWaveform = entity.audioWaveform,
                        videoUrl = entity.videoUrl,
                        videoThumb = entity.videoThumb,
                        videoDurationMs = entity.videoDurationMs,
                        editedAt = entity.editedAt,
                        isForwarded = entity.isForwarded,
                        viewOnce = entity.viewOnce,
                        viewOnceOpened = entity.viewOnceOpened,
                        linkPreviewJson = entity.linkPreviewJson
                    )
                    val isSent = m.senderId == myId
                    val bubbleShape = if (isSent) {
                        RoundedCornerShape(20.dp, 20.dp, 5.dp, 20.dp)
                    } else {
                        RoundedCornerShape(20.dp, 20.dp, 20.dp, 5.dp)
                    }
                    val timeLabel = remember(m.createdAt) {
                        formatMessageClockLocal(m.createdAt)
                    }
                    val density = LocalDensity.current
                    val maxDragPx = with(density) { 68.dp.toPx() }
                    val triggerDragPx = with(density) { 44.dp.toPx() }
                    var rawDragPx by remember(m.id) { mutableFloatStateOf(0f) }
                    val animDragPx by animateFloatAsState(
                        targetValue = rawDragPx,
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        label = "swipeReply"
                    )
                    val reactionsList = remember(m.reactionsJson) { parseReactionEntries(m.reactionsJson) }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .pointerInput(m.id, m.deletedForAll) {
                                if (!m.deletedForAll) {
                                    detectHorizontalDragGestures(
                                        onHorizontalDrag = { _, dragAmount ->
                                            val next = (rawDragPx + dragAmount).coerceIn(0f, maxDragPx)
                                            rawDragPx = next
                                        },
                                        onDragEnd = {
                                            if (rawDragPx >= triggerDragPx) {
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                setReplyFor(m)
                                            }
                                            rawDragPx = 0f
                                        },
                                        onDragCancel = { rawDragPx = 0f }
                                    )
                                }
                            }
                    ) {
                        if (animDragPx > 12f) {
                            Surface(
                                color = CyanNeon.copy(alpha = (animDragPx / triggerDragPx).coerceIn(0.15f, 0.9f) * 0.25f),
                                shape = CircleShape,
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    .size(30.dp)
                                    .border(1.dp, CyanNeon.copy(alpha = 0.55f), CircleShape)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    ReplyArrowIcon(tint = CyanNeon, size = 14.dp)
                                }
                            }
                        }

                        val palette = SynloTheme.colors
                        val bubbleFg = if (isSent) palette.onBubbleSent else palette.onBubbleReceived
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer(translationX = animDragPx),
                            horizontalAlignment = if (isSent) Alignment.End else Alignment.Start
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = if (isSent) Arrangement.End else Arrangement.Start,
                                verticalAlignment = Alignment.Bottom
                            ) {
                                if (!isSent) {
                                    SynloAvatar(
                                        avatarData = if (!target.isAnon) target.avatarData else "",
                                        seed = m.senderName,
                                        initial = m.senderName.firstOrNull()?.uppercase() ?: "?",
                                        sizeDp = 28,
                                        cornerRadiusDp = -1,
                                        textSizeSp = 11,
                                        enablePreview = !target.isAnon,
                                        previewTitle = m.senderName
                                    )
                                    Spacer(Modifier.width(8.dp))
                                }
                                Box(
                                    modifier = Modifier
                                        .widthIn(max = 285.dp)
                                        .clip(bubbleShape)
                                        .background(
                                            if (m.deletedForAll) SolidColor(palette.bgCard)
                                            else if (isSent) palette.bubbleSentBrush
                                            else SolidColor(palette.bubbleReceived)
                                        )
                                        .border(
                                            1.dp,
                                            if (m.deletedForAll) SolidColor(palette.borderGlass)
                                            else palette.lightCatcherBorder,
                                            bubbleShape
                                        )
                                        .combinedClickable(
                                            onClick = {},
                                            onDoubleClick = {
                                                if (!m.deletedForAll && !m.id.startsWith("local_")) {
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    onReactMessage(m, "\u2764\uFE0F")
                                                }
                                            },
                                            onLongClick = {
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                selectedMessageForDelete = m
                                            }
                                        )
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp)) {
                                        if (!isSent) {
                                            Text(
                                                text = m.senderName,
                                                color = CyanNeon,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1
                                            )
                                            Spacer(Modifier.height(2.dp))
                                        }
                                        if (m.deletedForAll) {
                                            Text(
                                                text = "This message was deleted",
                                                color = TextMuted,
                                                fontSize = 13.sp,
                                                fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                                            )
                                        } else if (m.viewOnce) {
                                            if (m.isForwarded) {
                                                Text("Forwarded", color = bubbleFg.copy(alpha = 0.65f), fontSize = 10.sp, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
                                            }
                                            Surface(
                                                color = if (isSent) Color.Black.copy(alpha = 0.25f) else CyanNeon.copy(alpha = 0.16f),
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .border(1.dp, if (m.viewOnceOpened) BorderGlass else CyanNeon.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                                                    .clickable(enabled = !m.viewOnceOpened && (m.imageData.isNotBlank() || m.content.isNotBlank())) {
                                                        viewOnceOpeningMsg = m
                                                    }
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    EyeIcon(tint = if (m.viewOnceOpened) TextMuted else CyanNeon, size = 16.dp)
                                                    Text(
                                                        text = when {
                                                            m.viewOnceOpened -> "Opened"
                                                            m.imageData.isNotBlank() -> "1 • Tap to view photo once"
                                                            else -> "1 • Tap to view once"
                                                        },
                                                        color = if (m.viewOnceOpened) TextMuted else bubbleFg,
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                            }
                                        } else {
                                            if (m.isForwarded) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                    modifier = Modifier.padding(bottom = 2.dp)
                                                ) {
                                                    ForwardIcon(tint = bubbleFg.copy(alpha = 0.68f), size = 11.dp)
                                                    Text(
                                                        text = "Forwarded",
                                                        color = bubbleFg.copy(alpha = 0.68f),
                                                        fontSize = 10.sp,
                                                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                                                    )
                                                }
                                            }
                                            if (m.replyToId.isNotBlank()) {
                                                Surface(
                                                    color = if (isSent) Color.Black.copy(alpha = 0.22f) else palette.bgElevated.copy(alpha = 0.72f),
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(bottom = 6.dp)
                                                        .clickable {
                                                            for (i in 0 until pagedItems.itemCount) {
                                                                if (pagedItems.peek(i)?.id == m.replyToId) {
                                                                    scope.launch { listState.animateScrollToItem(i) }
                                                                    break
                                                                }
                                                            }
                                                        }
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .width(3.dp)
                                                                .height(28.dp)
                                                                .clip(RoundedCornerShape(99.dp))
                                                                .background(if (isSent) bubbleFg else CyanNeon)
                                                        )
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            Text(
                                                                text = m.replyToSender.ifBlank { "Reply" },
                                                                color = if (isSent) bubbleFg else CyanNeon,
                                                                fontSize = 11.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                            Text(
                                                                text = m.replyToPreview.ifBlank { "Message" },
                                                                color = bubbleFg.copy(alpha = 0.78f),
                                                                fontSize = 11.sp,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                            if (m.audioData.isNotBlank()) {
                                                val thisPlaying = playingMsgId == m.id
                                                val activeThisPlaying = thisPlaying && isAudioPlaying
                                                val totalMs = if (thisPlaying && playDurationMs > 0L) playDurationMs else m.audioDurationMs.coerceAtLeast(1000L)
                                                val progressRatio = if (thisPlaying && totalMs > 0L) (playProgressMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f) else 0f
                                                val bars = remember(m.id, m.audioWaveform) { parseWaveformBars(m.audioWaveform, 26) }
                                                val speedLabel = when {
                                                    playbackSpeed >= 1.9f -> "2x"
                                                    playbackSpeed >= 1.4f -> "1.5x"
                                                    else -> "1x"
                                                }
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(vertical = 2.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                                                ) {
                                                    Surface(
                                                        color = if (isSent) bubbleFg.copy(alpha = 0.20f) else CyanNeon.copy(alpha = 0.18f),
                                                        shape = CircleShape,
                                                        modifier = Modifier
                                                            .size(36.dp)
                                                            .border(
                                                                1.dp,
                                                                if (isSent) bubbleFg.copy(alpha = 0.45f) else CyanNeon.copy(alpha = 0.5f),
                                                                CircleShape
                                                            )
                                                            .bouncyClick { toggleVoicePlayback(m) }
                                                    ) {
                                                        Box(contentAlignment = Alignment.Center) {
                                                            if (activeThisPlaying) {
                                                                PauseIcon(tint = bubbleFg, size = 14.dp)
                                                            } else {
                                                                PlayIcon(tint = bubbleFg, size = 14.dp)
                                                            }
                                                        }
                                                    }
                                                    Column(
                                                        modifier = Modifier.weight(1f),
                                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                                    ) {
                                                        Row(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .height(26.dp)
                                                                .pointerInput(m.id, thisPlaying, totalMs) {
                                                                    detectTapGestures { tapOffset ->
                                                                        if (thisPlaying && activePlayer != null && size.width > 0) {
                                                                            val r = (tapOffset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                                                            val seekPos = (totalMs * r).toInt()
                                                                            runCatching {
                                                                                activePlayer?.seekTo(seekPos)
                                                                                playProgressMs = seekPos.toLong()
                                                                            }
                                                                        } else {
                                                                            toggleVoicePlayback(m)
                                                                        }
                                                                    }
                                                                },
                                                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            bars.forEachIndexed { barIdx, ampFrac ->
                                                                val barRatio = barIdx.toFloat() / bars.size.toFloat()
                                                                val filled = thisPlaying && barRatio <= progressRatio
                                                                Box(
                                                                    modifier = Modifier
                                                                        .weight(1f)
                                                                        .height((6f + ampFrac * 18f).dp)
                                                                        .clip(RoundedCornerShape(99.dp))
                                                                        .background(
                                                                            if (filled) CyanNeon
                                                                            else bubbleFg.copy(alpha = if (isSent) 0.48f else 0.34f)
                                                                        )
                                                                )
                                                            }
                                                        }
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            Text(
                                                                text = if (thisPlaying && playProgressMs > 0L) formatVoiceDuration(playProgressMs) else formatVoiceDuration(totalMs),
                                                                color = bubbleFg.copy(alpha = 0.78f),
                                                                fontSize = 10.sp
                                                            )
                                                            Surface(
                                                                color = if (isSent) Color.Black.copy(alpha = 0.25f) else palette.bgElevated,
                                                                shape = RoundedCornerShape(99.dp),
                                                                modifier = Modifier.clickable { cyclePlaybackSpeed() }
                                                            ) {
                                                                Text(
                                                                    text = speedLabel,
                                                                    color = CyanNeon,
                                                                    fontSize = 10.sp,
                                                                    fontWeight = FontWeight.Bold,
                                                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                                if (m.content.isNotBlank() || m.imageData.isNotBlank()) {
                                                    Spacer(Modifier.height(6.dp))
                                                }
                                            }
                                            if (m.videoUrl.isNotBlank()) {
                                                val vThumbBmp = rememberDecodedDataUrlBitmap(m.videoThumb)
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(190.dp)
                                                        .clip(RoundedCornerShape(13.dp))
                                                        .background(Color(0xFF0A0F1A))
                                                        .combinedClickable(
                                                            onClick = { previewVideoUrl = m.videoUrl },
                                                            onDoubleClick = {
                                                                if (!m.id.startsWith("local_")) {
                                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                                    onReactMessage(m, "\u2764\uFE0F")
                                                                }
                                                            },
                                                            onLongClick = {
                                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                                selectedMessageForDelete = m
                                                            }
                                                        )
                                                ) {
                                                    if (vThumbBmp != null) {
                                                        Image(
                                                            bitmap = vThumbBmp.asImageBitmap(),
                                                            contentDescription = "Video",
                                                            contentScale = ContentScale.Crop,
                                                            modifier = Modifier.fillMaxSize()
                                                        )
                                                    }
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .background(Color.Black.copy(alpha = 0.28f))
                                                    )
                                                    Surface(
                                                        color = Color.Black.copy(alpha = 0.68f),
                                                        shape = CircleShape,
                                                        modifier = Modifier
                                                            .size(48.dp)
                                                            .align(Alignment.Center)
                                                            .border(1.5.dp, Color.White.copy(alpha = 0.85f), CircleShape)
                                                    ) {
                                                        Box(contentAlignment = Alignment.Center) {
                                                            PlayIcon(tint = Color.White, size = 20.dp)
                                                        }
                                                    }
                                                    Surface(
                                                        color = Color.Black.copy(alpha = 0.72f),
                                                        shape = CircleShape,
                                                        modifier = Modifier
                                                            .align(Alignment.BottomStart)
                                                            .padding(8.dp)
                                                    ) {
                                                        Text(
                                                            text = if (m.videoDurationMs > 0L) "${formatVoiceDuration(m.videoDurationMs)}  •  MP4" else "Video",
                                                            color = Color.White,
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                        )
                                                    }
                                                }
                                                if (m.content.isNotBlank() || m.imageData.isNotBlank()) Spacer(Modifier.height(6.dp))
                                            }
                                            val bmp = rememberDecodedDataUrlBitmap(m.imageData)
                                            if (bmp != null) {
                                                Image(
                                                    bitmap = bmp.asImageBitmap(),
                                                    contentDescription = "Photo",
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(190.dp)
                                                        .clip(RoundedCornerShape(13.dp))
                                                        .combinedClickable(
                                                            onClick = { previewImageBitmap = bmp },
                                                            onDoubleClick = {
                                                                if (!m.id.startsWith("local_")) {
                                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                                    onReactMessage(m, "\u2764\uFE0F")
                                                                }
                                                            },
                                                            onLongClick = {
                                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                                selectedMessageForDelete = m
                                                            }
                                                        )
                                                )
                                                if (m.content.isNotBlank()) Spacer(Modifier.height(6.dp))
                                            }
                                            if (m.content.isNotBlank()) {
                                                RichMessageText(
                                                    rawText = m.content,
                                                    textColor = bubbleFg,
                                                    linkColor = if (isSent) Color.White else CyanNeon,
                                                    fontSize = 14.sp,
                                                    lineHeight = 19.sp,
                                                    onDoubleTap = {
                                                        if (!m.id.startsWith("local_")) {
                                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                            onReactMessage(m, "\u2764\uFE0F")
                                                        }
                                                    },
                                                    onLongPress = {
                                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                        selectedMessageForDelete = m
                                                    }
                                                )
                                            }
                                            if (m.linkPreviewJson.isNotBlank()) {
                                                LinkPreviewCard(linkPreviewJson = m.linkPreviewJson, isSent = isSent)
                                            }
                                        }
                                        if (timeLabel.isNotEmpty() || isSent) {
                                            val (clockText, meridiemText) = splitClockAndMeridiem(timeLabel)
                                            Row(
                                                modifier = Modifier
                                                    .align(Alignment.End)
                                                    .padding(top = 3.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                if (m.editedAt.isNotBlank()) {
                                                    Text(
                                                        text = "edited",
                                                        color = bubbleFg.copy(alpha = 0.56f),
                                                        fontSize = 9.sp,
                                                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                                                    )
                                                }
                                                if (clockText.isNotEmpty()) {
                                                    Text(
                                                        text = buildAnnotatedString {
                                                            append(clockText)
                                                            if (meridiemText.isNotEmpty()) {
                                                                append(" ")
                                                                withStyle(
                                                                    SpanStyle(
                                                                        fontSize = 8.sp,
                                                                        fontWeight = FontWeight.Medium,
                                                                        color = bubbleFg.copy(alpha = 0.58f)
                                                                    )
                                                                ) {
                                                                    append(meridiemText)
                                                                }
                                                            }
                                                        },
                                                        color = bubbleFg.copy(alpha = 0.68f),
                                                        fontSize = 10.sp
                                                    )
                                                }
                                                if (isSent) {
                                                    MessageTicksIcon(state = m.deliveryState)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (reactionsList.isNotEmpty() && !m.deletedForAll) {
                                Row(
                                    modifier = Modifier.padding(
                                        start = if (isSent) 0.dp else 36.dp,
                                        top = 3.dp
                                    ),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    reactionsList.forEach { (emoji, users) ->
                                        val iReacted = myId in users
                                        Surface(
                                            color = if (iReacted) CyanNeon.copy(alpha = 0.2f) else BgCard,
                                            shape = RoundedCornerShape(99.dp),
                                            modifier = Modifier
                                                .border(
                                                    1.dp,
                                                    if (iReacted) CyanNeon.copy(alpha = 0.65f) else BorderGlass,
                                                    RoundedCornerShape(99.dp)
                                                )
                                                .clickable { onReactMessage(m, emoji) }
                                        ) {
                                            Text(
                                                text = if (users.size > 1) "$emoji ${users.size}" else emoji,
                                                color = TextPrimary,
                                                fontSize = 11.sp,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = !peerTypingName.isNullOrBlank(),
                enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { it / 2 },
                exit = fadeOut(tween(150))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SynloAvatar(
                        avatarData = if (!target.isAnon) target.avatarData else "",
                        seed = target.badge,
                        initial = target.title.firstOrNull()?.uppercase() ?: "?",
                        sizeDp = 26,
                        cornerRadiusDp = -1,
                        textSizeSp = 10
                    )
                    Surface(
                        color = BgElevated,
                        shape = RoundedCornerShape(18.dp, 18.dp, 18.dp, 5.dp),
                        modifier = Modifier.border(1.dp, LightCatcherBorder, RoundedCornerShape(18.dp, 18.dp, 18.dp, 5.dp))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val typingAnim = rememberInfiniteTransition(label = "typingDots")
                            for (dotIdx in 0 until 3) {
                                val phase by typingAnim.animateFloat(
                                    initialValue = 0f,
                                    targetValue = 1f,
                                    animationSpec = infiniteRepeatable(
                                        animation = tween(550, easing = FastOutSlowInEasing),
                                        repeatMode = RepeatMode.Reverse,
                                        initialStartOffset = androidx.compose.animation.core.StartOffset(dotIdx * 150)
                                    ),
                                    label = "dot_$dotIdx"
                                )
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .graphicsLayer(translationY = -phase * 5f, alpha = 0.45f + phase * 0.55f)
                                        .clip(CircleShape)
                                        .background(CyanNeon)
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = replyTarget != null) {
                val rep = replyTarget
                if (rep != null) {
                    Surface(
                        color = BgCard,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                            .fillMaxWidth()
                            .border(1.dp, BorderGlow, RoundedCornerShape(16.dp))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(30.dp)
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(CyanNeon)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Replying to ${rep.sender}",
                                    color = CyanNeon,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                                Text(
                                    text = rep.preview,
                                    color = TextSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Surface(
                                color = BgElevated,
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(26.dp)
                                    .clickable { replyTarget = null }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    CloseIcon(tint = TextSecondary, size = 11.dp)
                                }
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = videoUploadBusy) {
                Surface(
                    color = BgCard,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .fillMaxWidth()
                        .border(1.dp, BorderGlow, RoundedCornerShape(16.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = videoStageLabel.ifBlank { "Compressing video..." },
                                color = CyanNeon,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${(videoProgress * 100f).toInt()}%",
                                color = TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        LinearProgressIndicator(
                            progress = { videoProgress.coerceIn(0f, 1f) },
                            color = CyanNeon,
                            trackColor = BgElevated,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(99.dp))
                        )
                    }
                }
            }

            AnimatedVisibility(visible = pendingImages.isNotEmpty()) {
                val firstImg = pendingImages.firstOrNull().orEmpty()
                val previewBmp = rememberDecodedDataUrlBitmap(firstImg)
                Surface(
                    color = BgCard,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .fillMaxWidth()
                        .border(1.dp, BorderGlow, RoundedCornerShape(16.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (previewBmp != null) {
                                Image(
                                    bitmap = previewBmp.asImageBitmap(),
                                    contentDescription = "Attachment",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                )
                            }
                            Text(if (pendingImages.size > 1) "${pendingImages.size} photos ready to send" else "Photo ready to send", color = CyanNeon, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Surface(
                                color = if (viewOnceMode) CyanNeon.copy(alpha = 0.25f) else BgElevated,
                                shape = CircleShape,
                                modifier = Modifier
                                    .border(1.dp, if (viewOnceMode) CyanNeon else BorderGlass, CircleShape)
                                    .clickable { viewOnceMode = !viewOnceMode }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    EyeIcon(tint = if (viewOnceMode) CyanNeon else TextMuted, size = 12.dp)
                                    Text("1x", color = if (viewOnceMode) CyanNeon else TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            TextButton(onClick = { pendingImages = emptyList(); viewOnceMode = false }) {
                                Text("Remove", color = DangerSoft, fontSize = 12.sp, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }

            Surface(
                color = BgGlass,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        if (isRecordingVoice) SolidColor(DangerSoft.copy(alpha = 0.65f)) else LightCatcherBorder,
                        RoundedCornerShape(24.dp)
                    )
            ) {
                if (isRecordingVoice) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = DangerRed.copy(alpha = 0.18f),
                            shape = CircleShape,
                            modifier = Modifier
                                .size(38.dp)
                                .border(1.dp, DangerSoft.copy(alpha = 0.45f), CircleShape)
                                .bouncyClick { stopVoiceRecording(send = false) }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                TrashIcon(tint = DangerSoft, size = 16.dp)
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(DangerSoft)
                        )
                        Text(
                            text = formatVoiceDuration(recordElapsedMs),
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(24.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val tail = recordedSamples.takeLast(22)
                            tail.forEach { sample ->
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height((4f + (sample / 100f) * 18f).dp)
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(CyanNeon)
                                )
                            }
                            if (tail.isEmpty()) {
                                Text("Recording voice...", color = TextMuted, fontSize = 12.sp)
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(BrandGradient)
                                .border(1.dp, LightCatcherBorder, CircleShape)
                                .bouncyClick { stopVoiceRecording(send = true) },
                            contentAlignment = Alignment.Center
                        ) {
                            SendArrowIcon(tint = OnAccent)
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = BgElevated,
                            shape = CircleShape,
                            modifier = Modifier
                                .size(42.dp)
                                .border(1.dp, BorderGlass, CircleShape)
                                .bouncyClick {
                                    val pickIntent = Intent(Intent.ACTION_GET_CONTENT).apply {
                                        type = "*/*"
                                        putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*"))
                                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                                        addCategory(Intent.CATEGORY_OPENABLE)
                                    }
                                    galleryPicker.launch(pickIntent)
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                PhotoIcon(tint = TextPrimary)
                            }
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 4.dp, vertical = 8.dp)
                        ) {
                            if (inputText.isEmpty()) {
                                Text("Message...", color = TextMuted, fontSize = 14.sp)
                            }
                            BasicTextField(
                                value = inputText,
                                onValueChange = { inputText = it },
                                textStyle = TextStyle(color = TextPrimary, fontSize = 14.sp),
                                cursorBrush = SolidColor(CyanNeon),
                                maxLines = 4,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        if (canSend) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(BrandGradient)
                                    .border(1.dp, LightCatcherBorder, CircleShape)
                                    .bouncyClick {
                                        if (wasTypingSent) {
                                            wasTypingSent = false
                                            onTypingChanged(false)
                                        }
                                        val txt = inputText.trim()
                                        val imgs = pendingImages
                                        val rep = replyTarget
                                        val vo = viewOnceMode
                                        replyTarget = null
                                        viewOnceMode = false
                                        if (imgs.isNotEmpty()) {
                                            imgs.forEachIndexed { index, imgData ->
                                                onSend(
                                                    if (index == 0) txt else "",
                                                    imgData,
                                                    "",
                                                    0L,
                                                    "",
                                                    if (index == 0) rep else null,
                                                    "",
                                                    "",
                                                    0L,
                                                    vo,
                                                    false
                                                )
                                            }
                                            inputText = ""
                                            pendingImages = emptyList()
                                        } else if (txt.isNotEmpty()) {
                                            onSend(txt, "", "", 0L, "", rep, "", "", 0L, vo, false)
                                            inputText = ""
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                SendArrowIcon(tint = OnAccent)
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(BgElevated)
                                    .border(1.dp, CyanNeon.copy(alpha = 0.45f), CircleShape)
                                    .bouncyClick {
                                        val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.RECORD_AUDIO
                                        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                                        if (granted) startVoiceRecording()
                                        else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                MicIcon(tint = CyanNeon, size = 18.dp)
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = !isAtBottom && pagedItems.itemCount > 0,
            enter = scaleIn(tween(180)) + fadeIn(tween(180)),
            exit = scaleOut(tween(150)) + fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = 78.dp)
        ) {
            Surface(
                color = BgCard,
                shape = RoundedCornerShape(99.dp),
                modifier = Modifier
                    .border(1.dp, BorderGlow, RoundedCornerShape(99.dp))
                    .bouncyClick {
                        scope.launch {
                            if (pagedItems.itemCount > 0) {
                                listState.animateScrollToItem(0)
                            }
                        }
                    }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    ChevronDownIcon(tint = CyanNeon, size = 14.dp)
                    Text(
                        text = "Latest",
                        color = CyanNeon,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

private val synloBitmapCache = object : LruCache<String, android.graphics.Bitmap>(12 * 1024) {
    override fun sizeOf(key: String, value: android.graphics.Bitmap): Int {
        return (value.byteCount / 1024).coerceAtLeast(1)
    }
}

@Composable
internal fun rememberDecodedDataUrlBitmap(dataUrl: String): android.graphics.Bitmap? {
    val key = remember(dataUrl) {
        if (dataUrl.isBlank()) ""
        else "${dataUrl.length}_${dataUrl.take(40).hashCode()}_${dataUrl.takeLast(24).hashCode()}"
    }
    val cached = if (key.isNotEmpty()) synloBitmapCache.get(key) else null
    val state = produceState(initialValue = cached, key1 = key) {
        if (key.isEmpty()) {
            value = null
            return@produceState
        }
        val fromCache = synloBitmapCache.get(key)
        if (fromCache != null) {
            value = fromCache
            return@produceState
        }
        val decoded = withContext(Dispatchers.Default) {
            decodeDataUrlBitmap(dataUrl)
        }
        if (decoded != null) {
            synloBitmapCache.put(key, decoded)
        }
        value = decoded
    }
    return state.value
}

private fun decodeDataUrlBitmap(dataUrl: String): android.graphics.Bitmap? {
    if (dataUrl.isBlank()) return null
    return try {
        val base64Part = dataUrl.substringAfter(",", "")
        if (base64Part.isBlank()) return null
        val bytes = Base64.decode(base64Part, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    } catch (_: Exception) {
        null
    }
}


@Composable
private fun CallsHubScreen(
    friends: List<FriendItem>,
    callHistory: List<CallLogEntry>,
    onBack: () -> Unit,
    onStartCall: (String, String, Boolean) -> Unit
) {
    val timeFmt = remember { java.text.SimpleDateFormat("MMM d, h:mm a", java.util.Locale.US) }

    Column(
        modifier = Modifier.fillMaxSize()
    ) {
        Surface(
            color = BgGlass,
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .fillMaxWidth()
                .border(1.dp, LightCatcherBorder, RoundedCornerShape(22.dp))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    color = BgElevated,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .size(38.dp)
                        .border(1.dp, BorderGlass, RoundedCornerShape(12.dp))
                        .bouncyClick { onBack() }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        BackArrowIcon(tint = TextPrimary)
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Calls",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                    Text(
                        text = "End-to-end encrypted voice & video",
                        color = TextMuted,
                        fontSize = 11.sp
                    )
                }
                Surface(
                    color = EmeraldLive.copy(alpha = 0.16f),
                    shape = CircleShape,
                    modifier = Modifier.border(1.dp, EmeraldLive.copy(alpha = 0.45f), CircleShape)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        LockShieldIcon(tint = EmeraldLive, size = 12.dp)
                        Text(
                            text = "HD P2P",
                            color = EmeraldLive,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(
                    text = "START A CALL (${friends.size})",
                    color = CyanNeon,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }

            if (friends.isEmpty()) {
                item {
                    Surface(
                        color = BgCard,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, BorderGlass, RoundedCornerShape(18.dp))
                    ) {
                        Text(
                            text = "Add friends in Chats to start voice or video calls.",
                            color = TextMuted,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(18.dp)
                        )
                    }
                }
            } else {
                itemsIndexed(friends, key = { idx, it -> "dial_${idx}_${it.friendId}" }) { _, f ->
                    Surface(
                        color = BgCard,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, LightCatcherBorder, RoundedCornerShape(18.dp))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SynloAvatar(
                                avatarData = f.avatarData,
                                seed = f.username,
                                initial = f.displayName.firstOrNull()?.uppercase() ?: "S",
                                sizeDp = 42,
                                cornerRadiusDp = 14,
                                textSizeSp = 16,
                                enablePreview = true,
                                previewTitle = f.displayName
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = f.displayName,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "@${f.username}",
                                    color = TextMuted,
                                    fontSize = 12.sp,
                                    maxLines = 1
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Surface(
                                    color = EmeraldLive.copy(alpha = 0.16f),
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .border(1.dp, EmeraldLive.copy(alpha = 0.45f), CircleShape)
                                        .bouncyClick { onStartCall(f.friendId, f.displayName, false) }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        PhoneIcon(tint = EmeraldLive, size = 17.dp)
                                    }
                                }
                                Surface(
                                    color = IndigoCore.copy(alpha = 0.24f),
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .border(1.dp, IndigoCore.copy(alpha = 0.55f), CircleShape)
                                        .bouncyClick { onStartCall(f.friendId, f.displayName, true) }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        VideoCameraIcon(tint = CyanNeon, size = 17.dp)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (callHistory.isNotEmpty()) {
                item {
                    Text(
                        text = "RECENT CALLS",
                        color = TextMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                itemsIndexed(callHistory, key = { idx, log -> "log_${idx}_${log.id}" }) { _, log ->
                    val isMissed = log.direction == "missed"
                    val dirLabel = when (log.direction) {
                        "incoming" -> "Incoming"
                        "missed" -> "Missed"
                        else -> "Outgoing"
                    }
                    val durLabel = if (log.durationSec > 0L) {
                        String.format(java.util.Locale.US, " • %02d:%02d", log.durationSec / 60L, log.durationSec % 60L)
                    } else ""
                    Surface(
                        color = BgCard,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, BorderGlass, RoundedCornerShape(16.dp))
                            .bouncyClick { onStartCall(log.peerId, log.peerName, log.isVideo) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val logAvatar = friends.find { it.friendId == log.peerId }?.avatarData.orEmpty()
                            SynloAvatar(
                                avatarData = logAvatar,
                                seed = log.peerName,
                                initial = log.peerName.firstOrNull()?.uppercase() ?: "S",
                                sizeDp = 38,
                                cornerRadiusDp = 12,
                                textSizeSp = 15,
                                enablePreview = true,
                                previewTitle = log.peerName
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = log.peerName,
                                    color = if (isMissed) DangerSoft else TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = "$dirLabel$durLabel • ${timeFmt.format(java.util.Date(log.timestampMs))}",
                                    color = TextMuted,
                                    fontSize = 11.sp
                                )
                            }
                            if (log.isVideo) {
                                VideoCameraIcon(tint = CyanNeon, size = 17.dp)
                            } else {
                                PhoneIcon(tint = if (isMissed) DangerSoft else EmeraldLive, size = 17.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SynloCallOverlay(
    callManager: SynloCallManager,
    onAcceptWithPermissions: () -> Unit,
    onRequestVideoUpgrade: () -> Unit,
    onRespondVideoUpgrade: (Boolean) -> Unit
) {
    if (callManager.phase == CallPhase.IDLE) return

    var elapsedSec by remember { mutableLongStateOf(0L) }
    LaunchedEffect(callManager.phase, callManager.connectedAtMillis) {
        if (callManager.phase != CallPhase.CONNECTED) {
            elapsedSec = 0L
        }
        while (callManager.phase == CallPhase.CONNECTED && callManager.connectedAtMillis > 0L) {
            elapsedSec = (System.currentTimeMillis() - callManager.connectedAtMillis) / 1000L
            kotlinx.coroutines.delay(1000L)
        }
    }

    val hours = elapsedSec / 3600L
    val mins = (elapsedSec % 3600L) / 60L
    val secs = elapsedSec % 60L
    val timerText = if (hours > 0L) {
        String.format(java.util.Locale.US, "%02d:%02d:%02d", hours, mins, secs)
    } else {
        String.format(java.util.Locale.US, "%02d:%02d", mins, secs)
    }

    val liveStatusText = when (callManager.phase) {
        CallPhase.OUTGOING_RINGING -> if (callManager.isPeerDeviceRinging) "Ringing..." else "Calling..."
        CallPhase.INCOMING_RINGING -> if (callManager.isVideoCall) "Synlo video call" else "Synlo voice call"
        CallPhase.CONNECTING -> "Connecting..."
        CallPhase.CONNECTED -> timerText
        CallPhase.ENDED -> "Call ended"
        CallPhase.IDLE -> ""
    }

    if (callManager.isMinimized && callManager.phase == CallPhase.CONNECTED) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .zIndex(100f),
            contentAlignment = Alignment.TopCenter
        ) {
            Surface(
                color = Color(0xFF064E3B),
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Color(0xFF34D399), CircleShape)
                    .bouncyClick { callManager.setMinimizedState(false) }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (callManager.isVideoCall) {
                            VideoCameraIcon(tint = Color(0xFFA7F3D0), size = 16.dp)
                        } else {
                            PhoneIcon(tint = Color(0xFFA7F3D0), size = 16.dp)
                        }
                        Text(
                            text = "${callManager.peerName} • $timerText",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                    Text(
                        text = "Tap to return",
                        color = Color(0xFFA7F3D0),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
        return
    }

    val ringScale = if (callManager.phase == CallPhase.OUTGOING_RINGING || callManager.phase == CallPhase.INCOMING_RINGING) {
        val pulse = rememberInfiniteTransition(label = "callRingPulse")
        pulse.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.24f,
            animationSpec = infiniteRepeatable(
                animation = tween(1100, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "ringScale"
        ).value
    } else 1.0f

    Surface(
        color = Color(0xFF060B13),
        modifier = Modifier
            .fillMaxSize()
            .zIndex(100f)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xFF0B192C),
                            Color(0xFF060B13),
                            Color(0xFF04070D)
                        )
                    )
                )
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            val remoteTrack = callManager.remoteVideoTrack
            if (callManager.isVideoCall && callManager.phase == CallPhase.CONNECTED && remoteTrack != null && !callManager.isPeerCameraOff) {
                androidx.compose.ui.viewinterop.AndroidView(
                    factory = { ctx ->
                        org.webrtc.SurfaceViewRenderer(ctx).apply {
                            init(callManager.eglBase.eglBaseContext, null)
                            setEnableHardwareScaler(true)
                            remoteTrack.addSink(this)
                        }
                    },
                    onRelease = { view ->
                        runCatching { remoteTrack.removeSink(view) }
                        runCatching { view.release() }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else if (callManager.isVideoCall && callManager.phase == CallPhase.CONNECTED && callManager.isPeerCameraOff) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(92.dp)
                                .clip(CircleShape)
                                .background(avatarBrushFor(callManager.peerName))
                                .border(2.dp, Color.White.copy(alpha = 0.22f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = callManager.peerName.firstOrNull()?.uppercase() ?: "S",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 34.sp
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Surface(
                            color = Color.White.copy(alpha = 0.12f),
                            shape = CircleShape
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CameraOffIcon(tint = Color(0xFFCBD5E1), size = 14.dp)
                                Text("Camera off", color = Color(0xFFCBD5E1), fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            val localTrack = callManager.localVideoTrack
            if (callManager.isVideoCall && callManager.phase == CallPhase.CONNECTED && localTrack != null && !callManager.isCameraOff) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 64.dp, end = 16.dp)
                        .size(width = 112.dp, height = 160.dp)
                        .border(1.5.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
                ) {
                    androidx.compose.ui.viewinterop.AndroidView(
                        factory = { ctx ->
                            org.webrtc.SurfaceViewRenderer(ctx).apply {
                                init(callManager.eglBase.eglBaseContext, null)
                                setMirror(true)
                                setZOrderMediaOverlay(true)
                                setEnableHardwareScaler(true)
                                localTrack.addSink(this)
                            }
                        },
                        onRelease = { view ->
                            runCatching { localTrack.removeSink(view) }
                            runCatching { view.release() }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (callManager.phase == CallPhase.CONNECTED) {
                        Surface(
                            color = Color.White.copy(alpha = 0.12f),
                            shape = CircleShape,
                            modifier = Modifier
                                .size(38.dp)
                                .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                                .bouncyClick { callManager.setMinimizedState(true) }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                ChevronDownIcon(tint = Color.White, size = 16.dp)
                            }
                        }
                    } else {
                        Spacer(Modifier.size(38.dp))
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LockShieldIcon(tint = Color(0xFF34D399), size = 13.dp)
                        Text(
                            text = "End-to-end encrypted",
                            color = Color(0xFF94A3B8),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    Spacer(Modifier.size(38.dp))
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(top = 12.dp)
                ) {
                    if (!callManager.isVideoCall || callManager.phase != CallPhase.CONNECTED) {
                        Box(contentAlignment = Alignment.Center) {
                            if (callManager.phase != CallPhase.CONNECTED) {
                                Box(
                                    modifier = Modifier
                                        .size((118 * ringScale).dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF10B981).copy(alpha = 0.14f))
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(104.dp)
                                    .clip(CircleShape)
                                    .background(avatarBrushFor(callManager.peerName))
                                    .border(2.dp, Color.White.copy(alpha = 0.25f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = callManager.peerName.firstOrNull()?.uppercase() ?: "S",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 40.sp
                                )
                            }
                        }
                        Spacer(Modifier.height(22.dp))
                    }

                    Text(
                        text = callManager.peerName.ifBlank { "Friend" },
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 28.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = liveStatusText,
                        color = if (callManager.phase == CallPhase.CONNECTED) Color(0xFF34D399) else Color(0xFFCBD5E1),
                        fontWeight = if (callManager.phase == CallPhase.CONNECTED) FontWeight.SemiBold else FontWeight.Normal,
                        fontSize = 16.sp
                    )
                }

                if (callManager.phase == CallPhase.INCOMING_RINGING) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 28.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(
                                color = Color(0xFFEF4444),
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(68.dp)
                                    .bouncyClick { callManager.rejectOrEndCall() }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    CloseIcon(tint = Color.White, size = 22.dp)
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(text = "Decline", color = Color(0xFFCBD5E1), fontSize = 13.sp)
                        }

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(
                                color = Color(0xFF10B981),
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(68.dp)
                                    .bouncyClick { onAcceptWithPermissions() }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (callManager.isVideoCall) {
                                        VideoCameraIcon(tint = Color.White, size = 26.dp)
                                    } else {
                                        PhoneIcon(tint = Color.White, size = 26.dp)
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(text = "Accept", color = Color(0xFF34D399), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (!callManager.isVideoCall && callManager.incomingVideoUpgradePending) {
                            Surface(
                                color = Color(0xE61E293B),
                                shape = RoundedCornerShape(20.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 12.dp)
                                    .border(1.dp, Color(0xFF38BDF8).copy(alpha = 0.55f), RoundedCornerShape(20.dp))
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        VideoCameraIcon(tint = Color(0xFF38BDF8), size = 18.dp)
                                        Text(
                                            text = "${callManager.peerName.ifBlank { "Friend" }} wants to switch to video call",
                                            color = Color.White,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.sp
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Surface(
                                            color = Color.White.copy(alpha = 0.12f),
                                            shape = CircleShape,
                                            modifier = Modifier
                                                .weight(1f)
                                                .bouncyClick { onRespondVideoUpgrade(false) }
                                        ) {
                                            Box(
                                                modifier = Modifier.padding(vertical = 8.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text("Decline", color = Color(0xFFCBD5E1), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                        Surface(
                                            color = Color(0xFF10B981),
                                            shape = CircleShape,
                                            modifier = Modifier
                                                .weight(1f)
                                                .bouncyClick { onRespondVideoUpgrade(true) }
                                        ) {
                                            Box(
                                                modifier = Modifier.padding(vertical = 8.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text("Switch to Video", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            }
                        } else if (!callManager.isVideoCall && callManager.outgoingVideoUpgradePending) {
                            Surface(
                                color = Color(0xCC0F172A),
                                shape = CircleShape,
                                modifier = Modifier
                                    .padding(bottom = 10.dp)
                                    .border(1.dp, Color(0xFF38BDF8).copy(alpha = 0.4f), CircleShape)
                            ) {
                                Text(
                                    text = "Requesting video call...",
                                    color = Color(0xFF7DD3FC),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                )
                            }
                        }

                        Surface(
                            color = Color(0xCC111827),
                            shape = RoundedCornerShape(32.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 14.dp)
                                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(32.dp))
                        ) {
                            val btnSize = if (callManager.isVideoCall) 46.dp else 50.dp
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Surface(
                                        color = if (callManager.isSpeakerOn) Color.White else Color.White.copy(alpha = 0.12f),
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .size(btnSize)
                                            .bouncyClick { callManager.toggleSpeaker() }
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            SpeakerIcon(
                                                tint = if (callManager.isSpeakerOn) Color(0xFF0F172A) else Color.White,
                                                size = 19.dp
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = "Speaker",
                                        color = if (callManager.isSpeakerOn) Color.White else Color(0xFF94A3B8),
                                        fontSize = 11.sp
                                    )
                                }

                                if (callManager.isVideoCall) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Surface(
                                            color = if (callManager.isCameraOff) Color.White else Color.White.copy(alpha = 0.12f),
                                            shape = CircleShape,
                                            modifier = Modifier
                                                .size(btnSize)
                                                .bouncyClick { callManager.toggleCamera() }
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                if (callManager.isCameraOff) {
                                                    CameraOffIcon(tint = Color(0xFF0F172A), size = 19.dp)
                                                } else {
                                                    VideoCameraIcon(tint = Color.White, size = 19.dp)
                                                }
                                            }
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            text = if (callManager.isCameraOff) "Cam Off" else "Camera",
                                            color = if (callManager.isCameraOff) Color.White else Color(0xFF94A3B8),
                                            fontSize = 11.sp
                                        )
                                    }

                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Surface(
                                            color = Color.White.copy(alpha = 0.12f),
                                            shape = CircleShape,
                                            modifier = Modifier
                                                .size(btnSize)
                                                .bouncyClick { callManager.switchCamera() }
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                CameraFlipIcon(tint = Color.White, size = 19.dp)
                                            }
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Text(text = "Flip", color = Color(0xFF94A3B8), fontSize = 11.sp)
                                    }
                                } else if (callManager.phase == CallPhase.CONNECTED) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Surface(
                                            color = if (callManager.outgoingVideoUpgradePending) Color(0xFF38BDF8).copy(alpha = 0.25f) else Color.White.copy(alpha = 0.12f),
                                            shape = CircleShape,
                                            modifier = Modifier
                                                .size(btnSize)
                                                .bouncyClick {
                                                    if (!callManager.outgoingVideoUpgradePending) onRequestVideoUpgrade()
                                                }
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                VideoCameraIcon(
                                                    tint = if (callManager.outgoingVideoUpgradePending) Color(0xFF38BDF8) else Color.White,
                                                    size = 19.dp
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            text = if (callManager.outgoingVideoUpgradePending) "Wait" else "Video",
                                            color = if (callManager.outgoingVideoUpgradePending) Color(0xFF7DD3FC) else Color(0xFF94A3B8),
                                            fontSize = 11.sp
                                        )
                                    }
                                }

                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Surface(
                                        color = if (callManager.isMuted) Color.White else Color.White.copy(alpha = 0.12f),
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .size(btnSize)
                                            .bouncyClick { callManager.toggleMute() }
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            if (callManager.isMuted) {
                                                MicOffIcon(tint = Color(0xFF0F172A), size = 19.dp)
                                            } else {
                                                MicIcon(tint = Color.White, size = 19.dp)
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = if (callManager.isMuted) "Unmute" else "Mute",
                                        color = if (callManager.isMuted) Color.White else Color(0xFF94A3B8),
                                        fontSize = 11.sp
                                    )
                                }

                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Surface(
                                        color = Color(0xFFEF4444),
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .size(52.dp)
                                            .bouncyClick { callManager.rejectOrEndCall() }
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            CloseIcon(tint = Color.White, size = 19.dp)
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Text(text = "End", color = Color(0xFFFCA5A5), fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
