"""Ограниченный кэш MP3 для собственных файлов из локального каталога."""
import shutil
import subprocess
import tempfile
import threading
from pathlib import Path

_lock = threading.Lock()
_LIMIT = 1024 ** 3


def rendition(data_dir, path, row, kbps):
    if kbps not in (128, 192) or not shutil.which("ffmpeg"):
        return path
    if row["duration_ms"] and row["size"] * 8 / row["duration_ms"] <= kbps:
        return path
    if not _lock.acquire(timeout=8):
        # Не подменяем уже начатую загрузку другим форматом.
        from fastapi import HTTPException
        raise HTTPException(503, "Сервер занят, попробуйте ещё раз")
    try:
        cache = data_dir / "quality"
        cache.mkdir(exist_ok=True)
        output = cache / f"{row['id']}-{path.stat().st_mtime_ns}-{kbps}.mp3"
        if output.is_file():
            output.touch()
            return output
        with tempfile.TemporaryDirectory(dir=cache) as tmp:
            part = Path(tmp) / "track.mp3"
            subprocess.run(["ffmpeg", "-nostdin", "-v", "error", "-protocol_whitelist", "file",
                            "-i", str(path), "-map", "0:a:0", "-vn", "-c:a", "libmp3lame",
                            "-b:a", f"{kbps}k", "-map_metadata", "-1", str(part)],
                           check=True, timeout=17, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            if not 0 < part.stat().st_size <= _LIMIT:
                return path
            part.replace(output)
        total = output.stat().st_size
        others = (p for p in cache.glob("*.mp3") if p != output)
        for item in sorted(others, key=lambda p: p.stat().st_mtime_ns, reverse=True):
            total += item.stat().st_size
            if total > _LIMIT:
                try:
                    item.unlink()
                except OSError:
                    pass
        return output
    except (OSError, subprocess.SubprocessError):
        return path
    finally:
        _lock.release()
