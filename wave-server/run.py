import socket

import uvicorn

from wave_server.config import load_config
from wave_server.main import create_app


def lan_ip() -> str:
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("10.255.255.255", 1))
        ip = s.getsockname()[0]
        s.close()
        return ip
    except Exception:
        return "127.0.0.1"


if __name__ == "__main__":
    cfg = load_config(interactive=True)
    tls = {}
    if cfg.get("ssl_certfile") and cfg.get("ssl_keyfile"):
        tls = {k: cfg[k] for k in ("ssl_certfile", "ssl_keyfile")}
    elif cfg.get("ssl_certfile") or cfg.get("ssl_keyfile"):
        raise SystemExit("Для HTTPS нужны ssl_certfile и ssl_keyfile")
    scheme = "https" if tls else "http"
    print()
    print("=" * 60)
    print(f" {cfg['name']} запущен")
    print(f" Папка с музыкой : {cfg['music_dir']}")
    print(f" Адрес в сети    : {scheme}://{lan_ip()}:{cfg['port']}")
    print(f" Код приглашения : {cfg['invite_code']}  (для 2-го и следующих пользователей)")
    print(" Первый зарегистрированный пользователь становится администратором.")
    print(f" Документация API: {scheme}://localhost:{cfg['port']}/docs")
    print("=" * 60)
    uvicorn.run(create_app(cfg), host=cfg["host"], port=int(cfg["port"]), **tls)
