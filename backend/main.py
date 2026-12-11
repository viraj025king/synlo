import asyncio
import datetime
import json
import os
import random
import secrets
import time
from pathlib import Path
from typing import Dict, List, Optional

from fastapi.responses import FileResponse, ORJSONResponse, Response
from fastapi import FastAPI, Header, HTTPException, Request, WebSocket, WebSocketDisconnect
from fastapi.middleware.cors import CORSMiddleware
from fastapi.middleware.gzip import GZipMiddleware
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel

import database as db

BASE_DIR = Path(__file__).resolve().parent
WEB_DIR = BASE_DIR.parent / "web"

app = FastAPI(title="Synlo", version="5.0.0", default_response_class=ORJSONResponse)

@app.exception_handler(Exception)
async def unhandled_json_exception_handler(request, exc):
    print("UNHANDLED API ERROR:", repr(exc))
    return ORJSONResponse(status_code=500, content={"detail": f"Server error: {str(exc)}"})


app.add_middleware(GZipMiddleware, minimum_size=500)
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)


@app.on_event("startup")
def startup():
    db.init_db()
    db.broadcast_v110_update_notice()


class RegisterStartRequest(BaseModel):
    contact: str
    password: str
    display_name: str = ""


class RegisterVerifyRequest(BaseModel):
    challenge_id: str
    otp_code: str


class LoginRequest(BaseModel):
    identifier: str
    password: str



class ProfileUpdateRequest(BaseModel):
    username: str = ""
    bio: Optional[str] = None
    avatar_data: Optional[str] = None


class FcmTokenRequest(BaseModel):
    fcm_token: str = ""


class UserKeyRequest(BaseModel):
    public_key: str = ""


_firebase_ready = False


def _ensure_firebase_ready() -> bool:
    global _firebase_ready
    if _firebase_ready:
        return True
    raw_sa = (os.environ.get("FIREBASE_SERVICE_ACCOUNT_JSON") or "").strip()
    if not raw_sa:
        return False
    try:
        import firebase_admin
        from firebase_admin import credentials

        if not firebase_admin._apps:
            if raw_sa.startswith("{"):
                cred = credentials.Certificate(json.loads(raw_sa))
            else:
                cred = credentials.Certificate(raw_sa)
            firebase_admin.initialize_app(cred)
        _firebase_ready = True
        return True
    except Exception as exc:
        print("FIREBASE INIT ERROR:", repr(exc))
        return False


def _send_fcm_sync(target_token: str, data: dict):
    if not target_token or not _ensure_firebase_ready():
        return
    try:
        from firebase_admin import messaging

        str_data = {str(k): str(v) for k, v in data.items() if v is not None}
        msg_type = str_data.get("type", "")
        android_cfg = (
            messaging.AndroidConfig(priority="high", ttl=datetime.timedelta(seconds=35))
            if msg_type in ("call", "call_cancel")
            else messaging.AndroidConfig(priority="high")
        )
        msg = messaging.Message(
            token=target_token,
            data=str_data,
            android=android_cfg,
        )
        messaging.send(msg)
    except Exception as exc:
        print("FCM SEND ERROR:", repr(exc))


async def send_fcm_high_priority(target_user_id: str, data: dict):
    tok = db.get_user_fcm_token(target_user_id)
    if tok:
        await asyncio.to_thread(_send_fcm_sync, tok, data)

class AddFriendRequest(BaseModel):
    username: str


class UnseenActionRequest(BaseModel):
    sender_id: str
    action: str


class AnonymousRoomRequest(BaseModel):
    code: str = ""


def _extract_token(authorization: Optional[str]) -> str:
    if not authorization:
        return ""
    return authorization[7:].strip() if authorization.lower().startswith("bearer ") else authorization.strip()


def _require_user(authorization: Optional[str]) -> dict:
    user = db.get_user_by_token(_extract_token(authorization))
    if not user:
        raise HTTPException(status_code=401, detail="Please log in first.")
    return user


def _gen_code() -> str:
    chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    return f"{''.join(random.choices(chars, k=4))}-{''.join(random.choices(chars, k=4))}"


