import hashlib
import os
import secrets
import sqlite3
from datetime import datetime, timezone
from pathlib import Path

try:
    import psycopg
    from psycopg.rows import dict_row
except Exception:
    psycopg = None
    dict_row = None

BASE_DIR = Path(__file__).resolve().parent
DB_PATH = BASE_DIR / "synlo.db"
DATABASE_URL = os.getenv("DATABASE_URL", "").strip()
USE_PG = bool(DATABASE_URL)


def _now_iso() -> str:
    return datetime.now(timezone.utc).isoformat()


def _hash_password(password: str, salt_hex: str | None = None) -> str:
    salt = bytes.fromhex(salt_hex) if salt_hex else os.urandom(16)
    dk = hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), salt, 120_000)
    return f"{salt.hex()}${dk.hex()}"


def _verify_password(password: str, stored_hash: str) -> bool:
    try:
        salt_hex, expected_hex = stored_hash.split("$", 1)
        computed = _hash_password(password, salt_hex).split("$", 1)[1]
        return secrets.compare_digest(computed, expected_hex)
    except Exception:
        return False


def _sql(query: str) -> str:
    return query.replace("?", "%s") if USE_PG else query


class _DB:
    def __init__(self):
        if USE_PG:
            if psycopg is None:
                raise RuntimeError("psycopg is required for DATABASE_URL")
            self.conn = psycopg.connect(DATABASE_URL, row_factory=dict_row)
            self.cur = self.conn.cursor()
        else:
            self.conn = sqlite3.connect(DB_PATH, check_same_thread=False)
            self.conn.row_factory = sqlite3.Row
            self.cur = self.conn.cursor()

    def execute(self, query: str, params: tuple = ()):
        self.cur.execute(_sql(query), params)
        return self.cur

    def commit(self):
        self.conn.commit()

    def close(self):
        try:
            self.cur.close()
        finally:
            self.conn.close()


def init_db():
    conn = _DB()
    serial_pk = "SERIAL PRIMARY KEY" if USE_PG else "INTEGER PRIMARY KEY AUTOINCREMENT"
    conn.execute("""
        CREATE TABLE IF NOT EXISTS users (
            id TEXT PRIMARY KEY,
            username TEXT UNIQUE NOT NULL,
            display_name TEXT NOT NULL,
            password_hash TEXT NOT NULL,
            created_at TEXT NOT NULL
        )
    """)
    conn.execute("""
        CREATE TABLE IF NOT EXISTS sessions (
            token TEXT PRIMARY KEY,
            user_id TEXT NOT NULL,
            created_at TEXT NOT NULL
        )
    """)
    conn.execute("""
        CREATE TABLE IF NOT EXISTS friends (
            user_id TEXT NOT NULL,
            friend_user_id TEXT NOT NULL,
            dm_room_code TEXT NOT NULL,
            created_at TEXT NOT NULL,
            PRIMARY KEY (user_id, friend_user_id)
        )
    """)
    conn.execute("""
        CREATE TABLE IF NOT EXISTS rooms (
            code TEXT PRIMARY KEY,
            name TEXT NOT NULL,
            is_anonymous INTEGER DEFAULT 0,
            created_by TEXT,
            created_at TEXT NOT NULL
        )
    """)
    conn.execute(f"""
        CREATE TABLE IF NOT EXISTS messages (
            id {serial_pk},
            room_code TEXT NOT NULL,
            sender_id TEXT NOT NULL,
            sender_name TEXT NOT NULL,
            content TEXT DEFAULT '',
            image_data TEXT DEFAULT '',
            created_at TEXT NOT NULL
        )
    """)
    conn.commit()
    conn.close()


def create_user(username: str, password: str, display_name: str = ""):
    clean_user = username.strip().lower()
    clean_display = (display_name or username).strip()[:24]
    if len(clean_user) < 3 or len(clean_user) > 24:
        return None, "Username must be 3–24 characters."
    if not clean_user.replace("_", "").isalnum():
        return None, "Use only letters, numbers, and underscores."
    if len(password) < 6:
        return None, "Password must be at least 6 characters."

    conn = _DB()
    conn.execute("SELECT id FROM users WHERE username = ?", (clean_user,))
    if conn.cur.fetchone():
        conn.close()
        return None, "Username already taken."

    user_id = secrets.token_hex(12)
    now = _now_iso()
    conn.execute(
        "INSERT INTO users (id, username, display_name, password_hash, created_at) VALUES (?, ?, ?, ?, ?)",
        (user_id, clean_user, clean_display, _hash_password(password), now),
    )
    token = secrets.token_urlsafe(32)
    conn.execute(
        "INSERT INTO sessions (token, user_id, created_at) VALUES (?, ?, ?)",
        (token, user_id, now),
    )
    conn.commit()
    conn.close()
    return {
        "token": token,
        "user": {"id": user_id, "username": clean_user, "display_name": clean_display},
    }, None


def login_user(username: str, password: str):
    clean_user = username.strip().lower()
    conn = _DB()
    conn.execute(
        "SELECT id, username, display_name, password_hash FROM users WHERE username = ?",
        (clean_user,),
    )
    row = conn.cur.fetchone()
    if not row or not _verify_password(password, row["password_hash"]):
        conn.close()
        return None, "Invalid username or password."

    token = secrets.token_urlsafe(32)
    conn.execute(
        "INSERT INTO sessions (token, user_id, created_at) VALUES (?, ?, ?)",
        (token, row["id"], _now_iso()),
    )
    conn.commit()
    conn.close()
    return {
        "token": token,
        "user": {
            "id": row["id"],
            "username": row["username"],
            "display_name": row["display_name"],
        },
    }, None


