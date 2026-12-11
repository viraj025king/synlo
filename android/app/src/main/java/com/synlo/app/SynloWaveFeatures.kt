package com.synlo.app

import android.content.Intent
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun generateQrBitmap(
    content: String,
    sizePx: Int = 512,
    foregroundArgb: Int = 0xFF0F172A.toInt(),
    backgroundArgb: Int = 0xFFFFFFFF.toInt()
): android.graphics.Bitmap? {
    if (content.isBlank()) return null
    return runCatching {
        val hints = mapOf(EncodeHintType.MARGIN to 1)
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val pixels = IntArray(sizePx * sizePx)
        for (y in 0 until sizePx) {
            val offset = y * sizePx
            for (x in 0 until sizePx) {
                pixels[offset + x] = if (matrix.get(x, y)) foregroundArgb else backgroundArgb
            }
        }
        android.graphics.Bitmap.createBitmap(sizePx, sizePx, android.graphics.Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
        }
    }.getOrNull()
}

internal fun formatLastSeenLabel(isOnline: Boolean, rawIso: String): String {
    if (isOnline) return "Online"
    if (rawIso.isBlank()) return ""
    return runCatching {
        val norm = rawIso.trim().let {
            if (it.endsWith("Z") || it.contains("+") || it.drop(10).contains("-")) it
            else it.replace(" ", "T") + "Z"
        }
        val zdt = Instant.parse(norm).atZone(ZoneId.systemDefault())
        val today = LocalDate.now(ZoneId.systemDefault())
        val timeFmt = DateTimeFormatter.ofPattern("h:mm a", Locale.US).format(zdt)
        when {
            zdt.toLocalDate() == today -> "last seen today at $timeFmt"
            zdt.toLocalDate() == today.minusDays(1) -> "last seen yesterday at $timeFmt"
            else -> "last seen ${DateTimeFormatter.ofPattern("MMM d", Locale.US).format(zdt)}"
        }
    }.getOrDefault("")
}

