const state = {
  userId: localStorage.getItem("synlo_user_id") || crypto.randomUUID(),
  userName: localStorage.getItem("synlo_user_name") || "",
  theme: localStorage.getItem("synlo_theme") || "dark",
  room: null,
  ws: null,
  pendingImageData: "",
  typingTimeout: null,
  isTyping: false,
  lastRenderedSender: null,
  lastRenderedDate: null,
};

localStorage.setItem("synlo_user_id", state.userId);

const lobbyView = document.getElementById("lobbyView");
const chatView = document.getElementById("chatView");
const displayNameInput = document.getElementById("displayNameInput");
const lobbyAvatarPreview = document.getElementById("lobbyAvatarPreview");
const tabCreate = document.getElementById("tabCreate");
const tabJoin = document.getElementById("tabJoin");
const panelCreate = document.getElementById("panelCreate");
const panelJoin = document.getElementById("panelJoin");

const roomNameInput = document.getElementById("roomNameInput");
const inviteCodeInput = document.getElementById("inviteCodeInput");
const createRoomBtn = document.getElementById("createRoomBtn");
const joinRoomBtn = document.getElementById("joinRoomBtn");
const recentSection = document.getElementById("recentSection");
const recentList = document.getElementById("recentList");
const clearRecentBtn = document.getElementById("clearRecentBtn");

const activeRoomName = document.getElementById("activeRoomName");
const activeRoomCode = document.getElementById("activeRoomCode");
const copyCodeBtn = document.getElementById("copyCodeBtn");
const leaveRoomBtn = document.getElementById("leaveRoomBtn");
const statusDot = document.getElementById("statusDot");
const presenceText = document.getElementById("presenceText");
const messagesContainer = document.getElementById("messagesContainer");
const scrollBottomBtn = document.getElementById("scrollBottomBtn");
const typingIndicator = document.getElementById("typingIndicator");
const typingText = document.getElementById("typingText");

const imageFileInput = document.getElementById("imageFileInput");
const attachImageBtn = document.getElementById("attachImageBtn");
const imagePreviewBar = document.getElementById("imagePreviewBar");
const imagePreviewImg = document.getElementById("imagePreviewImg");
const removeImageBtn = document.getElementById("removeImageBtn");
const messageInput = document.getElementById("messageInput");
const sendBtn = document.getElementById("sendBtn");

// Harmonious jewel-tone palette per participant
const SENDER_PALETTES = [
  { bg: "linear-gradient(135deg, #0284c7, #0ea5e9)", nameDark: "#38bdf8", nameLight: "#0284c7" },
  { bg: "linear-gradient(135deg, #d97706, #f59e0b)", nameDark: "#fbbf24", nameLight: "#b45309" },
  { bg: "linear-gradient(135deg, #e11d48, #f43f5e)", nameDark: "#fb7185", nameLight: "#be123c" },
  { bg: "linear-gradient(135deg, #0d9488, #14b8a6)", nameDark: "#2dd4bf", nameLight: "#0f766e" },
  { bg: "linear-gradient(135deg, #ea580c, #f97316)", nameDark: "#fb923c", nameLight: "#c2410c" },
];

function getSenderPalette(seed) {
  let hash = 0;
  const str = String(seed || "user");
  for (let i = 0; i < str.length; i++) {
    hash = (hash << 5) - hash + str.charCodeAt(i);
    hash |= 0;
  }
  return SENDER_PALETTES[Math.abs(hash) % SENDER_PALETTES.length];
}

// Theme
function applyTheme(theme) {
  state.theme = theme;
  document.documentElement.setAttribute("data-theme", theme);
  localStorage.setItem("synlo_theme", theme);
}
applyTheme(state.theme);

document.getElementById("themeToggleLobby").onclick = () =>
  applyTheme(state.theme === "dark" ? "light" : "dark");
document.getElementById("themeToggleChat").onclick = () =>
  applyTheme(state.theme === "dark" ? "light" : "dark");

