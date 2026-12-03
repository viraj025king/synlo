const state = {
  token: localStorage.getItem("synlo_token") || "",
  user: null,
  friends: [],
  anonId: localStorage.getItem("synlo_anon_id") || ("anon_" + crypto.randomUUID().slice(0, 8)),
  anonName: "Anonymous",
  theme: localStorage.getItem("synlo_theme") || "dark",
  activeChat: null,
  ws: null,
  pendingImageData: "",
  typingTimer: null,
};
localStorage.setItem("synlo_anon_id", state.anonId);

const bootOverlay = document.getElementById("bootOverlay");
const bootStatusText = document.getElementById("bootStatusText");
const bootProgressBar = document.getElementById("bootProgressBar");
const bootStageLabel = document.getElementById("bootStageLabel");
const bootPercent = document.getElementById("bootPercent");

const entryView = document.getElementById("entryView");
const accountView = document.getElementById("accountView");
const chatView = document.getElementById("chatView");

const tabLogin = document.getElementById("tabLogin");
const tabSignup = document.getElementById("tabSignup");
const tabAnon = document.getElementById("tabAnon");
const loginForm = document.getElementById("loginForm");
const signupForm = document.getElementById("signupForm");
const anonPanel = document.getElementById("anonPanel");

const loginUser = document.getElementById("loginUser");
const loginPass = document.getElementById("loginPass");
const signupUser = document.getElementById("signupUser");
const signupName = document.getElementById("signupName");
const signupPass = document.getElementById("signupPass");
const anonAlias = document.getElementById("anonAlias");
const anonCode = document.getElementById("anonCode");
const startAnonBtn = document.getElementById("startAnonBtn");

const meDisplayName = document.getElementById("meDisplayName");
const meHandle = document.getElementById("meHandle");
const addFriendForm = document.getElementById("addFriendForm");
const friendUsernameInput = document.getElementById("friendUsernameInput");
const friendCount = document.getElementById("friendCount");
const friendsList = document.getElementById("friendsList");
const quickAnonBtn = document.getElementById("quickAnonBtn");
const logoutBtn = document.getElementById("logoutBtn");

const backBtn = document.getElementById("backBtn");
const chatTitle = document.getElementById("chatTitle");
const chatBadge = document.getElementById("chatBadge");
const statusDot = document.getElementById("statusDot");
const presenceText = document.getElementById("presenceText");
const messagesContainer = document.getElementById("messagesContainer");
const typingIndicator = document.getElementById("typingIndicator");

const imageFileInput = document.getElementById("imageFileInput");
const attachImageBtn = document.getElementById("attachImageBtn");
const imagePreviewBar = document.getElementById("imagePreviewBar");
const imagePreviewImg = document.getElementById("imagePreviewImg");
const removeImageBtn = document.getElementById("removeImageBtn");
const messageInput = document.getElementById("messageInput");
const sendBtn = document.getElementById("sendBtn");

function setBootStage(stageNum, pct, text) {
  bootStageLabel.textContent = `STAGE 0${stageNum} / 03`;
  bootPercent.textContent = `${pct}%`;
  bootProgressBar.style.width = `${pct}%`;
  bootStatusText.textContent = text;
}

async function waitForServerBoot() {
  setBootStage(1, 24, "Waking up server node...");
  let attempts = 0;
  while (attempts < 45) {
    attempts += 1;
    try {
      const controller = new AbortController();
      const timer = setTimeout(() => controller.abort(), 3500);
      const res = await fetch("/health", { cache: "no-store", signal: controller.signal });
      clearTimeout(timer);
      if (res.ok) {
        const data = await res.json();
        setBootStage(2, 68, `Connected (${data.storage || "ready"})...`);
        await new Promise((r) => setTimeout(r, 240));
        setBootStage(3, 100, "Launching Synlo interface...");
        await new Promise((r) => setTimeout(r, 220));
        bootOverlay.classList.add("fade-out");
        setTimeout(() => bootOverlay.classList.add("hidden"), 380);
        return;
      }
    } catch {
      const pct = Math.min(62, 24 + attempts * 3);
      setBootStage(
        1,
        pct,
        attempts > 2 ? "Cold start in progress — warming server..." : "Waking up server node..."
      );
    }
    await new Promise((r) => setTimeout(r, 1200));
  }
  bootOverlay.classList.add("fade-out");
  setTimeout(() => bootOverlay.classList.add("hidden"), 380);
}

