import hmac
import re
import threading
import time
from contextlib import asynccontextmanager
from pathlib import Path
from typing import List, Optional

from fastapi import Depends, FastAPI, HTTPException, Request
from fastapi.responses import Response, StreamingResponse
from pydantic import BaseModel, Field

from . import __version__
from .auth import SESSION_TTL, LoginLimiter, hash_password, new_token, token_hash, verify_password
from .db import connect, init_db
from .scanner import Scanner, get_cover
from .quality import rendition


# ---------- модели ----------
class RegisterIn(BaseModel):
    username: str = Field(min_length=3, max_length=32, pattern=r"^[\w.\-]+$")
    password: str = Field(min_length=6, max_length=128)
    invite_code: Optional[str] = None
    device: Optional[str] = None


class LoginIn(BaseModel):
    username: str
    password: str
    device: Optional[str] = None


class LikeIn(BaseModel):
    liked: bool = True


class HistoryEntry(BaseModel):
    track_id: str
    played_at: int  # unix ms
    listened_ms: int = Field(ge=0)
    skipped: bool = False


class HistoryIn(BaseModel):
    entries: List[HistoryEntry] = Field(max_length=1000)


class PlaylistIn(BaseModel):
    name: str = Field(min_length=1, max_length=200)
    description: Optional[str] = None
    track_ids: List[str] = Field(default_factory=list, max_length=20000)


