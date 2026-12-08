
function synloTickHtml(state) {
  if (state === "sent") return '<span class="msg-meta"><span class="msg-tick sent" title="Sent">&#10003;</span></span>';
  if (state === "seen") return '<span class="msg-meta"><span class="msg-tick seen" title="Seen">&#10003;&#10003;</span></span>';
  return '<span class="msg-meta"><span class="msg-tick delivered" title="Delivered">&#10003;&#10003;</span></span>';
}
function synloMarkAllSentTicks(state) {
  document.querySelectorAll(".msg-tick").forEach((el) => {
    el.classList.remove("sent", "delivered", "seen");
    el.classList.add(state);
    el.innerHTML = state === "sent" ? "&#10003;" : "&#10003;&#10003;";
  });
}

﻿const state = {
  token: localStorage.getItem("synlo_token") || "",
  user: null,
  friends: [],
  unseen: [],
  pendingChallengeId: "",
  anonId: localStorage.getItem("synlo_anon_id") || ("anon_" + crypto.randomUUID().slice(0, 8)),
  anonName: "Guest",
  theme: localStorage.getItem("synlo_theme") || "dark",
  activeChat: null,
  ws: null,
  pendingImageData: "",
  typingTimer: null,
  pollTimer: null,
};
localStorage.setItem("synlo_anon_id", state.anonId);

const bootOverlay = document.getElementById("bootOverlay");
const bootStatusText = document.getElementById("bootStatusText");
const bootProgressBar = document.getElementById("bootProgressBar");

const entryView = document.getElementById("entryView");
const workspaceView = document.getElementById("workspaceView");
const sidebarPane = document.getElementById("sidebarPane");
const desktopEmptyState = document.getElementById("desktopEmptyState");
const activeChatBox = document.getElementById("activeChatBox");

const tabLogin = document.getElementById("tabLogin");
const tabSignup = document.getElementById("tabSignup");
const tabAnon = document.getElementById("tabAnon");
const loginForm = document.getElementById("loginForm");
const signupForm = document.getElementById("signupForm");
const otpForm = document.getElementById("otpForm");
const otpPromptLabel = document.getElementById("otpPromptLabel");
const otpCodeInput = document.getElementById("otpCodeInput");
const otpBackBtn = document.getElementById("otpBackBtn");
const anonPanel = document.getElementById("anonPanel");

const loginIdentifier = document.getElementById("loginIdentifier");
const loginPass = document.getElementById("loginPass");
const signupContact = document.getElementById("signupContact");
const signupName = document.getElementById("signupName");
const signupPass = document.getElementById("signupPass");
const anonAlias = document.getElementById("anonAlias");
const anonCode = document.getElementById("anonCode");
const startAnonBtn = document.getElementById("startAnonBtn");

const anonModal = document.getElementById("anonModal");
const openAnonModalBtn = document.getElementById("openAnonModalBtn");
const closeAnonModalBtn = document.getElementById("closeAnonModalBtn");
const modalAnonAlias = document.getElementById("modalAnonAlias");
const modalAnonCode = document.getElementById("modalAnonCode");
const modalStartAnonBtn = document.getElementById("modalStartAnonBtn");
const emptyFocusFriendBtn = document.getElementById("emptyFocusFriendBtn");
const emptyOpenAnonBtn = document.getElementById("emptyOpenAnonBtn");

const meAvatar = document.getElementById("meAvatar");
const meDisplayName = document.getElementById("meDisplayName");
const meHandle = document.getElementById("meHandle");
const addFriendForm = document.getElementById("addFriendForm");
const friendUsernameInput = document.getElementById("friendUsernameInput");
const unseenCount = document.getElementById("unseenCount");
const unseenList = document.getElementById("unseenList");
const friendCount = document.getElementById("friendCount");
const friendsList = document.getElementById("friendsList");
const logoutBtn = document.getElementById("logoutBtn");

