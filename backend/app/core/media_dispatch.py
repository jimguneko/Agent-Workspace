"""Phase 4 Media AI async task-polling dispatchers (Remote Mode parity).

Supports all 7 Media AI providers (`submit prompt -> poll status -> return media URL`):
- SUNO (Music AI)
- ELEVENLABS (Voice / Audio AI)
- LEONARDO (Image AI)
- RUNWAY (Video AI — Gen-3 Alpha)
- KLING (Video AI — supports raw Bearer token or `accessKey:secretKey` HS256 JWT)
- LUMA (Dream Machine Video AI)
- HEYGEN (Avatar Video AI)
"""
from __future__ import annotations

import asyncio
import base64
import hashlib
import hmac
import json
import os
import time
import urllib.parse
from typing import Any, Awaitable, Callable

MEDIA_PROVIDERS = frozenset(
    {"SUNO", "ELEVENLABS", "LEONARDO", "RUNWAY", "KLING", "LUMA", "HEYGEN"}
)

HttpTransport = Callable[[str, str, dict[str, str], dict[str, Any] | None], Awaitable[tuple[int, dict[str, Any]]]]


def build_kling_bearer_token(raw_key: str, now_epoch: int | None = None) -> str:
    """Return raw Bearer token, or sign an HS256 JWT when formatted as `accessKey:secretKey`."""
    cleaned = (raw_key or "").strip()
    if ":" not in cleaned:
        return cleaned
    ak, sk = cleaned.split(":", 1)
    ak, sk = ak.strip(), sk.strip()
    if not ak or not sk:
        return cleaned
    now = int(now_epoch if now_epoch is not None else time.time())

    def _b64url(data: bytes) -> str:
        return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")

    header = _b64url(json.dumps({"alg": "HS256", "typ": "JWT"}, separators=(",", ":")).encode("utf-8"))
    payload = _b64url(
        json.dumps({"iss": ak, "exp": now + 1800, "nbf": now - 5}, separators=(",", ":")).encode("utf-8")
    )
    signing_input = f"{header}.{payload}".encode("ascii")
    sig = _b64url(hmac.new(sk.encode("utf-8"), signing_input, hashlib.sha256).digest())
    return f"{header}.{payload}.{sig}"


async def _default_httpx_transport(
    method: str,
    url: str,
    headers: dict[str, str],
    json_body: dict[str, Any] | None,
) -> tuple[int, dict[str, Any]]:
    import httpx

    async with httpx.AsyncClient(timeout=90.0) as client:
        resp = await client.request(method, url, headers=headers, json=json_body)
        ctype = (resp.headers.get("content-type") or "").lower()
        if "audio/" in ctype and resp.status_code < 300:
            # Save binary MP3 stream (ElevenLabs direct TTS)
            out_dir = os.environ.get("AW_MEDIA_DIR", "/tmp/aw_media")
            os.makedirs(out_dir, exist_ok=True)
            fname = f"elevenlabs_{int(time.time() * 1000)}.mp3"
            fpath = os.path.join(out_dir, fname)
            with open(fpath, "wb") as fh:
                fh.write(resp.content)
            return resp.status_code, {"audio_url": f"file://{fpath}"}
        try:
            data = resp.json()
            return resp.status_code, data if isinstance(data, dict) else {"items": data}
        except Exception:
            return resp.status_code, {}


