package com.synlo.app

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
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

private val BgObsidian = Color(0xFF090B10)
private val BgSurface = Color(0xFF121724)
private val BgElevated = Color(0xFF192032)
private val IndigoPrimary = Color(0xFF4F46E5)
private val IndigoBright = Color(0xFF6366F1)
private val CyanAccent = Color(0xFF38BDF8)
private val TextMain = Color(0xFFF8FAFC)
private val TextSub = Color(0xFF94A3B8)

@Composable
fun SynloMobileApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()

    var booting by remember { mutableStateOf(true) }
    var bootText by remember { mutableStateOf("Waking up server node...") }
    var bootProgress by remember { mutableFloatStateOf(0.25f) }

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
                "anon_id=${URLEncoder.encode(anonId, "UTF-8")}&anon_name=${URLEncoder.encode(user?.displayName ?: "Anonymous", "UTF-8")}"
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
        bootText = "Waking up server node..."
        bootProgress = 0.25f
        for (attempt in 1..30) {
            try {
                val storage = SynloApi.checkHealth()
                bootText = "Connected ($storage)..."
                bootProgress = 0.75f
                delay(200)
                bootText = "Launching Synlo..."
                bootProgress = 1.0f
                delay(180)
                break
            } catch (_: Exception) {
                bootProgress = (0.25f + attempt * 0.02f).coerceAtMost(0.65f)
                bootText = "Cold start in progress — warming server..."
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
                                statusMessage = if (action == "block") "User blocked" else "Moved out of unseen"
                            }
                        } catch (e: Exception) {
                            statusMessage = e.message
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
                            statusMessage = e.message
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
                                    title = "Anonymous Room",
                                    badge = roomCode,
                                    isAnon = true
                                )
                            )
                        } catch (e: Exception) {
                            statusMessage = e.message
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
                                    title = "Anonymous Room",
                                    badge = roomCode,
                                    isAnon = true
                                )
                            )
                        } catch (e: Exception) {
                            statusMessage = e.message
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun BootScreen(bootText: String, progress: Float) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            color = BgSurface,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth().border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(24.dp))
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "SYNLO // MOBILE NODE",
                    color = CyanAccent,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(14.dp))
                Text("Synlo", color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(bootText, color = TextSub, fontSize = 13.sp)
                Spacer(Modifier.height(18.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(99.dp)),
                    color = IndigoBright,
                    trackColor = BgElevated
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
    var username by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var anonCode by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxSize().padding(18.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("Synlo", color = TextMain, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("Saved friends, unseen requests, and anonymous rooms.", color = TextSub, fontSize = 13.sp)
        Spacer(Modifier.height(16.dp))

        if (statusMessage != null) {
            AssistChip(
                onClick = onClearStatus,
                label = { Text(statusMessage, color = TextMain, fontSize = 12.sp) }
            )
            Spacer(Modifier.height(8.dp))
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            listOf("Log In", "Sign Up", "Anonymous").forEachIndexed { idx, label ->
                FilterChip(
                    selected = tab == idx,
                    onClick = { tab = idx },
                    label = { Text(label, fontSize = 12.sp) }
                )
            }
        }
        Spacer(Modifier.height(12.dp))

        Surface(
            color = BgSurface,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth().border(1.dp, Color.White.copy(alpha = 0.09f), RoundedCornerShape(20.dp))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (tab == 2) {
                    OutlinedTextField(
                        value = anonCode,
                        onValueChange = { anonCode = it.uppercase().take(9) },
                        label = { Text("Room Code (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { onOpenAnon(anonCode) },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary)
                    ) {
                        Text("Open Anonymous Room", color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("Username") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (tab == 1) {
                        OutlinedTextField(
                            value = displayName,
                            onValueChange = { displayName = it },
                            label = { Text("Display Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            scope.launch {
                                try {
                                    val path = if (tab == 0) "/api/auth/login" else "/api/auth/register"
                                    val body = JSONObject()
                                        .put("username", username.trim())
                                        .put("password", password)
                                    if (tab == 1) body.put("display_name", displayName.trim())
                                    val (t, u) = SynloApi.authRequest(path, body)
                                    onAuthSuccess(t, u)
                                } catch (e: Exception) {
                                    onError(e.message ?: "Error")
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary)
                    ) {
                        Text(if (tab == 0) "Log In" else "Create Account", color = Color.White, fontWeight = FontWeight.SemiBold)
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
                Column {
                    Text(user.displayName, color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("@${user.username}", color = CyanAccent, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                }
                TextButton(onClick = onLogout) {
                    Text("Log Out", color = TextSub)
                }
            }
        }

        if (statusMessage != null) {
            item {
                AssistChip(onClick = onClearStatus, label = { Text(statusMessage, fontSize = 12.sp) })
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = friendInput,
                    onValueChange = { friendInput = it },
                    placeholder = { Text("Add @username...") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        if (friendInput.isNotBlank()) {
                            onAddFriend(friendInput.trim())
                            friendInput = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary)
                ) {
                    Text("Save", color = Color.White)
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = anonCodeInput,
                    onValueChange = { anonCodeInput = it.uppercase().take(9) },
                    placeholder = { Text("Anon code (optional)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(onClick = { onOpenAnon(anonCodeInput) }) {
                    Text("Anon Room", color = TextMain)
                }
            }
        }

        if (unseen.isNotEmpty()) {
            item {
                Text("UNSEEN REQUESTS (${unseen.size})", color = CyanAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${req.displayName} (@${req.username})", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(req.lastMessage, color = TextSub, fontSize = 12.sp, maxLines = 1)
                        }
                        Text("REVIEW", color = CyanAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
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
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                    .clickable { onOpenFriend(f) }
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(f.displayName, color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("@${f.username}", color = TextSub, fontSize = 12.sp)
                    }
                    Text("Chat →", color = IndigoBright, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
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
                TextButton(onClick = onBack) { Text("← Back", color = TextMain) }
                Column(modifier = Modifier.weight(1f)) {
                    Text(target.title, color = TextMain, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text("${target.badge} • $onlineCount in chat", color = TextSub, fontSize = 11.sp)
                }
            }
        }

        if (target.isUnseen) {
            Surface(color = IndigoPrimary.copy(alpha = 0.18f), modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { onUnseenAction("save") },
                        colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) { Text("Save Friend", fontSize = 11.sp, color = Color.White) }
                    OutlinedButton(
                        onClick = { onUnseenAction("dismiss") },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) { Text("Don't Know", fontSize = 11.sp, color = TextMain) }
                    OutlinedButton(
                        onClick = { onUnseenAction("block") },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) { Text("Block", fontSize = 11.sp, color = Color(0xFFF87171)) }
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
                                Text(m.senderName, color = CyanAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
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
                Text("Gallery photo ready", color = CyanAccent, fontSize = 12.sp)
                TextButton(onClick = { pendingImageData = "" }) { Text("Remove", color = Color(0xFFF87171)) }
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
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Text("📷", fontSize = 14.sp)
            }
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = { Text("Message...") },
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
                colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary)
            ) {
                Text("Send", color = Color.White)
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
