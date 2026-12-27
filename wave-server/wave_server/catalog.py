"""Правки хранятся в каталоге. Оригинальные файлы пользователя не меняются."""
import io
import time
from typing import Optional

from fastapi import Depends, HTTPException, Request
from fastapi.responses import FileResponse
from PIL import Image, ImageOps
from pydantic import BaseModel, Field


def clock():
    return time.time_ns() // 1_000_000


def link_artists(db):
    known = {row["name"].strip().casefold(): row["id"] for row in db.execute("SELECT id,name FROM artists")}
    known.update({r["alias"]: r["artist_id"] for r in db.execute("SELECT * FROM wave_aliases")})
    rows = db.execute("""SELECT t.id, t.title, t.artist, t.album, e.track_id, e.title AS edited,
                         e.artist AS singer, e.album AS record FROM tracks t
                         LEFT JOIN wave_edits e ON t.id=e.track_id WHERE t.artist_id IS NULL""").fetchall()
    for row in rows:
        title, artist, album = ((row["edited"], row["singer"], row["record"]) if row["track_id"]
                                else (row["title"], row["artist"], row["album"]))
        artist = artist.strip() if artist else None
        aid = None
        if artist:
            key = artist.casefold()
            if key not in known:
                known[key] = db.execute("INSERT INTO artists(name,updated_at) VALUES(?,?)",
                                        (artist, clock())).lastrowid
            aid = known[key]
            artist = db.execute("SELECT name FROM artists WHERE id=?", (aid,)).fetchone()[0]
        search = " ".join(x for x in (title, artist, album) if x).lower()
        db.execute("UPDATE tracks SET title=?,artist=?,album=?,artist_id=?,search=? WHERE id=?",
                   (title, artist, album, aid, search, row["id"]))


class TrackEdit(BaseModel):
    title: str = Field(min_length=1, max_length=500)
    artist: str = Field(default="", max_length=500)
    album: str = Field(default="", max_length=500)


class EditArtist(BaseModel):
    name: Optional[str] = Field(default=None, max_length=500)
    bio: Optional[str] = Field(default=None, max_length=12000)


class Merge(BaseModel):
    into_id: int


