import sqlite3
from pathlib import Path

SCHEMA = """
CREATE TABLE IF NOT EXISTS artists(
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL UNIQUE, bio TEXT, image_version INTEGER, updated_at INTEGER NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS wave_aliases(
    alias TEXT PRIMARY KEY, artist_id INTEGER NOT NULL REFERENCES artists(id) ON DELETE CASCADE
);
CREATE TABLE IF NOT EXISTS wave_edits(
    track_id TEXT PRIMARY KEY, title TEXT NOT NULL, artist TEXT, album TEXT
);

CREATE TABLE IF NOT EXISTS users(
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    username TEXT NOT NULL UNIQUE COLLATE NOCASE,
    password_hash TEXT NOT NULL,
    is_admin INTEGER NOT NULL DEFAULT 0,
    created_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS sessions(
    token_hash TEXT PRIMARY KEY,
    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at INTEGER NOT NULL,
    device TEXT
);
CREATE TABLE IF NOT EXISTS tracks(
    id TEXT PRIMARY KEY,
    path TEXT NOT NULL UNIQUE,
    title TEXT NOT NULL,
    artist TEXT,
    album TEXT,
    genre TEXT,
    year INTEGER,
    duration_ms INTEGER,
    size INTEGER NOT NULL,
    mtime INTEGER NOT NULL,
    mime TEXT NOT NULL,
    search TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS likes(
    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    track_id TEXT NOT NULL,
    liked INTEGER NOT NULL,
    at INTEGER NOT NULL,
    PRIMARY KEY(user_id, track_id)
);
CREATE TABLE IF NOT EXISTS history(
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    track_id TEXT NOT NULL,
    played_at INTEGER NOT NULL,
    listened_ms INTEGER NOT NULL,
    skipped INTEGER NOT NULL,
    UNIQUE(user_id, track_id, played_at)
);
CREATE INDEX IF NOT EXISTS idx_history_user ON history(user_id, played_at);
CREATE TABLE IF NOT EXISTS playlists(
    id TEXT PRIMARY KEY,
    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    name TEXT NOT NULL,
    description TEXT,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS playlist_tracks(
    playlist_id TEXT NOT NULL REFERENCES playlists(id) ON DELETE CASCADE,
    track_id TEXT NOT NULL,
    position INTEGER NOT NULL,
    PRIMARY KEY(playlist_id, track_id)
);
"""


def connect(path) -> sqlite3.Connection:
    conn = sqlite3.connect(str(path), check_same_thread=False, timeout=30)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA journal_mode=WAL")
    conn.execute("PRAGMA foreign_keys=ON")
    return conn


def init_db(path) -> None:
    Path(path).parent.mkdir(parents=True, exist_ok=True)
    conn = connect(path)
    try:
        conn.executescript(SCHEMA)
        if "artist_id" not in {r["name"] for r in conn.execute("PRAGMA table_info(tracks)")}:
            conn.execute("ALTER TABLE tracks ADD COLUMN artist_id INTEGER")
        conn.execute("CREATE INDEX IF NOT EXISTS idx_artist_id ON tracks(artist_id)")
        from .catalog import link_artists
        link_artists(conn)
        conn.commit()
    finally:
        conn.close()
