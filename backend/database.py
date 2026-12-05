import hashlib
import os
import re
import secrets
import smtplib
import sqlite3
from datetime import datetime, timedelta, timezone
from email.message import EmailMessage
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

SMTP_HOST = os.getenv("SMTP_HOST", "").strip()
SMTP_PORT = int(os.getenv("SMTP_PORT", "587"))
SMTP_USER = os.getenv("SMTP_USER", "").strip()
SMTP_PASS = os.getenv("SMTP_PASS", "").strip()
SMTP_FROM = os.getenv("SMTP_FROM", SMTP_USER or "noreply@synlo.app").strip()


def _now() -> datetime:
    return datetime.now(timezone.utc)


def _now_iso() -> str:
    return _now().isoformat()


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


def _dm_code_for_pair(user_a: str, user_b: str) -> str:
    pair = sorted([user_a, user_b])
    return "DM-" + hashlib.sha256(f"{pair[0]}:{pair[1]}".encode()).hexdigest()[:8].upper()


def normalize_contact(contact: str):
    raw = (contact or "").strip()
    if "@" in raw:
        email = raw.lower()
        if not re.match(r"^[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}$", email):
            return None, None, "Enter a valid email address or mobile number."
        return "email", email, None

    digits = re.sub(r"[^\d+]", "", raw)
    if digits.startswith("+"):
        digits_only = re.sub(r"\D", "", digits)
        if len(digits_only) < 8 or len(digits_only) > 15:
            return None, None, "Enter a valid mobile number with country code."
        return "phone", f"+{digits_only}", None

    digits_only = re.sub(r"\D", "", digits)
    if len(digits_only) == 10:
        return "phone", f"+91{digits_only}", None
    if 8 <= len(digits_only) <= 15:
        return "phone", f"+{digits_only}", None

    return None, None, "Enter a valid email address or mobile number."


def _send_email_otp(to_email: str, code: str) -> bool:
    if not (SMTP_HOST and SMTP_USER and SMTP_PASS):
        return False
    msg = EmailMessage()
    msg["Subject"] = "Your Synlo verification code"
    msg["From"] = SMTP_FROM
    msg["To"] = to_email
    msg.set_content(f"Your Synlo verification code is {code}. It expires in 10 minutes.")
    with smtplib.SMTP(SMTP_HOST, SMTP_PORT, timeout=10) as smtp:
        smtp.starttls()
        smtp.login(SMTP_USER, SMTP_PASS)
        smtp.send_message(msg)
    return True


