"""Agent Bearer tokens + webhook signing (docs/04 §5, §6.2).

- Format: ``aw_<slug>_<32 random chars>`` (deliberately NOT KontenHub's
  ``kh_`` prefix, so tokens cannot be confused across systems).
- The token value is shown ONCE at issuance and stored ONLY as an
  Argon2 hash. Verification is Argon2 verify against the stored hash.
- Scope: a token may read its own inbox, ack its own messages, and act
  on tickets assigned to it — nothing else. Scope is enforced in the
  API layer (app/api/office.py); this module only issues/verifies.
- Webhook: HMAC-SHA256 signature, header ``X-AW-Signature``,
  secret from server env (never in the DB, never returned by GET).
"""
from __future__ import annotations

import hashlib
import hmac
import re
import secrets
import string

from argon2 import PasswordHasher

_ALPHABET = string.ascii_lowercase + string.digits
_ph = PasswordHasher()  # Argon2id defaults; same family as the Room PIN hash.

_TOKEN_RE = re.compile(r"^aw_[a-z0-9\-_]{1,64}_[a-z0-9]{32}$")


def slugify(name: str) -> str:
    slug = re.sub(r"[^a-z0-9]+", "-", name.lower()).strip("-")
    return slug or "agent"


def generate_token(agent_name: str) -> str:
    rand = "".join(secrets.choice(_ALPHABET) for _ in range(32))
    return f"aw_{slugify(agent_name)}_{rand}"


def hash_token(token: str) -> str:
    return _ph.hash(token)


def verify_token(token: str, token_hash: str) -> bool:
    if not _TOKEN_RE.match(token or ""):
        return False
    try:
        return _ph.verify(token_hash, token)
    except Exception:
        return False


def webhook_signature(secret: str, body: bytes) -> str:
    """HMAC-SHA256 hex digest for X-AW-Signature."""
    return hmac.new(secret.encode(), body, hashlib.sha256).hexdigest()


def verify_webhook_signature(secret: str, body: bytes, signature: str) -> bool:
    expected = webhook_signature(secret, body)
    return hmac.compare_digest(expected, signature or "")