// Live Avatar Preview in Lobby
function updateLobbyAvatar(name) {
  const clean = (name || "").trim();
  lobbyAvatarPreview.textContent = clean ? clean.charAt(0).toUpperCase() : "?";
}
displayNameInput.value = state.userName;
updateLobbyAvatar(state.userName);
displayNameInput.addEventListener("input", () => updateLobbyAvatar(displayNameInput.value));

// Segmented Tabs
function switchLobbyTab(mode) {
  const isCreate = mode === "create";
  tabCreate.classList.toggle("active", isCreate);
  tabJoin.classList.toggle("active", !isCreate);
  tabCreate.setAttribute("aria-selected", isCreate);
  tabJoin.setAttribute("aria-selected", !isCreate);
  panelCreate.classList.toggle("hidden", !isCreate);
  panelJoin.classList.toggle("hidden", isCreate);
  (isCreate ? roomNameInput : inviteCodeInput).focus();
}
tabCreate.onclick = () => switchLobbyTab("create");
tabJoin.onclick = () => switchLobbyTab("join");

// Auto-format XXXX-XXXX invite code
inviteCodeInput.addEventListener("input", () => {
  const raw = inviteCodeInput.value.replace(/[^a-zA-Z0-9]/g, "").toUpperCase().slice(0, 8);
  inviteCodeInput.value = raw.length > 4 ? `${raw.slice(0, 4)}-${raw.slice(4)}` : raw;
});

// Toast
let toastTimer;
function showToast(msg) {
  const toast = document.getElementById("toast");
  toast.textContent = msg;
  toast.classList.add("show");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => toast.classList.remove("show"), 2500);
}

// Lightbox with Download
function openLightbox(src) {
  const lb = document.getElementById("lightbox");
  document.getElementById("lightboxImg").src = src;
  document.getElementById("lightboxDownload").href = src;
  lb.classList.remove("hidden");
}
window.closeLightbox = function (e) {
  if (e.target.id === "lightbox" || e.target.closest("button.lightbox-action")) {
    document.getElementById("lightbox").classList.add("hidden");
  }
};

// Recent Rooms
function getRecentRooms() {
  try {
    return JSON.parse(localStorage.getItem("synlo_recent_rooms") || "[]");
  } catch {
    return [];
  }
}

function saveRecentRoom(room) {
  const list = getRecentRooms().filter((r) => r.code !== room.code);
  list.unshift({ code: room.code, name: room.name });
  localStorage.setItem("synlo_recent_rooms", JSON.stringify(list.slice(0, 6)));
  renderRecentRooms();
}

function renderRecentRooms() {
  const list = getRecentRooms();
  if (!list.length) {
    recentSection.classList.add("hidden");
    return;
  }
  recentSection.classList.remove("hidden");
  recentList.innerHTML = "";
  list.forEach((item) => {
    const btn = document.createElement("button");
    btn.className = "recent-chip";
    btn.innerHTML = `<span>${escapeHtml(item.name)}</span><code>${escapeHtml(item.code)}</code>`;
    btn.onclick = () => {
      switchLobbyTab("join");
      inviteCodeInput.value = item.code;
      joinRoomByCode(item.code);
    };
    recentList.appendChild(btn);
  });
}
renderRecentRooms();

clearRecentBtn.onclick = () => {
  localStorage.removeItem("synlo_recent_rooms");
  renderRecentRooms();
};

function ensureDisplayName() {
  const name = displayNameInput.value.trim();
  if (!name) {
    displayNameInput.focus();
    showToast("Enter your display name first");
    return null;
  }
  state.userName = name;
  localStorage.setItem("synlo_user_name", name);
  return name;
}

