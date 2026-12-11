import hashlib
import json
import os
import re
import secrets
import smtplib
import sqlite3
import urllib.error
import urllib.request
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
RESEND_API_KEY = os.getenv("RESEND_API_KEY", "").strip()

SMS_WEBHOOK_URL = os.getenv("SMS_WEBHOOK_URL", "").strip()
SMS_WEBHOOK_TOKEN = os.getenv("SMS_WEBHOOK_TOKEN", "").strip()

# Disabled by default so OTP codes remain private and are never returned to clients.
ALLOW_DEV_OTP_FALLBACK = os.getenv("ALLOW_DEV_OTP_FALLBACK", "false").strip().lower() == "true"

OTP_PURPOSE_ACCOUNT_AUTH = "account_auth"
OTP_TTL_MINUTES = 10
OTP_MAX_ATTEMPTS = 5


def _now() -> datetime:
    return datetime.now(timezone.utc)


def _now_iso() -> str:
    return _now().isoformat()


def _hash_secret(secret_value: str, salt_hex: str | None = None) -> str:
    salt = bytes.fromhex(salt_hex) if salt_hex else os.urandom(16)
    dk = hashlib.pbkdf2_hmac("sha256", secret_value.encode("utf-8"), salt, 120_000)
    return f"{salt.hex()}${dk.hex()}"


def _verify_secret(secret_value: str, stored_hash: str) -> bool:
    try:
        salt_hex, expected_hex = stored_hash.split("$", 1)
        computed = _hash_secret(secret_value, salt_hex).split("$", 1)[1]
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


def _deliver_email_otp(to_email: str, code: str) -> tuple[bool, str | None]:
    subject = "Synlo account verification code"
    body = f"Your Synlo account verification code is {code}.\nIt expires in {OTP_TTL_MINUTES} minutes and can only be used to verify your Synlo account."
    ejs_service = os.getenv("EMAILJS_SERVICE_ID", "").strip()
    ejs_template = os.getenv("EMAILJS_TEMPLATE_ID", "").strip()
    ejs_pub = os.getenv("EMAILJS_PUBLIC_KEY", "").strip()
    ejs_priv = os.getenv("EMAILJS_PRIVATE_KEY", "").strip()
    if ejs_service and ejs_template and ejs_pub:
        try:
            e_body = {"service_id": ejs_service, "template_id": ejs_template, "user_id": ejs_pub, "template_params": {"email": to_email, "subject": subject, "message": body, "passcode": body, "time": "15 minutes"}}
            if ejs_priv:
                e_body["accessToken"] = ejs_priv
            e_req = urllib.request.Request("https://api.emailjs.com/api/v1.0/email/send", data=json.dumps(e_body).encode("utf-8"), headers={"Content-Type": "application/json", "User-Agent": "SynloApp/1.0"}, method="POST")
            with urllib.request.urlopen(e_req, timeout=10) as resp:
                if 200 <= resp.status < 300:
                    return True, None
                detail = resp.read().decode("utf-8", errors="replace")
                print(f"[OTP EMAIL ERROR] EmailJS non-2xx {resp.status}: {detail}", flush=True)
        except urllib.error.HTTPError as exc:
            detail = exc.read().decode("utf-8", errors="replace") if exc.fp else ""
            print(f"[OTP EMAIL ERROR] EmailJS HTTPError {exc.code}: {detail}", flush=True)
        except Exception as exc:
            print(f"[OTP EMAIL ERROR] EmailJS failed: {type(exc).__name__}: {exc}", flush=True)
    if RESEND_API_KEY:
        try:
            payload = json.dumps({
                "from": SMTP_FROM,
                "to": [to_email],
                "subject": subject,
                "text": body,
            }).encode("utf-8")
            req = urllib.request.Request(
                "https://api.resend.com/emails",
                data=payload,
                headers={
                    "Content-Type": "application/json",
                    "Authorization": f"Bearer {RESEND_API_KEY}",
                    "User-Agent": "SynloApp/1.0",
                },
                method="POST",
            )
            with urllib.request.urlopen(req, timeout=10) as resp:
                if 200 <= resp.status < 300:
                    return True, None
            print(f"[OTP EMAIL ERROR] Resend non-2xx status: {resp.status}", flush=True)
        except urllib.error.HTTPError as exc:
            detail = exc.read().decode("utf-8", errors="replace") if exc.fp else ""
            print(f"[OTP EMAIL ERROR] Resend HTTPError {exc.code}: {detail}", flush=True)
        except Exception as exc:
            print(f"[OTP EMAIL ERROR] Resend failed: {type(exc).__name__}: {exc}", flush=True)

    if not (SMTP_HOST and SMTP_USER and SMTP_PASS):
        return False, "Email OTP provider is not configured on the server."
    try:
        msg = EmailMessage()
        msg["Subject"] = subject
        msg["From"] = SMTP_FROM
        msg["To"] = to_email
        msg.set_content(body)
        with smtplib.SMTP(SMTP_HOST, SMTP_PORT, timeout=10) as smtp:
            smtp.starttls()
            smtp.login(SMTP_USER, SMTP_PASS)
            smtp.send_message(msg)
        return True, None
    except Exception as exc:
        print(f"[OTP EMAIL ERROR] SMTP failed: {type(exc).__name__}: {exc}", flush=True)
        return False, "Could not send email verification code. Check SMTP settings."


def _deliver_sms_otp(to_phone: str, code: str) -> tuple[bool, str | None]:
    if not SMS_WEBHOOK_URL:
        return False, "Phone OTP provider is not configured on the server."
    try:
        payload = json.dumps({
            "to": to_phone,
            "code": code,
            "purpose": OTP_PURPOSE_ACCOUNT_AUTH,
            "message": f"Your Synlo account verification code is {code}. Valid for {OTP_TTL_MINUTES} minutes."
        }).encode("utf-8")
        headers = {"Content-Type": "application/json"}
        if SMS_WEBHOOK_TOKEN:
            headers["Authorization"] = f"Bearer {SMS_WEBHOOK_TOKEN}"
        req = urllib.request.Request(SMS_WEBHOOK_URL, data=payload, headers=headers, method="POST")
        with urllib.request.urlopen(req, timeout=10) as resp:
            if 200 <= resp.status < 300:
                return True, None
            return False, "Phone OTP provider rejected the request."
    except Exception:
        return False, "Could not send phone verification code. Check SMS webhook settings."


