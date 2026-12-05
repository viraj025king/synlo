package com.synlo.app

import android.Manifest
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.WebSocket
import org.json.JSONObject
import java.net.URLEncoder
import java.util.UUID

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SynloMobileApp()
        }
    }
}

private val BgObsidian = Color(0xFF07090E)
private val BgSurface = Color(0xFF111625)
private val BgElevated = Color(0xFF1A2236)
private val BorderSoft = Color(0xFF2B3652)
private val IndigoPrimary = Color(0xFF4F46E5)
private val IndigoBright = Color(0xFF6366F1)
private val CyanAccent = Color(0xFF38BDF8)
private val TextMain = Color(0xFFF8FAFC)
private val TextSub = Color(0xFFCBD5E1)
private val TextMuted = Color(0xFF94A3B8)

@Composable
private fun synloFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TextMain,
    unfocusedTextColor = TextMain,
    focusedLabelColor = CyanAccent,
    unfocusedLabelColor = TextMuted,
    focusedPlaceholderColor = TextMuted,
    unfocusedPlaceholderColor = TextMuted,
    focusedBorderColor = IndigoBright,
    unfocusedBorderColor = BorderSoft,
    cursorColor = CyanAccent,
    focusedContainerColor = BgElevated,
    unfocusedContainerColor = BgElevated
)