# ---------- фабрика приложения ----------
def create_app(cfg: dict) -> FastAPI:
    data_dir = Path(cfg["data_dir"])
    data_dir.mkdir(parents=True, exist_ok=True)
    db_path = data_dir / "wave.db"
    cover_dir = data_dir / "covers"
    music_dir = Path(cfg["music_dir"])
    init_db(db_path)
    scanner = Scanner(str(music_dir), str(db_path))
    limiter = LoginLimiter()

    @asynccontextmanager
    async def lifespan(app: FastAPI):
        scanner.start()
        stop = threading.Event()

        def periodic():
            interval = max(1, int(cfg.get("scan_interval_minutes", 10))) * 60
            while not stop.wait(interval):
                scanner.start()

        threading.Thread(target=periodic, daemon=True).start()
        yield
        stop.set()

    app = FastAPI(title=cfg.get("name", "Wave Server"), version=__version__, lifespan=lifespan)
    app.state.cfg = cfg
    app.state.scanner = scanner

    # ---------- зависимости ----------
    def get_conn():
        conn = connect(db_path)
        try:
            yield conn
        finally:
            conn.close()

    def current_user(request: Request, conn=Depends(get_conn)):
        h = request.headers.get("authorization", "")
        if not h.lower().startswith("bearer "):
            raise HTTPException(401, "Требуется вход")
        row = conn.execute(
            "SELECT u.* FROM sessions s JOIN users u ON u.id = s.user_id WHERE s.token_hash=? AND s.created_at>?",
            (token_hash(h[7:].strip()), int(time.time()) - SESSION_TTL),
        ).fetchone()
        if row is None:
            raise HTTPException(401, "Сессия недействительна, войдите снова")
        return row

    def track_json(r) -> dict:
        return {
            "id": r["id"], "title": r["title"], "artist": r["artist"], "album": r["album"],
            "genre": r["genre"], "year": r["year"], "duration_ms": r["duration_ms"],
            "size": r["size"], "updated_at": r["mtime"], "artist_id": r["artist_id"],
        }

    def make_session(conn, user_id: int, device: Optional[str]) -> str:
        token = new_token()
        conn.execute("INSERT INTO sessions(token_hash,user_id,created_at,device) VALUES(?,?,?,?)",
                     (token_hash(token), user_id, int(time.time()), (device or "")[:80]))
        conn.commit()
        return token

    # ---------- открытые ----------
    @app.get("/api/ping")
    def ping(conn=Depends(get_conn)):
        users = conn.execute("SELECT COUNT(*) FROM users").fetchone()[0]
        return {"name": cfg.get("name", "Wave Server"), "version": __version__, "has_users": users > 0}

    @app.post("/api/auth/register")
    def register(body: RegisterIn, request: Request, conn=Depends(get_conn)):
        conn.execute("BEGIN IMMEDIATE")
        count = conn.execute("SELECT COUNT(*) FROM users").fetchone()[0]
        if count > 0 and not hmac.compare_digest(body.invite_code or "", cfg["invite_code"]):
            raise HTTPException(403, "Нужен верный код приглашения")
        if conn.execute("SELECT 1 FROM users WHERE username=?", (body.username,)).fetchone():
            raise HTTPException(409, "Это имя уже занято")
        cur = conn.execute(
            "INSERT INTO users(username,password_hash,is_admin,created_at) VALUES(?,?,?,?)",
            (body.username, hash_password(body.password), 1 if count == 0 else 0, int(time.time())),
        )
        conn.commit()
        token = make_session(conn, cur.lastrowid, body.device)
        return {"token": token, "username": body.username, "is_admin": count == 0}

    @app.post("/api/auth/login")
    def login(body: LoginIn, request: Request, conn=Depends(get_conn)):
        ip = request.client.host if request.client else "?"
        if limiter.blocked(ip):
            raise HTTPException(429, "Слишком много попыток, подождите несколько минут")
        row = conn.execute("SELECT * FROM users WHERE username=?", (body.username,)).fetchone()
        if row is None or not verify_password(body.password, row["password_hash"]):
            limiter.fail(ip)
            raise HTTPException(401, "Неверное имя или пароль")
        limiter.reset(ip)
        return {"token": make_session(conn, row["id"], body.device), "username": row["username"],
                "is_admin": bool(row["is_admin"])}

    # ---------- аккаунт ----------
    @app.post("/api/auth/logout")
    def logout(request: Request, user=Depends(current_user), conn=Depends(get_conn)):
        conn.execute("DELETE FROM sessions WHERE token_hash=?", (token_hash(request.headers["authorization"][7:].strip()),))
        conn.commit()
        return {"ok": True}

    @app.get("/api/me")
    def me(user=Depends(current_user)):
        return {"username": user["username"], "is_admin": bool(user["is_admin"])}

    # ---------- каталог ----------
    @app.get("/api/tracks")
    def tracks(limit: int = 5000, offset: int = 0, updated_since: int = 0,
               user=Depends(current_user), conn=Depends(get_conn)):
        limit = max(1, min(limit, 20000))
        rows = conn.execute("SELECT * FROM tracks WHERE mtime>=? ORDER BY path LIMIT ? OFFSET ?",
                            (updated_since, limit, max(0, offset))).fetchall()
        total = conn.execute("SELECT COUNT(*) FROM tracks").fetchone()[0]
        return {"total": total, "tracks": [track_json(r) for r in rows]}

    @app.get("/api/tracks/ids")
    def track_ids(user=Depends(current_user), conn=Depends(get_conn)):
        return {"ids": [r["id"] for r in conn.execute("SELECT id FROM tracks")]}

    @app.get("/api/search")
    def search(q: str, limit: int = 50, user=Depends(current_user), conn=Depends(get_conn)):
        q = q.strip().lower()
        if not q:
            return {"tracks": []}
        rows = conn.execute("SELECT * FROM tracks WHERE search LIKE ? ORDER BY title LIMIT ?",
                            (f"%{q}%", max(1, min(limit, 200)))).fetchall()
        return {"tracks": [track_json(r) for r in rows]}

    def _track_path(conn, tid: str):
        row = conn.execute("SELECT * FROM tracks WHERE id=?", (tid,)).fetchone()
        if row is None:
            raise HTTPException(404, "Трек не найден")
        path = (music_dir / row["path"]).resolve()
        if music_dir.resolve() not in path.parents or not path.is_file():
            raise HTTPException(404, "Файл недоступен")
        return row, path

    def admin(user=Depends(current_user)):
        if not user["is_admin"]:
            raise HTTPException(403, "Только администратор")
        return user

    from .catalog import register_catalog
    from .accounts import register_accounts
    register_catalog(app, get_conn, current_user, admin, _track_path, data_dir, music_dir)
    register_accounts(app, get_conn, current_user, admin, cfg, scanner)

    @app.get("/api/tracks/{tid}/stream")
    def stream(tid: str, request: Request, kbps: int = 0, user=Depends(current_user), conn=Depends(get_conn)):
        row, original = _track_path(conn, tid)
        path = rendition(data_dir, original, row, kbps)
        size = path.stat().st_size
        start, end, status = 0, size - 1, 200
        rng = request.headers.get("range")
        if rng:
            m = re.match(r"^bytes=(\d*)-(\d*)$", rng.strip())
            if not m or (m.group(1) == "" and m.group(2) == ""):
                raise HTTPException(416, headers={"Content-Range": f"bytes */{size}"})
            s, e = m.groups()
            if s == "":
                start = max(size - int(e), 0)
            else:
                start = int(s)
                end = min(int(e), size - 1) if e else size - 1
            if start > end or start >= size:
                raise HTTPException(416, headers={"Content-Range": f"bytes */{size}"})
            status = 206
        length = end - start + 1

        def gen():
            with open(path, "rb") as f:
                f.seek(start)
                remaining = length
                while remaining > 0:
                    chunk = f.read(min(65536, remaining))
                    if not chunk:
                        break
                    remaining -= len(chunk)
                    yield chunk

        headers = {"Accept-Ranges": "bytes", "Content-Length": str(length)}
        if status == 206:
            headers["Content-Range"] = f"bytes {start}-{end}/{size}"
        return StreamingResponse(gen(), status_code=status, media_type=("audio/mpeg" if path != original else row["mime"]), headers=headers)

    @app.get("/api/tracks/{tid}/cover")
    def cover(tid: str, user=Depends(current_user), conn=Depends(get_conn)):
        _, path = _track_path(conn, tid)
        data = get_cover(path, cover_dir, tid)
        if data is None:
            raise HTTPException(404, "Обложки нет")
        return Response(data, media_type="image/jpeg", headers={"Cache-Control": "private, max-age=86400"})

    @app.post("/api/scan")
    def scan(user=Depends(current_user)):
        if not user["is_admin"]:
            raise HTTPException(403, "Только администратор")
        return {"started": scanner.start()}

    @app.get("/api/scan/status")
    def scan_status(user=Depends(current_user)):
        return scanner.status

    # ---------- лайки ----------
    @app.get("/api/likes")
    def likes(user=Depends(current_user), conn=Depends(get_conn)):
        rows = conn.execute("SELECT track_id, liked, at FROM likes WHERE user_id=?", (user["id"],)).fetchall()
        return {"likes": [{"track_id": r["track_id"], "liked": bool(r["liked"]), "at": r["at"]} for r in rows]}

    @app.put("/api/likes/{tid}")
    def put_like(tid: str, body: LikeIn, user=Depends(current_user), conn=Depends(get_conn)):
        conn.execute(
            "INSERT INTO likes(user_id,track_id,liked,at) VALUES(?,?,?,?) "
            "ON CONFLICT(user_id,track_id) DO UPDATE SET liked=excluded.liked, at=excluded.at",
            (user["id"], tid, 1 if body.liked else 0, int(time.time() * 1000)))
        conn.commit()
        return {"ok": True}

    @app.delete("/api/likes/{tid}")
    def delete_like(tid: str, user=Depends(current_user), conn=Depends(get_conn)):
        conn.execute("DELETE FROM likes WHERE user_id=? AND track_id=?", (user["id"], tid))
        conn.commit()
        return {"ok": True}

    # ---------- история ----------
    @app.post("/api/history")
    def add_history(body: HistoryIn, user=Depends(current_user), conn=Depends(get_conn)):
        conn.executemany(
            "INSERT OR IGNORE INTO history(user_id,track_id,played_at,listened_ms,skipped) VALUES(?,?,?,?,?)",
            [(user["id"], e.track_id, e.played_at, e.listened_ms, 1 if e.skipped else 0) for e in body.entries])
        conn.commit()
        return {"ok": True, "received": len(body.entries)}

    @app.get("/api/history/stats")
    def history_stats(user=Depends(current_user), conn=Depends(get_conn)):
        rows = conn.execute(
            "SELECT track_id, COUNT(*) plays, SUM(skipped) skips, SUM(listened_ms) listened_ms, MAX(played_at) last_played "
            "FROM history WHERE user_id=? GROUP BY track_id", (user["id"],)).fetchall()
        return {"stats": [dict(r) for r in rows]}

    @app.get("/api/history/recent")
    def history_recent(limit: int = 100, user=Depends(current_user), conn=Depends(get_conn)):
        rows = conn.execute(
            "SELECT track_id, played_at, listened_ms, skipped FROM history WHERE user_id=? ORDER BY played_at DESC LIMIT ?",
            (user["id"], max(1, min(limit, 1000)))).fetchall()
        return {"history": [dict(r) for r in rows]}

    @app.delete("/api/history")
    def clear_history(user=Depends(current_user), conn=Depends(get_conn)):
        conn.execute("DELETE FROM history WHERE user_id=?", (user["id"],))
        conn.commit()
        return {"ok": True}

    # ---------- плейлисты ----------
    def _playlist_json(conn, p) -> dict:
        ids = [r["track_id"] for r in conn.execute(
            "SELECT track_id FROM playlist_tracks WHERE playlist_id=? ORDER BY position", (p["id"],))]
        return {"id": p["id"], "name": p["name"], "description": p["description"],
                "updated_at": p["updated_at"], "track_ids": ids}

    @app.get("/api/playlists")
    def playlists(user=Depends(current_user), conn=Depends(get_conn)):
        rows = conn.execute("SELECT * FROM playlists WHERE user_id=? ORDER BY created_at DESC", (user["id"],)).fetchall()
        return {"playlists": [_playlist_json(conn, p) for p in rows]}

    @app.put("/api/playlists/{pid}")
    def put_playlist(pid: str, body: PlaylistIn, user=Depends(current_user), conn=Depends(get_conn)):
        """Создаёт или полностью обновляет плейлист (id задаёт клиент)."""
        now = int(time.time() * 1000)
        existing = conn.execute("SELECT user_id FROM playlists WHERE id=?", (pid,)).fetchone()
        if existing and existing["user_id"] != user["id"]:
            raise HTTPException(404, "Плейлист не найден")
        if existing:
            conn.execute("UPDATE playlists SET name=?, description=?, updated_at=? WHERE id=?",
                         (body.name, body.description, now, pid))
        else:
            conn.execute("INSERT INTO playlists(id,user_id,name,description,created_at,updated_at) VALUES(?,?,?,?,?,?)",
                         (pid, user["id"], body.name, body.description, now, now))
        conn.execute("DELETE FROM playlist_tracks WHERE playlist_id=?", (pid,))
        seen, pos = set(), 0
        for t in body.track_ids:
            if t in seen:
                continue
            seen.add(t)
            conn.execute("INSERT INTO playlist_tracks(playlist_id,track_id,position) VALUES(?,?,?)", (pid, t, pos))
            pos += 1
        conn.commit()
        return _playlist_json(conn, conn.execute("SELECT * FROM playlists WHERE id=?", (pid,)).fetchone())

    @app.delete("/api/playlists/{pid}")
    def delete_playlist(pid: str, user=Depends(current_user), conn=Depends(get_conn)):
        conn.execute("DELETE FROM playlists WHERE id=? AND user_id=?", (pid, user["id"]))
        conn.commit()
        return {"ok": True}

    return app