def _generate_unique_handle(conn, contact_value: str) -> str:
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
            purpose TEXT NOT NULL,
            contact_type TEXT NOT NULL,
            contact_value TEXT NOT NULL,
            username TEXT NOT NULL,
            display_name TEXT NOT NULL,
            password_hash TEXT NOT NULL,
            otp_code_hash TEXT NOT NULL,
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
    conn.execute("""
        CREATE TABLE IF NOT EXISTS groups (
            code TEXT PRIMARY KEY,
            name TEXT NOT NULL,
            description TEXT DEFAULT '',
            avatar_data TEXT DEFAULT '',
            created_by TEXT NOT NULL,
            pinned_message_id TEXT DEFAULT '',
            pinned_preview TEXT DEFAULT '',
            created_at TEXT NOT NULL
        )
    """)
    conn.execute("""
        CREATE TABLE IF NOT EXISTS group_members (
            group_code TEXT NOT NULL,
            user_id TEXT NOT NULL,
            role TEXT NOT NULL DEFAULT 'member',
            joined_at TEXT NOT NULL,
            PRIMARY KEY (group_code, user_id)
        )
    """)
    conn.execute("""
        CREATE TABLE IF NOT EXISTS stories (
            id TEXT PRIMARY KEY,
            user_id TEXT NOT NULL,
            username TEXT NOT NULL,
            display_name TEXT NOT NULL,
            avatar_data TEXT DEFAULT '',
            media_data TEXT DEFAULT '',
            caption TEXT DEFAULT '',
            bg_style TEXT DEFAULT 'obsidian',
            created_at TEXT NOT NULL,
            expires_at TEXT NOT NULL
        )
    """)
    conn.execute("""
        CREATE TABLE IF NOT EXISTS story_views (
            story_id TEXT NOT NULL,
            viewer_id TEXT NOT NULL,
            viewer_name TEXT NOT NULL,
            viewed_at TEXT NOT NULL,
            PRIMARY KEY (story_id, viewer_id)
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
    blob_type = "BYTEA" if USE_PG else "BLOB"
    conn.execute(f"""
        CREATE TABLE IF NOT EXISTS media_blobs (
            id TEXT PRIMARY KEY,
            mime_type TEXT NOT NULL,
            data {blob_type} NOT NULL,
            created_at TEXT NOT NULL
        )
    """)
    if USE_PG:
        conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS email TEXT UNIQUE")
        conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS phone TEXT UNIQUE")
        conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS is_verified INTEGER DEFAULT 1")
        conn.execute("ALTER TABLE otp_challenges ADD COLUMN IF NOT EXISTS purpose TEXT DEFAULT 'account_auth'")
    if USE_PG:
        conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS uid TEXT")
        conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS bio TEXT DEFAULT ''")
        conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS avatar_data TEXT DEFAULT ''")
        conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS fcm_token TEXT DEFAULT ''")
        conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS public_key TEXT DEFAULT ''")
        conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS mood_text TEXT DEFAULT ''")
        conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS last_seen_at TEXT DEFAULT ''")
        conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS is_online INTEGER DEFAULT 0")
        conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS hide_last_seen INTEGER DEFAULT 0")
        conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS disable_read_receipts INTEGER DEFAULT 0")
        conn.execute("ALTER TABLE friends ADD COLUMN IF NOT EXISTS is_pinned INTEGER DEFAULT 0")
        conn.execute("ALTER TABLE friends ADD COLUMN IF NOT EXISTS is_archived INTEGER DEFAULT 0")
        conn.execute("ALTER TABLE friends ADD COLUMN IF NOT EXISTS is_muted INTEGER DEFAULT 0")
        conn.execute("ALTER TABLE friends ADD COLUMN IF NOT EXISTS is_locked INTEGER DEFAULT 0")
        conn.execute("ALTER TABLE rooms ADD COLUMN IF NOT EXISTS pinned_message_id TEXT DEFAULT ''")
        conn.execute("ALTER TABLE rooms ADD COLUMN IF NOT EXISTS pinned_preview TEXT DEFAULT ''")
        conn.execute("ALTER TABLE messages ADD COLUMN IF NOT EXISTS deleted_for TEXT DEFAULT ''")
        conn.execute("ALTER TABLE messages ADD COLUMN IF NOT EXISTS deleted_for_all INTEGER DEFAULT 0")
        conn.execute("ALTER TABLE messages ADD COLUMN IF NOT EXISTS seen_by TEXT DEFAULT ''")
        conn.execute("ALTER TABLE messages ADD COLUMN IF NOT EXISTS reactions_json TEXT DEFAULT '{}'")
        conn.execute("ALTER TABLE messages ADD COLUMN IF NOT EXISTS reply_to_id TEXT DEFAULT ''")
        conn.execute("ALTER TABLE messages ADD COLUMN IF NOT EXISTS reply_to_sender TEXT DEFAULT ''")
        conn.execute("ALTER TABLE messages ADD COLUMN IF NOT EXISTS reply_to_preview TEXT DEFAULT ''")
        conn.execute("ALTER TABLE messages ADD COLUMN IF NOT EXISTS audio_data TEXT DEFAULT ''")
        conn.execute("ALTER TABLE messages ADD COLUMN IF NOT EXISTS audio_duration_ms INTEGER DEFAULT 0")
        conn.execute("ALTER TABLE messages ADD COLUMN IF NOT EXISTS audio_waveform TEXT DEFAULT ''")
        conn.execute("ALTER TABLE messages ADD COLUMN IF NOT EXISTS video_url TEXT DEFAULT ''")
        conn.execute("ALTER TABLE messages ADD COLUMN IF NOT EXISTS video_thumb TEXT DEFAULT ''")
        conn.execute("ALTER TABLE messages ADD COLUMN IF NOT EXISTS video_duration_ms INTEGER DEFAULT 0")
        conn.execute("ALTER TABLE messages ADD COLUMN IF NOT EXISTS edited_at TEXT DEFAULT ''")
        conn.execute("ALTER TABLE messages ADD COLUMN IF NOT EXISTS is_forwarded INTEGER DEFAULT 0")
        conn.execute("ALTER TABLE messages ADD COLUMN IF NOT EXISTS view_once INTEGER DEFAULT 0")
        conn.execute("ALTER TABLE messages ADD COLUMN IF NOT EXISTS view_once_opened INTEGER DEFAULT 0")
        conn.execute("ALTER TABLE messages ADD COLUMN IF NOT EXISTS link_preview_json TEXT DEFAULT ''")
    else:
        cols = {row[1] for row in conn.execute("PRAGMA table_info(users)").fetchall()}
        if "uid" not in cols:
            conn.execute("ALTER TABLE users ADD COLUMN uid TEXT")
        if "bio" not in cols:
            conn.execute("ALTER TABLE users ADD COLUMN bio TEXT DEFAULT ''")
        if "avatar_data" not in cols:
            conn.execute("ALTER TABLE users ADD COLUMN avatar_data TEXT DEFAULT ''")
        if "fcm_token" not in cols:
            conn.execute("ALTER TABLE users ADD COLUMN fcm_token TEXT DEFAULT ''")
        if "public_key" not in cols:
            conn.execute("ALTER TABLE users ADD COLUMN public_key TEXT DEFAULT ''")
        if "mood_text" not in cols:
            conn.execute("ALTER TABLE users ADD COLUMN mood_text TEXT DEFAULT ''")
        if "last_seen_at" not in cols:
            conn.execute("ALTER TABLE users ADD COLUMN last_seen_at TEXT DEFAULT ''")
        if "is_online" not in cols:
            conn.execute("ALTER TABLE users ADD COLUMN is_online INTEGER DEFAULT 0")
        if "hide_last_seen" not in cols:
            conn.execute("ALTER TABLE users ADD COLUMN hide_last_seen INTEGER DEFAULT 0")
        if "disable_read_receipts" not in cols:
            conn.execute("ALTER TABLE users ADD COLUMN disable_read_receipts INTEGER DEFAULT 0")
        fr_cols = {row[1] for row in conn.execute("PRAGMA table_info(friends)").fetchall()}
        if "is_pinned" not in fr_cols:
            conn.execute("ALTER TABLE friends ADD COLUMN is_pinned INTEGER DEFAULT 0")
        if "is_archived" not in fr_cols:
            conn.execute("ALTER TABLE friends ADD COLUMN is_archived INTEGER DEFAULT 0")
        if "is_muted" not in fr_cols:
            conn.execute("ALTER TABLE friends ADD COLUMN is_muted INTEGER DEFAULT 0")
        if "is_locked" not in fr_cols:
            conn.execute("ALTER TABLE friends ADD COLUMN is_locked INTEGER DEFAULT 0")
        rm_cols = {row[1] for row in conn.execute("PRAGMA table_info(rooms)").fetchall()}
        if "pinned_message_id" not in rm_cols:
            conn.execute("ALTER TABLE rooms ADD COLUMN pinned_message_id TEXT DEFAULT ''")
        if "pinned_preview" not in rm_cols:
            conn.execute("ALTER TABLE rooms ADD COLUMN pinned_preview TEXT DEFAULT ''")
        msg_cols = {row[1] for row in conn.execute("PRAGMA table_info(messages)").fetchall()}
        if "deleted_for" not in msg_cols:
            conn.execute("ALTER TABLE messages ADD COLUMN deleted_for TEXT DEFAULT ''")
        if "deleted_for_all" not in msg_cols:
            conn.execute("ALTER TABLE messages ADD COLUMN deleted_for_all INTEGER DEFAULT 0")
        if "seen_by" not in msg_cols:
            conn.execute("ALTER TABLE messages ADD COLUMN seen_by TEXT DEFAULT ''")
        if "reactions_json" not in msg_cols:
            conn.execute("ALTER TABLE messages ADD COLUMN reactions_json TEXT DEFAULT '{}'")
        if "reply_to_id" not in msg_cols:
            conn.execute("ALTER TABLE messages ADD COLUMN reply_to_id TEXT DEFAULT ''")
        if "reply_to_sender" not in msg_cols:
            conn.execute("ALTER TABLE messages ADD COLUMN reply_to_sender TEXT DEFAULT ''")
        if "reply_to_preview" not in msg_cols:
            conn.execute("ALTER TABLE messages ADD COLUMN reply_to_preview TEXT DEFAULT ''")
        if "audio_data" not in msg_cols:
            conn.execute("ALTER TABLE messages ADD COLUMN audio_data TEXT DEFAULT ''")
        if "audio_duration_ms" not in msg_cols:
            conn.execute("ALTER TABLE messages ADD COLUMN audio_duration_ms INTEGER DEFAULT 0")
        if "audio_waveform" not in msg_cols:
            conn.execute("ALTER TABLE messages ADD COLUMN audio_waveform TEXT DEFAULT ''")
        if "video_url" not in msg_cols:
            conn.execute("ALTER TABLE messages ADD COLUMN video_url TEXT DEFAULT ''")
        if "video_thumb" not in msg_cols:
            conn.execute("ALTER TABLE messages ADD COLUMN video_thumb TEXT DEFAULT ''")
        if "video_duration_ms" not in msg_cols:
            conn.execute("ALTER TABLE messages ADD COLUMN video_duration_ms INTEGER DEFAULT 0")
        if "edited_at" not in msg_cols:
            conn.execute("ALTER TABLE messages ADD COLUMN edited_at TEXT DEFAULT ''")
        if "is_forwarded" not in msg_cols:
            conn.execute("ALTER TABLE messages ADD COLUMN is_forwarded INTEGER DEFAULT 0")
        if "view_once" not in msg_cols:
            conn.execute("ALTER TABLE messages ADD COLUMN view_once INTEGER DEFAULT 0")
        if "view_once_opened" not in msg_cols:
            conn.execute("ALTER TABLE messages ADD COLUMN view_once_opened INTEGER DEFAULT 0")
        if "link_preview_json" not in msg_cols:
            conn.execute("ALTER TABLE messages ADD COLUMN link_preview_json TEXT DEFAULT ''")
    # Backfill missing 8-digit UIDs for existing accounts
    missing_uid_rows = conn.execute("SELECT id FROM users WHERE uid IS NULL OR uid = ''").fetchall()
    for r in missing_uid_rows:
        candidate = _generate_unique_uid(conn)
        conn.execute("UPDATE users SET uid = ? WHERE id = ?", (candidate, r["id"]))
    conn.execute("CREATE UNIQUE INDEX IF NOT EXISTS idx_users_uid ON users(uid)")
    conn.execute("ALTER TABLE otp_challenges ADD COLUMN IF NOT EXISTS otp_code_hash TEXT")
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
        return None, c_err or "Enter a valid email address or mobile number."

    conn = _DB()
    if ctype == "email":
        conn.execute("SELECT id FROM users WHERE email = ?", (cval,))
    else:
        conn.execute("SELECT id FROM users WHERE phone = ?", (cval,))
    if conn.cur.fetchone():
        conn.close()
        return None, "An account with this email or mobile number already exists."

    otp_code = f"{secrets.randbelow(900000) + 100000}"
    if ctype == "email":
        delivered, delivery_err = _deliver_email_otp(cval, otp_code)
    else:
        delivered, delivery_err = _deliver_sms_otp(cval, otp_code)

    if not delivered and not ALLOW_DEV_OTP_FALLBACK:
        conn.close()
        return None, delivery_err or "Verification code delivery is unavailable right now."

    clean_display = (display_name or "").strip()[:24]
    if not clean_display:
        clean_display = cval.split("@")[0][:24] if ctype == "email" else cval[-10:]
    generated_username = _generate_unique_handle(conn, cval)

    challenge_id = secrets.token_hex(16)
    now = _now()
    expires = (now + timedelta(minutes=OTP_TTL_MINUTES)).isoformat()
    pw_hash = _hash_secret(password)
    otp_hash = _hash_secret(f"{OTP_PURPOSE_ACCOUNT_AUTH}:{cval}:{otp_code}")

    # Replace any earlier pending account_auth challenge for the same contact.
    conn.execute(
        "DELETE FROM otp_challenges WHERE contact_type = ? AND contact_value = ? AND purpose = ?",
        (ctype, cval, OTP_PURPOSE_ACCOUNT_AUTH),
    )
    conn.execute(
        """
        INSERT INTO otp_challenges
        (challenge_id, purpose, contact_type, contact_value, username, display_name, password_hash, otp_code_hash, attempts, expires_at, created_at)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?)
        """,
        (
            challenge_id,
            OTP_PURPOSE_ACCOUNT_AUTH,
            ctype,
            cval,
            generated_username,
            clean_display,
            pw_hash,
            otp_hash,
            expires,
            now.isoformat(),
        ),
    )
    conn.commit()
    conn.close()

    return {
        "challenge_id": challenge_id,
        "purpose": OTP_PURPOSE_ACCOUNT_AUTH,
        "contact_masked": cval,
        "delivery": ctype if delivered else "dev",
        "code": otp_code if (not delivered and ALLOW_DEV_OTP_FALLBACK) else None,
    }, None


def verify_registration_otp(challenge_id: str, otp_code: str):
    cid = (challenge_id or "").strip()
    code_clean = re.sub(r"\D", "", otp_code or "")
    if not cid or len(code_clean) != 6:
        return None, "Enter the 6-digit verification code."

    conn = _DB()
    conn.execute(
        "SELECT * FROM otp_challenges WHERE challenge_id = ? AND purpose = ?",
        (cid, OTP_PURPOSE_ACCOUNT_AUTH),
    )
    ch = conn.cur.fetchone()
    if not ch:
        conn.close()
        return None, "Verification request is invalid or expired. Start sign up again."

    if ch["attempts"] >= OTP_MAX_ATTEMPTS:
        conn.execute("DELETE FROM otp_challenges WHERE challenge_id = ?", (cid,))
        conn.commit()
        conn.close()
        return None, "Too many wrong codes. Start sign up again."

    try:
        if datetime.fromisoformat(ch["expires_at"]) < _now():
            conn.execute("DELETE FROM otp_challenges WHERE challenge_id = ?", (cid,))
            conn.commit()
            conn.close()
            return None, "Verification code expired. Start sign up again."
    except Exception:
        conn.execute("DELETE FROM otp_challenges WHERE challenge_id = ?", (cid,))
        conn.commit()
        conn.close()
        return None, "Verification request expired. Start sign up again."

    expected_material = f"{OTP_PURPOSE_ACCOUNT_AUTH}:{ch['contact_value']}:{code_clean}"
    if not _verify_secret(expected_material, ch["otp_code_hash"]):
        next_attempts = ch["attempts"] + 1
        if next_attempts >= OTP_MAX_ATTEMPTS:
            conn.execute("DELETE FROM otp_challenges WHERE challenge_id = ?", (cid,))
            conn.commit()
            conn.close()
            return None, "Too many wrong codes. Start sign up again."
        conn.execute(
            "UPDATE otp_challenges SET attempts = ? WHERE challenge_id = ?",
            (next_attempts, cid),
        )
        conn.commit()
        conn.close()
        return None, "Incorrect verification code. Try again."

    # Double-check contact uniqueness right before creating the authenticated account.
    if ch["contact_type"] == "email":
        conn.execute("SELECT id FROM users WHERE email = ?", (ch["contact_value"],))
    else:
        conn.execute("SELECT id FROM users WHERE phone = ?", (ch["contact_value"],))
    if conn.cur.fetchone():
        conn.execute("DELETE FROM otp_challenges WHERE challenge_id = ?", (cid,))
        conn.commit()
        conn.close()
        return None, "An account with this email or mobile number already exists."

    user_id = secrets.token_hex(12)
    uid_val = _generate_unique_uid(conn)
    now_iso = _now_iso()
    email_val = ch["contact_value"] if ch["contact_type"] == "email" else None
    phone_val = ch["contact_value"] if ch["contact_type"] == "phone" else None

    try:
        conn.execute(
            """
            INSERT INTO users (id, username, email, phone, display_name, password_hash, is_verified, created_at, uid, bio, avatar_data)
            VALUES (?, ?, ?, ?, ?, ?, 1, ?, ?, '', '')
            """,
            (user_id, ch["username"], email_val, phone_val, ch["display_name"], ch["password_hash"], now_iso, uid_val),
        )
    except Exception:
        conn.close()
        return None, "Account already exists with this email or mobile number."

    # Consume challenge once so it can never be replayed.
    conn.execute("DELETE FROM otp_challenges WHERE challenge_id = ?", (cid,))

    token = secrets.token_urlsafe(32)
    conn.execute(
        "INSERT INTO sessions (token, user_id, created_at) VALUES (?, ?, ?)",
        (token, user_id, now_iso),
    )
    conn.commit()
    conn.close()

    return {
        "token": token,
        "user": {
            "id": user_id,
            "username": ch["username"],
            "display_name": ch["display_name"],
            "uid": uid_val,
            "bio": "",
            "avatar_data": "",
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
        conn.execute("SELECT id, username, display_name, password_hash, COALESCE(uid, '') AS uid, COALESCE(bio, '') AS bio, COALESCE(avatar_data, '') AS avatar_data FROM users WHERE email = ?", (norm_contact,))
    elif ctype == "phone":
        conn.execute("SELECT id, username, display_name, password_hash, COALESCE(uid, '') AS uid, COALESCE(bio, '') AS bio, COALESCE(avatar_data, '') AS avatar_data FROM users WHERE phone = ?", (norm_contact,))
    else:
        conn.execute("SELECT id, username, display_name, password_hash, COALESCE(uid, '') AS uid, COALESCE(bio, '') AS bio, COALESCE(avatar_data, '') AS avatar_data FROM users WHERE username = ?", (raw_id,))

    row = conn.cur.fetchone()
    conn.close()

    if not row or not _verify_secret(password, row["password_hash"]):
        _record_login_failure(raw_id)
        return None, "Invalid sign-in details or password."

    _clear_login_failures(raw_id)
    token = secrets.token_urlsafe(32)
    conn2 = _DB()
    uid_val = row["uid"]
    if not uid_val:
        uid_val = _generate_unique_uid(conn2)
        conn2.execute("UPDATE users SET uid = ? WHERE id = ?", (uid_val, row["id"]))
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
            "uid": uid_val,
            "bio": row["bio"] or "",
            "avatar_data": row["avatar_data"] or "",
        },
    }, None


def get_user_by_token(token: str):
    if not token:
        return None
    conn = _DB()
    conn.execute(
        """
        SELECT u.id, u.username, u.display_name, COALESCE(u.uid, '') AS uid,
               COALESCE(u.bio, '') AS bio, COALESCE(u.avatar_data, '') AS avatar_data,
               COALESCE(u.mood_text, '') AS mood_text,
               COALESCE(u.hide_last_seen, 0) AS hide_last_seen,
               COALESCE(u.disable_read_receipts, 0) AS disable_read_receipts
        FROM sessions s
        JOIN users u ON u.id = s.user_id
        WHERE s.token = ?
        """,
        (token,),
    )
    row = conn.cur.fetchone()
    if not row:
        conn.close()
        return None
    user_dict = dict(row)
    if not user_dict.get("uid"):
        uid_val = _generate_unique_uid(conn)
        conn.execute("UPDATE users SET uid = ? WHERE id = ?", (uid_val, user_dict["id"]))
        conn.commit()
        user_dict["uid"] = uid_val
    conn.close()
    return user_dict



def delete_user_account(user_id: str, token: str = "") -> bool:
    uid = (user_id or "").strip()
    if not uid:
        return False
    conn = _DB()
    try:
        conn.execute("SELECT id, email, phone FROM users WHERE id = ?", (uid,))
        user_row = conn.cur.fetchone()
        if not user_row:
            conn.close()
            return False

        identifiers = [uid]
        for col in ("email", "phone"):
            val = (user_row[col] if user_row and col in user_row.keys() else None) or ""
            val = val.strip().lower()
            if val:
                identifiers.append(val)
                conn.execute("DELETE FROM otp_challenges WHERE LOWER(contact_value) = ?", (val,))

        for ident in identifiers:
            conn.execute("DELETE FROM auth_attempts WHERE LOWER(identifier) = ?", (ident.lower(),))

        if token:
            conn.execute("DELETE FROM sessions WHERE token = ?", (token,))
        conn.execute("DELETE FROM sessions WHERE user_id = ?", (uid,))
        conn.execute("DELETE FROM friends WHERE user_id = ? OR friend_user_id = ?", (uid, uid))
        conn.execute("DELETE FROM unseen_requests WHERE recipient_id = ? OR sender_id = ?", (uid, uid))
        conn.execute("DELETE FROM blocked_users WHERE user_id = ? OR blocked_user_id = ?", (uid, uid))
        conn.execute("DELETE FROM users WHERE id = ?", (uid,))
        deleted = conn.cur.rowcount > 0
        conn.commit()
        conn.close()
        return deleted
    except Exception:
        try:
            conn.rollback()
            conn.close()
        except Exception:
            pass
        raise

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
    conn.execute("SELECT id, username, display_name, uid, COALESCE(bio, '') AS bio, COALESCE(avatar_data, '') AS avatar_data FROM users WHERE LOWER(username) = LOWER(?) OR uid = ?", (clean_friend.lstrip("@"), clean_friend.lstrip("@")))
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
        "uid": friend["uid"] or "",
        "bio": friend["bio"] or "",
        "avatar_data": friend["avatar_data"] or "",
        "public_key": "",
    }, None


def get_friends(user_id: str):
    conn = _DB()
    conn.execute(
        """
        SELECT f.friend_user_id AS friend_id, f.dm_room_code, u.username, u.username AS display_name,
               COALESCE(u.uid, '') AS uid, COALESCE(u.bio, '') AS bio,
               COALESCE(u.avatar_data, '') AS avatar_data, COALESCE(u.public_key, '') AS public_key,
               COALESCE(u.mood_text, '') AS mood_text,
               CASE WHEN COALESCE(u.hide_last_seen, 0) = 1 THEN 0 ELSE COALESCE(u.is_online, 0) END AS is_online,
               CASE WHEN COALESCE(u.hide_last_seen, 0) = 1 THEN '' ELSE COALESCE(u.last_seen_at, '') END AS last_seen_at,
               COALESCE(f.is_pinned, 0) AS is_pinned,
               COALESCE(f.is_archived, 0) AS is_archived,
               COALESCE(f.is_muted, 0) AS is_muted,
               COALESCE(f.is_locked, 0) AS is_locked,
               COALESCE(r.pinned_message_id, '') AS pinned_message_id,
               COALESCE(r.pinned_preview, '') AS pinned_preview
        FROM friends f
        JOIN users u ON u.id = f.friend_user_id
        LEFT JOIN rooms r ON r.code = f.dm_room_code
        WHERE f.user_id = ?
        ORDER BY COALESCE(f.is_pinned, 0) DESC, u.username ASC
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
        SELECT r.sender_id, r.dm_room_code, r.updated_at, u.username, u.username AS display_name, COALESCE(u.uid, '') AS uid, COALESCE(u.avatar_data, '') AS avatar_data, COALESCE(u.public_key, '') AS public_key,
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