class ConnectionManager:
    def __init__(self):
        self.rooms: Dict[str, List[dict]] = {}
        self.user_sockets: Dict[str, List[WebSocket]] = {}
        self.pending_calls: Dict[str, dict] = {}

    async def connect_user(self, user_id: str, ws: WebSocket):
        await ws.accept()
        self.user_sockets.setdefault(user_id, [])
        self.user_sockets[user_id].append(ws)
        pending = self.pending_calls.pop(user_id, None)
        if pending and pending.get("expires_at", 0.0) > time.time():
            try:
                await ws.send_text(json.dumps(pending["payload"]))
            except Exception:
                pass

    def disconnect_user(self, user_id: str, ws: WebSocket):
        if user_id in self.user_sockets:
            self.user_sockets[user_id] = [w for w in self.user_sockets[user_id] if w != ws]
            if not self.user_sockets[user_id]:
                del self.user_sockets[user_id]

    async def send_to_user(self, user_id: str, payload: dict):
        dead = []
        for ws in list(self.user_sockets.get(user_id, [])):
            try:
                await ws.send_text(json.dumps(payload))
            except Exception:
                dead.append(ws)
        for ws in dead:
            self.disconnect_user(user_id, ws)

    def is_user_in_room(self, room_code: str, user_id: str) -> bool:
        code = room_code.upper()
        return any(c["client_id"] == user_id for c in self.rooms.get(code, []))

    async def connect(self, room_code: str, ws: WebSocket, client_id: str, sender_name: str):
        await ws.accept()
        code = room_code.upper()
        self.rooms.setdefault(code, [])
        self.rooms[code] = [c for c in self.rooms[code] if c["client_id"] != client_id]
        self.rooms[code].append({"ws": ws, "client_id": client_id, "sender_name": sender_name})
        await self.broadcast_presence(code)

    def disconnect(self, room_code: str, ws: WebSocket):
        code = room_code.upper()
        if code in self.rooms:
            self.rooms[code] = [c for c in self.rooms[code] if c["ws"] != ws]
            if not self.rooms[code]:
                del self.rooms[code]

    async def broadcast(self, room_code: str, payload: dict):
        code = room_code.upper()
        dead = []
        for client in list(self.rooms.get(code, [])):
            try:
                await client["ws"].send_text(json.dumps(payload))
            except Exception:
                dead.append(client["ws"])
        for ws in dead:
            self.disconnect(code, ws)

    async def broadcast_presence(self, room_code: str):
        code = room_code.upper()
        users = [{"client_id": c["client_id"], "sender_name": c["sender_name"]} for c in self.rooms.get(code, [])]
        await self.broadcast(code, {"type": "presence", "count": len(users), "users": users})


manager = ConnectionManager()


@app.get("/health")
def health():
    return {"status": "ok", "service": "synlo", "storage": "postgres" if db.USE_PG else "sqlite"}


@app.get("/ice-servers")
@app.get("/api/ice-servers")
def get_ice_servers():
    servers = [
        {"urls": "stun:stun.l.google.com:19302"},
        {"urls": "stun:stun1.l.google.com:19302"},
    ]
    turn_url = (os.environ.get("TURN_URL") or "").strip()
    turn_user = (os.environ.get("TURN_USERNAME") or "").strip()
    turn_cred = (os.environ.get("TURN_CREDENTIAL") or "").strip()
    if turn_url:
        if not turn_url.startswith(("turn:", "turns:", "stun:", "stuns:")):
            turn_url = f"turn:{turn_url}"
        entry = {"urls": turn_url}
        if turn_user:
            entry["username"] = turn_user
        if turn_cred:
            entry["credential"] = turn_cred
        servers.append(entry)
    return {"iceServers": servers}


@app.post("/api/auth/register/start")
def register_start(req: RegisterStartRequest):
    res, err = db.start_registration(req.contact, req.password, req.display_name)
    if err:
        raise HTTPException(status_code=400, detail=err)
    return res


