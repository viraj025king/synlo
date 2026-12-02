import sqlite3
from pathlib import Path
from datetime import datetime, timezone

DB_PATH = Path(__file__).parent / "synlo.db"


def get_conn():
    conn = sqlite3.connect(DB_PATH, check_same_thread=False)
    conn.row_factory = sqlite3.Row
    return conn


def init_db():
    conn = get_conn()
    cur = conn.cursor()
    cur.execute("""
        CREATE TABLE IF NOT EXISTS rooms (
            code TEXT PRIMARY KEY,
            created_at TEXT NOT NULL
        )
    """)
    cur.execute("""
        CREATE TABLE IF NOT EXISTS messages (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            room_code TEXT NOT NULL,
            sender_id TEXT NOT NULL,
            alias TEXT NOT NULL,
            content TEXT,
            image_url TEXT,
            timestamp TEXT NOT NULL,
            FOREIGN KEY (room_code) REFERENCES rooms(code)
        )
    """)
    conn.commit()
    conn.close()


def create_room(code: str):
    conn = get_conn()
    now = datetime.now(timezone.utc).isoformat()
    conn.execute("INSERT OR IGNORE INTO rooms (code, created_at) VALUES (?, ?)", (code, now))
    conn.commit()
    conn.close()


def room_exists(code: str) -> bool:
    conn = get_conn()
    row = conn.execute("SELECT 1 FROM rooms WHERE code = ?", (code,)).fetchone()
    conn.close()
    return row is not None


def save_message(room_code: str, sender_id: str, alias: str, content: str | None, image_url: str | None) -> dict:
    conn = get_conn()
    now = datetime.now(timezone.utc).isoformat()
    cur = conn.cursor()
    cur.execute(
        """
        INSERT INTO messages (room_code, sender_id, alias, content, image_url, timestamp)
        VALUES (?, ?, ?, ?, ?, ?)
        """,
        (room_code, sender_id, alias, content, image_url, now),
    )
    msg_id = cur.lastrowid
    conn.commit()
    conn.close()
    return {
        "id": msg_id,
        "room_code": room_code,
        "sender_id": sender_id,
        "alias": alias,
        "content": content,
        "image_url": image_url,
        "timestamp": now,
    }


def get_room_history(room_code: str, limit: int = 100) -> list[dict]:
    conn = get_conn()
    rows = conn.execute(
        """
        SELECT id, room_code, sender_id, alias, content, image_url, timestamp
        FROM messages
        WHERE room_code = ?
        ORDER BY id DESC
        LIMIT ?
        """,
        (room_code, limit),
    ).fetchall()
    conn.close()
    return [dict(r) for r in reversed(rows)]