@Composable
internal fun StoriesAndNotesStrip(
    me: UserProfile,
    friends: List<FriendItem>,
    stories: List<StoryItem>,
    onOpenCreateStory: () -> Unit,
    onOpenStoryUser: (String) -> Unit,
    onOpenMoodPicker: () -> Unit
) {
    val colors = SynloTheme.colors
    val myStories = remember(stories, me.id) { stories.filter { it.userId == me.id } }
    val friendStoriesByUser = remember(stories, me.id) {
        stories.filter { it.userId != me.id }.groupBy { it.userId }
    }
    val orderedPeople = remember(friends, friendStoriesByUser) {
        val storyUsers = friendStoriesByUser.keys.toList()
        friends
            .distinctBy { it.friendId }
            .filter { it.friendId in storyUsers || it.moodText.isNotBlank() }
            .sortedByDescending { it.friendId in storyUsers }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(horizontal = 2.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            item(key = "my_story_slot") {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(66.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(CircleShape)
                            .clickable {
                                if (myStories.isNotEmpty()) onOpenStoryUser(me.id)
                                else onOpenCreateStory()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        val ringBrush = if (myStories.isNotEmpty()) colors.brandGradient else SolidColor(colors.borderGlass)
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .border(2.dp, ringBrush, CircleShape)
                                .padding(3.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            SynloAvatar(
                                avatarData = me.avatarData,
                                seed = me.username,
                                initial = me.displayName.firstOrNull()?.uppercase() ?: "S",
                                sizeDp = 48,
                                cornerRadiusDp = -1,
                                textSizeSp = 17
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .align(Alignment.BottomEnd)
                                .clip(CircleShape)
                                .background(colors.accentPrimary)
                                .border(1.5.dp, colors.bgVoid, CircleShape)
                                .clickable { onOpenCreateStory() },
                            contentAlignment = Alignment.Center
                        ) {
                            PlusIcon(tint = colors.onAccent, size = 11.dp)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (me.moodText.isNotBlank()) me.moodText else "Your Story",
                        color = if (me.moodText.isNotBlank()) colors.accentTertiary else colors.textSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable { onOpenMoodPicker() }
                    )
                }
            }

            items(orderedPeople, key = { it.friendId }) { f ->
                val userStories = friendStoriesByUser[f.friendId].orEmpty()
                val hasUnseen = userStories.any { !it.seenByMe }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(66.dp)
                        .clickable {
                            if (userStories.isNotEmpty()) onOpenStoryUser(f.friendId)
                        }
                ) {
                    Box(contentAlignment = Alignment.TopCenter) {
                        val ringBrush = when {
                            hasUnseen -> colors.brandGradient
                            userStories.isNotEmpty() -> SolidColor(colors.textMuted.copy(alpha = 0.55f))
                            else -> SolidColor(colors.borderGlass)
                        }
                        Box(
                            modifier = Modifier
                                .size(58.dp)
                                .border(if (userStories.isNotEmpty()) 2.dp else 1.dp, ringBrush, CircleShape)
                                .padding(3.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            SynloAvatar(
                                avatarData = f.avatarData,
                                seed = f.username,
                                initial = f.displayName.firstOrNull()?.uppercase() ?: "?",
                                sizeDp = 48,
                                cornerRadiusDp = -1,
                                textSizeSp = 17
                            )
                        }
                        if (f.moodText.isNotBlank()) {
                            Surface(
                                color = colors.bgCard,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .offset(y = (-5).dp)
                                    .border(1.dp, colors.borderGlow, RoundedCornerShape(8.dp))
                            ) {
                                Text(
                                    text = f.moodText.take(12),
                                    color = colors.accentTertiary,
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = f.displayName,
                        color = if (hasUnseen) colors.textPrimary else colors.textMuted,
                        fontSize = 10.sp,
                        fontWeight = if (hasUnseen) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
internal fun CreateStoryDialog(
    token: String,
    onDismiss: () -> Unit,
    onCreated: (StoryItem) -> Unit,
    onToast: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = SynloTheme.colors
    var caption by remember { mutableStateOf("") }
    var mediaData by remember { mutableStateOf("") }
    var bgStyle by remember { mutableStateOf("obsidian") }
    var busy by remember { mutableStateOf(false) }

    val styles = remember {
        listOf(
            "obsidian" to Brush.linearGradient(listOf(Color(0xFF312E81), Color(0xFF0F172A))),
            "cyber" to Brush.linearGradient(listOf(Color(0xFF0284C7), Color(0xFF4F46E5))),
            "emerald" to Brush.linearGradient(listOf(Color(0xFF059669), Color(0xFF0F766E))),
            "crimson" to Brush.linearGradient(listOf(Color(0xFFE11D48), Color(0xFF7C3AED)))
        )
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val uri = res.data?.data ?: return@rememberLauncherForActivityResult
        scope.launch {
            val encoded = SynloApi.uriToCompressedDataUrl(context, uri)
            if (!encoded.isNullOrBlank()) mediaData = encoded
        }
    }

    Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
        Surface(
            color = colors.bgCard,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, colors.lightCatcherBorder, RoundedCornerShape(24.dp))
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Share 24h Story", color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                val selectedBrush = styles.firstOrNull { it.first == bgStyle }?.second ?: styles.first().second
                val bmp = rememberDecodedDataUrlBitmap(mediaData)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(selectedBrush)
                        .border(1.dp, colors.borderGlass, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Story photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else if (caption.isBlank()) {
                        Text(
                            text = "Type a status or pick a photo",
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 13.sp
                        )
                    }
                    if (caption.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .background(Color.Black.copy(alpha = if (bmp != null) 0.56f else 0f))
                                .padding(12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = caption,
                                color = Color.White,
                                fontSize = if (bmp != null) 14.sp else 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    styles.forEach { (id, brush) ->
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(brush)
                                .border(
                                    if (bgStyle == id) 2.dp else 1.dp,
                                    if (bgStyle == id) colors.accentTertiary else colors.borderGlass,
                                    CircleShape
                                )
                                .clickable { bgStyle = id }
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(
                        onClick = {
                            val pick = Intent(Intent.ACTION_GET_CONTENT).apply {
                                type = "image/*"
                                addCategory(Intent.CATEGORY_OPENABLE)
                            }
                            photoPicker.launch(pick)
                        },
                        shape = RoundedCornerShape(11.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        PhotoIcon(tint = colors.accentTertiary, size = 14.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(if (mediaData.isBlank()) "Add Photo" else "Change", color = colors.textPrimary, fontSize = 12.sp)
                    }
                }

                OutlinedTextField(
                    value = caption,
                    onValueChange = { caption = it.take(220) },
                    placeholder = { Text("Write a 24h status...", color = colors.textMuted) },
                    singleLine = false,
                    maxLines = 3,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(enabled = !busy, onClick = onDismiss) {
                        Text("Cancel", color = colors.textSecondary)
                    }
                    Spacer(Modifier.width(6.dp))
                    Button(
                        enabled = !busy && (caption.isNotBlank() || mediaData.isNotBlank()),
                        onClick = {
                            busy = true
                            scope.launch {
                                try {
                                    val st = SynloApi.createStory(token, mediaData, caption, bgStyle)
                                    onCreated(st)
                                    onDismiss()
                                } catch (e: Exception) {
                                    onToast(e.message ?: "Failed to post story")
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary)
                    ) {
                        Text(if (busy) "Posting..." else "Post Story", color = colors.onAccent, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
internal fun StoryViewerDialog(
    token: String,
    myId: String,
    userStories: List<StoryItem>,
    onDismiss: () -> Unit,
    onViewed: (String) -> Unit,
    onDeleteStory: (String) -> Unit,
    onReplyDm: (userId: String, username: String, replyText: String) -> Unit
) {
    if (userStories.isEmpty()) return
    var index by remember(userStories) { mutableIntStateOf(0) }
    val current = userStories.getOrNull(index) ?: return
    var progress by remember(current.id) { mutableFloatStateOf(0f) }
    var replyText by remember { mutableStateOf("") }
    var showViewers by remember { mutableStateOf(false) }

    LaunchedEffect(current.id) {
        onViewed(current.id)
        val steps = 80
        for (i in 1..steps) {
            if (showViewers || replyText.isNotBlank()) {
                delay(200L)
            } else {
                delay(70L)
                progress = i.toFloat() / steps.toFloat()
            }
        }
        if (!showViewers && replyText.isBlank()) {
            if (index < userStories.lastIndex) index++
            else onDismiss()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val bgBrush = when (current.bgStyle) {
            "cyber" -> Brush.verticalGradient(listOf(Color(0xFF0284C7), Color(0xFF0F172A)))
            "emerald" -> Brush.verticalGradient(listOf(Color(0xFF059669), Color(0xFF042F2E)))
            "crimson" -> Brush.verticalGradient(listOf(Color(0xFFE11D48), Color(0xFF1F1229)))
            else -> Brush.verticalGradient(listOf(Color(0xFF312E81), Color(0xFF05070D)))
        }
        val bmp = rememberDecodedDataUrlBitmap(current.mediaData)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(bgBrush)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Story",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
            if (current.caption.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(if (bmp != null) Alignment.BottomCenter else Alignment.Center)
                        .padding(horizontal = 24.dp, vertical = if (bmp != null) 96.dp else 0.dp)
                        .background(
                            if (bmp != null) Color.Black.copy(alpha = 0.6f) else Color.Transparent,
                            RoundedCornerShape(16.dp)
                        )
                        .padding(14.dp)
                ) {
                    Text(
                        text = current.caption,
                        color = Color.White,
                        fontSize = if (bmp != null) 16.sp else 23.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Row(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable {
                            if (index > 0) index-- else onDismiss()
                        }
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable {
                            if (index < userStories.lastIndex) index++ else onDismiss()
                        }
                )
            }

            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.4f))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    userStories.forEachIndexed { idx, _ ->
                        val frac = when {
                            idx < index -> 1f
                            idx == index -> progress
                            else -> 0f
                        }
                        LinearProgressIndicator(
                            progress = { frac },
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.3f),
                            modifier = Modifier
                                .weight(1f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(99.dp))
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SynloAvatar(
                            avatarData = current.avatarData,
                            seed = current.username,
                            initial = current.displayName.firstOrNull()?.uppercase() ?: "S",
                            sizeDp = 34,
                            cornerRadiusDp = -1,
                            textSizeSp = 13
                        )
                        Column {
                            Text(current.displayName, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text(
                                text = SynloApi.formatLocalTime(current.createdAt),
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 11.sp
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (current.userId == myId) {
                            Surface(
                                color = Color.White.copy(alpha = 0.16f),
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clickable {
                                        onDeleteStory(current.id)
                                        onDismiss()
                                    }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    TrashIcon(tint = Color(0xFFFCA5A5), size = 15.dp)
                                }
                            }
                        }
                        Surface(
                            color = Color.White.copy(alpha = 0.16f),
                            shape = CircleShape,
                            modifier = Modifier
                                .size(34.dp)
                                .clickable { onDismiss() }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                CloseIcon(tint = Color.White, size = 14.dp)
                            }
                        }
                    }
                }
            }

            if (current.userId == myId) {
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(99.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(18.dp)
                        .clickable { showViewers = !showViewers }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        EyeIcon(tint = Color.White, size = 15.dp)
                        Text(
                            text = "${current.viewsCount} ${if (current.viewsCount == 1) "view" else "views"}",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            } else {
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(99.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(99.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            if (replyText.isEmpty()) {
                                Text("Reply to ${current.displayName}'s story...", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
                            }
                            BasicTextField(
                                value = replyText,
                                onValueChange = { replyText = it },
                                textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                                cursorBrush = SolidColor(Color.White),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (replyText.isNotBlank()) {
                            Surface(
                                color = Color(0xFF4F46E5),
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clickable {
                                        val txt = replyText.trim()
                                        replyText = ""
                                        onReplyDm(current.userId, current.username, txt)
                                        onDismiss()
                                    }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    SendArrowIcon(tint = Color.White, size = 15.dp)
                                }
                            }
                        }
                    }
                }
            }

            if (showViewers && current.userId == myId) {
                Surface(
                    color = SynloTheme.colors.bgCard,
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                ) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Seen by", color = SynloTheme.colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("Close", color = SynloTheme.colors.accentTertiary, fontSize = 13.sp, modifier = Modifier.clickable { showViewers = false })
                        }
                        if (current.viewers.isEmpty()) {
                            Text("No views yet", color = SynloTheme.colors.textMuted, fontSize = 12.sp)
                        } else {
                            val uniqueViewers = remember(current.viewers) { current.viewers.distinctBy { it.viewerId } }
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(uniqueViewers, key = { it.viewerId }) { v ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("@${v.viewerName}", color = SynloTheme.colors.textPrimary, fontSize = 13.sp)
                                        Text(SynloApi.formatLocalTime(v.viewedAt), color = SynloTheme.colors.textMuted, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SynloQrCardDialog(
    user: UserProfile,
    onDismiss: () -> Unit,
    onCopyUid: () -> Unit
) {
    val colors = SynloTheme.colors
    val qrPayload = remember(user.username, user.uid) {
        "synlo://add?u=${user.username}&uid=${user.uid}"
    }
    val qrBitmap = remember(qrPayload) {
        generateQrBitmap(qrPayload, 512)
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = colors.bgCard,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, colors.lightCatcherBorder, RoundedCornerShape(24.dp))
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Synlo QR Card", color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = "Scan to add @${user.username} instantly",
                    color = colors.textSecondary,
                    fontSize = 12.sp
                )
                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.padding(4.dp)
                ) {
                    if (qrBitmap != null) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "Synlo QR",
                            modifier = Modifier
                                .size(200.dp)
                                .padding(12.dp)
                        )
                    }
                }
                Text(
                    text = "UID: ${user.uid}",
                    color = colors.accentTertiary,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onCopyUid,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Copy UID", color = colors.textPrimary, fontSize = 12.sp)
                    }
                    Button(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Done", color = colors.onAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
internal fun MoodPickerDialog(
    currentMood: String,
    onDismiss: () -> Unit,
    onSaveMood: (String) -> Unit
) {
    val colors = SynloTheme.colors
    var text by remember { mutableStateOf(currentMood) }
    val presets = remember { listOf("Available", "In Class", "Gaming", "Busy", "Focus Mode", "At Gym") }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = colors.bgCard,
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, colors.lightCatcherBorder, RoundedCornerShape(22.dp))
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Live Mood Note", color = colors.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("Shown as a bubble above your Story avatar for friends.", color = colors.textMuted, fontSize = 11.sp)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(36) },
                    singleLine = true,
                    placeholder = { Text("Type a short mood...", color = colors.textMuted) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(presets) { p ->
                        Surface(
                            color = if (text == p) colors.accentPrimary.copy(alpha = 0.25f) else colors.bgElevated,
                            shape = RoundedCornerShape(99.dp),
                            modifier = Modifier
                                .border(1.dp, if (text == p) colors.accentTertiary else colors.borderGlass, RoundedCornerShape(99.dp))
                                .clickable { text = p }
                        ) {
                            Text(p, color = colors.textPrimary, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(onClick = { onSaveMood(""); onDismiss() }) {
                        Text("Clear Mood", color = colors.dangerSoft)
                    }
                    Row {
                        TextButton(onClick = onDismiss) { Text("Cancel", color = colors.textSecondary) }
                        Button(
                            onClick = { onSaveMood(text.trim()); onDismiss() },
                            shape = RoundedCornerShape(11.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary)
                        ) {
                            Text("Save", color = colors.onAccent, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CreateOrJoinGroupDialog(
    token: String,
    friends: List<FriendItem>,
    onDismiss: () -> Unit,
    onDone: (GroupDetails, List<GroupItem>) -> Unit,
    onToast: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val colors = SynloTheme.colors
    var modeCreate by remember { mutableStateOf(true) }
    var groupName by remember { mutableStateOf("") }
    var joinCode by remember { mutableStateOf("") }
    val selectedIds = remember { mutableStateListOf<String>() }
    var busy by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
        Surface(
            color = colors.bgCard,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, colors.lightCatcherBorder, RoundedCornerShape(24.dp))
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        color = if (modeCreate) colors.accentPrimary else colors.bgElevated,
                        shape = RoundedCornerShape(11.dp),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { modeCreate = true }
                    ) {
                        Box(Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                            Text("New Group", color = if (modeCreate) colors.onAccent else colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Surface(
                        color = if (!modeCreate) colors.accentPrimary else colors.bgElevated,
                        shape = RoundedCornerShape(11.dp),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { modeCreate = false }
                    ) {
                        Box(Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                            Text("Join by Code", color = if (!modeCreate) colors.onAccent else colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                if (modeCreate) {
                    OutlinedTextField(
                        value = groupName,
                        onValueChange = { groupName = it.take(40) },
                        singleLine = true,
                        label = { Text("Group Name") },
                        shape = RoundedCornerShape(13.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Select Friends (${selectedIds.size})", color = colors.textSecondary, fontSize = 12.sp)
                    LazyColumn(modifier = Modifier.heightIn(max = 180.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(friends, key = { it.friendId }) { f ->
                            val picked = f.username in selectedIds
                            Surface(
                                color = if (picked) colors.accentPrimary.copy(alpha = 0.2f) else colors.bgElevated,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, if (picked) colors.accentTertiary else colors.borderGlass, RoundedCornerShape(12.dp))
                                    .clickable {
                                        if (picked) selectedIds.remove(f.username) else selectedIds.add(f.username)
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("@${f.username}", color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                    if (picked) CheckIcon(tint = colors.accentTertiary, size = 14.dp)
                                }
                            }
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = joinCode,
                        onValueChange = { joinCode = it.uppercase().take(16) },
                        singleLine = true,
                        label = { Text("Group Invite Code (GRP-...)") },
                        shape = RoundedCornerShape(13.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(enabled = !busy, onClick = onDismiss) {
                        Text("Cancel", color = colors.textSecondary)
                    }
                    Button(
                        enabled = !busy && (if (modeCreate) groupName.trim().length >= 2 else joinCode.trim().length >= 4),
                        onClick = {
                            busy = true
                            scope.launch {
                                try {
                                    val pair = if (modeCreate) {
                                        SynloApi.createGroup(token, groupName, selectedIds.toList())
                                    } else {
                                        SynloApi.joinGroupByCode(token, joinCode)
                                    }
                                    onDone(pair.first, pair.second)
                                    onDismiss()
                                } catch (e: Exception) {
                                    onToast(e.message ?: "Action failed")
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary)
                    ) {
                        Text(if (busy) "Please wait..." else if (modeCreate) "Create" else "Join", color = colors.onAccent, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
internal fun LinkPreviewCard(
    linkPreviewJson: String,
    isSent: Boolean
) {
    val preview = remember(linkPreviewJson) {
        if (linkPreviewJson.isBlank()) null else runCatching {
            val o = JSONObject(linkPreviewJson)
            LinkPreviewData(
                url = o.optString("url", ""),
                title = o.optString("title", ""),
                description = o.optString("description", ""),
                siteName = o.optString("site_name", "")
            ).takeIf { it.url.isNotBlank() && it.title.isNotBlank() }
        }.getOrNull()
    } ?: return
    val context = LocalContext.current
    val colors = SynloTheme.colors
    Surface(
        color = if (isSent) Color.Black.copy(alpha = 0.24f) else colors.bgCard,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .border(1.dp, if (isSent) Color.White.copy(alpha = 0.22f) else colors.borderGlow, RoundedCornerShape(12.dp))
            .clickable {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(preview.url)))
                }
            }
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (preview.siteName.isNotBlank()) {
                Text(
                    text = preview.siteName.uppercase(),
                    color = if (isSent) Color(0xFFBAE6FD) else colors.accentTertiary,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
            Text(
                text = preview.title,
                color = if (isSent) Color.White else colors.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (preview.description.isNotBlank()) {
                Text(
                    text = preview.description,
                    color = if (isSent) Color.White.copy(alpha = 0.78f) else colors.textSecondary,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun ViewOnceSecureDialog(
    msg: ChatMessage,
    onDismissAndConsume: () -> Unit
) {
    val view = LocalView.current
    DisposableEffect(msg.id) {
        val win = (view.context as? android.app.Activity)?.window
        win?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            win?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
    val bmp = rememberDecodedDataUrlBitmap(msg.imageData)
    Dialog(
        onDismissRequest = onDismissAndConsume,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "View once",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    EyeIcon(tint = Color(0xFF38BDF8), size = 34.dp)
                    Text("View-Once Media", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    if (msg.content.isNotBlank()) {
                        Text(msg.content, color = Color(0xFFCBD5E1), fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 28.dp))
                    }
                }
            }
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.68f))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("View Once • Protected", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text("Screenshots disabled • Disappears when closed", color = Color(0xFF94A3B8), fontSize = 11.sp)
                }
                Surface(
                    color = Color.White.copy(alpha = 0.18f),
                    shape = CircleShape,
                    modifier = Modifier
                        .size(36.dp)
                        .clickable { onDismissAndConsume() }
                ) {
                    Box(contentAlignment = Alignment.Center) { CloseIcon(tint = Color.White, size = 15.dp) }
                }
            }
        }
    }
}

@Composable
internal fun ForwardMessageDialog(
    friends: List<FriendItem>,
    groups: List<GroupItem>,
    onDismiss: () -> Unit,
    onSelectTarget: (roomCode: String, title: String) -> Unit
) {
    val colors = SynloTheme.colors
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = colors.bgCard,
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, colors.lightCatcherBorder, RoundedCornerShape(22.dp))
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Forward To", color = colors.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                LazyColumn(modifier = Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(groups, key = { "grp_${it.code}" }) { g ->
                        Surface(
                            color = colors.bgElevated,
                            shape = RoundedCornerShape(13.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectTarget(g.code, g.name); onDismiss() }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                GroupIcon(tint = colors.accentTertiary, size = 18.dp)
                                Text(g.name, color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            }
                        }
                    }
                    items(friends, key = { "fr_${it.friendId}" }) { f ->
                        Surface(
                            color = colors.bgElevated,
                            shape = RoundedCornerShape(13.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectTarget(f.dmRoomCode, f.displayName); onDismiss() }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                SynloAvatar(f.avatarData, f.username, f.displayName.firstOrNull()?.uppercase() ?: "S", 30, 10, 12)
                                Column {
                                    Text(f.displayName, color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    Text("@${f.username}", color = colors.textMuted, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel", color = colors.accentTertiary) }
                }
            }
        }
    }
}

@Composable
internal fun ContactProfileHubDialog(
    target: ActiveChatTarget,
    token: String,
    myId: String,
    friends: List<FriendItem>,
    groups: List<GroupItem>,
    sharedMediaMessages: List<MessageEntity>,
    onDismiss: () -> Unit,
    onToggleChatPref: (isPinned: Boolean?, isArchived: Boolean?, isMuted: Boolean?) -> Unit,
    onGroupUpdated: (List<GroupItem>) -> Unit,
    onOpenImage: (String) -> Unit,
    onOpenVideo: (String) -> Unit,
    onToast: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = SynloTheme.colors
    var activeTab by remember { mutableStateOf("media") } // media, voice, links, members
    var groupDetails by remember(target.code) { mutableStateOf<GroupDetails?>(null) }
    var newMemberHandle by remember { mutableStateOf("") }
    var busyGroup by remember { mutableStateOf(false) }

    LaunchedEffect(target.code, target.isGroup) {
        if (target.isGroup && token.isNotBlank()) {
            runCatching { groupDetails = SynloApi.fetchGroupDetails(token, target.code) }
        }
    }

    val mediaImgs = remember(sharedMediaMessages) { sharedMediaMessages.filter { it.imageData.isNotBlank() || it.videoUrl.isNotBlank() } }
    val voiceMsgs = remember(sharedMediaMessages) { sharedMediaMessages.filter { it.audioData.isNotBlank() } }
    val linkMsgs = remember(sharedMediaMessages) { sharedMediaMessages.filter { it.linkPreviewJson.isNotBlank() || it.content.contains("https://", true) } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = colors.bgCard,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 28.dp)
                .border(1.dp, colors.lightCatcherBorder, RoundedCornerShape(24.dp))
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        SynloAvatar(
                            avatarData = target.avatarData,
                            seed = target.badge,
                            initial = target.title.firstOrNull()?.uppercase() ?: "S",
                            sizeDp = 54,
                            cornerRadiusDp = 18,
                            textSizeSp = 20,
                            enablePreview = true,
                            previewTitle = target.title
                        )
                        Column {
                            Text(target.title, color = colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text(
                                text = if (target.isGroup) "Invite: ${target.code}" else "${target.badge}${if (target.peerUid.isNotBlank()) " • UID ${target.peerUid}" else ""}",
                                color = colors.accentTertiary,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                            if (target.peerMood.isNotBlank()) {
                                Text("Mood: ${target.peerMood}", color = colors.emeraldLive, fontSize = 11.sp)
                            }
                        }
                    }
                    Surface(
                        color = colors.bgElevated,
                        shape = CircleShape,
                        modifier = Modifier
                            .size(34.dp)
                            .clickable { onDismiss() }
                    ) {
                        Box(contentAlignment = Alignment.Center) { CloseIcon(tint = colors.textSecondary, size = 14.dp) }
                    }
                }

                if (target.peerBio.isNotBlank()) {
                    Text(target.peerBio, color = colors.textSecondary, fontSize = 12.sp)
                }

                if (!target.isGroup && !target.isAnon) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val actionChips = listOf(
                            Triple(if (target.isPinned) "Pinned" else "Pin", target.isPinned) { onToggleChatPref(!target.isPinned, null, null) },
                            Triple(if (target.isMuted) "Muted" else "Mute", target.isMuted) { onToggleChatPref(null, null, !target.isMuted) },
                            Triple(if (target.isArchived) "Unarchive" else "Archive", target.isArchived) { onToggleChatPref(null, !target.isArchived, null) }
                        )
                        actionChips.forEach { (label, active, onClickChip) ->
                            Surface(
                                color = if (active) colors.accentPrimary.copy(alpha = 0.22f) else colors.bgElevated,
                                shape = RoundedCornerShape(11.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .border(1.dp, if (active) colors.accentTertiary else colors.borderGlass, RoundedCornerShape(11.dp))
                                    .clickable { onClickChip() }
                            ) {
                                Text(
                                    text = label,
                                    color = if (active) colors.accentTertiary else colors.textPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                val tabs = buildList {
                    add("media" to "Media (${mediaImgs.size})")
                    add("voice" to "Voice (${voiceMsgs.size})")
                    add("links" to "Links (${linkMsgs.size})")
                    if (target.isGroup) add("members" to "Members")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    tabs.forEach { (id, title) ->
                        val sel = activeTab == id
                        Surface(
                            color = if (sel) colors.accentPrimary else colors.bgElevated,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .clickable { activeTab = id }
                        ) {
                            Text(
                                text = title,
                                color = if (sel) colors.onAccent else colors.textSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(vertical = 7.dp),
                                maxLines = 1
                            )
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    when (activeTab) {
                        "media" -> {
                            if (mediaImgs.isEmpty()) {
                                item { Text("No shared photos or videos yet.", color = colors.textMuted, fontSize = 12.sp) }
                            } else {
                                items(mediaImgs, key = { it.id }) { m ->
                                    Surface(
                                        color = colors.bgElevated,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                if (m.videoUrl.isNotBlank()) onOpenVideo(m.videoUrl)
                                                else if (m.imageData.isNotBlank()) onOpenImage(m.imageData)
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            val thumbBmp = rememberDecodedDataUrlBitmap(m.videoThumb.ifBlank { m.imageData })
                                            if (thumbBmp != null) {
                                                Image(
                                                    bitmap = thumbBmp.asImageBitmap(),
                                                    contentDescription = "Media",
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier
                                                        .size(44.dp)
                                                        .clip(RoundedCornerShape(8.dp))
                                                )
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = if (m.videoUrl.isNotBlank()) "Compressed Video (${formatVoiceDuration(m.videoDurationMs)})" else "Photo",
                                                    color = colors.textPrimary,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 13.sp
                                                )
                                                Text("${m.senderName} • ${SynloApi.formatLocalTime(m.createdAt)}", color = colors.textMuted, fontSize = 11.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        "voice" -> {
                            if (voiceMsgs.isEmpty()) {
                                item { Text("No shared voice notes yet.", color = colors.textMuted, fontSize = 12.sp) }
                            } else {
                                items(voiceMsgs, key = { it.id }) { m ->
                                    Surface(color = colors.bgElevated, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                        Row(modifier = Modifier.padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("Voice note (${formatVoiceDuration(m.audioDurationMs)})", color = colors.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                            Text(SynloApi.formatLocalTime(m.createdAt), color = colors.textMuted, fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                        }
                        "links" -> {
                            if (linkMsgs.isEmpty()) {
                                item { Text("No shared links yet.", color = colors.textMuted, fontSize = 12.sp) }
                            } else {
                                items(linkMsgs, key = { it.id }) { m ->
                                    Surface(
                                        color = colors.bgElevated,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                val urlMatch = Regex("https?://\\S+").find(m.content)?.value
                                                if (urlMatch != null) runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(urlMatch))) }
                                            }
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp)) {
                                            Text(m.content.take(120), color = colors.accentTertiary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            Text("${m.senderName} • ${SynloApi.formatLocalTime(m.createdAt)}", color = colors.textMuted, fontSize = 10.sp)
                                        }
                                    }
                                }
                            }
                        }
                        "members" -> {
                            val gd = groupDetails
                            item {
                                Surface(
                                    color = colors.bgElevated,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Box(modifier = Modifier.weight(1f)) {
                                            if (newMemberHandle.isEmpty()) Text("Add by @username or UID...", color = colors.textMuted, fontSize = 12.sp)
                                            BasicTextField(
                                                value = newMemberHandle,
                                                onValueChange = { newMemberHandle = it },
                                                textStyle = TextStyle(color = colors.textPrimary, fontSize = 12.sp),
                                                cursorBrush = SolidColor(colors.accentTertiary),
                                                singleLine = true,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                        Button(
                                            enabled = !busyGroup && newMemberHandle.isNotBlank(),
                                            onClick = {
                                                busyGroup = true
                                                scope.launch {
                                                    try {
                                                        groupDetails = SynloApi.addGroupMember(token, target.code, newMemberHandle)
                                                        newMemberHandle = ""
                                                        onToast("Member added")
                                                    } catch (e: Exception) {
                                                        onToast(e.message ?: "Could not add member")
                                                    } finally {
                                                        busyGroup = false
                                                    }
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                            shape = RoundedCornerShape(9.dp)
                                        ) {
                                            Text("Add", fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                            if (gd != null) {
                                items(gd.members, key = { it.userId }) { mem ->
                                    Surface(color = colors.bgElevated, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column {
                                                Text("@${mem.username}", color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                                Text(mem.role.uppercase(), color = if (mem.role == "admin") colors.accentTertiary else colors.textMuted, fontSize = 10.sp)
                                            }
                                            val isMeAdmin = gd.members.any { it.userId == myId && it.role == "admin" }
                                            if (mem.userId == myId || isMeAdmin) {
                                                Text(
                                                    text = if (mem.userId == myId) "Leave" else "Remove",
                                                    color = colors.dangerSoft,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.clickable {
                                                        scope.launch {
                                                            try {
                                                                val updatedGroups = SynloApi.removeGroupMember(token, target.code, mem.userId)
                                                                onGroupUpdated(updatedGroups)
                                                                if (mem.userId == myId) onDismiss()
                                                                else groupDetails = SynloApi.fetchGroupDetails(token, target.code)
                                                            } catch (e: Exception) {
                                                                onToast(e.message ?: "Action failed")
                                                            }
                                                        }
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
