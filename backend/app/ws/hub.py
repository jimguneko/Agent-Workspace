"""WebSocket event hub for Remote Mode rooms (`/ws/rooms/{room_id}`).

Clients authenticate via `Authorization: Bearer <token>` header or `?token=<token>`
query parameter (never logged). Events emitted anywhere in the backend are pushed
to all connected subscribers of the target room (or all rooms when `room_id` is absent).
"""
from __future__ import annotations

from collections import defaultdict
from typing import Callable, Awaitable

from fastapi import APIRouter, WebSocket, WebSocketDisconnect

router = APIRouter(tags=["websocket"])


class WebSocketHub:
    def __init__(self) -> None:
        self._rooms: dict[str, set[WebSocket]] = defaultdict(set)

    async def connect(self, room_id: str, ws: WebSocket) -> None:
        await ws.accept()
        self._rooms[room_id].add(ws)

    def disconnect(self, room_id: str, ws: WebSocket) -> None:
        peers = self._rooms.get(room_id)
        if peers:
            peers.discard(ws)
            if not peers:
                self._rooms.pop(room_id, None)

    async def emit(self, event: str, payload: dict) -> None:
        safe_payload = {k: v for k, v in payload.items() if k != "token"}
        frame = {"event": event, "payload": safe_payload}
        room_id = str(safe_payload.get("room_id", ""))
        targets: list[tuple[str, WebSocket]] = []
        if room_id and room_id in self._rooms:
            targets.extend((room_id, ws) for ws in list(self._rooms[room_id]))
        if "*" in self._rooms:
            targets.extend(("*", ws) for ws in list(self._rooms["*"]))
        for r_id, ws in targets:
            try:
                await ws.send_json(frame)
            except Exception:
                self.disconnect(r_id, ws)


hub = WebSocketHub()
_verifier: Callable[[str], Awaitable[dict | None]] | None = None


def set_ws_token_verifier(fn: Callable[[str], Awaitable[dict | None]]) -> None:
    global _verifier
    _verifier = fn


@router.websocket("/ws/rooms/{room_id}")
async def room_websocket(websocket: WebSocket, room_id: str) -> None:
    auth_header = websocket.headers.get("authorization", "")
    token = ""
    if auth_header.lower().startswith("bearer "):
        token = auth_header[7:].strip()
    elif "token" in websocket.query_params:
        token = websocket.query_params["token"].strip()

    if not token or _verifier is None:
        await websocket.close(code=4401)
        return
    principal = await _verifier(token)
    if principal is None:
        await websocket.close(code=4401)
        return

    await hub.connect(room_id, websocket)
    try:
        while True:
            await websocket.receive_text()
    except WebSocketDisconnect:
        hub.disconnect(room_id, websocket)
    except Exception:
        hub.disconnect(room_id, websocket)
