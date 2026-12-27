import math
import struct
import tempfile
import time
import wave
from pathlib import Path

from fastapi.testclient import TestClient

from wave_server.main import create_app
from wave_server.scanner import fix_mojibake


def make_wav(path: Path, seconds=1.0):
    path.parent.mkdir(parents=True, exist_ok=True)
    with wave.open(str(path), "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(8000)
        n = int(8000 * seconds)
        w.writeframes(b"".join(struct.pack("<h", int(12000 * math.sin(i / 10))) for i in range(n)))


def test_everything():
    tmp = Path(tempfile.mkdtemp())
    music = tmp / "music"
    make_wav(music / "Михаил Круг - Владимирский централ.wav")
    make_wav(music / "Альбом" / "plain_track.wav", 2.0)
    cfg = {"music_dir": str(music), "data_dir": str(tmp / "data"), "invite_code": "INV123",
           "name": "Test", "scan_interval_minutes": 10}
    app = create_app(cfg)
    with TestClient(app) as c:
        for _ in range(50):
            if not c.get("/api/ping").json().get("x") and not app.state.scanner.status["running"]:
                break
            time.sleep(0.1)
        assert c.get("/api/ping").json()["has_users"] is False
        assert c.get("/api/tracks").status_code == 401

        # регистрация: первый — админ, второй только по коду
        r = c.post("/api/auth/register", json={"username": "gleb", "password": "secret1"})
        assert r.status_code == 200 and r.json()["is_admin"] is True
        tok = r.json()["token"]
        H = {"Authorization": f"Bearer {tok}"}
        assert c.post("/api/auth/register", json={"username": "x_user", "password": "secret1"}).status_code == 403
        r2 = c.post("/api/auth/register", json={"username": "friend", "password": "secret1", "invite_code": "INV123"})
        assert r2.status_code == 200 and r2.json()["is_admin"] is False
        assert c.post("/api/auth/login", json={"username": "gleb", "password": "bad"}).status_code == 401
        assert c.post("/api/auth/login", json={"username": "GLEB", "password": "secret1"}).status_code == 200

        # каталог
        d = c.get("/api/tracks", headers=H).json()
        assert d["total"] == 2, d
        by_title = {t["title"]: t for t in d["tracks"]}
        krug = by_title["Владимирский централ"]
        assert krug["artist"] == "Михаил Круг"
        assert krug["duration_ms"] and 900 < krug["duration_ms"] < 1100
        assert c.get("/api/search", params={"q": "КРУГ"}, headers=H).json()["tracks"][0]["id"] == krug["id"]

        # стриминг и Range
        full = c.get(f"/api/tracks/{krug['id']}/stream", headers=H)
        assert full.status_code == 200 and full.headers["accept-ranges"] == "bytes"
        size = len(full.content)
        part = c.get(f"/api/tracks/{krug['id']}/stream", headers={**H, "Range": "bytes=100-199"})
        assert part.status_code == 206 and len(part.content) == 100
        assert part.headers["content-range"] == f"bytes 100-199/{size}"
        assert part.content == full.content[100:200]
        tail = c.get(f"/api/tracks/{krug['id']}/stream", headers={**H, "Range": "bytes=-50"})
        assert tail.status_code == 206 and tail.content == full.content[-50:]
        assert c.get(f"/api/tracks/{krug['id']}/stream", headers={**H, "Range": "bytes=999999-"}).status_code == 416
        assert c.get(f"/api/tracks/{krug['id']}/stream").status_code == 401
        assert c.get("/api/tracks/nope/stream", headers=H).status_code == 404
        assert c.get(f"/api/tracks/{krug['id']}/cover", headers=H).status_code == 404

        # лайки — у каждого пользователя свои
        assert c.put(f"/api/likes/{krug['id']}", json={"liked": True}, headers=H).status_code == 200
        assert c.get("/api/likes", headers=H).json()["likes"][0]["liked"] is True
        H2 = {"Authorization": f"Bearer {r2.json()['token']}"}
        assert c.get("/api/likes", headers=H2).json()["likes"] == []

        # история и статистика, повтор не дублируется
        e = {"track_id": krug["id"], "played_at": 1000, "listened_ms": 5000, "skipped": False}
        c.post("/api/history", json={"entries": [e, {**e, "played_at": 2000, "skipped": True}]}, headers=H)
        c.post("/api/history", json={"entries": [e]}, headers=H)
        st = c.get("/api/history/stats", headers=H).json()["stats"][0]
        assert st["plays"] == 2 and st["skips"] == 1 and st["last_played"] == 2000

        # плейлисты: порядок, дубликаты, чужой плейлист
        ids = [t["id"] for t in d["tracks"]]
        p = c.put("/api/playlists/pl-1", json={"name": "Мой", "track_ids": ids[::-1] + [ids[0]]}, headers=H).json()
        assert p["track_ids"] == ids[::-1]
        assert c.put("/api/playlists/pl-1", json={"name": "Чужой"}, headers=H2).status_code == 404
        assert len(c.get("/api/playlists", headers=H).json()["playlists"]) == 1
        assert c.get("/api/playlists", headers=H2).json()["playlists"] == []
        c.delete("/api/playlists/pl-1", headers=H)
        assert c.get("/api/playlists", headers=H).json()["playlists"] == []

        # пересканирование: удалённый файл пропадает, лайк на месте, новый файл появляется
        (music / "Альбом" / "plain_track.wav").unlink()
        make_wav(music / "new_song.wav")
        assert c.post("/api/scan", headers=H).json()["started"] is True
        assert c.post("/api/scan", headers=H2).status_code == 403
        for _ in range(50):
            if not app.state.scanner.status["running"]:
                break
            time.sleep(0.1)
        titles = {t["title"] for t in c.get("/api/tracks", headers=H).json()["tracks"]}
        assert titles == {"Владимирский централ", "new_song"}, titles
        assert len(c.get("/api/likes", headers=H).json()["likes"]) == 1

        # выход
        assert c.post("/api/auth/logout", headers=H).status_code == 200
        assert c.get("/api/me", headers=H).status_code == 401


def test_mojibake():
    garbled = "Михаил Круг".encode("cp1251").decode("latin-1")
    assert fix_mojibake(garbled) == "Михаил Круг"
    assert fix_mojibake("Beyoncé") == "Beyoncé"
    assert fix_mojibake("Mötley Crüe") == "Mötley Crüe"
    assert fix_mojibake("Михаил Круг") == "Михаил Круг"


def test_account_catalog_and_lyrics(tmp_path):
    music = tmp_path / "music"
    wav = music / "Singer - Track.wav"
    make_wav(wav)
    wav.with_suffix(".lrc").write_text("[00:00.5]line", encoding="utf-8")
    app = create_app({"music_dir": str(music), "data_dir": str(tmp_path / "data"), "invite_code": "hello"})
    with TestClient(app) as c:
        def register(name):
            res = c.post("/api/auth/register", json=dict(username=name, password="sample1", invite_code="hello"))
            return {"Authorization": "Bearer " + res.json()["token"]}
        root, guest = register("owner"), register("guest")
        for _ in range(100):
            tracks = c.get("/api/tracks", headers=guest).json()["tracks"]
            if tracks:
                break
            time.sleep(.03)
        track = tracks[0]
        tid, aid = track["id"], track["artist_id"]
        assert c.get("/api/artists", headers=guest).json()["artists"][0]["id"] == aid
        assert c.get(f"/api/tracks/{tid}/lyrics").status_code == 401
        assert c.get(f"/api/tracks/{tid}/lyrics", headers=guest).json()["text"].endswith("line")
        assert c.get("/api/admin/users", headers=guest).status_code == 403
        assert c.get("/api/admin/stats", headers=root).json()["users"] == 2
        assert c.delete("/api/admin/users/1", headers=root).status_code == 400
        path = f"/api/admin/tracks/{tid}"
        body = dict(title="Update", artist="Other", album="Sky")
        assert c.put(path, headers=guest, json=body).status_code == 403
        assert c.put(path, headers=root, json=body).status_code == 200
        assert c.get("/api/search?q=update", headers=guest).json()["tracks"][0]["id"] == tid
        assert wav.exists()
        assert c.post("/api/auth/logout_all", headers=guest).status_code == 200
        assert c.get("/api/me", headers=guest).status_code == 401


def test_quality_fallback_and_cache(tmp_path, monkeypatch):
    from wave_server import quality
    original = tmp_path / "file.wav"
    make_wav(original)
    row = dict(size=100000, duration_ms=1000, id="abcd")
    monkeypatch.setattr(quality.shutil, "which", lambda _: None)
    assert quality.rendition(tmp_path, original, row, 128) == original
    monkeypatch.setattr(quality.shutil, "which", lambda _: "ffmpeg")
    def encode(cmd, **kwargs):
        assert "128k" in cmd and str(original) in cmd
        Path(cmd[-1]).write_bytes(b"sample-output")
    monkeypatch.setattr(quality.subprocess, "run", encode)
    result = quality.rendition(tmp_path, original, row, 128)
    assert result != original and result.read_bytes() == b"sample-output"
    assert quality.rendition(tmp_path, original, row, 128) == result
    assert quality.rendition(tmp_path, original, row, 0) == original


def test_upgrade_preserves_rows_and_can_repeat(tmp_path):
    import sqlite3
    from wave_server.db import connect, init_db
    path = tmp_path / "old.db"
    with sqlite3.connect(path) as old:
        old.execute("""CREATE TABLE tracks(id TEXT PRIMARY KEY, path TEXT UNIQUE, title TEXT,
                     artist TEXT, album TEXT, genre TEXT, year INTEGER, duration_ms INTEGER,
                     size INTEGER, mtime INTEGER, mime TEXT, search TEXT)""")
        old.execute("INSERT INTO tracks(id,path,title,artist,search) VALUES('a','a.wav','Demo','Band','demo band')")
    init_db(path)
    db = connect(path)
    db.execute("INSERT INTO users VALUES(1,'demo','test',1,0)")
    db.execute("INSERT INTO likes VALUES(1,'a',1,1)")
    db.execute("INSERT INTO history VALUES(1,1,'a',2,1234,0)")
    db.commit()
    db.close()
    init_db(path)
    db = connect(path)
    assert db.execute("SELECT name FROM artists JOIN tracks ON tracks.artist_id=artists.id").fetchone()[0] == "Band"
    assert db.execute("SELECT liked FROM likes WHERE track_id='a'").fetchone()[0] == 1
    assert db.execute("SELECT listened_ms FROM history WHERE track_id='a'").fetchone()[0] == 1234
    db.close()