@Composable
private fun ActionButton(
    text: String,
    loading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = { if (!loading) onClick() },
        enabled = !loading,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.height(50.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = IndigoPrimary,
            contentColor = Color.White,
            disabledContainerColor = IndigoPrimary.copy(alpha = 0.78f),
            disabledContentColor = Color.White
        )
    ) {
        if (loading) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.2.dp,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(10.dp))
        }
        Text(
            text = text,
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
fun SynloMobileApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    var booting by remember { mutableStateOf(true) }
    var bootText by remember { mutableStateOf("Getting things ready...") }
    var bootProgress by remember { mutableFloatStateOf(0.3f) }

    var token by remember { mutableStateOf(prefs.getString("token", "").orEmpty()) }
    val anonId = remember {
        prefs.getString("anon_id", null) ?: ("anon_" + UUID.randomUUID().toString().take(8)).also {
            prefs.edit().putString("anon_id", it).apply()
        }
    }

    var user by remember { mutableStateOf<UserProfile?>(null) }
    var friends by remember { mutableStateOf<List<FriendItem>>(emptyList()) }
    var unseen by remember { mutableStateOf<List<UnseenItem>>(emptyList()) }
    var activeChat by remember { mutableStateOf<ActiveChatTarget?>(null) }
    var messages by remember { mutableStateOf<List<ChatMessage>>(emptyList()) }
    var onlineCount by remember { mutableIntStateOf(1) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var wsRef by remember { mutableStateOf<WebSocket?>(null) }

    var addingFriend by remember { mutableStateOf(false) }
    var openingAnonInbox by remember { mutableStateOf(false) }
    var unseenBusy by remember { mutableStateOf(false) }

    fun openChatRoom(target: ActiveChatTarget) {
        wsRef?.close(1000, "switch")
        wsRef = null
        activeChat = target
        messages = emptyList()
        scope.launch {
            try {
                messages = SynloApi.fetchMessages(target.code)
            } catch (_: Exception) {
            }
            val query = if (target.isAnon) {
                "anon_id=${URLEncoder.encode(anonId, "UTF-8")}&anon_name=${URLEncoder.encode(user?.displayName ?: "Guest", "UTF-8")}"
            } else {
                "token=${URLEncoder.encode(token, "UTF-8")}"
            }
            wsRef = SynloApi.connectRoomWs(
                roomCode = target.code,
                query = query,
                onOpen = { },
                onMessage = { msg ->
                    if (activeChat?.code == target.code) {
                        messages = messages + msg
                    }
                },
                onPresence = { count ->
                    if (activeChat?.code == target.code) {
                        onlineCount = count
                    }
                },
                onClosed = { }
            )
        }
    }

    LaunchedEffect(Unit) {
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

        bootText = "Getting things ready..."
        bootProgress = 0.3f
        for (attempt in 1..25) {
            try {
                SynloApi.checkHealth()
                bootText = "Setting up chats..."
                bootProgress = 0.8f
                delay(120)
                bootText = "Welcome to Synlo"
                bootProgress = 1.0f
                delay(120)
                break
            } catch (_: Exception) {
                bootProgress = (0.3f + attempt * 0.02f).coerceAtMost(0.7f)
                bootText = if (attempt > 2) "Almost ready..." else "Getting things ready..."
                delay(800)
            }
        }
        if (token.isNotBlank()) {
            try {
                val (u, f, un) = SynloApi.fetchAccountInbox(token)
                user = u
                friends = f
                unseen = un
            } catch (_: Exception) {
                token = ""
                prefs.edit().remove("token").apply()
            }
        }
        booting = false
    }

    LaunchedEffect(user, token) {
        while (user != null && token.isNotBlank()) {
            delay(4500)
            try {
                val (_, f, un) = SynloApi.fetchAccountInbox(token)
                friends = f
                unseen = un
            } catch (_: Exception) {
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BgObsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        if (booting) {
            BootScreen(bootText = bootText, progress = bootProgress)
        } else if (activeChat != null) {
            ChatScreen(
                target = activeChat!!,
                myId = if (activeChat!!.isAnon) anonId else user?.id.orEmpty(),
                messages = messages,
                onlineCount = onlineCount,
                unseenBusy = unseenBusy,
                onBack = {
                    wsRef?.close(1000, "back")
                    wsRef = null
                    activeChat = null
                },
                onSend = { text, imageData ->
                    val payload = JSONObject()
                        .put("type", "message")
                        .put("content", text)
                        .put("image_data", imageData)
                    wsRef?.send(payload.toString())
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
                                statusMessage = "Saved as friend"
                            } else {
                                wsRef?.close(1000, action)
                                wsRef = null
                                activeChat = null
                                statusMessage = if (action == "block") "Blocked" else "Ignored"
                            }
                        } catch (_: Exception) {
                            statusMessage = "Try again"
                        } finally {
                            unseenBusy = false
                        }
                    }
                }
            )
        } else if (user != null) {
            InboxScreen(
                user = user!!,
                friends = friends,
                unseen = unseen,
                statusMessage = statusMessage,
                addingFriend = addingFriend,
                openingAnon = openingAnonInbox,
                onClearStatus = { statusMessage = null },
                onAddFriend = { friendHandle ->
                    if (addingFriend) return@InboxScreen
                    addingFriend = true
                    scope.launch {
                        try {
                            val (f, un) = SynloApi.addFriend(token, friendHandle)
                            friends = f
                            unseen = un
                            statusMessage = "Friend saved"
                        } catch (e: Exception) {
                            statusMessage = e.message ?: "Not found"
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
                            senderId = f.friendId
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
                            senderId = u.senderId
                        )
                    )
                },
                onOpenAnon = { code ->
                    if (openingAnonInbox) return@InboxScreen
                    openingAnonInbox = true
                    scope.launch {
                        try {
                            val (roomCode, _) = SynloApi.openAnonRoom(code)
                            openChatRoom(
                                ActiveChatTarget(
                                    code = roomCode,
                                    title = "Anonymous",
                                    badge = roomCode,
                                    isAnon = true
                                )
                            )
                        } catch (_: Exception) {
                            statusMessage = "Could not open chat"
                        } finally {
                            openingAnonInbox = false
                        }
                    }
                },
                onLogout = {
                    wsRef?.close(1000, "logout")
                    wsRef = null
                    token = ""
                    user = null
                    friends = emptyList()
                    unseen = emptyList()
                    prefs.edit().remove("token").apply()
                }
            )
        } else {
            AuthEntryScreen(
                statusMessage = statusMessage,
                onClearStatus = { statusMessage = null },
                onAuthSuccess = { newToken, newUser ->
                    token = newToken
                    prefs.edit().putString("token", newToken).apply()
                    user = newUser
                    scope.launch {
                        try {
                            val (_, f, un) = SynloApi.fetchAccountInbox(newToken)
                            friends = f
                            unseen = un
                        } catch (_: Exception) {
                        }
                    }
                },
                onError = { statusMessage = it },
                onOpenAnon = { code, setBusy ->
                    setBusy(true)
                    scope.launch {
                        try {
                            val (roomCode, _) = SynloApi.openAnonRoom(code)
                            openChatRoom(
                                ActiveChatTarget(
                                    code = roomCode,
                                    title = "Anonymous",
                                    badge = roomCode,
                                    isAnon = true
                                )
                            )
                        } catch (_: Exception) {
                            statusMessage = "Could not open chat"
                        } finally {
                            setBusy(false)
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun BrandHexBadge(sizeDp: Int = 38) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(RoundedCornerShape((sizeDp * 0.32f).dp))
            .background(Brush.linearGradient(listOf(IndigoPrimary, IndigoBright, CyanAccent))),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size((sizeDp * 0.56f).dp)) {
            val w = size.width
            val h = size.height
            val hex = Path().apply {
                moveTo(w * 0.5f, h * 0.08f)
                lineTo(w * 0.9f, h * 0.3f)
                lineTo(w * 0.9f, h * 0.7f)
                lineTo(w * 0.5f, h * 0.92f)
                lineTo(w * 0.1f, h * 0.7f)
                lineTo(w * 0.1f, h * 0.3f)
                close()
            }
            drawPath(hex, color = Color.White, style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round))
            drawCircle(color = Color.White, radius = w * 0.14f, center = Offset(w * 0.5f, h * 0.5f))
        }
    }
}

@Composable
private fun BackArrowIcon(tint: Color = TextMain) {
    Canvas(modifier = Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        drawLine(
            color = tint,
            start = Offset(w * 0.82f, h * 0.5f),
            end = Offset(w * 0.2f, h * 0.5f),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.45f, h * 0.24f),
            end = Offset(w * 0.18f, h * 0.5f),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.45f, h * 0.76f),
            end = Offset(w * 0.18f, h * 0.5f),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun SendArrowIcon(tint: Color = Color.White) {
    Canvas(modifier = Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.16f, h * 0.18f)
            lineTo(w * 0.88f, h * 0.5f)
            lineTo(w * 0.16f, h * 0.82f)
            lineTo(w * 0.28f, h * 0.5f)
            close()
        }
        drawPath(path, color = tint)
    }
}

@Composable
private fun PhotoIcon(tint: Color = TextMain) {
    Canvas(modifier = Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val pad = w * 0.12f
        drawRoundRect(
            color = tint,
            topLeft = Offset(pad, pad),
            size = Size(w - pad * 2f, h - pad * 2f),
            cornerRadius = CornerRadius(w * 0.16f, w * 0.16f),
            style = Stroke(width = 1.8.dp.toPx())
        )
        drawCircle(color = tint, radius = w * 0.08f, center = Offset(w * 0.36f, h * 0.36f))
        val mountain = Path().apply {
            moveTo(pad + 2f, h - pad - 2f)
            lineTo(w * 0.44f, h * 0.54f)
            lineTo(w * 0.64f, h * 0.72f)
            lineTo(w * 0.78f, h * 0.58f)
            lineTo(w - pad - 2f, h - pad - 2f)
            close()
        }
        drawPath(mountain, color = tint.copy(alpha = 0.85f))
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
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "haloPulse"
    )
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(250, easing = FastOutSlowInEasing),
        label = "progress"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF1A1F38), BgObsidian),
                    radius = 900f
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = BgSurface.copy(alpha = 0.92f),
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .padding(horizontal = 28.dp)
                .fillMaxWidth()
                .border(1.dp, BorderSoft, RoundedCornerShape(28.dp))
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 26.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(modifier = Modifier.size(100.dp), contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier
                            .size(90.dp)
                            .scale(pulseScale)
                            .clip(CircleShape)
                            .background(IndigoBright.copy(alpha = 0.22f))
                    )
                    Canvas(modifier = Modifier.size(94.dp).rotate(outerAngle)) {
                        drawArc(
                            brush = Brush.sweepGradient(listOf(IndigoBright, CyanAccent, Color.Transparent)),
                            startAngle = 0f,
                            sweepAngle = 240f,
                            useCenter = false,
                            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                    Canvas(modifier = Modifier.size(74.dp).rotate(innerAngle)) {
                        drawArc(
                            brush = Brush.sweepGradient(listOf(CyanAccent, IndigoPrimary, Color.Transparent)),
                            startAngle = 90f,
                            sweepAngle = 210f,
                            useCenter = false,
                            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                    BrandHexBadge(sizeDp = 52)
                }

                Spacer(Modifier.height(16.dp))
                Text("Synlo", color = TextMain, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(bootText, color = TextSub, fontSize = 14.sp)
                Spacer(Modifier.height(20.dp))
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(99.dp)),
                    color = IndigoBright,
                    trackColor = Color.White.copy(alpha = 0.1f)
                )
            }
        }
    }
}