const backBtn = document.getElementById("backBtn");
const chatAvatar = document.getElementById("chatAvatar");
const chatTitle = document.getElementById("chatTitle");
const chatBadge = document.getElementById("chatBadge");
const copyRoomBtn = document.getElementById("copyRoomBtn");
const unseenActionBar = document.getElementById("unseenActionBar");
const actionSaveFriendBtn = document.getElementById("actionSaveFriendBtn");
const actionDismissBtn = document.getElementById("actionDismissBtn");
const actionBlockBtn = document.getElementById("actionBlockBtn");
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

function setBootStep(pct, text) {
  bootProgressBar.style.width = `${pct}%`;
  bootStatusText.textContent = text;
}

async function waitForAppReady() {
  setBootStep(24, "Getting things ready...");
  let attempts = 0;
  while (attempts < 45) {
    attempts += 1;
    try {
      const controller = new AbortController();
      const timer = setTimeout(() => controller.abort(), 3500);
      const res = await fetch("/health", { cache: "no-store", signal: controller.signal });
      clearTimeout(timer);
      if (res.ok) {
        setBootStep(72, "Setting up your chats...");
        await new Promise((r) => setTimeout(r, 110));
        setBootStep(100, "Welcome to Synlo");
        await new Promise((r) => setTimeout(r, 110));
        bootOverlay.classList.add("fade-out");
        setTimeout(() => bootOverlay.classList.add("hidden"), 450);
        return;
      }
    } catch {
      const pct = Math.min(64, 24 + attempts * 3);
      setBootStep(pct, attempts > 2 ? "Almost ready, just a moment..." : "Getting things ready...");
    }
    await new Promise((r) => setTimeout(r, 750));
  }
  bootOverlay.classList.add("fade-out");
  setTimeout(() => bootOverlay.classList.add("hidden"), 450);
}

function applyTheme(theme) {
  state.theme = theme;
  document.documentElement.setAttribute("data-theme", theme);
  localStorage.setItem("synlo_theme", theme);
}
applyTheme(state.theme);

["themeToggleEntry", "themeToggleWorkspace", "themeToggleChat"].forEach((id) => {
  const el = document.getElementById(id);
  if (el) el.onclick = () => applyTheme(state.theme === "dark" ? "light" : "dark");
});

let toastTimer;
function showToast(msg) {
  const t = document.getElementById("toast");
  t.textContent = msg;
  t.classList.add("show");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => t.classList.remove("show"), 2600);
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

function openAnonModal() {
  modalAnonAlias.value = state.user ? state.user.display_name : "";
  modalAnonCode.value = "";
  anonModal.classList.remove("hidden");
}
window.closeAnonModal = (e) => {
  if (!e || e.target.id === "anonModal") anonModal.classList.add("hidden");
};
openAnonModalBtn.onclick = openAnonModal;
closeAnonModalBtn.onclick = () => anonModal.classList.add("hidden");
emptyOpenAnonBtn.onclick = openAnonModal;
emptyFocusFriendBtn.onclick = () => friendUsernameInput.focus();

function formatRoomCodeInput(inputEl) {
  inputEl.addEventListener("input", () => {
    const raw = inputEl.value.replace(/[^a-zA-Z0-9]/g, "").toUpperCase().slice(0, 8);
    inputEl.value = raw.length > 4 ? `${raw.slice(0, 4)}-${raw.slice(4)}` : raw;
  });
}
formatRoomCodeInput(anonCode);
formatRoomCodeInput(modalAnonCode);

function selectEntryTab(tab) {
  tabLogin.classList.toggle("active", tab === "login");
  tabSignup.classList.toggle("active", tab === "signup");
  tabAnon.classList.toggle("active", tab === "anon");
  loginForm.classList.toggle("hidden", tab !== "login");
  signupForm.classList.toggle("hidden", tab !== "signup" || Boolean(state.pendingChallengeId));
  otpForm.classList.toggle("hidden", tab !== "signup" || !state.pendingChallengeId);
  anonPanel.classList.toggle("hidden", tab !== "anon");
}
tabLogin.onclick = () => selectEntryTab("login");
tabSignup.onclick = () => selectEntryTab("signup");
tabAnon.onclick = () => selectEntryTab("anon");

otpBackBtn.onclick = () => {
  state.pendingChallengeId = "";
  otpCodeInput.value = "";
  selectEntryTab("signup");
};

