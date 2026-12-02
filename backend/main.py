import os
import random
import string
import uuid
from pathlib import Path
from typing import Dict, List

from fastapi import FastAPI, File, HTTPException, UploadFile, WebSocket, WebSocketDisconnect
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse
from fastapi.staticfiles import StaticFiles

from database import create_room, get_room_history, init_db, room_exists, save_message

BASE_DIR = Path(__file__).resolve().parent.parent
UPLOAD_DIR = Path(__file__).resolve().parent / "uploads"
WEB_DIR = BASE_DIR / "web"
UPLOAD_DIR.mkdir(parents=True, exist_ok=True)

app = FastAPI(title="Synlo API", version="1.1.0")

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

init_db()


def generate_invite_code() -> str:
    chars = string.ascii_uppercase + string.digits
    while True:
        part1 = "".join(random.choices(chars, k=4))
        part2 = "".join(random.choices(chars, k=4))
        code = f"{part1}-{part2}"
        if not room_exists(code):
            return code


class ConnectionManager:
    def __init__(self):
        self.rooms: Dict[str, List[dict]] = {}

    async def connect(self, room_code: str, websocket: WebSocket, sender_id: str, alias: str):
        await websocket.accept()
        self.rooms.setdefault(room_code, []).append({
            "ws": websocket,
            "sender_id": sender_id,
            "alias": alias,
        })
        await self.broadcast_presence(room_code)

    def disconnect(self, room_code: str, websocket: WebSocket):
        if room_code in self.rooms:
            self.rooms[room_code] = [c for c in self.rooms[room_code] if c["ws"] != websocket]
            if not self.rooms[room_code]:
                del self.rooms[room_code]

    async def broadcast(self, room_code: str, payload: dict):
        if room_code not in self.rooms:
            return
        dead = []
        for client in self.rooms[room_code]:
            try:
                await client["ws"].send_json(payload)
            except Exception:
                dead.append(client["ws"])
        for ws in dead:
            self.disconnect(room_code, ws)

    async def broadcast_presence(self, room_code: str):
        if room_code not in self.rooms:
            return
        users = [
            {"sender_id": c["sender_id"], "alias": c["alias"]}
            for c in self.rooms[room_code]
        ]
        await self.broadcast(room_code, {"type": "presence", "online": users})


manager = ConnectionManager()


@app.get("/health")
def health_check():
    return {"status": "ok", "service": "synlo"}


@app.post("/api/rooms")
def api_create_room():
    code = generate_invite_code()
    create_room(code)
    return {"code": code}


@app.get("/api/rooms/{code}")
def api_check_room(code: str):
    normalized = code.strip().upper()
    if not room_exists(normalized):
        raise HTTPException(status_code=404, detail="Room not found")
    return {"code": normalized, "exists": True}


@app.get("/api/rooms/{code}/history")
def api_get_history(code: str):
    normalized = code.strip().upper()
    if not room_exists(normalized):
        raise HTTPException(status_code=404, detail="Room not found")
    return {"code": normalized, "messages": get_room_history(normalized)}


@app.post("/api/upload")
async def api_upload_image(file: UploadFile = File(...)):
    if not file.content_type or not file.content_type.startswith("image/"):
        raise HTTPException(status_code=400, detail="Only image files are allowed")
    ext = Path(file.filename or "image.png").suffix or ".png"
    filename = f"{uuid.uuid4().hex}{ext}"
    dest = UPLOAD_DIR / filename
    content = await file.read()
    if len(content) > 8 * 1024 * 1024:
        raise HTTPException(status_code=400, detail="Image too large (max 8MB)")
    dest.write_bytes(content)
    return {"image_url": f"/uploads/{filename}"}


@app.websocket("/ws/{code}")
async def websocket_endpoint(websocket: WebSocket, code: str, alias: str = "Guest", sender_id: str = ""):
    normalized = code.strip().upper()
    if not room_exists(normalized):
        await websocket.close(code=4004)
        return

    clean_alias = (alias.strip() or "Guest")[:24]
    clean_sender = sender_id.strip() or uuid.uuid4().hex[:12]

    await manager.connect(normalized, websocket, clean_sender, clean_alias)
    try:
        while True:
            data = await websocket.receive_json()
            msg_type = data.get("type")

            if msg_type == "message":
                text = (data.get("content") or "").strip()
                image_url = data.get("image_url")
                if not text and not image_url:
                    continue
                saved = save_message(normalized, clean_sender, clean_alias, text or None, image_url)
                await manager.broadcast(normalized, {"type": "message", "message": saved})

            elif msg_type == "typing":
                await manager.broadcast(normalized, {
                    "type": "typing",
                    "sender_id": clean_sender,
                    "alias": clean_alias,
                    "is_typing": bool(data.get("is_typing")),
                })

            elif msg_type == "read":
                await manager.broadcast(normalized, {
                    "type": "read",
                    "sender_id": clean_sender,
                    "alias": clean_alias,
                    "last_read_id": data.get("last_read_id"),
                })

    except WebSocketDisconnect:
        manager.disconnect(normalized, websocket)
        await manager.broadcast_presence(normalized)


app.mount("/uploads", StaticFiles(directory=str(UPLOAD_DIR)), name="uploads")
app.mount("/static", StaticFiles(directory=str(WEB_DIR)), name="static")


@app.get("/")
def serve_web():
    return FileResponse(WEB_DIR / "index.html")