async def dispatch_media_provider(
    provider: str,
    prompt: str,
    *,
    api_key: str | None = None,
    base_url: str | None = None,
    model: str | None = None,
    transport: HttpTransport | None = None,
    poll_interval_sec: float = 3.5,
    max_poll_attempts: int = 40,
) -> tuple[str | None, str | None]:
    """Submit a media generation task, poll until completion, and return `(formatted_reply, error_code)`."""
    prov = (provider or "").strip().upper()
    if prov not in MEDIA_PROVIDERS:
        return None, "unsupported_provider"

    key = (api_key if api_key is not None else os.environ.get(f"{prov}_API_KEY", "")).strip()
    if not key:
        return None, "no_adapter"

    clean_prompt = (prompt or "").strip()
    if not clean_prompt:
        return None, "empty_prompt"

    http = transport or _default_httpx_transport
    env_base = os.environ.get(f"{prov}_BASE_URL", "").strip()
    effective_base = (base_url or env_base or _default_base_url(prov)).rstrip("/")

    try:
        task_id, immediate_urls, err = await _submit_media_task(
            prov, clean_prompt, key, effective_base, model, http
        )
        if err:
            return None, err
        if immediate_urls:
            return _format_media_reply(prov, None, immediate_urls), None
        if not task_id:
            return None, "missing_task_id"

        for _ in range(max_poll_attempts):
            if poll_interval_sec > 0:
                await asyncio.sleep(poll_interval_sec)
            state, urls, poll_err = await _poll_media_task(prov, task_id, key, effective_base, http)
            if state == "failed":
                return None, poll_err or "media_task_failed"
            if state == "completed":
                if not urls:
                    return None, "empty_media"
                return _format_media_reply(prov, task_id, urls), None
        return None, "media_poll_timeout"
    except Exception:
        return None, "adapter_error"


def _default_base_url(prov: str) -> str:
    return {
        "SUNO": "https://api.sunoapi.org/api/v1",
        "ELEVENLABS": "https://api.elevenlabs.io/v1",
        "LEONARDO": "https://cloud.leonardo.ai/api/rest/v1",
        "RUNWAY": "https://api.dev.runwayml.com/v1",
        "KLING": "https://api.klingai.com/v1",
        "LUMA": "https://api.lumalabs.ai/dream-machine/v1",
        "HEYGEN": "https://api.heygen.com",
    }[prov]


def _classify_http(code: int) -> str:
    if code in (401, 403):
        return "http_401"
    if code == 429:
        return "http_429"
    if 400 <= code < 500:
        return "http_4xx"
    return "http_5xx"


def _format_media_reply(prov: str, task_id: str | None, urls: list[str]) -> str:
    tag = f"[{prov}]" + (f" (task: {task_id})" if task_id else "")
    return tag + "\n" + "\n".join(urls)