@app.post("/api/auth/register/verify")
def register_verify(req: RegisterVerifyRequest):
    res, err = db.verify_registration_otp(req.challenge_id, req.otp_code)
    if err:
        raise HTTPException(status_code=400, detail=err)
    uid = res["user"]["id"]
    return {
        "token": res["token"],
        "user": res["user"],
        "friends": db.get_friends(uid),
        "unseen": db.get_unseen_requests(uid),
    }


@app.post("/api/auth/login")
def login(req: LoginRequest):
    res, err = db.login_user(req.identifier, req.password)
    if err:
        raise HTTPException(status_code=401, detail=err)
    uid = res["user"]["id"]
    return {
        "token": res["token"],
        "user": res["user"],
        "friends": db.get_friends(uid),
        "unseen": db.get_unseen_requests(uid),
    }


@app.get("/api/auth/me")
def me(
    authorization: Optional[str] = Header(default=None),
    x_app_version: Optional[str] = Header(default=None),
):
    user = _require_user(authorization)
    if not x_app_version:
        db.broadcast_v110_update_notice(user["id"])
    return {
        "user": user,
        "friends": db.get_friends(user["id"]),
        "unseen": db.get_unseen_requests(user["id"]),
    }



@app.delete("/api/auth/account")
def delete_account(authorization: Optional[str] = Header(default=None)):
    user = _require_user(authorization)
    tok = _extract_token(authorization)
    ok = db.delete_user_account(user["id"], tok)
    if not ok:
        raise HTTPException(status_code=404, detail="Account not found.")
    return {"ok": True, "message": "Account permanently deleted."}

@app.post("/api/auth/logout")
def logout(authorization: Optional[str] = Header(default=None)):
    token = _extract_token(authorization)
    if token:
        db.delete_session(token)
    return {"ok": True}



@app.post("/api/profile/update")
def update_profile(req: ProfileUpdateRequest, authorization: Optional[str] = Header(default=None)):
    user = _require_user(authorization)
    updated, err = db.update_user_profile(user["id"], req.username, req.bio, req.avatar_data)
    if err:
        raise HTTPException(status_code=400, detail=err)
    return {"user": updated}


@app.post("/api/users/fcm-token")
@app.post("/users/fcm-token")
def register_fcm_token(req: FcmTokenRequest, authorization: Optional[str] = Header(default=None)):
    user = _require_user(authorization)
    db.save_user_fcm_token(user["id"], req.fcm_token)
    return {"ok": True}


@app.post("/users/keys")
@app.post("/api/users/keys")
def upload_user_key(req: UserKeyRequest, authorization: Optional[str] = Header(default=None)):
    user = _require_user(authorization)
    pk = (req.public_key or "").strip()
    if not pk:
        raise HTTPException(status_code=400, detail="Missing public key")
    db.save_user_public_key(user["id"], pk)
    return {"ok": True}


@app.get("/users/{target_user_id}/keys")
@app.get("/api/users/{target_user_id}/keys")
def fetch_user_key(target_user_id: str, authorization: Optional[str] = Header(default=None)):
    _require_user(authorization)
    pk = db.get_user_public_key(target_user_id)
    return {"user_id": target_user_id, "public_key": pk}

@app.post("/api/friends")
def add_friend(req: AddFriendRequest, authorization: Optional[str] = Header(default=None)):
    user = _require_user(authorization)
    friend, err = db.add_friend_chat(user["id"], req.username)
    if err:
        raise HTTPException(status_code=400, detail=err)
    return {
        "friend": friend,
        "friends": db.get_friends(user["id"]),
        "unseen": db.get_unseen_requests(user["id"]),
    }


@app.post("/api/unseen/action")
def unseen_action(req: UnseenActionRequest, authorization: Optional[str] = Header(default=None)):
    user = _require_user(authorization)
    data, err = db.handle_unseen_action(user["id"], req.sender_id, req.action.strip().lower())
    if err:
        raise HTTPException(status_code=400, detail=err)
    return {
        "result": data,
        "friends": db.get_friends(user["id"]),
        "unseen": db.get_unseen_requests(user["id"]),
    }