def _generate_unique_handle(conn, contact_type: str, contact_value: str) -> str:
    base = re.sub(r"[^a-z0-9]", "", contact_value.split("@")[0].lower())[:16]
    if len(base) < 3:
        base = "user"
    candidate = base
    while True:
        conn.execute("SELECT id FROM users WHERE username = ?", (candidate,))
        if not conn.cur.fetchone():
            return candidate
        candidate = f"{base[:14]}{secrets.randbelow(900) + 100}"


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
            email TEXT UNIQUE,
            phone TEXT UNIQUE,
            display_name TEXT NOT NULL,
            password_hash TEXT NOT NULL,
            is_verified INTEGER DEFAULT 1,
            created_at TEXT NOT NULL
        )
    """)
    conn.execute("""
        CREATE TABLE IF NOT EXISTS otp_challenges (
            challenge_id TEXT PRIMARY KEY,
            contact_type TEXT NOT NULL,
            contact_value TEXT NOT NULL,
            username TEXT NOT NULL,
            display_name TEXT NOT NULL,
            password_hash TEXT NOT NULL,
            otp_code TEXT NOT NULL,
            attempts INTEGER DEFAULT 0,
            expires_at TEXT NOT NULL,
            created_at TEXT NOT NULL
        )
    """)
    conn.execute("""
        CREATE TABLE IF NOT EXISTS auth_attempts (
            identifier TEXT PRIMARY KEY,
            fail_count INTEGER DEFAULT 0,
            locked_until TEXT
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
        CREATE TABLE IF NOT EXISTS unseen_requests (
            recipient_id TEXT NOT NULL,
            sender_id TEXT NOT NULL,
            dm_room_code TEXT NOT NULL,
            status TEXT NOT NULL DEFAULT 'pending',
            updated_at TEXT NOT NULL,
            PRIMARY KEY (recipient_id, sender_id)
        )
    """)
    conn.execute("""
        CREATE TABLE IF NOT EXISTS blocked_users (
            user_id TEXT NOT NULL,
            blocked_user_id TEXT NOT NULL,
            created_at TEXT NOT NULL,
            PRIMARY KEY (user_id, blocked_user_id)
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
    if USE_PG:
        conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS email TEXT UNIQUE")
        conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS phone TEXT UNIQUE")
        conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS is_verified INTEGER DEFAULT 1")
    conn.commit()
    conn.close()


def _check_login_lockout(identifier: str):
    conn = _DB()
    conn.execute("SELECT fail_count, locked_until FROM auth_attempts WHERE identifier = ?", (identifier,))
    row = conn.cur.fetchone()
    conn.close()
    if row and row["locked_until"]:
        try:
            until = datetime.fromisoformat(row["locked_until"])
            if until > _now():
                secs = max(5, int((until - _now()).total_seconds()))
                return f"Too many tries. Wait {secs} seconds and try again."
        except Exception:
            pass
    return None


def _record_login_failure(identifier: str):
    conn = _DB()
    conn.execute("SELECT fail_count FROM auth_attempts WHERE identifier = ?", (identifier,))
    row = conn.cur.fetchone()
    fails = (row["fail_count"] if row else 0) + 1
    locked_until = (_now() + timedelta(seconds=60)).isoformat() if fails >= 5 else None
    if USE_PG:
        conn.execute(
            """
            INSERT INTO auth_attempts (identifier, fail_count, locked_until)
            VALUES (?, ?, ?)
            ON CONFLICT (identifier) DO UPDATE
            SET fail_count = EXCLUDED.fail_count, locked_until = EXCLUDED.locked_until
            """,
            (identifier, fails, locked_until),
        )
    else:
        conn.execute(
            "INSERT OR REPLACE INTO auth_attempts (identifier, fail_count, locked_until) VALUES (?, ?, ?)",
            (identifier, fails, locked_until),
        )
    conn.commit()
    conn.close()


def _clear_login_failures(identifier: str):
    conn = _DB()
    conn.execute("DELETE FROM auth_attempts WHERE identifier = ?", (identifier,))
    conn.commit()
    conn.close()


def start_registration(contact: str, password: str, display_name: str = ""):
    if len(password or "") < 6:
        return None, "Password must be at least 6 characters."

    ctype, cval, c_err = normalize_contact(contact)
    if c_err or not ctype or not cval:
        return None, c_err or "Enter a valid email or mobile number."

    conn = _DB()
    if ctype == "email":
        conn.execute("SELECT id FROM users WHERE email = ?", (cval,))
    else:
        conn.execute("SELECT id FROM users WHERE phone = ?", (cval,))
    if conn.cur.fetchone():
        conn.close()
        return None, "An account with this email or mobile number already exists."

    clean_display = (display_name or "").strip()[:24]
    if not clean_display:
        clean_display = cval.split("@")[0][:24] if ctype == "email" else cval[-10:]
    generated_username = _generate_unique_handle(conn, ctype, cval)

    challenge_id = secrets.token_hex(12)
    otp_code = f"{secrets.randbelow(900000) + 100000}"
    now = _now()
    expires = (now + timedelta(minutes=10)).isoformat()
    pw_hash = _hash_password(password)

    conn.execute(
        """
        INSERT INTO otp_challenges
        (challenge_id, contact_type, contact_value, username, display_name, password_hash, otp_code, attempts, expires_at, created_at)
        VALUES (?, ?, ?, ?, ?, ?, ?, 0, ?, ?)
        """,
        (challenge_id, ctype, cval, generated_username, clean_display, pw_hash, otp_code, expires, now.isoformat()),
    )
    conn.commit()
    conn.close()

    sent_via_smtp = False
    if ctype == "email":
        try:
            sent_via_smtp = _send_email_otp(cval, otp_code)
        except Exception:
            sent_via_smtp = False

    return {
        "challenge_id": challenge_id,
        "contact_masked": cval,
        "delivery": "email" if sent_via_smtp else "code",
        "code": None if sent_via_smtp else otp_code,
    }, None


def verify_registration_otp(challenge_id: str, otp_code: str):
    cid = (challenge_id or "").strip()
    code_clean = re.sub(r"\D", "", otp_code or "")
    if not cid or len(code_clean) != 6:
        return None, "Enter the 6-digit code."

    conn = _DB()
    conn.execute("SELECT * FROM otp_challenges WHERE challenge_id = ?", (cid,))
    ch = conn.cur.fetchone()
    if not ch:
        conn.close()
        return None, "Verification request expired. Try signing up again."

    if ch["attempts"] >= 5:
        conn.execute("DELETE FROM otp_challenges WHERE challenge_id = ?", (cid,))
        conn.commit()
        conn.close()
        return None, "Too many wrong codes. Start sign up again."

    try:
        if datetime.fromisoformat(ch["expires_at"]) < _now():
            conn.execute("DELETE FROM otp_challenges WHERE challenge_id = ?", (cid,))
            conn.commit()
            conn.close()
            return None, "Code expired. Start sign up again."
    except Exception:
        pass

    if not secrets.compare_digest(code_clean, ch["otp_code"]):
        conn.execute(
            "UPDATE otp_challenges SET attempts = attempts + 1 WHERE challenge_id = ?",
            (cid,),
        )
        conn.commit()
        conn.close()
        return None, "Incorrect code. Try again."

    user_id = secrets.token_hex(12)
    now_iso = _now_iso()
    email_val = ch["contact_value"] if ch["contact_type"] == "email" else None
    phone_val = ch["contact_value"] if ch["contact_type"] == "phone" else None

    try:
        conn.execute(
            """
            INSERT INTO users (id, username, email, phone, display_name, password_hash, is_verified, created_at)
            VALUES (?, ?, ?, ?, ?, ?, 1, ?)
            """,
            (user_id, ch["username"], email_val, phone_val, ch["display_name"], ch["password_hash"], now_iso),
        )
    except Exception:
        conn.close()
        return None, "Account already exists with this email or mobile number."

    token = secrets.token_urlsafe(32)
    conn.execute(
        "INSERT INTO sessions (token, user_id, created_at) VALUES (?, ?, ?)",
        (token, user_id, now_iso),
    )
    conn.execute("DELETE FROM otp_challenges WHERE challenge_id = ?", (cid,))
    conn.commit()
    conn.close()

    return {
        "token": token,
        "user": {
            "id": user_id,
            "username": ch["username"],
            "display_name": ch["display_name"],
        },
    }, None


def login_user(identifier: str, password: str):
    raw_id = (identifier or "").strip().lower().lstrip("@")
    if not raw_id:
        return None, "Enter your username, email, or mobile number."

    lock_err = _check_login_lockout(raw_id)
    if lock_err:
        return None, lock_err

    ctype, norm_contact, _ = normalize_contact(raw_id)
    conn = _DB()
    if ctype == "email":
        conn.execute("SELECT id, username, display_name, password_hash FROM users WHERE email = ?", (norm_contact,))
    elif ctype == "phone":
        conn.execute("SELECT id, username, display_name, password_hash FROM users WHERE phone = ?", (norm_contact,))
    else:
        conn.execute("SELECT id, username, display_name, password_hash FROM users WHERE username = ?", (raw_id,))

    row = conn.cur.fetchone()
    conn.close()

    if not row or not _verify_password(password, row["password_hash"]):
        _record_login_failure(raw_id)
        return None, "Invalid sign-in details or password."

    _clear_login_failures(raw_id)
    token = secrets.token_urlsafe(32)
    conn2 = _DB()
    conn2.execute(
        "INSERT INTO sessions (token, user_id, created_at) VALUES (?, ?, ?)",
        (token, row["id"], _now_iso()),
    )
    conn2.commit()
    conn2.close()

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

    conn.execute(
        "SELECT 1 FROM blocked_users WHERE user_id = ? AND blocked_user_id = ?",
        (user_id, friend["id"]),
    )
    if conn.cur.fetchone():
        conn.close()
        return None, f"You blocked @{clean_friend}."

    dm_code = _dm_code_for_pair(user_id, friend["id"])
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
            INSERT INTO unseen_requests (recipient_id, sender_id, dm_room_code, status, updated_at)
            VALUES (?, ?, ?, 'pending', ?)
            ON CONFLICT (recipient_id, sender_id) DO NOTHING
            """,
            (friend["id"], user_id, dm_code, now),
        )
        conn.execute(
            "DELETE FROM unseen_requests WHERE recipient_id = ? AND sender_id = ?",
            (user_id, friend["id"]),
        )
    else:
        conn.execute(
            "INSERT OR IGNORE INTO friends (user_id, friend_user_id, dm_room_code, created_at) VALUES (?, ?, ?, ?)",
            (user_id, friend["id"], dm_code, now),
        )
        conn.execute(
            "INSERT OR IGNORE INTO unseen_requests (recipient_id, sender_id, dm_room_code, status, updated_at) VALUES (?, ?, ?, 'pending', ?)",
            (friend["id"], user_id, dm_code, now),
        )
        conn.execute(
            "DELETE FROM unseen_requests WHERE recipient_id = ? AND sender_id = ?",
            (user_id, friend["id"]),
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


def record_unseen_if_needed(sender_id: str, dm_room_code: str):
    if not dm_room_code.upper().startswith("DM-"):
        return
    conn = _DB()
    conn.execute("SELECT user_id, friend_user_id FROM friends WHERE dm_room_code = ?", (dm_room_code.upper(),))
    pairs = conn.cur.fetchall()
    if not pairs:
        conn.close()
        return

    recipient_ids = {p["user_id"] for p in pairs if p["user_id"] != sender_id} | {
        p["friend_user_id"] for p in pairs if p["friend_user_id"] != sender_id
    }
    now = _now_iso()
    for rec_id in recipient_ids:
        conn.execute(
            "SELECT 1 FROM blocked_users WHERE user_id = ? AND blocked_user_id = ?",
            (rec_id, sender_id),
        )
        if conn.cur.fetchone():
            continue
        conn.execute(
            "SELECT 1 FROM friends WHERE user_id = ? AND friend_user_id = ?",
            (rec_id, sender_id),
        )
        if conn.cur.fetchone():
            continue
        conn.execute(
            "SELECT status FROM unseen_requests WHERE recipient_id = ? AND sender_id = ?",
            (rec_id, sender_id),
        )
        existing = conn.cur.fetchone()
        if not existing:
            if USE_PG:
                conn.execute(
                    """
                    INSERT INTO unseen_requests (recipient_id, sender_id, dm_room_code, status, updated_at)
                    VALUES (?, ?, ?, 'pending', ?)
                    ON CONFLICT (recipient_id, sender_id) DO NOTHING
                    """,
                    (rec_id, sender_id, dm_room_code.upper(), now),
                )
            else:
                conn.execute(
                    "INSERT OR IGNORE INTO unseen_requests (recipient_id, sender_id, dm_room_code, status, updated_at) VALUES (?, ?, ?, 'pending', ?)",
                    (rec_id, sender_id, dm_room_code.upper(), now),
                )
        elif existing["status"] == "dismissed":
            conn.execute(
                "UPDATE unseen_requests SET status = 'pending', updated_at = ? WHERE recipient_id = ? AND sender_id = ?",
                (now, rec_id, sender_id),
            )
    conn.commit()
    conn.close()


def get_unseen_requests(user_id: str):
    conn = _DB()
    conn.execute(
        """
        SELECT r.sender_id, r.dm_room_code, r.updated_at, u.username, u.display_name,
               (
                   SELECT m.content FROM messages m
                   WHERE m.room_code = r.dm_room_code
                   ORDER BY m.id DESC LIMIT 1
               ) AS last_message
        FROM unseen_requests r
        JOIN users u ON u.id = r.sender_id
        WHERE r.recipient_id = ?
          AND r.status = 'pending'
          AND NOT EXISTS (
              SELECT 1 FROM friends f WHERE f.user_id = ? AND f.friend_user_id = r.sender_id
          )
          AND NOT EXISTS (
              SELECT 1 FROM blocked_users b WHERE b.user_id = ? AND b.blocked_user_id = r.sender_id
          )
        ORDER BY r.updated_at DESC
        """,
        (user_id, user_id, user_id),
    )
    rows = conn.cur.fetchall()
    conn.close()
    return [dict(r) for r in rows]


def handle_unseen_action(user_id: str, sender_id: str, action: str):
    conn = _DB()
    conn.execute("SELECT id, username, display_name FROM users WHERE id = ?", (sender_id,))
    sender = conn.cur.fetchone()
    if not sender:
        conn.close()
        return None, "Person not found."

    now = _now_iso()
    dm_code = _dm_code_for_pair(user_id, sender_id)

    if action == "save":
        if USE_PG:
            conn.execute(
                """
                INSERT INTO friends (user_id, friend_user_id, dm_room_code, created_at)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (user_id, friend_user_id) DO NOTHING
                """,
                (user_id, sender_id, dm_code, now),
            )
        else:
            conn.execute(
                "INSERT OR IGNORE INTO friends (user_id, friend_user_id, dm_room_code, created_at) VALUES (?, ?, ?, ?)",
                (user_id, sender_id, dm_code, now),
            )
        conn.execute(
            "DELETE FROM unseen_requests WHERE recipient_id = ? AND sender_id = ?",
            (user_id, sender_id),
        )
        conn.commit()
        conn.close()
        ensure_room(dm_code, sender["display_name"], is_anonymous=False, created_by=user_id)
        return {
            "friend_id": sender["id"],
            "username": sender["username"],
            "display_name": sender["display_name"],
            "dm_room_code": dm_code,
        }, None

    if action == "dismiss":
        conn.execute(
            "UPDATE unseen_requests SET status = 'dismissed', updated_at = ? WHERE recipient_id = ? AND sender_id = ?",
            (now, user_id, sender_id),
        )
        conn.commit()
        conn.close()
        return {"dismissed": True}, None

    if action == "block":
        if USE_PG:
            conn.execute(
                """
                INSERT INTO blocked_users (user_id, blocked_user_id, created_at)
                VALUES (?, ?, ?)
                ON CONFLICT (user_id, blocked_user_id) DO NOTHING
                """,
                (user_id, sender_id, now),
            )
        else:
            conn.execute(
                "INSERT OR IGNORE INTO blocked_users (user_id, blocked_user_id, created_at) VALUES (?, ?, ?)",
                (user_id, sender_id, now),
            )
        conn.execute(
            "DELETE FROM friends WHERE user_id = ? AND friend_user_id = ?",
            (user_id, sender_id),
        )
        conn.execute(
            "DELETE FROM unseen_requests WHERE recipient_id = ? AND sender_id = ?",
            (user_id, sender_id),
        )
        conn.commit()
        conn.close()
        return {"blocked": True}, None

    conn.close()
    return None, "Could not complete action."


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