function headers() {
  return { "Content-Type": "application/json", Authorization: `Bearer ${state.token}` };
}

function initials(name) {
  const clean = (name || "S").trim();
  return clean ? clean[0].toUpperCase() : "S";
}

function showWorkspace(hasAccount) {
  entryView.classList.add("hidden");
  workspaceView.classList.remove("hidden");
  sidebarPane.classList.toggle("hidden", !hasAccount);
  workspaceView.style.gridTemplateColumns = hasAccount ? "" : "1fr";
}

function showEntry() {
  stopBackgroundSync();
  if (state.ws) { state.ws.close(); state.ws = null; }
  state.activeChat = null;
  workspaceView.classList.remove("mobile-chat-open");
  workspaceView.classList.add("hidden");
  entryView.classList.remove("hidden");
}

function renderUnseen() {
  unseenCount.textContent = String(state.unseen.length);
  if (!state.unseen.length) {
    unseenList.innerHTML = `<div class="empty-msg">No new messages from strangers.</div>`;
    return;
  }
  unseenList.innerHTML = "";
  state.unseen.forEach((u) => {
    const isActive = state.activeChat && state.activeChat.code === u.dm_room_code;
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = `unseen-card${isActive ? " active" : ""}`;
    btn.innerHTML = `
      <div class="friend-info">
        <div class="friend-title">${escapeHtml(u.display_name)} <span class="friend-sub">@${escapeHtml(u.username)}</span></div>
        <div class="unseen-preview">${escapeHtml(u.last_message || "Sent you a message")}</div>
      </div>
      <span class="unseen-pill">NEW</span>
    `;
    btn.onclick = () => openUnseenChat(u);
    unseenList.appendChild(btn);
  });
}

function renderFriends() {
  friendCount.textContent = String(state.friends.length);
  if (!state.friends.length) {
    friendsList.innerHTML = `<div class="empty-msg">No saved friends yet.<br/>Type a friend's @username above to start.</div>`;
    return;
  }
  friendsList.innerHTML = "";
  state.friends.forEach((f) => {
    const isActive = state.activeChat && state.activeChat.code === f.dm_room_code;
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = `friend-card${isActive ? " active" : ""}`;
    btn.innerHTML = `
      <div class="avatar-circle sm">${escapeHtml(initials(f.display_name))}</div>
      <div class="friend-info">
        <div class="friend-title">${escapeHtml(f.display_name)}</div>
        <div class="friend-sub">@${escapeHtml(f.username)}</div>
      </div>
      <span class="friend-open">Open</span>
    `;
    btn.onclick = () => openFriendChat(f);
    friendsList.appendChild(btn);
  });
}

async function refreshAccountData() {
  if (!state.token) return;
  try {
    const res = await fetch("/api/auth/me", { headers: headers() });
    if (!res.ok) return;
    const data = await res.json();
    const prevUnseenLen = state.unseen.length;
    state.user = data.user;
    state.friends = data.friends || [];
    state.unseen = data.unseen || [];
    renderUnseen();
    renderFriends();
    if (state.unseen.length > prevUnseenLen) {
      showToast("You have a new message");
    }
  } catch {}
}

function startBackgroundSync() {
  stopBackgroundSync();
  state.pollTimer = setInterval(refreshAccountData, 4500);
}

function stopBackgroundSync() {
  if (state.pollTimer) {
    clearInterval(state.pollTimer);
    state.pollTimer = null;
  }
}

function bindAccountUI() {
  meAvatar.textContent = initials(state.user.display_name);
  meDisplayName.textContent = state.user.display_name;
  meHandle.textContent = `@${state.user.username}`;
  renderUnseen();
  renderFriends();
  showWorkspace(true);
  startBackgroundSync();
  if (!state.activeChat) {
    desktopEmptyState.classList.remove("hidden");
    activeChatBox.classList.add("hidden");
  }
}

async function initSession() {
  await waitForAppReady();
  if (!state.token) {
    showEntry();
    return;
  }
  const res = await fetch("/api/auth/me", { headers: headers() });
  if (!res.ok) {
    localStorage.removeItem("synlo_token");
    state.token = "";
    showEntry();
    return;
  }
  const data = await res.json();
  state.user = data.user;
  state.friends = data.friends || [];
  state.unseen = data.unseen || [];
  bindAccountUI();
}