class DeleteMessageRequest(BaseModel):
    mode: str = "me"
    actor_id: str = ""


@app.get("/api/chats/{room_code}/messages")
def chat_history(room_code: str, authorization: str = Header(default=""), viewer_id: str = "", limit: int = 200):
    code = room_code.strip().upper()
    resolved_viewer = (viewer_id or "").strip()
    if authorization.startswith("Bearer "):
        tok = authorization.removeprefix("Bearer ").strip()
        u = db.get_user_by_token(tok)
        if u:
            resolved_viewer = u["id"]
    if code.startswith("DM-") and not db.can_access_room(resolved_viewer, code):
        raise HTTPException(status_code=403, detail="Access denied")
    safe_limit = max(1, min(int(limit or 200), 300))
    return {"messages": db.get_messages(code, limit=safe_limit, viewer_id=resolved_viewer)}


@app.post("/api/messages/{message_id}/delete")
async def delete_message_endpoint(
    message_id: str,
    req: DeleteMessageRequest,
    authorization: str = Header(default=""),
):
    actor = (req.actor_id or "").strip()
    if authorization.startswith("Bearer "):
        tok = authorization.removeprefix("Bearer ").strip()
        u = db.get_user_by_token(tok)
        if u:
            actor = u["id"]
    if not actor:
        raise HTTPException(status_code=401, detail="Unauthorized")

    mode = "all" if (req.mode or "").strip().lower() == "all" else "me"
    res, err = db.delete_message_for_user(message_id, actor, mode=mode)
    if err:
        raise HTTPException(status_code=400, detail=err)

    if mode == "all" and res:
        await manager.broadcast(
            res["room_code"],
            {
                "type": "message_deleted",
                "message_id": str(res["id"]),
                "room_code": res["room_code"],
            },
        )
    return {"ok": True, "result": res}


@app.post("/api/media/upload")
async def upload_media_blob(
    request: Request,
    authorization: str = Header(default=""),
    content_type: str = Header(default="video/mp4"),
):
    if not authorization.startswith("Bearer "):
        raise HTTPException(status_code=401, detail="Unauthorized")
    tok = authorization.removeprefix("Bearer ").strip()
    user = db.get_user_by_token(tok)
    if not user:
        raise HTTPException(status_code=401, detail="Unauthorized")
    raw = await request.body()
    if not raw or len(raw) > 6_000_000:
        raise HTTPException(status_code=413, detail="Video exceeds 6 MB compressed limit or is empty.")
    safe_mime = (content_type or "video/mp4").split(";")[0].strip().lower()
    if safe_mime not in ("video/mp4", "video/webm", "application/octet-stream"):
        safe_mime = "video/mp4"
    if safe_mime == "application/octet-stream":
        safe_mime = "video/mp4"
    media_id = f"vid_{secrets.token_hex(12)}"
    db.save_media_blob(media_id, safe_mime, raw)
    return {"media_id": media_id, "media_url": f"/api/media/{media_id}", "size": len(raw)}


@app.get("/api/media/{media_id}")
def fetch_media_blob(media_id: str):
    blob = db.get_media_blob(media_id)
    if not blob:
        raise HTTPException(status_code=404, detail="Media not found")
    raw_bytes = bytes(blob["data"])
    return Response(
        content=raw_bytes,
        media_type=blob.get("mime_type") or "video/mp4",
        headers={"Cache-Control": "public, max-age=31536000, immutable"},
    )


@app.post("/api/anon-room")
def open_anon_room(req: AnonymousRoomRequest):
    raw = req.code.strip().upper()
    code = raw if raw else _gen_code()
    if len(code) == 8 and "-" not in code:
        code = f"{code[:4]}-{code[4:]}"
    room = db.ensure_room(code, f"Anon {code}", is_anonymous=True)
    return {"room": room, "messages": db.get_messages(code)}