async def _submit_media_task(
    prov: str,
    prompt: str,
    key: str,
    base: str,
    model: str | None,
    http: HttpTransport,
) -> tuple[str | None, list[str] | None, str | None]:
    if prov == "SUNO":
        code, data = await http(
            "POST",
            f"{base}/generate",
            {"Authorization": f"Bearer {key}"},
            {"prompt": prompt[:2900], "customMode": False, "instrumental": False, "model": model or "V4"},
        )
        if code >= 300:
            return None, None, _classify_http(code)
        tid = (data.get("data") or {}).get("taskId") or data.get("task_id") or data.get("id")
        return (str(tid) if tid else None), None, (None if tid else "missing_task_id")

    if prov == "ELEVENLABS":
        voice_id = "21m00Tcm4TlvDq8ikWAM"
        model_id = "eleven_multilingual_v2"
        if model and ":" in model:
            v, m = model.split(":", 1)
            voice_id = v or voice_id
            model_id = m or model_id
        elif model and model.startswith("eleven_"):
            model_id = model
        elif model:
            voice_id = model
        code, data = await http(
            "POST",
            f"{base}/text-to-speech/{voice_id}",
            {"xi-api-key": key, "Accept": "audio/mpeg, application/json"},
            {"text": prompt[:4500], "model_id": model_id},
        )
        if code >= 300:
            return None, None, _classify_http(code)
        imm = data.get("audio_url") or data.get("url")
        if imm:
            return None, [str(imm)], None
        tid = data.get("task_id") or data.get("history_item_id") or data.get("id")
        return (str(tid) if tid else None), None, (None if tid else "missing_task_id")

    if prov == "LEONARDO":
        code, data = await http(
            "POST",
            f"{base}/generations",
            {"Authorization": f"Bearer {key}"},
            {
                "prompt": prompt[:1500],
                "modelId": model or "6b645e3a-d64f-4341-a6d8-7a3690fbf042",
                "width": 1024,
                "height": 1024,
                "num_images": 1,
            },
        )
        if code >= 300:
            return None, None, _classify_http(code)
        tid = (data.get("sdGenerationJob") or {}).get("generationId") or data.get("generationId") or data.get("id")
        return (str(tid) if tid else None), None, (None if tid else "missing_task_id")

    if prov == "RUNWAY":
        code, data = await http(
            "POST",
            f"{base}/text_to_video",
            {"Authorization": f"Bearer {key}", "X-Runway-Version": "2024-11-06"},
            {"model": model or "gen3a_turbo", "promptText": prompt[:1000]},
        )
        if code >= 300:
            return None, None, _classify_http(code)
        tid = data.get("id") or data.get("task_id")
        return (str(tid) if tid else None), None, (None if tid else "missing_task_id")

    if prov == "KLING":
        token = build_kling_bearer_token(key)
        code, data = await http(
            "POST",
            f"{base}/videos/text2video",
            {"Authorization": f"Bearer {token}"},
            {"model_name": model or "kling-v1-6", "prompt": prompt[:2500]},
        )
        if code >= 300:
            return None, None, _classify_http(code)
        tid = (data.get("data") or {}).get("task_id") or data.get("task_id") or data.get("id")
        return (str(tid) if tid else None), None, (None if tid else "missing_task_id")

    if prov == "LUMA":
        code, data = await http(
            "POST",
            f"{base}/generations",
            {"Authorization": f"Bearer {key}"},
            {"prompt": prompt[:2000], "model": model or "ray-2"},
        )
        if code >= 300:
            return None, None, _classify_http(code)
        tid = data.get("id")
        return (str(tid) if tid else None), None, (None if tid else "missing_task_id")

    if prov == "HEYGEN":
        avatar_id = "Angela-inblackskirt-20220820"
        voice_id = "1bd001e7e50f421d891986aad5158bc8"
        if model and "|" in model:
            a, v = model.split("|", 1)
            avatar_id = a or avatar_id
            voice_id = v or voice_id
        elif model:
            avatar_id = model
        code, data = await http(
            "POST",
            f"{base}/v2/video/generate",
            {"X-Api-Key": key},
            {
                "video_inputs": [
                    {
                        "character": {"type": "avatar", "avatar_id": avatar_id},
                        "voice": {"type": "text", "input_text": prompt[:1500], "voice_id": voice_id},
                    }
                ],
                "dimension": {"width": 1280, "height": 720},
            },
        )
        if code >= 300:
            return None, None, _classify_http(code)
        tid = (data.get("data") or {}).get("video_id") or data.get("video_id")
        return (str(tid) if tid else None), None, (None if tid else "missing_task_id")

    return None, None, "unsupported_provider"