createRoomBtn.onclick = async () => {
  const name = ensureDisplayName();
  if (!name) return;

  createRoomBtn.disabled = true;
  try {
    const res = await fetch("/api/rooms", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ room_name: roomNameInput.value.trim() || "Private Space" }),
    });
    const data = await res.json();
    if (!res.ok) throw new Error(data.detail || "Failed to create room");
    enterRoom(data.room, []);
  } catch (err) {
    showToast(err.message);
  } finally {
    createRoomBtn.disabled = false;
  }
};

async function joinRoomByCode(rawCode) {
  const name = ensureDisplayName();
  if (!name) return;

  const code = (rawCode || inviteCodeInput.value).trim().toUpperCase();
  if (!code) {
    inviteCodeInput.focus();
    showToast("Enter an invite code");
    return;
  }

  joinRoomBtn.disabled = true;
  try {
    const res = await fetch("/api/rooms/join", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ code }),
    });
    const data = await res.json();
    if (!res.ok) throw new Error(data.detail || "Room not found");
    enterRoom(data.room, data.messages || []);
  } catch (err) {
    showToast(err.message);
  } finally {
    joinRoomBtn.disabled = false;
  }
}

joinRoomBtn.onclick = () => joinRoomByCode();
inviteCodeInput.addEventListener("keydown", (e) => {
  if (e.key === "Enter") joinRoomByCode();
});

function enterRoom(room, initialMessages) {
  state.room = room;
  state.lastRenderedSender = null;
  state.lastRenderedDate = null;
  saveRecentRoom(room);

  activeRoomName.textContent = room.name;
  activeRoomCode.textContent = room.code;

  lobbyView.classList.add("hidden");
  chatView.classList.remove("hidden");

  renderAllMessages(initialMessages);
  connectWebSocket(room.code);
  messageInput.focus();
}

function connectWebSocket(code) {
  if (state.ws) state.ws.close();
  const proto = window.location.protocol === "https:" ? "wss:" : "ws:";
  const url = `${proto}//${window.location.host}/ws/${encodeURIComponent(code)}?user_id=${encodeURIComponent(state.userId)}&user_name=${encodeURIComponent(state.userName)}`;

  statusDot.classList.remove("online");
  presenceText.textContent = "Connecting...";

  const ws = new WebSocket(url);
  state.ws = ws;

  ws.onopen = () => {
    statusDot.classList.add("online");
    presenceText.textContent = "Connected";
  };

  ws.onmessage = (event) => {
    const payload = JSON.parse(event.data);
    if (payload.type === "message") {
      appendMessage(payload.message, true);
    } else if (payload.type === "presence") {
      const names = (payload.users || []).map((u) =>
        u.user_id === state.userId ? `${u.user_name} (You)` : u.user_name
      );
      presenceText.textContent = `${payload.count} online · ${names.join(", ")}`;
    } else if (payload.type === "typing") {
      if (payload.user_id !== state.userId) {
        if (payload.is_typing) {
          typingText.textContent = `${payload.user_name} is typing...`;
          typingIndicator.classList.remove("hidden");
        } else {
          typingIndicator.classList.add("hidden");
        }
      }
    }
  };

  ws.onclose = () => {
    statusDot.classList.remove("online");
    if (state.room && state.room.code === code) {
      presenceText.textContent = "Reconnecting...";
      setTimeout(() => {
        if (state.room && state.room.code === code) connectWebSocket(code);
      }, 2500);
    }
  };
}

leaveRoomBtn.onclick = () => {
  const ws = state.ws;
  state.room = null;
  state.ws = null;
  if (ws) ws.close();
  clearPendingImage();
  typingIndicator.classList.add("hidden");
  chatView.classList.add("hidden");
  lobbyView.classList.remove("hidden");
};

copyCodeBtn.onclick = async () => {
  if (!state.room) return;
  try {
    await navigator.clipboard.writeText(state.room.code);
    showToast(`Copied ${state.room.code}`);
  } catch {
    showToast(state.room.code);
  }
};