@app.websocket("/ws/user/{user_id}")
async def ws_user_channel(websocket: WebSocket, user_id: str):
    token = websocket.query_params.get("token", "")
    user = db.get_user_by_token(token)
    if not user or user["id"] != user_id:
        await websocket.close(code=4001)
        return
    await manager.connect_user(user_id, websocket)
    try:
        while True:
            raw = await websocket.receive_text()
            if raw == "ping":
                await websocket.send_text("pong")
                continue
            data = json.loads(raw)
            msg_type = data.get("type", "")
            # Relay WebRTC call signaling directly to target peer
            if msg_type.startswith("call_") or msg_type.startswith("webrtc_"):
                target_user_id = str(data.get("target_user_id") or "").strip()
                if target_user_id:
                    data["from_user_id"] = user["id"]
                    data["from_username"] = user["username"]
                    await manager.send_to_user(target_user_id, data)
                    if msg_type == "call_invite":
                        manager.pending_calls[target_user_id] = {
                            "payload": dict(data),
                            "expires_at": time.time() + 45.0,
                        }
                        asyncio.create_task(
                            send_fcm_high_priority(
                                target_user_id,
                                {
                                    "type": "call",
                                    "callId": str(data.get("call_id") or f"call_{user['id']}"),
                                    "senderId": user["id"],
                                    "senderName": user["username"],
                                    "isVideo": "true" if data.get("is_video") else "false",
                                    "timestamp": str(data.get("timestamp") or ""),
                                },
                            )
                        )
                    elif msg_type == "call_accept":
                        manager.pending_calls.pop(user["id"], None)
                    elif msg_type in ("call_hangup", "call_reject"):
                        pending = manager.pending_calls.get(target_user_id)
                        if pending and pending.get("payload", {}).get("from_user_id") == user["id"]:
                            manager.pending_calls.pop(target_user_id, None)
                        asyncio.create_task(
                            send_fcm_high_priority(
                                target_user_id,
                                {
                                    "type": "call_cancel",
                                    "senderId": user["id"],
                                },
                            )
                        )
    except WebSocketDisconnect:
        manager.disconnect_user(user_id, websocket)
    except Exception:
        manager.disconnect_user(user_id, websocket)


