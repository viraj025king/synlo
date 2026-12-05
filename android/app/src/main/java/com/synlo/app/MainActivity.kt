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
private val BgSurface = Color(0xFF121726)
private val BgElevated = Color(0xFF1B2338)
private val IndigoPrimary = Color(0xFF4F46E5)
private val IndigoBright = Color(0xFF6366F1)
private val CyanAccent = Color(0xFF38BDF8)
private val TextMain = Color(0xFFF8FAFC)
private val TextSub = Color(0xFFCBD5E1)

@Composable
private fun synloFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TextMain,
    unfocusedTextColor = TextMain,
    focusedLabelColor = CyanAccent,
    unfocusedLabelColor = TextSub,
    focusedPlaceholderColor = TextSub.copy(alpha = 0.75f),
    unfocusedPlaceholderColor = TextSub.copy(alpha = 0.75f),
    focusedBorderColor = IndigoBright,
    unfocusedBorderColor = Color(0xFF475569),
    cursorColor = CyanAccent,
    focusedContainerColor = BgElevated,
    unfocusedContainerColor = BgElevated
)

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
    var bootProgress by remember { mutableFloatStateOf(0.24f) }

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
            }
        }.toTypedArray()
        permissionLauncher.launch(neededPermissions)

        bootText = "Getting things ready..."
        bootProgress = 0.24f
        for (attempt in 1..30) {
            try {
                SynloApi.checkHealth()
                bootText = "Setting up your chats..."
                bootProgress = 0.74f
                delay(240)
                bootText = "Welcome to Synlo"
                bootProgress = 1.0f
                delay(240)
                break
            } catch (_: Exception) {
                bootProgress = (0.24f + attempt * 0.02f).coerceAtMost(0.64f)
                bootText = if (attempt > 2) "Almost ready, just a moment..." else "Getting things ready..."
                delay(1200)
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
            delay(5000)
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
                                statusMessage = if (action == "block") "Person blocked" else "Hidden from new messages"
                            }
                        } catch (_: Exception) {
                            statusMessage = "Could not update right now"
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
                onClearStatus = { statusMessage = null },
                onAddFriend = { friendHandle ->
                    scope.launch {
                        try {
                            val (f, un) = SynloApi.addFriend(token, friendHandle)
                            friends = f
                            unseen = un
                            statusMessage = "Friend saved"
                        } catch (e: Exception) {
                            statusMessage = e.message ?: "Friend not found"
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
                    scope.launch {
                        try {
                            val (roomCode, _) = SynloApi.openAnonRoom(code)
                            openChatRoom(
                                ActiveChatTarget(
                                    code = roomCode,
                                    title = "Anonymous Chat",
                                    badge = roomCode,
                                    isAnon = true
                                )
                            )
                        } catch (_: Exception) {
                            statusMessage = "Could not open chat"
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
                onOpenAnon = { code ->
                    scope.launch {
                        try {
                            val (roomCode, _) = SynloApi.openAnonRoom(code)
                            openChatRoom(
                                ActiveChatTarget(
                                    code = roomCode,
                                    title = "Anonymous Chat",
                                    badge = roomCode,
                                    isAnon = true
                                )
                            )
                        } catch (_: Exception) {
                            statusMessage = "Could not open chat"
                        }
                    }
                }
            )
        }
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
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.16f, w * 0.16f),
            style = Stroke(width = 1.8.dp.toPx())
        )
        drawCircle(
            color = tint,
            radius = w * 0.08f,
            center = Offset(w * 0.36f, h * 0.36f)
        )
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
        animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing)),
        label = "outerOrbit"
    )
    val innerAngle by infiniteTransition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing)),
        label = "innerOrbit"
    )
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(1300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "haloPulse"
    )
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(450, easing = FastOutSlowInEasing),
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
            color = BgSurface.copy(alpha = 0.9f),
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .padding(28.dp)
                .fillMaxWidth()
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(28.dp))
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 26.dp, vertical = 34.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier.size(104.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(92.dp)
                            .scale(pulseScale)
                            .clip(CircleShape)
                            .background(IndigoBright.copy(alpha = 0.22f))
                    )
                    Canvas(modifier = Modifier.size(96.dp).rotate(outerAngle)) {
                        drawArc(
                            brush = Brush.sweepGradient(listOf(IndigoBright, CyanAccent, Color.Transparent)),
                            startAngle = 0f,
                            sweepAngle = 240f,
                            useCenter = false,
                            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                    Canvas(modifier = Modifier.size(76.dp).rotate(innerAngle)) {
                        drawArc(
                            brush = Brush.sweepGradient(listOf(CyanAccent, IndigoPrimary, Color.Transparent)),
                            startAngle = 90f,
                            sweepAngle = 210f,
                            useCenter = false,
                            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(17.dp))
                            .background(Brush.linearGradient(listOf(IndigoPrimary, IndigoBright))),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("S", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Spacer(Modifier.height(18.dp))
                Text("Synlo", color = TextMain, fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
                Spacer(Modifier.height(6.dp))
                Text(bootText, color = TextSub, fontSize = 14.sp)
                Spacer(Modifier.height(22.dp))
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
    onOpenAnon: (String) -> Unit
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

    Column(
        modifier = Modifier.fillMaxSize().padding(18.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("Synlo", color = TextMain, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("Simple, private chat with friends or guests.", color = TextSub, fontSize = 13.sp)
        Spacer(Modifier.height(16.dp))

        if (statusMessage != null) {
            AssistChip(
                onClick = onClearStatus,
                label = { Text(statusMessage, color = TextMain, fontSize = 12.sp) },
                colors = AssistChipDefaults.assistChipColors(
                    containerColor = BgElevated,
                    labelColor = TextMain
                )
            )
            Spacer(Modifier.height(8.dp))
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            listOf("Log In", "Sign Up", "Anonymous").forEachIndexed { idx, label ->
                FilterChip(
                    selected = tab == idx,
                    onClick = { tab = idx },
                    label = { Text(label, fontSize = 12.sp, maxLines = 1, softWrap = false) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = BgSurface,
                        labelColor = TextSub,
                        selectedContainerColor = IndigoPrimary,
                        selectedLabelColor = Color.White
                    )
                )
            }
        }
        Spacer(Modifier.height(12.dp))

        Surface(
            color = BgSurface,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth().border(1.dp, Color(0xFF334155), RoundedCornerShape(20.dp))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (tab) {
                    2 -> {
                        OutlinedTextField(
                            value = anonCode,
                            onValueChange = { anonCode = it.uppercase().take(9) },
                            label = { Text("Room Code (optional)") },
                            singleLine = true,
                            colors = synloFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = { onOpenAnon(anonCode) },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary, contentColor = Color.White)
                        ) {
                            Text("Start Anonymous Chat", color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                        }
                    }
                    1 -> {
                        if (challengeId != null) {
                            OutlinedTextField(
                                value = otpCode,
                                onValueChange = { otpCode = it.filter { ch -> ch.isDigit() }.take(6) },
                                label = { Text("6-Digit Code") },
                                singleLine = true,
                                colors = synloFieldColors(),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = {
                                    scope.launch {
                                        try {
                                            val (t, u) = SynloApi.verifyRegisterOtp(challengeId!!, otpCode)
                                            challengeId = null
                                            otpCode = ""
                                            onAuthSuccess(t, u)
                                        } catch (e: Exception) {
                                            onError(e.message ?: "Invalid code")
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary, contentColor = Color.White)
                            ) {
                                Text("Verify & Create Account", color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                            }
                            TextButton(onClick = { challengeId = null; otpCode = "" }) {
                                Text("Back", color = TextSub)
                            }
                        } else {
                            OutlinedTextField(
                                value = contact,
                                onValueChange = { contact = it },
                                label = { Text("Email or Mobile Number") },
                                singleLine = true,
                                colors = synloFieldColors(),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = displayName,
                                onValueChange = { displayName = it },
                                label = { Text("Your Name (optional)") },
                                singleLine = true,
                                colors = synloFieldColors(),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = password,
                                onValueChange = { password = it },
                                label = { Text("Password") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                colors = synloFieldColors(),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = {
                                    scope.launch {
                                        try {
                                            val res = SynloApi.startRegister(contact, displayName, password)
                                            challengeId = res.challengeId
                                            otpCode = res.code.orEmpty()
                                            onError(res.code?.let { "Code: $it" } ?: "Code sent to ${res.contactMasked}")
                                        } catch (e: Exception) {
                                            onError(e.message ?: "Please check your details")
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary, contentColor = Color.White)
                            ) {
                                Text("Continue", color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                    else -> {
                        OutlinedTextField(
                            value = identifier,
                            onValueChange = { identifier = it },
                            label = { Text("Username, Email, or Mobile") },
                            singleLine = true,
                            colors = synloFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Password") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            colors = synloFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                scope.launch {
                                    try {
                                        val (t, u) = SynloApi.login(identifier, password)
                                        onAuthSuccess(t, u)
                                    } catch (e: Exception) {
                                        onError(e.message ?: "Could not log in")
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary, contentColor = Color.White)
                        ) {
                            Text("Log In", color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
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
    friends: List<FriendItem>,
    unseen: List<UnseenItem>,
    statusMessage: String?,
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
        modifier = Modifier.fillMaxSize().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(user.displayName, color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text("@${user.username}", color = CyanAccent, fontSize = 12.sp, fontFamily = FontFamily.Monospace, maxLines = 1)
                }
                TextButton(onClick = onLogout) {
                    Text("Log Out", color = TextSub, maxLines = 1, softWrap = false)
                }
            }
        }

        if (statusMessage != null) {
            item {
                AssistChip(
                    onClick = onClearStatus,
                    label = { Text(statusMessage, color = TextMain, fontSize = 12.sp) },
                    colors = AssistChipDefaults.assistChipColors(containerColor = BgElevated, labelColor = TextMain)
                )
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = friendInput,
                    onValueChange = { friendInput = it },
                    placeholder = { Text("Add @username...") },
                    singleLine = true,
                    colors = synloFieldColors(),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        if (friendInput.isNotBlank()) {
                            onAddFriend(friendInput.trim())
                            friendInput = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary, contentColor = Color.White)
                ) {
                    Text("Save", color = Color.White, maxLines = 1, softWrap = false)
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = anonCodeInput,
                    onValueChange = { anonCodeInput = it.uppercase().take(9) },
                    placeholder = { Text("Room code (optional)") },
                    singleLine = true,
                    colors = synloFieldColors(),
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = { onOpenAnon(anonCodeInput) },
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = BgSurface, contentColor = TextMain)
                ) {
                    Text("Anonymous", color = TextMain, maxLines = 1, softWrap = false)
                }
            }
        }

        if (unseen.isNotEmpty()) {
            item {
                Text("NEW MESSAGES (${unseen.size})", color = CyanAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            items(unseen, key = { it.senderId }) { req ->
                Surface(
                    color = BgSurface,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, CyanAccent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                        .clickable { onOpenUnseen(req) }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("${req.displayName} (@${req.username})", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
                            Text(req.lastMessage, color = TextSub, fontSize = 12.sp, maxLines = 1)
                        }
                        Text("OPEN", color = CyanAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        item {
            Text("SAVED FRIENDS (${friends.size})", color = TextSub, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }

        items(friends, key = { it.friendId }) { f ->
            Surface(
                color = BgSurface,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Color(0xFF334155), RoundedCornerShape(14.dp))
                    .clickable { onOpenFriend(f) }
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(f.displayName, color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1)
                        Text("@${f.username}", color = TextSub, fontSize = 12.sp, maxLines = 1)
                    }
                    Text("Open", color = IndigoBright, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, softWrap = false)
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
        Surface(color = BgSurface, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onBack) { Text("Back", color = TextMain, maxLines = 1, softWrap = false) }
                Column(modifier = Modifier.weight(1f)) {
                    Text(target.title, color = TextMain, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
                    Text("${target.badge} • $onlineCount active", color = TextSub, fontSize = 11.sp, maxLines = 1)
                }
            }
        }

        if (target.isUnseen) {
            Surface(color = IndigoPrimary.copy(alpha = 0.22f), modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { onUnseenAction("save") },
                        colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary, contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) { Text("Save Friend", fontSize = 11.sp, color = Color.White, maxLines = 1, softWrap = false) }
                    OutlinedButton(
                        onClick = { onUnseenAction("dismiss") },
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = BgSurface, contentColor = TextMain),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) { Text("Don't Know", fontSize = 11.sp, color = TextMain, maxLines = 1, softWrap = false) }
                    OutlinedButton(
                        onClick = { onUnseenAction("block") },
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = BgSurface, contentColor = Color(0xFFF87171)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) { Text("Block", fontSize = 11.sp, color = Color(0xFFF87171), maxLines = 1, softWrap = false) }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(messages, key = { it.id }) { m ->
                val isSent = m.senderId == myId
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = if (isSent) Alignment.CenterEnd else Alignment.CenterStart
                ) {
                    Surface(
                        color = if (isSent) IndigoBright else BgElevated,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.widthIn(max = 290.dp)
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            if (!isSent) {
                                Text(m.senderName, color = CyanAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                            val bmp = remember(m.imageData) { decodeDataUrlBitmap(m.imageData) }
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Photo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(180.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                )
                                if (m.content.isNotBlank()) Spacer(Modifier.height(6.dp))
                            }
                            if (m.content.isNotBlank()) {
                                Text(m.content, color = Color.White, fontSize = 14.sp)
                            }
                        }
                    }
                }
            }
        }

        if (pendingImageData.isNotBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth().background(BgSurface).padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Photo ready", color = CyanAccent, fontSize = 12.sp)
                TextButton(onClick = { pendingImageData = "" }) { Text("Remove", color = Color(0xFFF87171), maxLines = 1, softWrap = false) }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().background(BgSurface).padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = {
                    galleryPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                colors = ButtonDefaults.outlinedButtonColors(containerColor = BgElevated, contentColor = TextMain),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
            ) {
                PhotoIcon(tint = TextMain)
            }
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = { Text("Type a message...") },
                colors = synloFieldColors(),
                modifier = Modifier.weight(1f),
                maxLines = 3
            )
            Button(
                onClick = {
                    val txt = inputText.trim()
                    val img = pendingImageData
                    if (txt.isNotEmpty() || img.isNotEmpty()) {
                        onSend(txt, img)
                        inputText = ""
                        pendingImageData = ""
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary, contentColor = Color.White)
            ) {
                Text("Send", color = Color.White, maxLines = 1, softWrap = false)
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
