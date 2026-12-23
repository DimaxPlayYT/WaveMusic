import hashlib
import hmac
import secrets
import time
from collections import defaultdict, deque

SESSION_TTL = 180 * 24 * 3600  # токен живёт 180 дней


def hash_password(password: str) -> str:
    salt = secrets.token_bytes(16)
    h = hashlib.scrypt(password.encode(), salt=salt, n=2**14, r=8, p=1, dklen=32)
    return f"scrypt${salt.hex()}${h.hex()}"


def verify_password(password: str, stored: str) -> bool:
    try:
        _, salt_hex, hash_hex = stored.split("$")
        h = hashlib.scrypt(password.encode(), salt=bytes.fromhex(salt_hex), n=2**14, r=8, p=1, dklen=32)
        return hmac.compare_digest(h.hex(), hash_hex)
    except Exception:
        return False


def new_token() -> str:
    return secrets.token_urlsafe(32)


def token_hash(token: str) -> str:
    return hashlib.sha256(token.encode()).hexdigest()


class LoginLimiter:
    """Не больше 8 неудачных попыток входа за 5 минут с одного адреса."""

    def __init__(self, limit=8, window=300):
        self.limit, self.window = limit, window
        self.fails = defaultdict(deque)

    def _clean(self, key):
        q = self.fails[key]
        now = time.time()
        while q and now - q[0] > self.window:
            q.popleft()
        return q

    def blocked(self, key) -> bool:
        return len(self._clean(key)) >= self.limit

    def fail(self, key):
        self._clean(key).append(time.time())

    def reset(self, key):
        self.fails.pop(key, None)
