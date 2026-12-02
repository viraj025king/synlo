const senderId = localStorage.getItem("synlo_sender_id") || crypto.randomUUID();
localStorage.setItem("synlo_sender_id", senderId);

let ws = null;
let currentRoom = null;
let currentAlias = localStorage.getItem("synlo_alias") || "";
let pendingFile = null;
let typingTimeout = null;
let isTyping = false;
const typingUsers = new Map();

const themeToggle = document.getElementById("themeToggle");
const themeLabel = document.getElementById("themeLabel");
const lobbyView = document.getElementById("lobbyView");
const chatView = document.getElementById("chatView");
const aliasInput = document.getElementById("aliasInput");
const roomCodeInput = document.getElementById("roomCodeInput");
const createRoomBtn = document.getElementById("createRoomBtn");
const joinRoomBtn = document.getElementById("joinRoomBtn");
const lobbyError = document.getElementById("lobbyError");

const activeRoomCode = document.getElementById("activeRoomCode");
const copyCodeBtn = document.getElementById("copyCodeBtn");
const onlineStatus = document.getElementById("onlineStatus");
const leaveRoomBtn = document.getElementById("leaveRoomBtn");
const messagesList = document.getElementById("messagesList");
const typingIndicator = document.getElementById("typingIndicator");
const messageForm = document.getElementById("messageForm");
const messageInput = document.getElementById("messageInput");
const imageInput = document.getElementById("imageInput");
const imagePreviewBar = document.getElementById("imagePreviewBar");
const imagePreviewImg = document.getElementById("imagePreviewImg");
const cancelImageBtn = document.getElementById("cancelImageBtn");

function applyTheme(theme) {
  document.documentElement.setAttribute("data-theme", theme);
  localStorage.setItem("synlo_theme", theme);
  themeLabel.textContent = theme === "dark" ? "Light" : "Dark";
}

aliasInput.value = currentAlias;
applyTheme(localStorage.getItem("synlo_theme") || "dark");

themeToggle.addEventListener("click", () => {
  const current = document.documentElement.getAttribute("data-theme");
  applyTheme(current === "dark" ? "light" : "dark");
});

roomCodeInput.addEventListener("input", (e) => {
  let raw = e.target.value.toUpperCase().replace(/[^A-Z0-9]/g, "");
  if (raw.length > 4) raw = raw.slice(0, 4) + "-" + raw.slice(4, 8);
  e.target.value = raw;
});

function getAlias() {
  const val = aliasInput.value.trim();
  if (!val) {
    lobbyError.textContent = "Please enter a display name first.";
    return null;
  }
  localStorage.setItem("synlo_alias", val);
  currentAlias = val;
  return val;
}

createRoomBtn.addEventListener("click", async () => {
  lobbyError.textContent = "";
  const alias = getAlias();
  if (!alias) return;

  try {
    const res = await fetch("/api/rooms", { method: "POST" });
    const data = await res.json();
    await enterRoom(data.code, alias);
  } catch {
    lobbyError.textContent = "Could not create room. Check server connection.";
  }
});

joinRoomBtn.addEventListener("click", async () => {
  lobbyError.textContent = "";
  const alias = getAlias();
  if (!alias) return;

  const code = roomCodeInput.value.trim().toUpperCase();
  if (code.length < 4) {
    lobbyError.textContent = "Enter a valid invite code.";
    return;
  }

  try {
    const res = await fetch(`/api/rooms/${encodeURIComponent(code)}`);
    if (!res.ok) {
      lobbyError.textContent = "Room not found. Check the invite code.";
      return;
    }
    await enterRoom(code, alias);
  } catch {
    lobbyError.textContent = "Connection failed.";
  }
});

async function enterRoom(code, alias) {
  currentRoom = code;
  activeRoomCode.textContent = code;
  messagesList.innerHTML = "";
  typingUsers.clear();
  renderTyping();

  const histRes = await fetch(`/api/rooms/${encodeURIComponent(code)}/history`);
  const histData = await histRes.json();
  histData.messages.forEach(appendMessage);

  lobbyView.classList.add("hidden");
  chatView.classList.remove("hidden");

  const proto = location.protocol === "https:" ? "wss:" : "ws:";
  const wsUrl = `${proto}//${location.host}/ws/${encodeURIComponent(code)}?alias=${encodeURIComponent(alias)}&sender_id=${encodeURIComponent(senderId)}`;
  ws = new WebSocket(wsUrl);

  ws.onmessage = (event) => {
    const payload = JSON.parse(event.data);
    if (payload.type === "message") {
      appendMessage(payload.message);
      if (payload.message.sender_id !== senderId) {
        ws.send(JSON.stringify({ type: "read", last_read_id: payload.message.id }));
      }
    } else if (payload.type === "presence") {
      const names = payload.online.map((u) => u.alias).join(", ");
      onlineStatus.textContent = `${payload.online.length} online · ${names}`;
    } else if (payload.type === "typing") {
      if (payload.sender_id !== senderId) {
        if (payload.is_typing) {
          typingUsers.set(payload.sender_id, payload.alias);
        } else {
          typingUsers.delete(payload.sender_id);
        }
        renderTyping();
      }
    } else if (payload.type === "read") {
      if (payload.sender_id !== senderId) {
        document.querySelectorAll(".bubble-row.sent .receipt").forEach((el) => {
          el.textContent = `Seen by ${payload.alias}`;
        });
      }
    }
  };

  ws.onclose = () => {
    onlineStatus.textContent = "Offline";
  };
}