loginForm.addEventListener("submit", async (e) => {
  e.preventDefault();
  const submitBtn = loginForm.querySelector("button[type=\"submit\"]");
  setButtonLoading(submitBtn, true, "Logging in...");
  try {
  const res = await fetch("/api/auth/login", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ identifier: loginIdentifier.value.trim(), password: loginPass.value }),
  });
  const data = await res.json();
  if (!res.ok) return showToast(data.detail || "Could not log in");
  state.token = data.token;
  state.user = data.user;
  state.friends = data.friends || [];
  state.unseen = data.unseen || [];
  localStorage.setItem("synlo_token", data.token);
  loginPass.value = "";
  bindAccountUI();
  } finally {
    setButtonLoading(submitBtn, false);
  }
});

signupForm.addEventListener("submit", async (e) => {
  e.preventDefault();
  const submitBtn = signupForm.querySelector("button[type=\"submit\"]");
  setButtonLoading(submitBtn, true, "Sending...");
  try {
  const res = await fetch("/api/auth/register/start", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      contact: signupContact.value.trim(),
      display_name: signupName.value.trim(),
      password: signupPass.value,
    }),
  });
  const data = await res.json();
  if (!res.ok) return showToast(data.detail || "Could not continue");
  state.pendingChallengeId = data.challenge_id;
  otpPromptLabel.textContent = `Code for ${data.contact_masked}`;
  otpCodeInput.value = "";
  selectEntryTab("signup");
  if (data.code) {
    showToast(`Verification code: ${data.code}`);
  } else {
    showToast("Verification code sent");
  }
  } finally {
    setButtonLoading(submitBtn, false);
  }
});

otpForm.addEventListener("submit", async (e) => {
  e.preventDefault();
  const submitBtn = otpForm.querySelector("button[type=\"submit\"]");
  setButtonLoading(submitBtn, true, "Verifying...");
  try {
  const res = await fetch("/api/auth/register/verify", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      challenge_id: state.pendingChallengeId,
      otp_code: otpCodeInput.value.trim(),
    }),
  });
  const data = await res.json();
  if (!res.ok) return showToast(data.detail || "Invalid code");
  state.pendingChallengeId = "";
  state.token = data.token;
  state.user = data.user;
  state.friends = data.friends || [];
  state.unseen = data.unseen || [];
  localStorage.setItem("synlo_token", data.token);
  signupPass.value = "";
  otpCodeInput.value = "";
  bindAccountUI();
  } finally {
    setButtonLoading(submitBtn, false);
  }
});

addFriendForm.addEventListener("submit", async (e) => {
  e.preventDefault();
  const res = await fetch("/api/friends", {
    method: "POST",
    headers: headers(),
    body: JSON.stringify({ username: friendUsernameInput.value.trim() }),
  });
  const data = await res.json();
  if (!res.ok) return showToast(data.detail || "Friend not found");
  state.friends = data.friends || [];
  state.unseen = data.unseen || [];
  friendUsernameInput.value = "";
  renderUnseen();
  renderFriends();
  showToast("Friend saved");
  if (data.friend) openFriendChat(data.friend);
});


const settingsModal = document.getElementById("settingsModal");
const openSettingsBtn = document.getElementById("openSettingsBtn");
const closeSettingsModalBtn = document.getElementById("closeSettingsModalBtn");
const settingsAccountMeta = document.getElementById("settingsAccountMeta");
const deleteConfirmInput = document.getElementById("deleteConfirmInput");
const confirmDeleteAccountBtn = document.getElementById("confirmDeleteAccountBtn");

function openSettingsModal() {
  if (!settingsModal) return;
  if (settingsAccountMeta && state.user) {
    settingsAccountMeta.textContent = state.user.email || state.user.username || "Manage your Synlo account";
  }
  if (deleteConfirmInput) deleteConfirmInput.value = "";
  settingsModal.classList.remove("hidden");
}