function applyTheme(theme) {
  state.theme = theme;
  document.documentElement.setAttribute("data-theme", theme);
  localStorage.setItem("synlo_theme", theme);
}
applyTheme(state.theme);

["themeToggleEntry", "themeToggleAccount", "themeToggleChat"].forEach((id) => {
  document.getElementById(id).onclick = () => applyTheme(state.theme === "dark" ? "light" : "dark");
});

let toastTimer;
function showToast(msg) {
  const t = document.getElementById("toast");
  t.textContent = msg;
  t.classList.add("show");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => t.classList.remove("show"), 2400);
}

function openLightbox(src) {
  document.getElementById("lightboxImg").src = src;
  document.getElementById("lightbox").classList.remove("hidden");
}
window.closeLightbox = (e) => {
  if (e.target.id === "lightbox" || e.target.classList.contains("lightbox-close")) {
    document.getElementById("lightbox").classList.add("hidden");
  }
};

function selectEntryTab(tab) {
  tabLogin.classList.toggle("active", tab === "login");
  tabSignup.classList.toggle("active", tab === "signup");
  tabAnon.classList.toggle("active", tab === "anon");
  loginForm.classList.toggle("hidden", tab !== "login");
  signupForm.classList.toggle("hidden", tab !== "signup");
  anonPanel.classList.toggle("hidden", tab !== "anon");
}
tabLogin.onclick = () => selectEntryTab("login");
tabSignup.onclick = () => selectEntryTab("signup");
tabAnon.onclick = () => selectEntryTab("anon");

anonCode.addEventListener("input", () => {
  const raw = anonCode.value.replace(/[^a-zA-Z0-9]/g, "").toUpperCase().slice(0, 8);
  anonCode.value = raw.length > 4 ? `${raw.slice(0, 4)}-${raw.slice(4)}` : raw;
});

function headers() {
  return { "Content-Type": "application/json", Authorization: `Bearer ${state.token}` };
}

function showView(viewName) {
  entryView.classList.toggle("hidden", viewName !== "entry");
  accountView.classList.toggle("hidden", viewName !== "account");
  chatView.classList.toggle("hidden", viewName !== "chat");
}

function renderFriends() {
  friendCount.textContent = String(state.friends.length);
  if (!state.friends.length) {
    friendsList.innerHTML = `<div class="empty-msg">No saved friends yet. Add a friend by @username above.</div>`;
    return;
  }
  friendsList.innerHTML = "";
  state.friends.forEach((f) => {
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = "friend-card";
    btn.innerHTML = `
      <div>
        <div><strong>${escapeHtml(f.display_name)}</strong></div>
        <div class="friend-sub">@${escapeHtml(f.username)}</div>
      </div>
      <span class="friend-open">Chat →</span>
    `;
    btn.onclick = () => openFriendChat(f);
    friendsList.appendChild(btn);
  });
}

async function initSession() {
  await waitForServerBoot();
  if (!state.token) {
    showView("entry");
    return;
  }
  const res = await fetch("/api/auth/me", { headers: headers() });
  if (!res.ok) {
    localStorage.removeItem("synlo_token");
    state.token = "";
    showView("entry");
    return;
  }
  const data = await res.json();
  state.user = data.user;
  state.friends = data.friends || [];
  meDisplayName.textContent = state.user.display_name;
  meHandle.textContent = `@${state.user.username}`;
  renderFriends();
  showView("account");
}

loginForm.addEventListener("submit", async (e) => {
  e.preventDefault();
  const res = await fetch("/api/auth/login", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ username: loginUser.value.trim(), password: loginPass.value }),
  });
  const data = await res.json();
  if (!res.ok) return showToast(data.detail || "Login failed");
  state.token = data.token;
  state.user = data.user;
  state.friends = data.friends || [];
  localStorage.setItem("synlo_token", data.token);
  loginPass.value = "";
  meDisplayName.textContent = state.user.display_name;
  meHandle.textContent = `@${state.user.username}`;
  renderFriends();
  showView("account");
});