function appendMessage(msg) {
  const isSent = msg.sender_id === senderId;
  const row = document.createElement("div");
  row.className = `bubble-row ${isSent ? "sent" : "received"}`;

  const time = new Date(msg.timestamp).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" });

  const meta = document.createElement("div");
  meta.className = "bubble-meta";
  meta.innerHTML = `<span class="bubble-sender">${escapeHtml(isSent ? "You" : msg.alias)}</span><span>${time}</span>`;
  row.appendChild(meta);

  const bubble = document.createElement("div");
  bubble.className = "bubble";

  if (msg.content) {
    const textEl = document.createElement("div");
    textEl.textContent = msg.content;
    bubble.appendChild(textEl);
  }

  if (msg.image_url) {
    const img = document.createElement("img");
    img.src = msg.image_url;
    img.loading = "lazy";
    bubble.appendChild(img);
  }

  row.appendChild(bubble);

  if (isSent) {
    const receipt = document.createElement("div");
    receipt.className = "bubble-receipt";
    receipt.innerHTML = `<span class="receipt">Sent</span>`;
    row.appendChild(receipt);
  }

  messagesList.appendChild(row);
  messagesList.scrollTop = messagesList.scrollHeight;
}

function renderTyping() {
  if (typingUsers.size === 0) {
    typingIndicator.textContent = "";
    return;
  }
  const names = Array.from(typingUsers.values()).join(", ");
  typingIndicator.textContent = `${names} ${typingUsers.size > 1 ? "are" : "is"} typing...`;
}

messageInput.addEventListener("input", () => {
  if (!ws || ws.readyState !== WebSocket.OPEN) return;
  if (!isTyping) {
    isTyping = true;
    ws.send(JSON.stringify({ type: "typing", is_typing: true }));
  }
  clearTimeout(typingTimeout);
  typingTimeout = setTimeout(() => {
    isTyping = false;
    if (ws && ws.readyState === WebSocket.OPEN) {
      ws.send(JSON.stringify({ type: "typing", is_typing: false }));
    }
  }, 1500);
});

imageInput.addEventListener("change", () => {
  const file = imageInput.files[0];
  if (!file) return;
  pendingFile = file;
  imagePreviewImg.src = URL.createObjectURL(file);
  imagePreviewBar.classList.remove("hidden");
});

cancelImageBtn.addEventListener("click", () => {
  pendingFile = null;
  imageInput.value = "";
  imagePreviewBar.classList.add("hidden");
});

messageForm.addEventListener("submit", async (e) => {
  e.preventDefault();
  if (!ws || ws.readyState !== WebSocket.OPEN) return;

  const text = messageInput.value.trim();
  if (!text && !pendingFile) return;

  let uploadedUrl = null;
  if (pendingFile) {
    const formData = new FormData();
    formData.append("file", pendingFile);
    const res = await fetch("/api/upload", { method: "POST", body: formData });
    if (res.ok) {
      const data = await res.json();
      uploadedUrl = data.image_url;
    }
    pendingFile = null;
    imageInput.value = "";
    imagePreviewBar.classList.add("hidden");
  }

  ws.send(JSON.stringify({
    type: "message",
    content: text,
    image_url: uploadedUrl,
  }));

  messageInput.value = "";
  isTyping = false;
  ws.send(JSON.stringify({ type: "typing", is_typing: false }));
});

copyCodeBtn.addEventListener("click", () => {
  if (!currentRoom) return;
  navigator.clipboard.writeText(currentRoom);
  copyCodeBtn.textContent = "Copied";
  setTimeout(() => (copyCodeBtn.textContent = "Copy"), 1500);
});

leaveRoomBtn.addEventListener("click", () => {
  if (ws) ws.close();
  currentRoom = null;
  chatView.classList.add("hidden");
  lobbyView.classList.remove("hidden");
});

function escapeHtml(str) {
  return str.replace(/[&<>"']/g, (m) => ({
    "&": "&amp;",
    "<": "&lt;",
    ">": "&gt;",
    '"': "&quot;",
    "'": "&#39;",
  }[m]));
}