if (openSettingsBtn) openSettingsBtn.onclick = openSettingsModal;
if (closeSettingsModalBtn) closeSettingsModalBtn.onclick = () => settingsModal.classList.add("hidden");

if (confirmDeleteAccountBtn) {
  confirmDeleteAccountBtn.onclick = async () => {
    const typed = (deleteConfirmInput ? deleteConfirmInput.value : "").trim();
    if (typed.toUpperCase() !== "DELETE") {
      return showToast("Type DELETE to confirm permanent account deletion.");
    }
    confirmDeleteAccountBtn.disabled = true;
    const prevLabel = confirmDeleteAccountBtn.textContent;
    confirmDeleteAccountBtn.textContent = "Deleting...";
    try {
      const res = await fetch("/api/auth/account", {
        method: "DELETE",
        headers: headers(),
      });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) {
        throw new Error(data.detail || "Could not delete account.");
      }
      if (state.ws) {
        try { state.ws.close(); } catch {}
        state.ws = null;
      }
      localStorage.removeItem("synlo_token");
      state.token = "";
      state.user = null;
      state.friends = [];
      state.unseen = [];
      if (settingsModal) settingsModal.classList.add("hidden");
      showToast("Account permanently deleted.");
      showEntry();
    } catch (err) {
      showToast(err.message || "Could not delete account.");
    } finally {
      confirmDeleteAccountBtn.disabled = false;
      confirmDeleteAccountBtn.textContent = prevLabel;
    }
  };
}

logoutBtn.onclick = async () => {
  try { await fetch("/api/auth/logout", { method: "POST", headers: headers() }); } catch {}
  localStorage.removeItem("synlo_token");
  state.token = "";
  state.user = null;
  state.friends = [];
  state.unseen = [];
  showEntry();
};

async function launchAnonymousChat(aliasVal, codeVal) {
  state.anonName = (aliasVal.trim() || "Guest").slice(0, 24);
  const res = await fetch("/api/anon-room", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ code: codeVal.trim().toUpperCase() }),
  });
  const data = await res.json();
  if (!res.ok) return showToast(data.detail || "Could not open chat");
  anonModal.classList.add("hidden");
  showWorkspace(Boolean(state.user));
  enterChat({
    code: data.room.code,
    title: "Anonymous Chat",
    badge: data.room.code,
    isAnon: true,
    isUnseen: false,
    senderId: null,
  }, data.messages || []);
}

startAnonBtn.onclick = () => launchAnonymousChat(anonAlias.value, anonCode.value);
modalStartAnonBtn.onclick = () => launchAnonymousChat(modalAnonAlias.value, modalAnonCode.value);

async function openFriendChat(friend) {
  const res = await fetch(`/api/chats/${encodeURIComponent(friend.dm_room_code)}/messages`);
  const data = await res.json();
  enterChat({
    code: friend.dm_room_code,
    title: friend.display_name,
    badge: `@${friend.username}`,
    isAnon: false,
    isUnseen: false,
    senderId: friend.friend_id,
  }, data.messages || []);
  renderFriends();
  renderUnseen();
}

async function openUnseenChat(reqItem) {
  const res = await fetch(`/api/chats/${encodeURIComponent(reqItem.dm_room_code)}/messages`);
  const data = await res.json();
  enterChat({
    code: reqItem.dm_room_code,
    title: reqItem.display_name,
    badge: `@${reqItem.username}`,
    isAnon: false,
    isUnseen: true,
    senderId: reqItem.sender_id,
  }, data.messages || []);
  renderFriends();
  renderUnseen();
}

async function runUnseenDecision(action) {
  if (!state.activeChat?.isUnseen || !state.activeChat?.senderId) return;
  const senderId = state.activeChat.senderId;
  const res = await fetch("/api/unseen/action", {
    method: "POST",
    headers: headers(),
    body: JSON.stringify({ sender_id: senderId, action }),
  });
  const data = await res.json();
  if (!res.ok) return showToast(data.detail || "Could not update");

  state.friends = data.friends || [];
  state.unseen = data.unseen || [];
  renderFriends();
  renderUnseen();

  if (action === "save") {
    unseenActionBar.classList.add("hidden");
    state.activeChat.isUnseen = false;
    showToast("Saved as friend");
  } else if (action === "dismiss") {
    showToast("Hidden from new messages");
    backBtn.click();
  } else if (action === "block") {
    showToast("Person blocked");
    backBtn.click();
  }
}

