import json
import random
import string
from pathlib import Path
from typing import Dict, List

from fastapi import FastAPI, HTTPException, WebSocket, WebSocketDisconnect
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel

import database as db

BASE_DIR = Path(__file__).resolve().parent
WEB_DIR = BASE_DIR.parent / "web"

app = FastAPI(title="Synlo", version="2.0.0")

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


class CreateRoomRequest(BaseModel):
    room_name: str = "Private Space"


class JoinRoomRequest(BaseModel):
    code: str


def generate_invite_code() -> str:
    alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    p1 = "".join(random.choices(alphabet, k=4))
    p2 = "".join(random.choices(alphabet, k=4))
    return f"{p1}-{p2}"


class ConnectionManager:
    def __init__(self):
        self.rooms: Dict[str, List[dict]] = {}

    async def connect(self, room_code: str, websocket: WebSocket, user_id: str, user_name: str):
        await websocket.accept()
        room_code = room_code.upper()
        self.rooms.setdefault(room_code, [])
        self.rooms[room_code] = [
            c for c in self.rooms[room_code] if c["user_id"] != user_id
        ]
        self.rooms[room_code].append(
            {"ws": websocket, "user_id": user_id, "user_name": user_name}
        )
        await self.broadcast_presence(room_code)

    def disconnect(self, room_code: str, websocket: WebSocket):
        room_code = room_code.upper()
        if room_code in self.rooms:
            self.rooms[room_code] = [
                c for c in self.rooms[room_code] if c["ws"] != websocket
            ]
            if not self.rooms[room_code]:
                del self.rooms[room_code]

    async def broadcast(self, room_code: str, payload: dict):
        room_code = room_code.upper()
        clients = list(self.rooms.get(room_code, []))
        dead = []
        for client in clients:
            try:
                await client["ws"].send_text(json.dumps(payload))
            except Exception:
                dead.append(client["ws"])
        for ws in dead:
            self.disconnect(room_code, ws)

    async def broadcast_presence(self, room_code: str):
        room_code = room_code.upper()
        clients = self.rooms.get(room_code, [])
        users = [{"user_id": c["user_id"], "user_name": c["user_name"]} for c in clients]
        await self.broadcast(
            room_code,
            {"type": "presence", "count": len(users), "users": users},
        )


manager = ConnectionManager()


@app.get("/health")
def health():
    return {"status": "ok", "service": "synlo", "version": "2.0.0"}


@app.post("/api/rooms")
def create_room(req: CreateRoomRequest):
    for _ in range(10):
        code = generate_invite_code()
        if not db.get_room(code):
            room = db.create_room(code, req.room_name)
            return {"room": room}
    raise HTTPException(status_code=500, detail="Could not generate unique room code")


@app.post("/api/rooms/join")
def join_room(req: JoinRoomRequest):
    clean_code = req.code.strip().upper()
    if len(clean_code) == 8 and "-" not in clean_code:
        clean_code = f"{clean_code[:4]}-{clean_code[4:]}"
    room = db.get_room(clean_code)
    if not room:
        raise HTTPException(status_code=404, detail="Room not found. Check the invite code.")
    messages = db.get_messages(clean_code)
    return {"room": room, "messages": messages}


@app.websocket("/ws/{room_code}")
async def websocket_endpoint(websocket: WebSocket, room_code: str):
    room_code = room_code.upper()
    user_id = websocket.query_params.get("user_id", "anon")
    user_name = websocket.query_params.get("user_name", "Guest")

    if not db.get_room(room_code):
        db.create_room(room_code, "Private Space")

    await manager.connect(room_code, websocket, user_id, user_name)
    try:
        while True:
            raw = await websocket.receive_text()
            data = json.loads(raw)
            msg_type = data.get("type")

            if msg_type == "message":
                content = (data.get("content") or "").strip()
                image_data = (data.get("image_data") or "").strip()
                if not content and not image_data:
                    continue
                if len(image_data) > 4_500_000:
                    continue
                saved = db.save_message(
                    room_code=room_code,
                    sender_id=user_id,
                    sender_name=user_name,
                    content=content,
                    image_data=image_data,
                )
                await manager.broadcast(
                    room_code,
                    {"type": "message", "message": saved},
                )

            elif msg_type == "typing":
                is_typing = bool(data.get("is_typing", False))
                await manager.broadcast(
                    room_code,
                    {
                        "type": "typing",
                        "user_id": user_id,
                        "user_name": user_name,
                        "is_typing": is_typing,
                    },
                )
    except WebSocketDisconnect:
        manager.disconnect(room_code, websocket)
        await manager.broadcast_presence(room_code)
    except Exception:
        manager.disconnect(room_code, websocket)
        await manager.broadcast_presence(room_code)


if WEB_DIR.exists():
    app.mount("/static", StaticFiles(directory=str(WEB_DIR)), name="static")

    @app.get("/")
    def serve_index():
        return FileResponse(str(WEB_DIR / "index.html"))
