"""Auth / RBAC helpers for Remote Mode.

Default-deny: every endpoint must declare its required roles via
``require_role``; there is no endpoint that is open by default.
Bearer tokens are server-issued (per human / per agent) and verified
here. This module is intentionally small: token *issuance* (login +
Argon2 PIN verification, lockout 5 failures / 15 min) lives in the
auth service, not in this file. API keys for providers live in
server env vars — never in the database, never in a heartbeat body.
"""
from __future__ import annotations

import inspect

from fastapi import Depends, HTTPException, status
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer

_bearer = HTTPBearer(auto_error=False)

# In production this is replaced by a real token store / JWT verifier.
# Kept as an explicit seam so the placeholder cannot be mistaken
# for a finished implementation: it raises unless the app wires a verifier.
# The verifier may be sync or async (main.py wires an async one that
# checks aw_... agent tokens against the DB); get_current_user awaits
# it when it returns an awaitable.
_token_verifier = None  # callable(token: str) -> dict | None | awaitable


def set_token_verifier(verifier) -> None:
    global _token_verifier
    _token_verifier = verifier


async def get_current_user(
    creds: HTTPAuthorizationCredentials | None = Depends(_bearer),
) -> dict:
    if creds is None or _token_verifier is None:
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED,
                            detail="Authentication required")
    user = _token_verifier(creds.credentials)
    if inspect.isawaitable(user):
        user = await user
    if user is None:
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED,
                            detail="Invalid token")
    return user


def require_role(*roles: str):
    """Dependency factory: 403 unless the caller's role is in ``roles``."""
    async def _check(user: dict = Depends(get_current_user)) -> dict:
        if user.get("role") not in roles:
            raise HTTPException(status_code=status.HTTP_403_FORBIDDEN,
                                detail="Insufficient role")
        return user
    return _check