actionSaveFriendBtn.onclick = () => runUnseenDecision("save");
actionDismissBtn.onclick = () => runUnseenDecision("dismiss");
actionBlockBtn.onclick = () => runUnseenDecision("block");

function enterChat(chatInfo, history) {
  state.activeChat = chatInfo;
  chatAvatar.textContent = initials(chatInfo.title);
  chatTitle.textContent = chatInfo.title;
  chatBadge.textContent = chatInfo.badge;
  copyRoomBtn.classList.toggle("hidden", !chatInfo.isAnon);
  unseenActionBar.classList.toggle("hidden", !chatInfo.isUnseen);
  messagesContainer.innerHTML = "";

  if (!history.length) {
    messagesContainer.innerHTML = `<div class="empty-msg">No messages yet. Say hello!</div>`;
  } else {
    history.forEach((m) => appendMessage(m));
    messagesContainer.scrollTop = messagesContainer.scrollHeight;
  }

  desktopEmptyState.classList.add("hidden");
  activeChatBox.classList.remove("hidden");
  workspaceView.classList.add("mobile-chat-open");

  connectWs(chatInfo.code, chatInfo.isAnon);
  messageInput.focus();
}

function copyActiveRoomCode() {
  if (!state.activeChat?.isAnon) return;
  navigator.clipboard?.writeText(state.activeChat.code);
  showToast(`Copied code ${state.activeChat.code}`);
}
copyRoomBtn.onclick = copyActiveRoomCode;
chatBadge.onclick = () => {
  if (state.activeChat?.isAnon) copyActiveRoomCode();
};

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
    const _rid = state.activeChat?.isAnon ? state.anonId : state.user?.id;
    try { state.ws.send(JSON.stringify({ type: "read", reader_id: _rid || "" })); } catch (_) {}
    statusDot.classList.add("online");
    presenceText.textContent = "Online";
  };

  ws.onmessage = (ev) => {
    const payload = JSON.parse(ev.data);
    if (payload.type === "message") {
      appendMessage(payload.message);
      messagesContainer.scrollTop = messagesContainer.scrollHeight;
      if (state.user) refreshAccountData();
    } else if (payload.type === "presence") {
      presenceText.textContent = `${payload.count} active`;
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
  unseenActionBar.classList.add("hidden");
  clearImage();
  workspaceView.classList.remove("mobile-chat-open");
  if (state.user) {
    activeChatBox.classList.add("hidden");
    desktopEmptyState.classList.remove("hidden");
    renderFriends();
    renderUnseen();
  } else {
    showEntry();
  }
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
  const parsedTime = msg.created_at ? new Date(msg.created_at) : new Date();
  tm.textContent = isNaN(parsedTime.getTime())
    ? String(msg.created_at || "")
    : parsedTime.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" });
  bubble.appendChild(tm);
  if (isSent) {
    const tickState = msg._tickState || (msg.seen ? "seen" : "delivered");
    tm.insertAdjacentHTML("beforeend", synloTickHtml(tickState));
  }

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
  if (!state.ws || state.ws.readyState !== WebSocket.OPEN) return showToast("Still connecting...");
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

function setButtonLoading(btn, isLoading, loadingLabel) {
  if (!btn) return;
  if (isLoading) {
    if (!btn.dataset.origHtml) btn.dataset.origHtml = btn.innerHTML;
    btn.classList.add("loading");
    btn.disabled = true;
    const label = loadingLabel || btn.textContent.trim() || "Loading";
    btn.innerHTML = `<span class="btn-spinner" aria-hidden="true"></span><span>${label}</span>`;
  } else {
    btn.classList.remove("loading");
    btn.disabled = false;
    if (btn.dataset.origHtml) {
      btn.innerHTML = btn.dataset.origHtml;
      delete btn.dataset.origHtml;
    }
  }
}