async def _poll_media_task(
    prov: str,
    task_id: str,
    key: str,
    base: str,
    http: HttpTransport,
) -> tuple[str, list[str], str | None]:
    enc = urllib.parse.quote(task_id, safe="")

    if prov == "SUNO":
        code, raw = await http(
            "GET",
            f"{base}/generate/record-info?taskId={enc}",
            {"Authorization": f"Bearer {key}"},
            None,
        )
        if code >= 300:
            return "failed", [], _classify_http(code)
        data = raw.get("data") if isinstance(raw.get("data"), dict) else raw
        st = str(data.get("status") or "").upper()
        if st in {"FAILED", "ERROR", "CREATE_TASK_FAILED", "GENERATE_AUDIO_FAILED"}:
            return "failed", [], "media_task_failed"
        items = ((data.get("response") or {}).get("sunoData")) or data.get("clips") or []
        urls = [
            str(it.get("audioUrl") or it.get("audio_url") or it.get("streamAudioUrl"))
            for it in items
            if isinstance(it, dict) and (it.get("audioUrl") or it.get("audio_url") or it.get("streamAudioUrl"))
        ]
        if data.get("audioUrl"):
            urls.append(str(data["audioUrl"]))
        if st in {"SUCCESS", "COMPLETE", "COMPLETED", "FIRST_SUCCESS"} and urls:
            return "completed", urls, None
        return "pending", [], None

    if prov == "ELEVENLABS":
        code, data = await http("GET", f"{base}/history/{enc}", {"xi-api-key": key}, None)
        if code >= 300:
            return "failed", [], _classify_http(code)
        st = str(data.get("state") or data.get("status") or "").lower()
        if st in {"failed", "error"}:
            return "failed", [], "media_task_failed"
        if st in {"created", "completed", "done", "ready"}:
            url = str(data.get("audio_url") or f"{base}/history/{enc}/audio")
            return "completed", [url], None
        return "pending", [], None

    if prov == "LEONARDO":
        code, raw = await http("GET", f"{base}/generations/{enc}", {"Authorization": f"Bearer {key}"}, None)
        if code >= 300:
            return "failed", [], _classify_http(code)
        gen = raw.get("generations_by_pk") if isinstance(raw.get("generations_by_pk"), dict) else raw
        st = str(gen.get("status") or "").upper()
        if st == "FAILED":
            return "failed", [], "media_task_failed"
        if st in {"COMPLETE", "COMPLETED"}:
            urls = [
                str(img.get("url"))
                for img in (gen.get("generated_images") or [])
                if isinstance(img, dict) and img.get("url")
            ]
            return "completed", urls, None
        return "pending", [], None

    if prov == "RUNWAY":
        code, data = await http(
            "GET",
            f"{base}/tasks/{enc}",
            {"Authorization": f"Bearer {key}", "X-Runway-Version": "2024-11-06"},
            None,
        )
        if code >= 300:
            return "failed", [], _classify_http(code)
        st = str(data.get("status") or "").upper()
        if st in {"FAILED", "CANCELLED", "CANCELED"}:
            return "failed", [], "media_task_failed"
        if st in {"SUCCEEDED", "COMPLETED"}:
            urls = [str(u) for u in (data.get("output") or []) if u]
            if data.get("url"):
                urls.append(str(data["url"]))
            return "completed", urls, None
        return "pending", [], None

    if prov == "KLING":
        token = build_kling_bearer_token(key)
        code, raw = await http(
            "GET",
            f"{base}/videos/text2video/{enc}",
            {"Authorization": f"Bearer {token}"},
            None,
        )
        if code >= 300:
            return "failed", [], _classify_http(code)
        data = raw.get("data") if isinstance(raw.get("data"), dict) else raw
        st = str(data.get("task_status") or "").lower()
        if st in {"failed", "error"}:
            return "failed", [], "media_task_failed"
        if st in {"succeed", "succeeded", "completed"}:
            vids = (data.get("task_result") or {}).get("videos") or []
            urls = [str(v.get("url")) for v in vids if isinstance(v, dict) and v.get("url")]
            return "completed", urls, None
        return "pending", [], None

    if prov == "LUMA":
        code, data = await http("GET", f"{base}/generations/{enc}", {"Authorization": f"Bearer {key}"}, None)
        if code >= 300:
            return "failed", [], _classify_http(code)
        st = str(data.get("state") or "").lower()
        if st == "failed":
            return "failed", [], "media_task_failed"
        if st == "completed":
            assets = data.get("assets") or {}
            urls = [str(assets[k]) for k in ("video", "image") if assets.get(k)]
            return "completed", urls, None
        return "pending", [], None

    if prov == "HEYGEN":
        code, raw = await http("GET", f"{base}/v1/video_status.get?video_id={enc}", {"X-Api-Key": key}, None)
        if code >= 300:
            return "failed", [], _classify_http(code)
        data = raw.get("data") if isinstance(raw.get("data"), dict) else raw
        st = str(data.get("status") or "").lower()
        if st in {"failed", "error"}:
            return "failed", [], "media_task_failed"
        if st in {"completed", "success"}:
            url = data.get("video_url") or data.get("url")
            return "completed", ([str(url)] if url else []), None
        return "pending", [], None

    return "failed", [], "unsupported_provider"
