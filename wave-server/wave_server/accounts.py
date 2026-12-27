import json
import secrets
from pathlib import Path

from fastapi import Depends, HTTPException, Request
from pydantic import BaseModel, Field

from . import __version__
from .auth import hash_password, token_hash, verify_password


class Password(BaseModel):
    password: str = Field(min_length=6, max_length=128)


class Change(BaseModel):
    old_password: str
    new_password: str = Field(min_length=6, max_length=128)


class Role(BaseModel):
    is_admin: bool


def register_accounts(app, get_conn, current_user, admin, cfg, scanner):
    @app.post("/api/auth/logout_all")
    def logout_all(user=Depends(current_user), db=Depends(get_conn)):
        db.execute("DELETE FROM sessions WHERE user_id=?", (user["id"],))
        db.commit()
        return {"ok": True}

    @app.post("/api/me/password")
    def change(request: Request, body: Change, user=Depends(current_user), db=Depends(get_conn)):
        if not verify_password(body.old_password, user["password_hash"]):
            raise HTTPException(400, "Неверный текущий пароль")
        active = token_hash(request.headers["authorization"][7:].strip())
        db.execute("UPDATE users SET password_hash=? WHERE id=?", (hash_password(body.new_password), user["id"]))
        db.execute("DELETE FROM sessions WHERE user_id=? AND token_hash<>?", (user["id"], active))
        db.commit()
        return {"ok": True}

    @app.get("/api/admin/stats")
    def stats(user=Depends(admin), db=Depends(get_conn)):
        return dict(version=__version__, music_dir=cfg["music_dir"], invite_code=cfg["invite_code"],
                    users=db.execute("SELECT COUNT(*) FROM users").fetchone()[0],
                    tracks=db.execute("SELECT COUNT(*) FROM tracks").fetchone()[0],
                    playlists=db.execute("SELECT COUNT(*) FROM playlists").fetchone()[0],
                    history_events=db.execute("SELECT COUNT(*) FROM history").fetchone()[0],
                    library_bytes=db.execute("SELECT COALESCE(SUM(size),0) FROM tracks").fetchone()[0],
                    scan=scanner.status)

    @app.get("/api/admin/users")
    def users(user=Depends(admin), db=Depends(get_conn)):
        rows = db.execute("""SELECT id,username,is_admin,
            (SELECT COUNT(*) FROM sessions s WHERE s.user_id=u.id) AS sessions,
            (SELECT COUNT(*) FROM history h WHERE h.user_id=u.id) AS plays FROM users u""")
        return {"users": [{**dict(r), "is_admin": bool(r["is_admin"])} for r in rows]}

    def target(db, uid, user):
        if uid == user["id"]:
            raise HTTPException(400, "Нельзя изменить собственные права или удалить свой аккаунт")
        db.execute("BEGIN IMMEDIATE")
        if not db.execute("SELECT 1 FROM users WHERE id=? AND is_admin=1", (user["id"],)).fetchone():
            raise HTTPException(403, "Недостаточно прав")
        if not db.execute("SELECT 1 FROM users WHERE id=?", (uid,)).fetchone():
            raise HTTPException(404, "Нет такого пользователя")

    @app.post("/api/admin/users/{uid}/admin")
    def role(uid: int, body: Role, user=Depends(admin), db=Depends(get_conn)):
        target(db, uid, user)
        db.execute("UPDATE users SET is_admin=? WHERE id=?", (int(body.is_admin), uid))
        db.commit()
        return {"ok": True}

    @app.delete("/api/admin/users/{uid}")
    def delete(uid: int, user=Depends(admin), db=Depends(get_conn)):
        target(db, uid, user)
        db.execute("DELETE FROM users WHERE id=?", (uid,))
        db.commit()
        return {"ok": True}

    @app.post("/api/admin/users/{uid}/password")
    def reset(uid: int, body: Password, user=Depends(admin), db=Depends(get_conn)):
        target(db, uid, user)
        db.execute("UPDATE users SET password_hash=? WHERE id=?", (hash_password(body.password), uid))
        db.execute("DELETE FROM sessions WHERE user_id=?", (uid,))
        db.commit()
        return {"ok": True}

    @app.post("/api/admin/invite/rotate")
    def rotate(user=Depends(admin)):
        code = secrets.token_urlsafe(12)
        if cfg.get("_config_file"):
            path = Path(cfg["_config_file"])
            values = json.loads(path.read_text(encoding="utf-8"))
            values["invite_code"] = code
            tmp = path.with_suffix(".json.tmp")
            tmp.write_text(json.dumps(values, ensure_ascii=False, indent=2), encoding="utf-8")
            tmp.replace(path)
        cfg["invite_code"] = code
        return {"invite_code": code}