def register_catalog(app, get_conn, current_user, admin, track_path, data_dir, music_dir):
    portraits = data_dir / "artists"
    portraits.mkdir(exist_ok=True)

    def get_artist(db, aid):
        row = db.execute("SELECT * FROM artists WHERE id=?", (aid,)).fetchone()
        if row is None:
            raise HTTPException(404, "Исполнитель не найден")
        return row

    @app.get("/api/tracks/{tid}/lyrics")
    def lyrics(tid: str, user=Depends(current_user), conn=Depends(get_conn)):
        _, path = track_path(conn, tid)
        side = path.with_suffix(".lrc").resolve()
        if music_dir.resolve() not in side.parents or not side.is_file():
            raise HTTPException(404, "Нет LRC рядом с записью")
        if side.stat().st_size > 262144:
            raise HTTPException(413, "Файл больше 256 КБ")
        try:
            return {"text": side.read_text(encoding="utf-8-sig")}
        except UnicodeError:
            raise HTTPException(422, "Нужен LRC в UTF-8")

    @app.put("/api/admin/tracks/{tid}")
    def edit(tid: str, body: TrackEdit, user=Depends(admin), conn=Depends(get_conn)):
        track_path(conn, tid)
        if not body.title.strip():
            raise HTTPException(422, "Название не может быть пустым")
        conn.execute("INSERT OR REPLACE INTO wave_edits VALUES(?,?,?,?)",
                     (tid, body.title.strip(), body.artist.strip() or None, body.album.strip() or None))
        conn.execute("UPDATE tracks SET artist_id=NULL WHERE id=?", (tid,))
        link_artists(conn)
        conn.commit()
        return {"ok": True}

    @app.get("/api/artists")
    def artists(user=Depends(current_user), conn=Depends(get_conn)):
        rows = conn.execute("""SELECT a.id, a.name, a.bio, a.image_version, COUNT(*) AS track_count
            FROM artists a JOIN tracks t ON t.artist_id=a.id GROUP BY a.id ORDER BY a.name""")
        return {"artists": [dict(row) for row in rows]}

    def retag(db, old_id, new_id, name):
        rows = db.execute("SELECT id,title,album FROM tracks WHERE artist_id=?", (old_id,)).fetchall()
        for row in rows:
            search = " ".join(x for x in (row["title"], name, row["album"]) if x).lower()
            db.execute("UPDATE tracks SET artist_id=?,artist=?,search=? WHERE id=?",
                       (new_id, name, search, row["id"]))
        db.execute("UPDATE wave_aliases SET artist_id=? WHERE artist_id=?", (new_id, old_id))

    @app.put("/api/admin/artists/{aid}")
    def update(aid: int, body: EditArtist, user=Depends(admin), conn=Depends(get_conn)):
        old = get_artist(conn, aid)
        name = (body.name or "").strip() or old["name"]
        if any(r["id"] != aid and r["name"].casefold() == name.casefold()
               for r in conn.execute("SELECT id,name FROM artists")):
            raise HTTPException(409, "Имя занято. Используйте объединение.")
        conn.execute("UPDATE artists SET name=?,bio=?,updated_at=? WHERE id=?",
                     (name, old["bio"] if body.bio is None else body.bio, clock(), aid))
        conn.execute("INSERT OR REPLACE INTO wave_aliases VALUES(?,?)", (old["name"].casefold(), aid))
        retag(conn, aid, aid, name)
        conn.commit()
        return {"ok": True}

    @app.post("/api/admin/artists/{aid}/merge")
    def merge(aid: int, body: Merge, user=Depends(admin), conn=Depends(get_conn)):
        if aid == body.into_id:
            raise HTTPException(400, "Укажите другого исполнителя")
        old, dest = get_artist(conn, aid), get_artist(conn, body.into_id)
        conn.execute("INSERT OR REPLACE INTO wave_aliases VALUES(?,?)", (old["name"].casefold(), dest["id"]))
        retag(conn, aid, dest["id"], dest["name"])
        conn.execute("DELETE FROM artists WHERE id=?", (aid,))
        conn.commit()
        return {"ok": True}

    @app.get("/api/artists/{aid}/image")
    def image(aid: int, user=Depends(current_user), conn=Depends(get_conn)):
        row = get_artist(conn, aid)
        pic = portraits / f"{aid}.jpg"
        if not row["image_version"] or not pic.is_file():
            raise HTTPException(404, "Нет фотографии")
        return FileResponse(pic, media_type="image/jpeg")

    @app.post("/api/admin/artists/{aid}/image")
    async def upload(aid: int, request: Request, user=Depends(admin), conn=Depends(get_conn)):
        get_artist(conn, aid)
        data = bytearray()
        async for chunk in request.stream():
            if len(data) + len(chunk) > 8 * 1024**2:
                raise HTTPException(413, "До 8 МБ")
            data.extend(chunk)
        try:
            with Image.open(io.BytesIO(data)) as source:
                if source.width * source.height > 24000000:
                    raise ValueError()
                pic = ImageOps.exif_transpose(source).convert("RGB")
                pic.thumbnail((900, 900))
                pic.save(portraits / f"{aid}.jpg", "JPEG", quality=88)
        except (OSError, ValueError, Image.DecompressionBombError):
            raise HTTPException(422, "Проверьте файл фотографии")
        conn.execute("UPDATE artists SET image_version=? WHERE id=?", (clock(), aid))
        conn.commit()
        return {"ok": True}

    @app.delete("/api/admin/artists/{aid}/image")
    def clear_image(aid: int, user=Depends(admin), conn=Depends(get_conn)):
        get_artist(conn, aid)
        (portraits / f"{aid}.jpg").unlink(missing_ok=True)
        conn.execute("UPDATE artists SET image_version=NULL WHERE id=?", (aid,))
        conn.commit()
        return {"ok": True}