signupForm.addEventListener("submit", async (e) => {
  e.preventDefault();
  const res = await fetch("/api/auth/register", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      username: signupUser.value.trim(),
      display_name: signupName.value.trim(),
      password: signupPass.value,
    }),
  });
  const data = await res.json();
  if (!res.ok) return showToast(data.detail || "Sign up failed");
  state.token = data.token;
  state.user = data.user;
  state.friends = data.friends || [];
  localStorage.setItem("synlo_token", data.token);
  signupPass.value = "";
  meDisplayName.textContent = state.user.display_name;
  meHandle.textContent = `@${state.user.username}`;
  renderFriends();
  showView("account");
});

addFriendForm.addEventListener("submit", async (e) => {
  e.preventDefault();
  const res = await fetch("/api/friends", {
    method: "POST",
    headers: headers(),
    body: JSON.stringify({ username: friendUsernameInput.value.trim() }),
  });
  const data = await res.json();
  if (!res.ok) return showToast(data.detail || "Could not add friend");
  state.friends = data.friends || [];
  friendUsernameInput.value = "";
  renderFriends();
  showToast("Friend saved");
});

logoutBtn.onclick = async () => {
  try { await fetch("/api/auth/logout", { method: "POST", headers: headers() }); } catch {}
  localStorage.removeItem("synlo_token");
  state.token = "";
  state.user = null;
  state.friends = [];
  showView("entry");
};

quickAnonBtn.onclick = () => {
  selectEntryTab("anon");
  showView("entry");
};

startAnonBtn.onclick = async () => {
  state.anonName = (anonAlias.value.trim() || "Anonymous").slice(0, 24);
  const res = await fetch("/api/anon-room", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ code: anonCode.value.trim().toUpperCase() }),
  });
  const data = await res.json();
  if (!res.ok) return showToast(data.detail || "Could not open anonymous chat");
  enterChat({
    code: data.room.code,
    title: `Anon · ${data.room.code}`,
    badge: "ANONYMOUS",
    isAnon: true,
  }, data.messages || []);
};

async function openFriendChat(friend) {
  const res = await fetch(`/api/chats/${encodeURIComponent(friend.dm_room_code)}/messages`);
  const data = await res.json();
  enterChat({
    code: friend.dm_room_code,
    title: friend.display_name,
    badge: `@${friend.username}`,
    isAnon: false,
  }, data.messages || []);
}

function enterChat(chatInfo, history) {
  state.activeChat = chatInfo;
  chatTitle.textContent = chatInfo.title;
  chatBadge.textContent = chatInfo.badge;
  messagesContainer.innerHTML = "";

  if (!history.length) {
    messagesContainer.innerHTML = `<div class="empty-msg">No messages yet. Say hello!</div>`;
  } else {
    history.forEach((m) => appendMessage(m));
    messagesContainer.scrollTop = messagesContainer.scrollHeight;
  }

  showView("chat");
  connectWs(chatInfo.code, chatInfo.isAnon);
  messageInput.focus();
}

function connectWs(code, isAnon) {
  if (state.ws) state.ws.close();
  const proto = window.location.protocol === "https:" ? "wss:" : "ws:";
  const query = isAnon
    ? `anon_id=${encodeURIComponent(state.anonId)}&anon_name=${encodeURIComponent(state.anonName)}`
    : `token=${encodeURIComponent(state.token)}`;

  statusDot.classList.remove("online");
  presenceText.textContent = "Connecting...";

  const ws = new WebSocket(`${proto}//${window.location.host}/ws/${encodeURIComponent(code)}?${query}`);
  state.ws = ws;

  ws.onopen = () => {
    statusDot.classList.add("online");
    presenceText.textContent = "Online";
  };

  ws.onmessage = (ev) => {
    const payload = JSON.parse(ev.data);
    if (payload.type === "message") {
      appendMessage(payload.message);
      messagesContainer.scrollTop = messagesContainer.scrollHeight;
    } else if (payload.type === "presence") {
      presenceText.textContent = `${payload.count} in chat`;
    } else if (payload.type === "typing") {
      const myId = isAnon ? state.anonId : state.user?.id;
      if (payload.client_id !== myId) {
        typingIndicator.textContent = payload.is_typing ? `${payload.sender_name} is typing...` : "";
        typingIndicator.classList.toggle("hidden", !payload.is_typing);
      }
    }
  };

  ws.onclose = () => {
    statusDot.classList.remove("online");
  };
}