def get_user_by_token(token: str):
    if not token:
        return None
    conn = _DB()
    conn.execute(
        """
        SELECT u.id, u.username, u.display_name
        FROM sessions s
        JOIN users u ON u.id = s.user_id
        WHERE s.token = ?
        """,
        (token,),
    )
    row = conn.cur.fetchone()
    conn.close()
    return dict(row) if row else None


def delete_session(token: str):
    conn = _DB()
    conn.execute("DELETE FROM sessions WHERE token = ?", (token,))
    conn.commit()
    conn.close()


def ensure_room(code: str, name: str, is_anonymous: bool = False, created_by: str | None = None):
    conn = _DB()
    code_u = code.upper()
    conn.execute("SELECT code, name, is_anonymous, created_by, created_at FROM rooms WHERE code = ?", (code_u,))
    existing = conn.cur.fetchone()
    if existing:
        conn.close()
        return dict(existing)

    now = _now_iso()
    anon_int = 1 if is_anonymous else 0
    if USE_PG:
        conn.execute(
            """
            INSERT INTO rooms (code, name, is_anonymous, created_by, created_at)
            VALUES (?, ?, ?, ?, ?)
            ON CONFLICT (code) DO NOTHING
            """,
            (code_u, name.strip() or ("Anonymous Chat" if is_anonymous else "Private Space"), anon_int, created_by, now),
        )
    else:
        conn.execute(
            "INSERT OR IGNORE INTO rooms (code, name, is_anonymous, created_by, created_at) VALUES (?, ?, ?, ?, ?)",
            (code_u, name.strip() or ("Anonymous Chat" if is_anonymous else "Private Space"), anon_int, created_by, now),
        )
    conn.commit()
    conn.execute("SELECT code, name, is_anonymous, created_by, created_at FROM rooms WHERE code = ?", (code_u,))
    row = conn.cur.fetchone()
    conn.close()
    return dict(row)


def add_friend_chat(user_id: str, friend_username: str):
    clean_friend = friend_username.strip().lower().lstrip("@")
    if not clean_friend:
        return None, "Enter a friend's username."

    conn = _DB()
    conn.execute("SELECT id, username, display_name FROM users WHERE username = ?", (clean_friend,))
    friend = conn.cur.fetchone()
    if not friend:
        conn.close()
        return None, f"No account found for @{clean_friend}."
    if friend["id"] == user_id:
        conn.close()
        return None, "You cannot add yourself as a friend."

    pair = sorted([user_id, friend["id"]])
    dm_code = "DM-" + hashlib.sha256(f"{pair[0]}:{pair[1]}".encode()).hexdigest()[:8].upper()
    now = _now_iso()

    if USE_PG:
        conn.execute(
            """
            INSERT INTO friends (user_id, friend_user_id, dm_room_code, created_at)
            VALUES (?, ?, ?, ?)
            ON CONFLICT (user_id, friend_user_id) DO NOTHING
            """,
            (user_id, friend["id"], dm_code, now),
        )
        conn.execute(
            """
            INSERT INTO friends (user_id, friend_user_id, dm_room_code, created_at)
            VALUES (?, ?, ?, ?)
            ON CONFLICT (user_id, friend_user_id) DO NOTHING
            """,
            (friend["id"], user_id, dm_code, now),
        )
    else:
        conn.execute(
            "INSERT OR IGNORE INTO friends (user_id, friend_user_id, dm_room_code, created_at) VALUES (?, ?, ?, ?)",
            (user_id, friend["id"], dm_code, now),
        )
        conn.execute(
            "INSERT OR IGNORE INTO friends (user_id, friend_user_id, dm_room_code, created_at) VALUES (?, ?, ?, ?)",
            (friend["id"], user_id, dm_code, now),
        )
    conn.commit()
    conn.close()

    ensure_room(dm_code, friend["display_name"], is_anonymous=False, created_by=user_id)
    return {
        "friend_id": friend["id"],
        "username": friend["username"],
        "display_name": friend["display_name"],
        "dm_room_code": dm_code,
    }, None


def get_friends(user_id: str):
    conn = _DB()
    conn.execute(
        """
        SELECT f.friend_user_id AS friend_id, f.dm_room_code, u.username, u.display_name
        FROM friends f
        JOIN users u ON u.id = f.friend_user_id
        WHERE f.user_id = ?
        ORDER BY u.display_name ASC
        """,
        (user_id,),
    )
    rows = conn.cur.fetchall()
    conn.close()
    return [dict(r) for r in rows]


def save_message(room_code: str, sender_id: str, sender_name: str, content: str = "", image_data: str = ""):
    conn = _DB()
    now = _now_iso()
    code_u = room_code.upper()
    if USE_PG:
        conn.execute(
            """
            INSERT INTO messages (room_code, sender_id, sender_name, content, image_data, created_at)
            VALUES (?, ?, ?, ?, ?, ?)
            RETURNING *
            """,
            (code_u, sender_id, sender_name, content, image_data, now),
        )
        row = conn.cur.fetchone()
    else:
        conn.execute(
            """
            INSERT INTO messages (room_code, sender_id, sender_name, content, image_data, created_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """,
            (code_u, sender_id, sender_name, content, image_data, now),
        )
        msg_id = conn.cur.lastrowid
        conn.execute("SELECT * FROM messages WHERE id = ?", (msg_id,))
        row = conn.cur.fetchone()
    conn.commit()
    conn.close()
    return dict(row)


def get_messages(room_code: str, limit: int = 200):
    conn = _DB()
    conn.execute(
        """
        SELECT * FROM (
            SELECT * FROM messages WHERE room_code = ? ORDER BY id DESC LIMIT ?
        ) sub ORDER BY id ASC
        """,
        (room_code.upper(), limit),
    )
    rows = conn.cur.fetchall()
    conn.close()
    return [dict(r) for r in rows]
