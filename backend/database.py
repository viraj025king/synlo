import sqlite3
from pathlib import Path
from datetime import datetime, timezone

BASE_DIR = Path(__file__).resolve().parent
DB_PATH = BASE_DIR / "synlo.db"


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
            name TEXT NOT NULL,
            created_at TEXT NOT NULL
        )
    """)
    cur.execute("""
        CREATE TABLE IF NOT EXISTS messages (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            room_code TEXT NOT NULL,
            sender_id TEXT NOT NULL,
            sender_name TEXT NOT NULL,
            content TEXT DEFAULT '',
            image_data TEXT DEFAULT '',
            created_at TEXT NOT NULL,
            FOREIGN KEY (room_code) REFERENCES rooms(code)
        )
    """)
    conn.commit()
    conn.close()


def create_room(code: str, name: str):
    conn = get_conn()
    cur = conn.cursor()
    now = datetime.now(timezone.utc).isoformat()
    cur.execute(
        "INSERT OR IGNORE INTO rooms (code, name, created_at) VALUES (?, ?, ?)",
        (code.upper(), name.strip() or "Private Room", now),
    )
    conn.commit()
    cur.execute("SELECT * FROM rooms WHERE code = ?", (code.upper(),))
    row = cur.fetchone()
    conn.close()
    return dict(row) if row else None


def get_room(code: str):
    conn = get_conn()
    cur = conn.cursor()
    cur.execute("SELECT * FROM rooms WHERE code = ?", (code.upper(),))
    row = cur.fetchone()
    conn.close()
    return dict(row) if row else None


def save_message(room_code: str, sender_id: str, sender_name: str, content: str = "", image_data: str = ""):
    conn = get_conn()
    cur = conn.cursor()
    now = datetime.now(timezone.utc).isoformat()
    cur.execute(
        """
        INSERT INTO messages (room_code, sender_id, sender_name, content, image_data, created_at)
        VALUES (?, ?, ?, ?, ?, ?)
        """,
        (room_code.upper(), sender_id, sender_name, content, image_data, now),
    )
    msg_id = cur.lastrowid
    conn.commit()
    cur.execute("SELECT * FROM messages WHERE id = ?", (msg_id,))
    row = cur.fetchone()
    conn.close()
    return dict(row)


def get_messages(room_code: str, limit: int = 150):
    conn = get_conn()
    cur = conn.cursor()
    cur.execute(
        """
        SELECT * FROM (
            SELECT * FROM messages WHERE room_code = ? ORDER BY id DESC LIMIT ?
        ) sub ORDER BY id ASC
        """,
        (room_code.upper(), limit),
    )
    rows = cur.fetchall()
    conn.close()
    return [dict(r) for r in rows]