@Composable
private fun AuthEntryScreen(
    statusMessage: String?,
    onClearStatus: () -> Unit,
    onAuthSuccess: (String, UserProfile) -> Unit,
    onError: (String) -> Unit,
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            BrandHexBadge(sizeDp = 42)
            Column {
                Text("Synlo", color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text("Friends & guests", color = TextMuted, fontSize = 13.sp)
            }
        }

        Spacer(Modifier.height(20.dp))

        if (statusMessage != null) {
            Surface(
                color = BgElevated,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, CyanAccent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .clickable { onClearStatus() }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(statusMessage, color = TextMain, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Text("OK", color = CyanAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            val tabs = listOf("Log In", "Sign Up", "Anonymous")
            tabs.forEachIndexed { idx, label ->
                val selected = tab == idx
                Surface(
                    color = if (selected) IndigoPrimary else BgSurface,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .border(
                            1.dp,
                            if (selected) IndigoBright else BorderSoft,
                            RoundedCornerShape(12.dp)
                        )
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { if (!submitting) tab = idx }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = label,
                            color = if (selected) Color.White else TextSub,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        Surface(
            color = BgSurface,
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, BorderSoft, RoundedCornerShape(22.dp))
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (tab) {
                    2 -> {
                        OutlinedTextField(
                            value = anonCode,
                            onValueChange = { anonCode = it.uppercase().take(9) },
                            label = { Text("Room Code") },
                            placeholder = { Text("Optional") },
                            singleLine = true,
                            enabled = !submitting,
                            colors = synloFieldColors(),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        ActionButton(
                            text = "Start Chat",
                            loading = submitting,
                            onClick = { onOpenAnon(anonCode) { submitting = it } },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    1 -> {
                        if (challengeId != null) {
                            OutlinedTextField(
                                value = otpCode,
                                onValueChange = { otpCode = it.filter { ch -> ch.isDigit() }.take(6) },
                                label = { Text("6-Digit Code") },
                                singleLine = true,
                                enabled = !submitting,
                                colors = synloFieldColors(),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            ActionButton(
                                text = "Verify & Join",
                                loading = submitting,
                                onClick = {
                                    submitting = true
                                    scope.launch {
                                        try {
                                            val (t, u) = SynloApi.verifyRegisterOtp(challengeId!!, otpCode)
                                            challengeId = null
                                            otpCode = ""
                                            onAuthSuccess(t, u)
                                        } catch (e: Exception) {
                                            onError(e.message ?: "Invalid code")
                                        } finally {
                                            submitting = false
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                            TextButton(onClick = { if (!submitting) { challengeId = null; otpCode = "" } }) {
                                Text("Back", color = TextSub)
                            }
                        } else {
                            OutlinedTextField(
                                value = contact,
                                onValueChange = { contact = it },
                                label = { Text("Email or Mobile Number") },
                                singleLine = true,
                                enabled = !submitting,
                                colors = synloFieldColors(),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = displayName,
                                onValueChange = { displayName = it },
                                label = { Text("Name") },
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
                            ActionButton(
                                text = "Continue",
                                loading = submitting,
                                onClick = {
                                    submitting = true
                                    scope.launch {
                                        try {
                                            val res = SynloApi.startRegister(contact, displayName, password)
                                            challengeId = res.challengeId
                                            otpCode = res.code.orEmpty()
                                            onError(res.code?.let { "Code: $it" } ?: "Code sent to ${res.contactMasked}")
                                        } catch (e: Exception) {
                                            onError(e.message ?: "Check details")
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
                        OutlinedTextField(
                            value = identifier,
                            onValueChange = { identifier = it },
                            label = { Text("Username, Email, or Mobile") },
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
                        ActionButton(
                            text = "Log In",
                            loading = submitting,
                            onClick = {
                                submitting = true
                                scope.launch {
                                    try {
                                        val (t, u) = SynloApi.login(identifier, password)
                                        onAuthSuccess(t, u)
                                    } catch (e: Exception) {
                                        onError(e.message ?: "Could not log in")
                                    } finally {
                                        submitting = false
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

@Composable
private fun InboxScreen(
    user: UserProfile,
    friends: List<FriendItem>,
    unseen: List<UnseenItem>,
    statusMessage: String?,
    addingFriend: Boolean,
    openingAnon: Boolean,
    onClearStatus: () -> Unit,
    onAddFriend: (String) -> Unit,
    onOpenFriend: (FriendItem) -> Unit,
    onOpenUnseen: (UnseenItem) -> Unit,
    onOpenAnon: (String) -> Unit,
    onLogout: () -> Unit
) {
    var friendInput by remember { mutableStateOf("") }
    var anonCodeInput by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                color = BgSurface,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, BorderSoft, RoundedCornerShape(18.dp))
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
                        BrandHexBadge(sizeDp = 40)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = user.displayName,
                                color = TextMain,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "@${user.username}",
                                color = CyanAccent,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    TextButton(onClick = onLogout) {
                        Text("Log Out", color = TextSub, fontSize = 13.sp, maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        if (statusMessage != null) {
            item {
                Surface(
                    color = BgElevated,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, CyanAccent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .clickable { onClearStatus() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(statusMessage, color = TextMain, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Text("OK", color = CyanAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = friendInput,
                    onValueChange = { friendInput = it },
                    placeholder = { Text("Add @username") },
                    singleLine = true,
                    enabled = !addingFriend,
                    colors = synloFieldColors(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        if (friendInput.isNotBlank() && !addingFriend) {
                            onAddFriend(friendInput.trim())
                            friendInput = ""
                        }
                    },
                    enabled = !addingFriend,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.height(54.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary, contentColor = Color.White)
                ) {
                    if (addingFriend) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    } else {
                        Text("Add", color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = anonCodeInput,
                    onValueChange = { anonCodeInput = it.uppercase().take(9) },
                    placeholder = { Text("Room code") },
                    singleLine = true,
                    enabled = !openingAnon,
                    colors = synloFieldColors(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = { if (!openingAnon) onOpenAnon(anonCodeInput) },
                    enabled = !openingAnon,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.height(54.dp),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = BgSurface, contentColor = TextMain)
                ) {
                    if (openingAnon) {
                        CircularProgressIndicator(color = CyanAccent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    } else {
                        Text("Anonymous", color = TextMain, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        if (unseen.isNotEmpty()) {
            item {
                Text(
                    text = "NEW MESSAGES (${unseen.size})",
                    color = CyanAccent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            items(unseen, key = { it.senderId }) { req ->
                Surface(
                    color = BgSurface,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, CyanAccent.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onOpenUnseen(req) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(
                                text = req.displayName,
                                color = TextMain,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = req.lastMessage,
                                color = TextMuted,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            color = CyanAccent.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = "NEW",
                                color = CyanAccent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "FRIENDS (${friends.size})",
                color = TextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (friends.isEmpty()) {
            item {
                Surface(
                    color = BgSurface,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, BorderSoft, RoundedCornerShape(16.dp))
                ) {
                    Text(
                        text = "No friends yet",
                        color = TextMuted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(friends, key = { it.friendId }) { f ->
                Surface(
                    color = BgSurface,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, BorderSoft, RoundedCornerShape(16.dp))
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onOpenFriend(f) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(IndigoPrimary.copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = f.displayName.firstOrNull()?.uppercase() ?: "S",
                                color = IndigoBright,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = f.displayName,
                                color = TextMain,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "@${f.username}",
                                color = TextMuted,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "Chat",
                            color = IndigoBright,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatScreen(
    target: ActiveChatTarget,
    myId: String,
    messages: List<ChatMessage>,
    onlineCount: Int,
    unseenBusy: Boolean,
    onBack: () -> Unit,
    onSend: (String, String) -> Unit,
    onUnseenAction: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var inputText by remember { mutableStateOf("") }
    var pendingImageData by remember { mutableStateOf("") }

    val galleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 6)
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val encoded = SynloApi.uriToCompressedDataUrl(context, uris.first())
                if (encoded != null) pendingImageData = encoded
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Surface(
            color = BgSurface,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, BorderSoft, RoundedCornerShape(0.dp))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    BackArrowIcon(tint = TextMain)
                }
                Spacer(Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = target.title,
                        color = TextMain,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${target.badge} • $onlineCount online",
                        color = CyanAccent,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (target.isUnseen) {
            Surface(
                color = BgElevated,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { if (!unseenBusy) onUnseenAction("save") },
                        enabled = !unseenBusy,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary, contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (unseenBusy) {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        } else {
                            Text("Save Friend", fontSize = 12.sp, color = Color.White, maxLines = 1, softWrap = false)
                        }
                    }
                    OutlinedButton(
                        onClick = { if (!unseenBusy) onUnseenAction("dismiss") },
                        enabled = !unseenBusy,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = BgSurface, contentColor = TextMain),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("Ignore", fontSize = 12.sp, color = TextMain, maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = { if (!unseenBusy) onUnseenAction("block") },
                        enabled = !unseenBusy,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = BgSurface, contentColor = Color(0xFFF87171)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("Block", fontSize = 12.sp, color = Color(0xFFF87171), maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(messages, key = { it.id }) { m ->
                val isSent = m.senderId == myId
                val bubbleShape = if (isSent) {
                    RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp)
                } else {
                    RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp)
                }
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = if (isSent) Alignment.CenterEnd else Alignment.CenterStart
                ) {
                    Surface(
                        color = if (isSent) IndigoBright else BgElevated,
                        shape = bubbleShape,
                        modifier = Modifier
                            .widthIn(max = 290.dp)
                            .border(
                                1.dp,
                                if (isSent) Color.White.copy(alpha = 0.14f) else BorderSoft,
                                bubbleShape
                            )
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp)) {
                            if (!isSent) {
                                Text(
                                    text = m.senderName,
                                    color = CyanAccent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                                Spacer(Modifier.height(2.dp))
                            }
                            val bmp = remember(m.imageData) { decodeDataUrlBitmap(m.imageData) }
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Photo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(185.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                )
                                if (m.content.isNotBlank()) Spacer(Modifier.height(6.dp))
                            }
                            if (m.content.isNotBlank()) {
                                Text(m.content, color = Color.White, fontSize = 14.sp, lineHeight = 19.sp)
                            }
                        }
                    }
                }
            }
        }

        if (pendingImageData.isNotBlank()) {
            Surface(
                color = BgElevated,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Photo attached", color = CyanAccent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    TextButton(onClick = { pendingImageData = "" }) {
                        Text("Remove", color = Color(0xFFF87171), fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        Surface(
            color = BgSurface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = BgElevated,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .size(48.dp)
                        .border(1.dp, BorderSoft, RoundedCornerShape(14.dp))
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            galleryPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        PhotoIcon(tint = TextMain)
                    }
                }

                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = { Text("Message") },
                    colors = synloFieldColors(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f),
                    maxLines = 3
                )

                Surface(
                    color = IndigoPrimary,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            val txt = inputText.trim()
                            val img = pendingImageData
                            if (txt.isNotEmpty() || img.isNotEmpty()) {
                                onSend(txt, img)
                                inputText = ""
                                pendingImageData = ""
                            }
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        SendArrowIcon(tint = Color.White)
                    }
                }
            }
        }
    }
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