backBtn.onclick = () => {
  if (state.ws) { state.ws.close(); state.ws = null; }
  state.activeChat = null;
  clearImage();
  showView(state.user ? "account" : "entry");
};

function appendMessage(msg) {
  const empty = messagesContainer.querySelector(".empty-msg");
  if (empty) empty.remove();

  const myId = state.activeChat?.isAnon ? state.anonId : state.user?.id;
  const isSent = msg.sender_id === myId;

  const row = document.createElement("div");
  row.className = `msg-row ${isSent ? "sent" : "received"}`;

  const bubble = document.createElement("div");
  bubble.className = "msg-bubble";

  if (!isSent) {
    const s = document.createElement("div");
    s.className = "msg-sender";
    s.textContent = msg.sender_name;
    bubble.appendChild(s);
  }

  if (msg.image_data) {
    const img = document.createElement("img");
    img.className = "msg-image";
    img.src = msg.image_data;
    img.onclick = () => openLightbox(msg.image_data);
    bubble.appendChild(img);
  }

  if (msg.content) {
    const txt = document.createElement("div");
    txt.className = "msg-text";
    txt.textContent = msg.content;
    bubble.appendChild(txt);
  }

  const tm = document.createElement("span");
  tm.className = "msg-time";
  tm.textContent = new Date(msg.created_at).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" });
  bubble.appendChild(tm);

  row.appendChild(bubble);
  messagesContainer.appendChild(row);
}

function compressImage(file) {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = (e) => {
      const img = new Image();
      img.onload = () => {
        const max = 1080;
        let { width, height } = img;
        if (width > max || height > max) {
          if (width > height) { height = Math.round((height * max) / width); width = max; }
          else { width = Math.round((width * max) / height); height = max; }
        }
        const canvas = document.createElement("canvas");
        canvas.width = width;
        canvas.height = height;
        canvas.getContext("2d").drawImage(img, 0, 0, width, height);
        resolve(canvas.toDataURL("image/jpeg", 0.82));
      };
      img.onerror = () => reject(new Error("Invalid image"));
      img.src = e.target.result;
    };
    reader.onerror = () => reject(new Error("Read error"));
    reader.readAsDataURL(file);
  });
}

attachImageBtn.onclick = () => imageFileInput.click();
imageFileInput.onchange = async (e) => {
  const file = e.target.files?.[0];
  if (!file || !file.type.startsWith("image/")) return;
  state.pendingImageData = await compressImage(file);
  imagePreviewImg.src = state.pendingImageData;
  imagePreviewBar.classList.remove("hidden");
};

function clearImage() {
  state.pendingImageData = "";
  imageFileInput.value = "";
  imagePreviewImg.src = "";
  imagePreviewBar.classList.add("hidden");
}
removeImageBtn.onclick = clearImage;

function sendMessage() {
  if (!state.ws || state.ws.readyState !== WebSocket.OPEN) return showToast("Not connected yet");
  const content = messageInput.value.trim();
  const image_data = state.pendingImageData;
  if (!content && !image_data) return;

  state.ws.send(JSON.stringify({ type: "message", content, image_data }));
  messageInput.value = "";
  messageInput.style.height = "auto";
  clearImage();
  state.ws.send(JSON.stringify({ type: "typing", is_typing: false }));
}

sendBtn.onclick = sendMessage;
messageInput.addEventListener("keydown", (e) => {
  if (e.key === "Enter" && !e.shiftKey) { e.preventDefault(); sendMessage(); }
});
messageInput.addEventListener("input", () => {
  messageInput.style.height = "auto";
  messageInput.style.height = `${Math.min(messageInput.scrollHeight, 110)}px`;
  if (state.ws && state.ws.readyState === WebSocket.OPEN) {
    state.ws.send(JSON.stringify({ type: "typing", is_typing: true }));
    clearTimeout(state.typingTimer);
    state.typingTimer = setTimeout(() => {
      if (state.ws && state.ws.readyState === WebSocket.OPEN) {
        state.ws.send(JSON.stringify({ type: "typing", is_typing: false }));
      }
    }, 1200);
  }
});

function escapeHtml(s) {
  return String(s).replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");
}

initSession();