function formatDateLabel(iso) {
  const d = new Date(iso);
  const now = new Date();
  if (d.toDateString() === now.toDateString()) return "Today";
  const yesterday = new Date(now);
  yesterday.setDate(now.getDate() - 1);
  if (d.toDateString() === yesterday.toDateString()) return "Yesterday";
  return d.toLocaleDateString(undefined, { month: "short", day: "numeric", year: "numeric" });
}

function formatTime(iso) {
  return new Date(iso).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" });
}

function renderAllMessages(messages) {
  messagesContainer.innerHTML = "";
  state.lastRenderedSender = null;
  state.lastRenderedDate = null;

  if (!messages.length) {
    messagesContainer.innerHTML = `
      <div class="empty-state" id="emptyState">
        <div class="empty-state-icon">
          <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2">
            <path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z"/>
          </svg>
        </div>
        <h4>Room is ready</h4>
        <p>Share invite code <strong>${escapeHtml(state.room.code)}</strong> with your friend to start chatting.</p>
      </div>
    `;
    return;
  }

  messages.forEach((m) => appendMessage(m, false));
  scrollToBottom(true);
}

function appendMessage(msg, shouldScroll = true) {
  const empty = document.getElementById("emptyState");
  if (empty) empty.remove();

  const dateLabel = formatDateLabel(msg.created_at);
  if (dateLabel !== state.lastRenderedDate) {
    const div = document.createElement("div");
    div.className = "date-divider";
    div.textContent = dateLabel;
    messagesContainer.appendChild(div);
    state.lastRenderedDate = dateLabel;
    state.lastRenderedSender = null;
  }

  const isSent = msg.sender_id === state.userId;
  const isGrouped = state.lastRenderedSender === msg.sender_id;
  state.lastRenderedSender = msg.sender_id;
  const palette = getSenderPalette(msg.sender_id || msg.sender_name);

  const row = document.createElement("div");
  row.className = `msg-row ${isSent ? "sent" : "received"} ${isGrouped ? "grouped" : ""}`;

  const avatar = document.createElement("div");
  avatar.className = "msg-avatar";
  avatar.style.background = palette.bg;
  avatar.textContent = (msg.sender_name || "?").charAt(0).toUpperCase();

  const bubble = document.createElement("div");
  bubble.className = "msg-bubble";

  if (!isSent && !isGrouped) {
    const senderEl = document.createElement("div");
    senderEl.className = "msg-sender-name";
    senderEl.style.color = state.theme === "dark" ? palette.nameDark : palette.nameLight;
    senderEl.textContent = msg.sender_name;
    bubble.appendChild(senderEl);
  }

  if (msg.image_data) {
    const img = document.createElement("img");
    img.className = "msg-image";
    img.src = msg.image_data;
    img.alt = "Shared photo";
    img.loading = "lazy";
    img.onclick = () => openLightbox(msg.image_data);
    bubble.appendChild(img);
  }

  if (msg.content) {
    const textEl = document.createElement("div");
    textEl.className = "msg-text";
    textEl.textContent = msg.content;
    bubble.appendChild(textEl);
  }

  const footer = document.createElement("div");
  footer.className = "msg-footer";

  const timeEl = document.createElement("span");
  timeEl.className = "msg-time";
  timeEl.textContent = formatTime(msg.created_at);
  footer.appendChild(timeEl);

  if (isSent) {
    const check = document.createElement("span");
    check.className = "msg-check";
    check.textContent = "✓✓";
    footer.appendChild(check);
  }

  bubble.appendChild(footer);
  row.appendChild(avatar);
  row.appendChild(bubble);
  messagesContainer.appendChild(row);

  if (shouldScroll) {
    scrollToBottom(isSent);
  }
}

function scrollToBottom(force = false) {
  const distanceFromBottom =
    messagesContainer.scrollHeight - messagesContainer.scrollTop - messagesContainer.clientHeight;
  if (force || distanceFromBottom < 180) {
    messagesContainer.scrollTop = messagesContainer.scrollHeight;
    scrollBottomBtn.classList.add("hidden");
  } else {
    scrollBottomBtn.classList.remove("hidden");
  }
}