@app.websocket("/ws/{room_code}")
async def ws_chat(websocket: WebSocket, room_code: str):
    code = room_code.strip().upper()
    token = websocket.query_params.get("token", "")
    user = db.get_user_by_token(token)

    if code.startswith("DM-") and (not user or not db.can_access_room(user["id"], code)):
        await websocket.close(code=4003)
        return

    if user:
        client_id = user["id"]
        sender_name = user["username"]
    else:
        client_id = websocket.query_params.get("anon_id") or ("anon_" + secrets.token_hex(6))
        sender_name = (websocket.query_params.get("anon_name") or "Guest").strip()[:24] or "Guest"
        db.ensure_room(code, f"Anon {code}", is_anonymous=True)

    await manager.connect(code, websocket, client_id, sender_name)
    if user:
        db.mark_room_messages_seen(code, client_id)
        await manager.broadcast(code, {"type": "read", "reader_id": client_id})
    try:
        while True:
            raw = await websocket.receive_text()
            data = json.loads(raw)
            msg_type = data.get("type")

            if msg_type in ("read", "seen"):
                reader_id = str(data.get("reader_id") or data.get("user_id") or client_id or "").strip()
                if reader_id:
                    db.mark_room_messages_seen(code, reader_id)
                await manager.broadcast(code, {"type": "read", "reader_id": reader_id})
                continue
            if msg_type == "reaction":
                message_id = str(data.get("message_id") or "").strip()
                emoji = str(data.get("emoji") or "").strip()
                res = db.toggle_message_reaction(message_id, code, client_id, emoji)
                if res:
                    await manager.broadcast(
                        code,
                        {
                            "type": "reaction",
                            "message_id": res["message_id"],
                            "reactions_json": res["reactions_json"],
                            "user_id": client_id,
                        },
                    )
                continue
            if msg_type == "message":
                content = (data.get("content") or "").strip()
                image_data = (data.get("image_data") or "").strip()
                audio_data = (data.get("audio_data") or "").strip()
                audio_duration_ms = int(data.get("audio_duration_ms") or 0)
                audio_waveform = str(data.get("audio_waveform") or "")[:300]
                video_url = str(data.get("video_url") or "")[:240]
                video_thumb = (data.get("video_thumb") or "").strip()
                video_duration_ms = int(data.get("video_duration_ms") or 0)
                reply_to_id = str(data.get("reply_to_id") or "")[:64]
                reply_to_sender = str(data.get("reply_to_sender") or "")[:64]
                reply_to_preview = str(data.get("reply_to_preview") or "")[:160]
                msg_kind = str(data.get("msg_kind") or "").strip()
                if not content and not image_data and not audio_data and not video_url:
                    continue
                if len(image_data) > 4_500_000 or len(audio_data) > 3_500_000 or len(video_thumb) > 300_000 or len(content) > 5_000_000:
                    continue

                if user and code.startswith("DM-"):
                    db.record_unseen_if_needed(client_id, code)

                client_nonce = str(data.get("client_nonce") or "").strip()
                saved = db.save_message(
                    code,
                    client_id,
                    sender_name,
                    content,
                    image_data,
                    reply_to_id=reply_to_id,
                    reply_to_sender=reply_to_sender,
                    reply_to_preview=reply_to_preview,
                    audio_data=audio_data,
                    audio_duration_ms=audio_duration_ms,
                    audio_waveform=audio_waveform,
                    video_url=video_url,
                    video_thumb=video_thumb,
                    video_duration_ms=video_duration_ms,
                )
                if client_nonce:
                    saved["client_nonce"] = client_nonce
                active_other_readers = [
                    c["client_id"]
                    for c in manager.rooms.get(code, [])
                    if c["client_id"] != client_id and not str(c["client_id"]).startswith("anon_")
                ]
                if active_other_readers:
                    for reader_uid in active_other_readers:
                        db.mark_room_messages_seen(code, reader_uid)
                    saved["seen"] = True
                    saved["status"] = "seen"
                await manager.broadcast(code, {"type": "message", "message": saved})
                if user and code.startswith("DM-"):
                    if msg_kind == "voice" or audio_data:
                        preview_text = "Voice message"
                    elif msg_kind == "video" or video_url:
                        preview_text = "Sent a video"
                    elif content.startswith("synlo_e2ee:v1:"):
                        preview_text = "New message"
                    else:
                        preview_text = content if content else "Sent a photo"
                    for rec_id in db.get_dm_recipient_ids(client_id, code):
                        if not manager.is_user_in_room(code, rec_id):
                            await manager.send_to_user(
                                rec_id,
                                {
                                    "type": "new_dm_notification",
                                    "room_code": code,
                                    "message_id": str(saved.get("id", "")),
                                    "created_at": str(saved.get("created_at", "")),
                                    "sender_id": client_id,
                                    "sender_name": sender_name,
                                    "preview": preview_text[:140],
                                },
                            )
                            asyncio.create_task(
                                send_fcm_high_priority(
                                    rec_id,
                                    {
                                        "type": "message",
                                        "room_code": code,
                                        "message_id": str(saved.get("id", "")),
                                        "senderId": client_id,
                                        "senderName": sender_name,
                                        "preview": preview_text[:140],
                                        "timestamp": str(saved.get("created_at", "")),
                                    },
                                )
                            )

            elif msg_type == "typing":
                await manager.broadcast(
                    code,
                    {
                        "type": "typing",
                        "client_id": client_id,
                        "sender_name": sender_name,
                        "is_typing": bool(data.get("is_typing", False)),
                    },
                )
    except WebSocketDisconnect:
        manager.disconnect(code, websocket)
        await manager.broadcast_presence(code)
    except Exception:
        manager.disconnect(code, websocket)
        await manager.broadcast_presence(code)


if WEB_DIR.exists():
    app.mount("/static", StaticFiles(directory=str(WEB_DIR)), name="static")

    @app.get("/")
    def index():
        return FileResponse(str(WEB_DIR / "index.html"))
