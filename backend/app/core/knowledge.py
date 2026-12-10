"""Shared Knowledge injection + write guards (docs/04 §4). Pure functions.

Injection order: 1. room Shared Knowledge (max 2000 chars, most-recent
first) 2. referenced Global Notebook entries 3. role prompt 4. user message.
The audit log records entry IDs only — never the entry text.
"""
from __future__ import annotations

MAX_ROOM_KNOWLEDGE_CHARS = 2000


def build_context(*, room_knowledge: list, notebook_entries: list,
                  role_prompt: str, user_message: str) -> tuple[str, list]:
    """Each entry is a dict with keys: id, body_md, allow_ai_read, updated_at.
    Returns (context_text, injected_entry_ids)."""
    readable_room = [e for e in room_knowledge if e.get("allow_ai_read", True)]
    readable_room.sort(key=lambda e: e.get("updated_at") or "", reverse=True)
    room_text = "\n\n".join(e["body_md"] for e in readable_room)[:MAX_ROOM_KNOWLEDGE_CHARS]
    notebook_text = "\n\n".join(
        e["body_md"] for e in notebook_entries if e.get("allow_ai_read", True))
    parts = []
    if room_text.strip():
        parts.append(f"## Room knowledge\n{room_text}\n")
    if notebook_text.strip():
        parts.append(f"## Notebook\n{notebook_text}\n")
    if (role_prompt or "").strip():
        parts.append(f"## Role\n{role_prompt}\n")
    parts.append(f"## User\n{user_message}")
    ids = [e["id"] for e in readable_room] + [
        e["id"] for e in notebook_entries if e.get("allow_ai_read", True)]
    return "\n".join(parts), ids


def ai_append_allowed(entry: dict) -> tuple[bool, str]:
    if not entry.get("allow_ai_append", False):
        return False, "AI append is not allowed for this entry"
    if not entry.get("allow_ai_read", True):
        return False, "AI cannot read this entry"
    return True, ""


def ai_append(entry_body_md: str, text: str) -> str:
    return entry_body_md.rstrip() + "\n\n" + text.strip()