messagesContainer.addEventListener("scroll", () => {
  const distanceFromBottom =
    messagesContainer.scrollHeight - messagesContainer.scrollTop - messagesContainer.clientHeight;
  scrollBottomBtn.classList.toggle("hidden", distanceFromBottom < 140);
});
scrollBottomBtn.onclick = () => scrollToBottom(true);

function compressImageFile(file) {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onerror = () => reject(new Error("Could not read image"));
    reader.onload = (e) => {
      const img = new Image();
      img.onerror = () => reject(new Error("Invalid image file"));
      img.onload = () => {
        const maxDim = 1080;
        let { width, height } = img;
        if (width > maxDim || height > maxDim) {
          if (width > height) {
            height = Math.round((height * maxDim) / width);
            width = maxDim;
          } else {
            width = Math.round((width * maxDim) / height);
            height = maxDim;
          }
        }
        const canvas = document.createElement("canvas");
        canvas.width = width;
        canvas.height = height;
        canvas.getContext("2d").drawImage(img, 0, 0, width, height);
        resolve(canvas.toDataURL("image/jpeg", 0.82));
      };
      img.src = e.target.result;
    };
    reader.readAsDataURL(file);
  });
}

async function handleSelectedImage(file) {
  if (!file || !file.type.startsWith("image/")) {
    showToast("Please select a valid image file");
    return;
  }
  try {
    const dataUrl = await compressImageFile(file);
    state.pendingImageData = dataUrl;
    imagePreviewImg.src = dataUrl;
    imagePreviewBar.classList.remove("hidden");
    messageInput.focus();
  } catch (err) {
    showToast(err.message);
  }
}

attachImageBtn.onclick = () => imageFileInput.click();
imageFileInput.onchange = (e) => {
  if (e.target.files && e.target.files[0]) {
    handleSelectedImage(e.target.files[0]);
  }
};

messageInput.addEventListener("paste", (e) => {
  const items = e.clipboardData?.items || [];
  for (const item of items) {
    if (item.type.startsWith("image/")) {
      e.preventDefault();
      handleSelectedImage(item.getAsFile());
      break;
    }
  }
});

function clearPendingImage() {
  state.pendingImageData = "";
  imageFileInput.value = "";
  imagePreviewImg.src = "";
  imagePreviewBar.classList.add("hidden");
}
removeImageBtn.onclick = clearPendingImage;

function sendMessage() {
  if (!state.ws || state.ws.readyState !== WebSocket.OPEN) {
    showToast("Connecting to room... try again in a second");
    return;
  }
  const content = messageInput.value.trim();
  const imageData = state.pendingImageData;
  if (!content && !imageData) return;

  state.ws.send(
    JSON.stringify({
      type: "message",
      content,
      image_data: imageData,
    })
  );

  messageInput.value = "";
  messageInput.style.height = "auto";
  clearPendingImage();
  sendTypingSignal(false);
}

sendBtn.onclick = sendMessage;

messageInput.addEventListener("input", () => {
  messageInput.style.height = "auto";
  messageInput.style.height = `${Math.min(messageInput.scrollHeight, 120)}px`;

  if (!state.isTyping) sendTypingSignal(true);
  clearTimeout(state.typingTimeout);
  state.typingTimeout = setTimeout(() => sendTypingSignal(false), 1400);
});

messageInput.addEventListener("keydown", (e) => {
  if (e.key === "Enter" && !e.shiftKey) {
    e.preventDefault();
    sendMessage();
  }
});

function sendTypingSignal(isTyping) {
  state.isTyping = isTyping;
  if (state.ws && state.ws.readyState === WebSocket.OPEN) {
    state.ws.send(JSON.stringify({ type: "typing", is_typing: isTyping }));
  }
}

function escapeHtml(str) {
  return String(str)
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}
