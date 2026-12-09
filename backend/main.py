import json
import random
import secrets
from pathlib import Path
from typing import Dict, List, Optional

from fastapi.responses import JSONResponse
from fastapi import FastAPI, Header, HTTPException, WebSocket, WebSocketDisconnect
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel

import database as db

BASE_DIR = Path(__file__).resolve().parent
WEB_DIR = BASE_DIR.parent / "web"

app = FastAPI(title="Synlo", version="4.6.0")

@app.exception_handler(Exception)
async def unhandled_json_exception_handler(request, exc):
    print("UNHANDLED API ERROR:", repr(exc))
    return JSONResponse(status_code=500, content={"detail": f"Server error: {str(exc)}"})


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
    updated, err = db.update_user_profile(user["id"], req.username, req.bio)
    if err:
        raise HTTPException(status_code=400, detail=err)
    return {"user": updated}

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
def chat_history(room_code: str, authorization: str = Header(default=""), viewer_id: str = ""):
    code = room_code.strip().upper()
    resolved_viewer = (viewer_id or "").strip()
    if authorization.startswith("Bearer "):
        tok = authorization.removeprefix("Bearer ").strip()
        u = db.get_user_by_token(tok)
        if u:
            resolved_viewer = u["id"]
    return {"messages": db.get_messages(code, viewer_id=resolved_viewer)}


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


@app.post("/api/anon-room")
def open_anon_room(req: AnonymousRoomRequest):
    raw = req.code.strip().upper()
    code = raw if raw else _gen_code()
    if len(code) == 8 and "-" not in code:
        code = f"{code[:4]}-{code[4:]}"
    room = db.ensure_room(code, f"Anon {code}", is_anonymous=True)
    return {"room": room, "messages": db.get_messages(code)}


@app.websocket("/ws/{room_code}")
async def ws_chat(websocket: WebSocket, room_code: str):
    code = room_code.strip().upper()
    token = websocket.query_params.get("token", "")
    user = db.get_user_by_token(token)

    if user:
        client_id = user["id"]
        sender_name = user["username"]
    else:
        client_id = websocket.query_params.get("anon_id") or ("anon_" + secrets.token_hex(6))
        sender_name = (websocket.query_params.get("anon_name") or "Guest").strip()[:24] or "Guest"
        db.ensure_room(code, f"Anon {code}", is_anonymous=True)

    await manager.connect(code, websocket, client_id, sender_name)
    try:
        while True:
            raw = await websocket.receive_text()
            data = json.loads(raw)
            msg_type = data.get("type")

            if msg_type in ("read", "seen"):
                reader_id = str(data.get("reader_id") or data.get("user_id") or "").strip()
                await manager.broadcast(room_code, {"type": "read", "reader_id": reader_id})
                continue
            if msg_type == "message":
                content = (data.get("content") or "").strip()
                image_data = (data.get("image_data") or "").strip()
                if not content and not image_data:
                    continue
                if len(image_data) > 4_500_000:
                    continue

                if user and code.startswith("DM-"):
                    db.record_unseen_if_needed(client_id, code)

                saved = db.save_message(code, client_id, sender_name, content, image_data)
                await manager.broadcast(code, {"type": "message", "message": saved})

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
