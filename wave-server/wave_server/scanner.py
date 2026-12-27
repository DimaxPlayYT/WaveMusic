import hashlib
import io
import mimetypes
import re
import threading
import time
from pathlib import Path
from typing import Optional

import mutagen

from .db import connect

try:
    from PIL import Image
except Exception:  # Pillow необязателен
    Image = None

AUDIO_EXT = {".mp3", ".flac", ".wav", ".m4a", ".aac", ".ogg", ".opus"}
MIME = {
    ".mp3": "audio/mpeg", ".flac": "audio/flac", ".wav": "audio/wav", ".m4a": "audio/mp4",
    ".aac": "audio/aac", ".ogg": "audio/ogg", ".opus": "audio/ogg",
}
COVER_NAMES = ["cover", "folder", "front", "album", "artwork"]
COVER_EXT = [".jpg", ".jpeg", ".png"]


def track_id(rel_path: str) -> str:
    """Стабильный id: не меняется при пересканировании, поэтому лайки и плейлисты не теряются."""
    return hashlib.sha1(rel_path.encode("utf-8")).hexdigest()[:16]


def _has_cyr(s: str) -> bool:
    return any("\u0400" <= c <= "\u04ff" for c in s)


def fix_mojibake(s: Optional[str]) -> Optional[str]:
    """Старые mp3 часто хранят теги в cp1251, а читаются как latin-1: «Ìèõàèë Êðóã» → «Михаил Круг»."""
    if not s or _has_cyr(s):
        return s
    high = sum(1 for c in s if "\u0080" <= c <= "\u00ff")
    letters = sum(1 for c in s if c.isalpha())
    if high < 2 or letters == 0 or high / letters < 0.5:
        return s
    try:
        fixed = s.encode("latin-1").decode("cp1251")
    except Exception:
        return s
    return fixed if _has_cyr(fixed) else s


def _first(tags, key) -> Optional[str]:
    try:
        v = tags.get(key)
    except Exception:
        return None
    if not v:
        return None
    s = str(v[0]).strip() if isinstance(v, (list, tuple)) else str(v).strip()
    return fix_mojibake(s) or None


def read_meta(path: Path) -> dict:
    title = artist = album = genre = None
    year = None
    duration_ms = None
    try:
        audio = mutagen.File(path, easy=True)
        if audio is not None:
            if audio.info is not None and getattr(audio.info, "length", None):
                duration_ms = int(audio.info.length * 1000)
            tags = audio.tags
            if tags is not None:
                title, artist = _first(tags, "title"), _first(tags, "artist")
                album, genre = _first(tags, "album"), _first(tags, "genre")
                d = _first(tags, "date")
                if d and re.match(r"\d{4}", d):
                    year = int(d[:4])
    except Exception:
        pass
    if not title:
        stem = path.stem
        m = re.match(r"^\s*(.+?)\s+[-–—]\s+(.+?)\s*$", stem)
        if m and not artist:
            artist, title = m.group(1).strip(), m.group(2).strip()
        else:
            title = stem
    return dict(title=title, artist=artist, album=album, genre=genre, year=year, duration_ms=duration_ms)


