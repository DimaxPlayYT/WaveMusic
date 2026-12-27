import json
import os
import secrets
from pathlib import Path

BASE_DIR = Path(__file__).resolve().parent.parent
DEFAULT_CONFIG_PATH = BASE_DIR / "config.json"


def load_config(path=None, interactive=False) -> dict:
    """Читает config.json. При первом запуске спрашивает папку с музыкой и создаёт файл."""
    path = Path(path or os.environ.get("WAVE_CONFIG") or DEFAULT_CONFIG_PATH)
    if path.exists():
        cfg = json.loads(path.read_text(encoding="utf-8"))
    else:
        if not interactive:
            raise SystemExit(f"Нет файла настроек: {path}")
        print("Первый запуск Wave Server.")
        music_dir = ""
        while not music_dir or not Path(music_dir).is_dir():
            music_dir = input("Путь к папке с музыкой (например D:\\Music): ").strip().strip('"')
            if music_dir and not Path(music_dir).is_dir():
                print("Такой папки нет, попробуйте ещё раз.")
        cfg = {"music_dir": music_dir}

    cfg.setdefault("host", "0.0.0.0")
    cfg.setdefault("port", 8000)
    cfg.setdefault("scan_interval_minutes", 10)
    cfg.setdefault("name", "Wave Server")
    cfg.setdefault("data_dir", str(BASE_DIR / "data"))
    if "invite_code" not in cfg:
        # код нужен, чтобы зарегистрировать второго и последующих пользователей
        cfg["invite_code"] = secrets.token_urlsafe(9)
    path.write_text(json.dumps(cfg, ensure_ascii=False, indent=2), encoding="utf-8")
    cfg["_config_file"] = str(path)
    return cfg