def save_media_blob(media_id: str, mime_type: str, data: bytes):
    conn = _DB()
    now = _now_iso()
    try:
        if USE_PG:
            conn.execute(
                """
                INSERT INTO media_blobs (id, mime_type, data, created_at)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (id) DO NOTHING
                """,
                (media_id, mime_type, data, now),
            )
        else:
            conn.execute(
                "INSERT OR IGNORE INTO media_blobs (id, mime_type, data, created_at) VALUES (?, ?, ?, ?)",
                (media_id, mime_type, data, now),
            )
        conn.commit()
    finally:
        conn.close()


def get_media_blob(media_id: str):
    mid = (media_id or "").strip()
    if not mid:
        return None
    conn = _DB()
    try:
        conn.execute("SELECT id, mime_type, data FROM media_blobs WHERE id = ?", (mid,))
        row = conn.cur.fetchone()
        return dict(row) if row else None
    finally:
        conn.close()


def save_message(
    room_code: str,
    sender_id: str,
    sender_name: str,
    content: str = "",
    image_data: str = "",
    reply_to_id: str = "",
    reply_to_sender: str = "",
    reply_to_preview: str = "",
    audio_data: str = "",
    audio_duration_ms: int = 0,
    audio_waveform: str = "",
    video_url: str = "",
    video_thumb: str = "",
    video_duration_ms: int = 0,
    is_forwarded: bool = False,
    view_once: bool = False,
    link_preview_json: str = "",
):
    conn = _DB()
    now = _now_iso()
    code_u = room_code.upper()
    fwd_int = 1 if is_forwarded else 0
    vo_int = 1 if view_once else 0
    if USE_PG:
        conn.execute(
            """
            INSERT INTO messages (
                room_code, sender_id, sender_name, content, image_data, created_at,
                reactions_json, reply_to_id, reply_to_sender, reply_to_preview,
                audio_data, audio_duration_ms, audio_waveform,
                video_url, video_thumb, video_duration_ms,
                is_forwarded, view_once, link_preview_json
            )
            VALUES (?, ?, ?, ?, ?, ?, '{}', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            RETURNING *
            """,
            (
                code_u,
                sender_id,
                sender_name,
                content,
                image_data,
                now,
                reply_to_id,
                reply_to_sender,
                reply_to_preview,
                audio_data,
                int(audio_duration_ms or 0),
                audio_waveform,
                video_url,
                video_thumb,
                int(video_duration_ms or 0),
                fwd_int,
                vo_int,
                link_preview_json,
            ),
        )
        row = conn.cur.fetchone()
    else:
        conn.execute(
            """
            INSERT INTO messages (
                room_code, sender_id, sender_name, content, image_data, created_at,
                reactions_json, reply_to_id, reply_to_sender, reply_to_preview,
                audio_data, audio_duration_ms, audio_waveform,
                video_url, video_thumb, video_duration_ms,
                is_forwarded, view_once, link_preview_json
            )
            VALUES (?, ?, ?, ?, ?, ?, '{}', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                code_u,
                sender_id,
                sender_name,
                content,
                image_data,
                now,
                reply_to_id,
                reply_to_sender,
                reply_to_preview,
                audio_data,
                int(audio_duration_ms or 0),
                audio_waveform,
                video_url,
                video_thumb,
                int(video_duration_ms or 0),
                fwd_int,
                vo_int,
                link_preview_json,
            ),
        )
        msg_id = conn.cur.lastrowid
        conn.execute("SELECT * FROM messages WHERE id = ?", (msg_id,))
        row = conn.cur.fetchone()
    conn.commit()
    conn.close()
    res = dict(row)
    res["seen"] = False
    res["status"] = "delivered"
    if not res.get("reactions_json"):
        res["reactions_json"] = "{}"
    return res


def mark_room_messages_seen(room_code: str, reader_id: str) -> bool:
    rid = (reader_id or "").strip()
    code_u = (room_code or "").strip().upper()
    if not rid or not code_u:
        return False
    conn = _DB()
    try:
        if not rid.startswith("anon_"):
            conn.execute("SELECT COALESCE(disable_read_receipts, 0) AS dis FROM users WHERE id = ?", (rid,))
            u_row = conn.cur.fetchone()
            if u_row and u_row["dis"]:
                return False
        conn.execute(
            "SELECT id, sender_id, COALESCE(seen_by, '') AS seen_by FROM messages WHERE room_code = ? AND sender_id != ?",
            (code_u, rid),
        )
        rows = conn.cur.fetchall()
        updated_any = False
        for r in rows:
            existing = [x.strip() for x in (r["seen_by"] or "").split(",") if x.strip()]
            if rid not in existing:
                existing.append(rid)
                conn.execute(
                    "UPDATE messages SET seen_by = ? WHERE id = ?",
                    (",".join(existing), r["id"]),
                )
                updated_any = True
        if updated_any:
            conn.commit()
        return True
    finally:
        conn.close()


def get_messages(room_code: str, limit: int = 200, viewer_id: str = ""):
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
    vid = (viewer_id or "").strip()
    result = []
    for r in rows:
        item = dict(r)
        deleted_for_list = [x.strip() for x in (item.get("deleted_for") or "").split(",") if x.strip()]
        if vid and vid in deleted_for_list:
            continue
        if item.get("deleted_for_all"):
            item["content"] = ""
            item["image_data"] = ""
            item["audio_data"] = ""
            item["audio_duration_ms"] = 0
            item["audio_waveform"] = ""
            item["video_url"] = ""
            item["video_thumb"] = ""
            item["video_duration_ms"] = 0
            item["reactions_json"] = "{}"
        if not item.get("reactions_json"):
            item["reactions_json"] = "{}"
        seen_list = [x.strip() for x in (item.get("seen_by") or "").split(",") if x.strip()]
        sender_id_str = str(item.get("sender_id") or "")
        is_seen = any(uid != sender_id_str for uid in seen_list)
        item["seen"] = is_seen
        item["status"] = "seen" if is_seen else "delivered"
        result.append(item)
    return result


def delete_message_for_user(message_id: str, actor_id: str, mode: str = "me"):
    mid_raw = str(message_id or "").strip()
    aid = str(actor_id or "").strip()
    if not mid_raw or not aid or mid_raw.startswith("local_"):
        return None, "Invalid message"
    try:
        mid_int = int(mid_raw)
    except ValueError:
        return None, "Invalid message ID"

    conn = _DB()
    try:
        conn.execute("SELECT * FROM messages WHERE id = ?", (mid_int,))
        row = conn.cur.fetchone()
        if not row:
            return None, "Message not found"
        msg = dict(row)
        room_code = msg["room_code"]

        if mode == "all":
            if str(msg.get("sender_id") or "") != aid:
                return None, "You can only delete your own messages for everyone"
            conn.execute(
                "UPDATE messages SET content = '', image_data = '', audio_data = '', audio_duration_ms = 0, audio_waveform = '', video_url = '', video_thumb = '', video_duration_ms = 0, reactions_json = '{}', deleted_for_all = 1 WHERE id = ?",
                (mid_int,),
            )
            conn.commit()
            return {"id": str(mid_int), "room_code": room_code, "mode": "all"}, None
        else:
            existing = [x.strip() for x in (msg.get("deleted_for") or "").split(",") if x.strip()]
            if aid not in existing:
                existing.append(aid)
            updated_csv = ",".join(existing)
            conn.execute(
                "UPDATE messages SET deleted_for = ? WHERE id = ?",
                (updated_csv, mid_int),
            )
            conn.commit()
            return {"id": str(mid_int), "room_code": room_code, "mode": "me"}, None
    finally:
        conn.close()


def toggle_message_reaction(message_id: str, room_code: str, actor_id: str, emoji: str):
    mid_raw = str(message_id or "").strip()
    aid = str(actor_id or "").strip()
    em = str(emoji or "").strip()[:16]
    code_u = (room_code or "").strip().upper()
    if not mid_raw or not aid or not em or not code_u or mid_raw.startswith("local_"):
        return None
    try:
        mid_int = int(mid_raw)
    except ValueError:
        return None
    conn = _DB()
    try:
        conn.execute(
            "SELECT id, COALESCE(reactions_json, '{}') AS reactions_json, COALESCE(deleted_for_all, 0) AS deleted_for_all FROM messages WHERE id = ? AND room_code = ?",
            (mid_int, code_u),
        )
        row = conn.cur.fetchone()
        if not row or row["deleted_for_all"]:
            return None
        try:
            rmap = json.loads(row["reactions_json"] or "{}")
            if not isinstance(rmap, dict):
                rmap = {}
        except Exception:
            rmap = {}
        had_same = aid in (rmap.get(em) or [])
        cleaned = {}
        for k, users in rmap.items():
            if not isinstance(users, list):
                continue
            filtered = [str(u) for u in users if str(u) != aid]
            if filtered:
                cleaned[str(k)] = filtered
        if not had_same:
            cleaned.setdefault(em, []).append(aid)
        updated_json = json.dumps(cleaned, separators=(",", ":"))
        conn.execute(
            "UPDATE messages SET reactions_json = ? WHERE id = ?",
            (updated_json, mid_int),
        )
        conn.commit()
        return {"message_id": str(mid_int), "reactions_json": updated_json}
    finally:
        conn.close()
    conn = _DB()
    for tbl in [
        'sessions',
        'otp_challenges',
        'auth_attempts',
        'friends',
        'unseen_requests',
        'blocked_users',
        'users',
    ]:
        conn.execute(f'DELETE FROM {tbl}')
    conn.commit()
    conn.close()

import time


def _generate_unique_uid(conn) -> str:
    for _ in range(40):
        cand = str(10000000 + secrets.randbelow(89999999))
        conn.execute("SELECT 1 FROM users WHERE uid = ?", (cand,))
        if not conn.cur.fetchone():
            return cand
    return str(10000000 + (int(time.time() * 1000) % 89999999))


def _normalize_username(raw: str) -> str:
    cleaned = re.sub(r"[^a-z0-9_.]", "", (raw or "").strip().lower().lstrip("@"))
    return cleaned[:24]


def get_user_public_profile(user_id: str) -> dict:
    conn = _DB()
    try:
        conn.execute(
            "SELECT id, username, uid, COALESCE(bio, '') AS bio, COALESCE(avatar_data, '') AS avatar_data, email, phone FROM users WHERE id = ?",
            (user_id,),
        )
        row = conn.cur.fetchone()
        if not row:
            return {}
        uid_val = row["uid"]
        if not uid_val:
            uid_val = _generate_unique_uid(conn)
            conn.execute("UPDATE users SET uid = ? WHERE id = ?", (uid_val, user_id))
            conn.commit()
        return {
            "id": row["id"],
            "username": row["username"],
            "display_name": row["username"],
            "uid": uid_val,
            "bio": row["bio"] or "",
            "avatar_data": row["avatar_data"] or "",
        }
    finally:
        conn.close()


def update_user_profile(user_id: str, new_username: str = "", bio: str = None, avatar_data: str = None):
    conn = _DB()
    try:
        conn.execute("SELECT id, username, uid, COALESCE(bio, '') AS bio, COALESCE(avatar_data, '') AS avatar_data FROM users WHERE id = ?", (user_id,))
        row = conn.cur.fetchone()
        if not row:
            return None, "Account not found"
        target_username = row["username"]
        if new_username and new_username.strip():
            norm = _normalize_username(new_username)
            if len(norm) < 3:
                return None, "Username must be at least 3 characters (a-z, 0-9, _, .)"
            conn.execute(
                "SELECT id FROM users WHERE LOWER(username) = ? AND id != ?",
                (norm, user_id),
            )
            taken = conn.cur.fetchone()
            if taken:
                return None, f"@{norm} is already taken"
            target_username = norm
        target_bio = (row["bio"] or "") if bio is None else str(bio).strip()[:140]
        if avatar_data is None:
            target_avatar = row["avatar_data"] or ""
        else:
            cleaned_avatar = str(avatar_data).strip()
            if len(cleaned_avatar) > 450_000:
                return None, "Profile photo is too large"
            target_avatar = cleaned_avatar
        uid_val = row["uid"] or _generate_unique_uid(conn)
        conn.execute(
            "UPDATE users SET username = ?, display_name = ?, uid = ?, bio = ?, avatar_data = ? WHERE id = ?",
            (target_username, target_username, uid_val, target_bio, target_avatar, user_id),
        )
        conn.execute(
            "UPDATE messages SET sender_name = ? WHERE sender_id = ?",
            (target_username, user_id),
        )
        conn.commit()
        return {
            "id": user_id,
            "username": target_username,
            "display_name": target_username,
            "uid": uid_val,
            "bio": target_bio,
            "avatar_data": target_avatar,
        }, None
    finally:
        conn.close()


def save_user_public_key(user_id: str, public_key: str):
    uid = (user_id or "").strip()
    pk = (public_key or "").strip()
    if not uid or not pk:
        return
    conn = _DB()
    try:
        conn.execute("UPDATE users SET public_key = ? WHERE id = ?", (pk, uid))
        conn.commit()
    finally:
        conn.close()


def get_user_public_key(user_id: str) -> str:
    uid = (user_id or "").strip()
    if not uid:
        return ""
    conn = _DB()
    try:
        conn.execute("SELECT COALESCE(public_key, '') AS public_key FROM users WHERE id = ?", (uid,))
        row = conn.cur.fetchone()
        return (row["public_key"] or "") if row else ""
    finally:
        conn.close()


def save_user_fcm_token(user_id: str, fcm_token: str):
    uid = (user_id or "").strip()
    tok = (fcm_token or "").strip()
    if not uid:
        return
    conn = _DB()
    try:
        conn.execute("UPDATE users SET fcm_token = ? WHERE id = ?", (tok, uid))
        conn.commit()
    finally:
        conn.close()


def get_user_fcm_token(user_id: str) -> str:
    uid = (user_id or "").strip()
    if not uid:
        return ""
    conn = _DB()
    try:
        conn.execute("SELECT COALESCE(fcm_token, '') AS fcm_token FROM users WHERE id = ?", (uid,))
        row = conn.cur.fetchone()
        return (row["fcm_token"] or "") if row else ""
    finally:
        conn.close()


def broadcast_v110_update_notice(target_user_id: str | None = None):
    conn = _DB()
    try:
        now_iso = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
        sys_id = "synlo_official_system"
        conn.execute("SELECT id FROM users WHERE id = ?", (sys_id,))
        existing_sys = conn.cur.fetchone()
        if not existing_sys:
            conn.execute(
                """INSERT INTO users (id, username, email, phone, display_name, password_hash, is_verified, created_at, uid, bio)
                   VALUES (?, ?, ?, ?, ?, ?, 1, ?, ?, ?)
                   ON CONFLICT (id) DO NOTHING""",
                (sys_id, "synlo", "team@synlo.app", None, "synlo", "SYSTEM_LOCKED", now_iso, "10000000", "Official Synlo Updates"),
            )
        if target_user_id and target_user_id != sys_id:
            conn.execute("SELECT id, username FROM users WHERE id = ?", (target_user_id,))
        else:
            conn.execute("SELECT id, username FROM users WHERE id != ?", (sys_id,))
        users = conn.cur.fetchall()
        notice_text = (
            "Synlo v1.1.0 is live! Update now for local IST timestamps, keyboard input fix, "
            "multi-image gallery picker, pinch-to-zoom & Save to Gallery, unique editable @username + UID search, "
            "and automatic in-app updates:\nhttps://github.com/viraj025king/synlo/releases/latest"
        )
        for u in users:
            pair = sorted([sys_id, u["id"]])
            dm_code = f"DM-{pair[0][:4]}{pair[1][:4]}".upper()
            conn.execute(
                """INSERT INTO rooms (code, name, is_anonymous, created_by, created_at)
                   VALUES (?, ?, 0, ?, ?)
                   ON CONFLICT (code) DO NOTHING""",
                (dm_code, "synlo", sys_id, now_iso),
            )
            conn.execute(
                """INSERT INTO friends (user_id, friend_user_id, dm_room_code, created_at)
                   VALUES (?, ?, ?, ?)
                   ON CONFLICT (user_id, friend_user_id) DO NOTHING""",
                (u["id"], sys_id, dm_code, now_iso),
            )
            conn.execute(
                """INSERT INTO friends (user_id, friend_user_id, dm_room_code, created_at)
                   VALUES (?, ?, ?, ?)
                   ON CONFLICT (user_id, friend_user_id) DO NOTHING""",
                (sys_id, u["id"], dm_code, now_iso),
            )
            conn.execute(
                "SELECT 1 FROM messages WHERE room_code = ? AND sender_id = ? AND content LIKE ?",
                (dm_code, sys_id, "Synlo v1.1.0 is live!%"),
            )
            already = conn.cur.fetchone()
            if not already:
                conn.execute(
                    """INSERT INTO messages (room_code, sender_id, sender_name, content, image_data, created_at)
                       VALUES (?, ?, ?, ?, '', ?)""",
                    (dm_code, sys_id, "synlo", notice_text, now_iso),
                )
        conn.commit()
        print(f"Broadcasted v1.1.0 notice to {len(users)} users")
    except Exception as exc:
        import traceback
        print("Update broadcast error:", repr(exc))
        traceback.print_exc()
    finally:
        conn.close()


def get_dm_recipient_ids(sender_id: str, dm_room_code: str) -> list[str]:
    if not dm_room_code.upper().startswith("DM-"):
        return []
    conn = _DB()
    conn.execute("SELECT user_id, friend_user_id FROM friends WHERE dm_room_code = ?", (dm_room_code.upper(),))
    pairs = conn.cur.fetchall()
    if not pairs:
        conn.close()
        return []
    recipient_ids = {p["user_id"] for p in pairs if p["user_id"] != sender_id} | {
        p["friend_user_id"] for p in pairs if p["friend_user_id"] != sender_id
    }
    allowed = []
    for rec_id in recipient_ids:
        conn.execute(
            "SELECT 1 FROM blocked_users WHERE user_id = ? AND blocked_user_id = ?",
            (rec_id, sender_id),
        )
        if not conn.cur.fetchone():
            allowed.append(rec_id)
    conn.close()
    return allowed


def can_access_room(user_id: str, room_code: str) -> bool:
    code_u = (room_code or "").strip().upper()
    if code_u.startswith("GRP-"):
        uid = (user_id or "").strip()
        if not uid:
            return False
        conn = _DB()
        try:
            conn.execute(
                "SELECT 1 FROM group_members WHERE group_code = ? AND user_id = ? LIMIT 1",
                (code_u, uid),
            )
            return bool(conn.cur.fetchone())
        finally:
            conn.close()
    if not code_u.startswith("DM-"):
        return True
    uid = (user_id or "").strip()
    if not uid:
        return False
    conn = _DB()
    try:
        conn.execute(
            "SELECT 1 FROM friends WHERE dm_room_code = ? AND (user_id = ? OR friend_user_id = ?) LIMIT 1",
            (code_u, uid, uid),
        )
        if conn.cur.fetchone():
            return True
        conn.execute(
            "SELECT 1 FROM unseen_requests WHERE dm_room_code = ? AND (recipient_id = ? OR sender_id = ?) LIMIT 1",
            (code_u, uid, uid),
        )
        if conn.cur.fetchone():
            return True
        return False
    finally:
        conn.close()


def set_user_presence(user_id: str, is_online: bool):
    uid = (user_id or "").strip()
    if not uid:
        return
    now = _now_iso()
    conn = _DB()
    try:
        conn.execute(
            "UPDATE users SET is_online = ?, last_seen_at = ? WHERE id = ?",
            (1 if is_online else 0, now, uid),
        )
        conn.commit()
    finally:
        conn.close()


def update_user_privacy_mood(
    user_id: str,
    mood_text: str | None = None,
    hide_last_seen: bool | None = None,
    disable_read_receipts: bool | None = None,
):
    uid = (user_id or "").strip()
    if not uid:
        return None
    conn = _DB()
    try:
        conn.execute(
            "SELECT COALESCE(mood_text, '') AS mood_text, COALESCE(hide_last_seen, 0) AS hide_last_seen, COALESCE(disable_read_receipts, 0) AS disable_read_receipts FROM users WHERE id = ?",
            (uid,),
        )
        cur_row = conn.cur.fetchone()
        if not cur_row:
            return None
        new_mood = (mood_text if mood_text is not None else cur_row["mood_text"]).strip()[:36]
        new_hide = (1 if hide_last_seen else 0) if hide_last_seen is not None else cur_row["hide_last_seen"]
        new_dis = (1 if disable_read_receipts else 0) if disable_read_receipts is not None else cur_row["disable_read_receipts"]
        conn.execute(
            "UPDATE users SET mood_text = ?, hide_last_seen = ?, disable_read_receipts = ? WHERE id = ?",
            (new_mood, new_hide, new_dis, uid),
        )
        conn.commit()
        return {"mood_text": new_mood, "hide_last_seen": new_hide, "disable_read_receipts": new_dis}
    finally:
        conn.close()


def update_friend_chat_prefs(
    user_id: str,
    friend_id: str,
    is_pinned: bool | None = None,
    is_archived: bool | None = None,
    is_muted: bool | None = None,
    is_locked: bool | None = None,
):
    uid = (user_id or "").strip()
    fid = (friend_id or "").strip()
    if not uid or not fid:
        return None, "Invalid chat"
    conn = _DB()
    try:
        conn.execute(
            "SELECT COALESCE(is_pinned, 0) AS is_pinned, COALESCE(is_archived, 0) AS is_archived, COALESCE(is_muted, 0) AS is_muted, COALESCE(is_locked, 0) AS is_locked FROM friends WHERE user_id = ? AND friend_user_id = ?",
            (uid, fid),
        )
        row = conn.cur.fetchone()
        if not row:
            return None, "Chat not found"
        pin_v = (1 if is_pinned else 0) if is_pinned is not None else row["is_pinned"]
        if is_pinned is True and row["is_pinned"] == 0:
            conn.execute("SELECT COUNT(*) AS cnt FROM friends WHERE user_id = ? AND COALESCE(is_pinned, 0) = 1", (uid,))
            cnt_row = conn.cur.fetchone()
            if cnt_row and int(cnt_row["cnt"]) >= 3:
                return None, "You can pin up to 3 favorite chats"
        arch_v = (1 if is_archived else 0) if is_archived is not None else row["is_archived"]
        mute_v = (1 if is_muted else 0) if is_muted is not None else row["is_muted"]
        lock_v = (1 if is_locked else 0) if is_locked is not None else row["is_locked"]
        conn.execute(
            "UPDATE friends SET is_pinned = ?, is_archived = ?, is_muted = ?, is_locked = ? WHERE user_id = ? AND friend_user_id = ?",
            (pin_v, arch_v, mute_v, lock_v, uid, fid),
        )
        conn.commit()
        return {"is_pinned": pin_v, "is_archived": arch_v, "is_muted": mute_v, "is_locked": lock_v}, None
    finally:
        conn.close()


def edit_message(message_id: str, actor_id: str, new_content: str):
    mid_raw = str(message_id or "").strip()
    aid = str(actor_id or "").strip()
    txt = (new_content or "").strip()
    if not mid_raw or not aid or not txt or len(txt) > 5000:
        return None, "Invalid message edit"
    try:
        mid_int = int(mid_raw)
    except ValueError:
        return None, "Invalid message ID"
    conn = _DB()
    try:
        conn.execute("SELECT * FROM messages WHERE id = ?", (mid_int,))
        row = conn.cur.fetchone()
        if not row:
            return None, "Message not found"
        msg = dict(row)
        if str(msg.get("sender_id") or "") != aid:
            return None, "You can only edit your own messages"
        if msg.get("deleted_for_all"):
            return None, "Message was deleted"
        try:
            created = datetime.fromisoformat(str(msg["created_at"]).replace("Z", "+00:00"))
            if (_now() - created).total_seconds() > 900:
                return None, "Messages can only be edited within 15 minutes"
        except Exception:
            pass
        edited_at = _now_iso()
        conn.execute(
            "UPDATE messages SET content = ?, edited_at = ? WHERE id = ?",
            (txt, edited_at, mid_int),
        )
        conn.commit()
        return {"id": str(mid_int), "room_code": msg["room_code"], "content": txt, "edited_at": edited_at}, None
    finally:
        conn.close()


def open_view_once_message(message_id: str, actor_id: str):
    mid_raw = str(message_id or "").strip()
    aid = str(actor_id or "").strip()
    try:
        mid_int = int(mid_raw)
    except ValueError:
        return None, "Invalid message ID"
    conn = _DB()
    try:
        conn.execute("SELECT * FROM messages WHERE id = ?", (mid_int,))
        row = conn.cur.fetchone()
        if not row:
            return None, "Message not found"
        msg = dict(row)
        if not msg.get("view_once"):
            return None, "Not a view-once message"
        if str(msg.get("sender_id") or "") == aid:
            return {"id": str(mid_int), "room_code": msg["room_code"], "already": bool(msg.get("view_once_opened"))}, None
        conn.execute(
            "UPDATE messages SET image_data = '', audio_data = '', audio_waveform = '', video_url = '', video_thumb = '', view_once_opened = 1 WHERE id = ?",
            (mid_int,),
        )
        conn.commit()
        return {"id": str(mid_int), "room_code": msg["room_code"], "view_once_opened": 1}, None
    finally:
        conn.close()


def set_room_pinned_message(room_code: str, message_id: str, preview: str):
    code_u = (room_code or "").strip().upper()
    mid = (message_id or "").strip()[:64]
    prev = (preview or "").strip()[:140]
    conn = _DB()
    try:
        if code_u.startswith("GRP-"):
            conn.execute(
                "UPDATE groups SET pinned_message_id = ?, pinned_preview = ? WHERE code = ?",
                (mid, prev, code_u),
            )
        else:
            ensure_room(code_u, code_u, is_anonymous=not code_u.startswith("DM-"))
            conn.execute(
                "UPDATE rooms SET pinned_message_id = ?, pinned_preview = ? WHERE code = ?",
                (mid, prev, code_u),
            )
        conn.commit()
        return {"room_code": code_u, "pinned_message_id": mid, "pinned_preview": prev}
    finally:
        conn.close()


def create_group(creator_id: str, name: str, member_handles: list[str] | None = None, avatar_data: str = ""):
    clean_name = (name or "").strip()[:48]
    if len(clean_name) < 2:
        return None, "Group name must be at least 2 characters"
    code = "GRP-" + secrets.token_hex(3).upper()
    now = _now_iso()
    conn = _DB()
    try:
        conn.execute(
            "INSERT INTO groups (code, name, description, avatar_data, created_by, created_at) VALUES (?, ?, '', ?, ?, ?)",
            (code, clean_name, (avatar_data or "").strip(), creator_id, now),
        )
        conn.execute(
            "INSERT INTO group_members (group_code, user_id, role, joined_at) VALUES (?, ?, 'admin', ?)",
            (code, creator_id, now),
        )
        for handle in (member_handles or []):
            h = (handle or "").strip().lstrip("@")
            if not h:
                continue
            conn.execute("SELECT id FROM users WHERE LOWER(username) = LOWER(?) OR uid = ?", (h, h))
            u = conn.cur.fetchone()
            if u and u["id"] != creator_id:
                if USE_PG:
                    conn.execute(
                        "INSERT INTO group_members (group_code, user_id, role, joined_at) VALUES (?, ?, 'member', ?) ON CONFLICT DO NOTHING",
                        (code, u["id"], now),
                    )
                else:
                    conn.execute(
                        "INSERT OR IGNORE INTO group_members (group_code, user_id, role, joined_at) VALUES (?, ?, 'member', ?)",
                        (code, u["id"], now),
                    )
        conn.execute(
            "INSERT INTO rooms (code, name, is_anonymous, created_by, created_at) VALUES (?, ?, 0, ?, ?)",
            (code, clean_name, creator_id, now),
        )
        conn.commit()
    finally:
        conn.close()
    return get_group_details(code, creator_id), None


def get_user_groups(user_id: str):
    conn = _DB()
    try:
        conn.execute(
            """
            SELECT g.code, g.name, COALESCE(g.description, '') AS description,
                   COALESCE(g.avatar_data, '') AS avatar_data, g.created_by,
                   COALESCE(g.pinned_message_id, '') AS pinned_message_id,
                   COALESCE(g.pinned_preview, '') AS pinned_preview,
                   gm.role,
                   (SELECT COUNT(*) FROM group_members gm2 WHERE gm2.group_code = g.code) AS member_count
            FROM groups g
            JOIN group_members gm ON gm.group_code = g.code
            WHERE gm.user_id = ?
            ORDER BY g.created_at DESC
            """,
            (user_id,),
        )
        return [dict(r) for r in conn.cur.fetchall()]
    finally:
        conn.close()


def get_group_details(group_code: str, requester_id: str):
    code_u = (group_code or "").strip().upper()
    conn = _DB()
    try:
        conn.execute("SELECT 1 FROM group_members WHERE group_code = ? AND user_id = ?", (code_u, requester_id))
        if not conn.cur.fetchone():
            return None
        conn.execute("SELECT * FROM groups WHERE code = ?", (code_u,))
        g = conn.cur.fetchone()
        if not g:
            return None
        conn.execute(
            """
            SELECT u.id AS user_id, u.username, u.display_name, COALESCE(u.uid, '') AS uid,
                   COALESCE(u.avatar_data, '') AS avatar_data, gm.role
            FROM group_members gm
            JOIN users u ON u.id = gm.user_id
            WHERE gm.group_code = ?
            ORDER BY CASE WHEN gm.role = 'admin' THEN 0 ELSE 1 END, u.username ASC
            """,
            (code_u,),
        )
        members = [dict(r) for r in conn.cur.fetchall()]
        out = dict(g)
        out["members"] = members
        out["member_count"] = len(members)
        return out
    finally:
        conn.close()


def add_group_member(group_code: str, actor_id: str, handle_or_uid: str):
    code_u = (group_code or "").strip().upper()
    h = (handle_or_uid or "").strip().lstrip("@")
    conn = _DB()
    try:
        conn.execute("SELECT role FROM group_members WHERE group_code = ? AND user_id = ?", (code_u, actor_id))
        me = conn.cur.fetchone()
        if not me or me["role"] != "admin":
            return None, "Only group admins can add members"
        conn.execute("SELECT id FROM users WHERE LOWER(username) = LOWER(?) OR uid = ?", (h, h))
        u = conn.cur.fetchone()
        if not u:
            return None, f"No account found for @{h}"
        now = _now_iso()
        if USE_PG:
            conn.execute(
                "INSERT INTO group_members (group_code, user_id, role, joined_at) VALUES (?, ?, 'member', ?) ON CONFLICT DO NOTHING",
                (code_u, u["id"], now),
            )
        else:
            conn.execute(
                "INSERT OR IGNORE INTO group_members (group_code, user_id, role, joined_at) VALUES (?, ?, 'member', ?)",
                (code_u, u["id"], now),
            )
        conn.commit()
    finally:
        conn.close()
    return get_group_details(code_u, actor_id), None


def join_group_by_code(group_code: str, user_id: str):
    code_u = (group_code or "").strip().upper()
    conn = _DB()
    try:
        conn.execute("SELECT code FROM groups WHERE code = ?", (code_u,))
        if not conn.cur.fetchone():
            return None, "No group found for that invite code"
        now = _now_iso()
        if USE_PG:
            conn.execute(
                "INSERT INTO group_members (group_code, user_id, role, joined_at) VALUES (?, ?, 'member', ?) ON CONFLICT DO NOTHING",
                (code_u, user_id, now),
            )
        else:
            conn.execute(
                "INSERT OR IGNORE INTO group_members (group_code, user_id, role, joined_at) VALUES (?, ?, 'member', ?)",
                (code_u, user_id, now),
            )
        conn.commit()
    finally:
        conn.close()
    return get_group_details(code_u, user_id), None


def remove_group_member(group_code: str, actor_id: str, target_user_id: str):
    code_u = (group_code or "").strip().upper()
    conn = _DB()
    try:
        conn.execute("SELECT role FROM group_members WHERE group_code = ? AND user_id = ?", (code_u, actor_id))
        me = conn.cur.fetchone()
        if not me:
            return None, "Not a group member"
        if actor_id != target_user_id and me["role"] != "admin":
            return None, "Only admins can remove other members"
        conn.execute("DELETE FROM group_members WHERE group_code = ? AND user_id = ?", (code_u, target_user_id))
        conn.commit()
        return {"removed": target_user_id, "group_code": code_u}, None
    finally:
        conn.close()


def get_group_recipient_ids(sender_id: str, group_code: str) -> list[str]:
    code_u = (group_code or "").strip().upper()
    conn = _DB()
    try:
        conn.execute(
            "SELECT user_id FROM group_members WHERE group_code = ? AND user_id != ?",
            (code_u, sender_id),
        )
        return [r["user_id"] for r in conn.cur.fetchall()]
    finally:
        conn.close()


def get_group_name(group_code: str) -> str:
    code_u = (group_code or "").strip().upper()
    conn = _DB()
    try:
        conn.execute("SELECT name FROM groups WHERE code = ?", (code_u,))
        row = conn.cur.fetchone()
        return (row["name"] or code_u) if row else code_u
    finally:
        conn.close()


def create_story(user_id: str, media_data: str = "", caption: str = "", bg_style: str = "obsidian"):
    cap = (caption or "").strip()[:240]
    med = (media_data or "").strip()
    if not cap and not med:
        return None, "Add a photo or text for your story"
    if len(med) > 4_000_000:
        return None, "Story image is too large"
    conn = _DB()
    try:
        conn.execute("SELECT username, display_name, COALESCE(avatar_data, '') AS avatar_data FROM users WHERE id = ?", (user_id,))
        u = conn.cur.fetchone()
        if not u:
            return None, "User not found"
        now = _now()
        now_iso = now.isoformat()
        exp_iso = (now + timedelta(hours=24)).isoformat()
        sid = f"st_{secrets.token_hex(8)}"
        conn.execute(
            """
            INSERT INTO stories (id, user_id, username, display_name, avatar_data, media_data, caption, bg_style, created_at, expires_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (sid, user_id, u["username"], u["display_name"], u["avatar_data"], med, cap, bg_style[:24] or "obsidian", now_iso, exp_iso),
        )
        conn.commit()
        return {
            "id": sid,
            "user_id": user_id,
            "username": u["username"],
            "display_name": u["display_name"],
            "avatar_data": u["avatar_data"],
            "media_data": med,
            "caption": cap,
            "bg_style": bg_style[:24] or "obsidian",
            "created_at": now_iso,
            "expires_at": exp_iso,
            "views_count": 0,
            "seen_by_me": True,
            "viewers": [],
        }, None
    finally:
        conn.close()


def get_active_stories(viewer_id: str):
    now_iso = _now_iso()
    conn = _DB()
    try:
        conn.execute("DELETE FROM stories WHERE expires_at <= ?", (now_iso,))
        conn.execute("SELECT friend_user_id FROM friends WHERE user_id = ?", (viewer_id,))
        allowed_ids = [viewer_id] + [r["friend_user_id"] for r in conn.cur.fetchall()]
        placeholders = ",".join(["?"] * len(allowed_ids))
        conn.execute(
            f"""
            SELECT s.*,
                   (SELECT COUNT(*) FROM story_views sv WHERE sv.story_id = s.id) AS views_count,
                   (SELECT COUNT(*) FROM story_views sv2 WHERE sv2.story_id = s.id AND sv2.viewer_id = ?) AS seen_flag
            FROM stories s
            WHERE s.user_id IN ({placeholders}) AND s.expires_at > ?
            ORDER BY s.created_at DESC
            """,
            tuple([viewer_id] + allowed_ids + [now_iso]),
        )
        rows = [dict(r) for r in conn.cur.fetchall()]
        for item in rows:
            item["seen_by_me"] = bool(item.pop("seen_flag", 0)) or item["user_id"] == viewer_id
            if item["user_id"] == viewer_id:
                conn.execute(
                    "SELECT viewer_id, viewer_name, viewed_at FROM story_views WHERE story_id = ? ORDER BY viewed_at DESC",
                    (item["id"],),
                )
                item["viewers"] = [dict(v) for v in conn.cur.fetchall()]
            else:
                item["viewers"] = []
        conn.commit()
        return rows
    finally:
        conn.close()


def mark_story_viewed(story_id: str, viewer_id: str, viewer_name: str):
    now = _now_iso()
    conn = _DB()
    try:
        if USE_PG:
            conn.execute(
                "INSERT INTO story_views (story_id, viewer_id, viewer_name, viewed_at) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING",
                (story_id, viewer_id, viewer_name, now),
            )
        else:
            conn.execute(
                "INSERT OR IGNORE INTO story_views (story_id, viewer_id, viewer_name, viewed_at) VALUES (?, ?, ?, ?)",
                (story_id, viewer_id, viewer_name, now),
            )
        conn.commit()
    finally:
        conn.close()


def delete_story(story_id: str, user_id: str) -> bool:
    conn = _DB()
    try:
        conn.execute("DELETE FROM story_views WHERE story_id = ?", (story_id,))
        conn.execute("DELETE FROM stories WHERE id = ? AND user_id = ?", (story_id, user_id))
        deleted = conn.cur.rowcount > 0
        conn.commit()
        return deleted
    finally:
        conn.close()