class Scanner:
    def __init__(self, music_dir: str, db_path: str):
        self.music_dir = Path(music_dir)
        self.db_path = db_path
        self.status = {"running": False, "done": 0, "total": 0, "added": 0, "removed": 0, "finished_at": None, "error": None}
        self._lock = threading.Lock()

    def start(self) -> bool:
        """Запускает сканирование в фоне. False, если уже идёт."""
        if not self._lock.acquire(blocking=False):
            return False
        threading.Thread(target=self._run, daemon=True).start()
        return True

    def _run(self):
        self.status.update(running=True, done=0, total=0, added=0, removed=0, error=None)
        conn = connect(self.db_path)
        try:
            if not self.music_dir.is_dir():
                raise RuntimeError(f"Папка с музыкой недоступна: {self.music_dir}")
            files = [p for p in self.music_dir.rglob("*") if p.is_file() and p.suffix.lower() in AUDIO_EXT]
            self.status["total"] = len(files)
            seen = set()
            for p in files:
                rel = p.relative_to(self.music_dir).as_posix()
                seen.add(rel)
                st = p.stat()
                row = conn.execute("SELECT size, mtime FROM tracks WHERE path=?", (rel,)).fetchone()
                if row and row["size"] == st.st_size and row["mtime"] == int(st.st_mtime):
                    self.status["done"] += 1
                    continue
                meta = read_meta(p)
                search = " ".join(x for x in (meta["title"], meta["artist"], meta["album"]) if x).lower()
                conn.execute(
                    """INSERT INTO tracks(id,path,title,artist,album,genre,year,duration_ms,size,mtime,mime,search)
                       VALUES(?,?,?,?,?,?,?,?,?,?,?,?)
                       ON CONFLICT(path) DO UPDATE SET title=excluded.title, artist=excluded.artist, artist_id=NULL,
                       album=excluded.album, genre=excluded.genre, year=excluded.year,
                       duration_ms=excluded.duration_ms, size=excluded.size, mtime=excluded.mtime,
                       mime=excluded.mime, search=excluded.search""",
                    (track_id(rel), rel, meta["title"], meta["artist"], meta["album"], meta["genre"], meta["year"],
                     meta["duration_ms"], st.st_size, int(st.st_mtime),
                     MIME.get(p.suffix.lower(), mimetypes.guess_type(p.name)[0] or "application/octet-stream"), search),
                )
                if not row:
                    self.status["added"] += 1
                self.status["done"] += 1
                if self.status["done"] % 200 == 0:
                    conn.commit()
            # удаляем из каталога файлы, которых больше нет на диске
            existing = [r["path"] for r in conn.execute("SELECT path FROM tracks")]
            for rel in existing:
                if rel not in seen:
                    conn.execute("DELETE FROM tracks WHERE path=?", (rel,))
                    self.status["removed"] += 1
            from .catalog import link_artists
            link_artists(conn)
            conn.commit()
            self.status["finished_at"] = int(time.time())
        except Exception as e:  # noqa: BLE001
            self.status["error"] = str(e)
        finally:
            conn.close()
            self.status["running"] = False
            self._lock.release()


# ---------- обложки ----------
def _embedded_picture(path: Path) -> Optional[bytes]:
    try:
        audio = mutagen.File(path)
        if audio is None:
            return None
        if hasattr(audio, "pictures") and audio.pictures:      # FLAC
            return audio.pictures[0].data
        tags = audio.tags
        if tags is None:
            return None
        if hasattr(tags, "getall"):                            # ID3 (mp3)
            apic = tags.getall("APIC")
            if apic:
                return apic[0].data
        if "covr" in tags:                                      # MP4/M4A
            return bytes(tags["covr"][0])
    except Exception:
        return None
    return None


def _folder_picture(path: Path) -> Optional[bytes]:
    for name in COVER_NAMES:
        for ext in COVER_EXT:
            for cand in (path.parent / f"{name}{ext}", path.parent / f"{name.capitalize()}{ext}"):
                if cand.is_file():
                    return cand.read_bytes()
    return None


def get_cover(path: Path, cache_dir: Path, tid: str) -> Optional[bytes]:
    """JPEG до 600 px. Кэшируется на диске."""
    cache_dir.mkdir(parents=True, exist_ok=True)
    cached = cache_dir / f"{tid}.jpg"
    if cached.exists():
        return cached.read_bytes()
    raw = _embedded_picture(path) or _folder_picture(path)
    if not raw:
        return None
    if Image is not None:
        try:
            img = Image.open(io.BytesIO(raw)).convert("RGB")
            img.thumbnail((600, 600))
            buf = io.BytesIO()
            img.save(buf, "JPEG", quality=85)
            raw = buf.getvalue()
        except Exception:
            pass
    cached.write_bytes(raw)
    return raw
