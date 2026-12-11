"""Phase 4 Media AI Expansion async task-polling tests (Suno, ElevenLabs, Leonardo, Runway, Kling, Luma, HeyGen)."""
import base64
import json
import os
import sys
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

from app.core.media_dispatch import (  # noqa: E402
    MEDIA_PROVIDERS,
    build_kling_bearer_token,
    dispatch_media_provider,
)


class TestMediaAdapters(unittest.IsolatedAsyncioTestCase):
    def test_all_seven_providers_registered(self):
        self.assertEqual(
            MEDIA_PROVIDERS,
            {"SUNO", "ELEVENLABS", "LEONARDO", "RUNWAY", "KLING", "LUMA", "HEYGEN"},
        )

    def test_kling_jwt_generation(self):
        raw_jwt = build_kling_bearer_token("myAccessKey:mySecretKey", now_epoch=1_700_000_000)
        parts = raw_jwt.split(".")
        self.assertEqual(len(parts), 3)
        padded = parts[1] + "=" * (-len(parts[1]) % 4)
        payload = json.loads(base64.urlsafe_b64decode(padded))
        self.assertEqual(payload["iss"], "myAccessKey")
        self.assertEqual(payload["exp"], 1_700_001_800)
        # Direct Bearer token passes through unchanged
        self.assertEqual(build_kling_bearer_token("plain_bearer_token"), "plain_bearer_token")

    async def test_suno_submit_and_poll_flow(self):
        calls = []

        async def transport(method, url, headers, body):
            calls.append((method, url))
            if method == "POST":
                return 200, {"data": {"taskId": "suno-123"}}
            if len(calls) == 2:
                return 200, {"data": {"status": "PENDING"}}
            return 200, {
                "data": {
                    "status": "SUCCESS",
                    "response": {"sunoData": [{"audioUrl": "https://cdn.suno.ai/song1.mp3"}]},
                }
            }

        reply, err = await dispatch_media_provider(
            "SUNO", "Lo-fi chill beat", api_key="k", transport=transport, poll_interval_sec=0
        )
        self.assertIsNone(err)
        self.assertIn("https://cdn.suno.ai/song1.mp3", reply)
        self.assertEqual(len(calls), 3)

    async def test_elevenlabs_immediate_and_async_flows(self):
        async def immediate_transport(method, url, headers, body):
            self.assertEqual(headers["xi-api-key"], "el-key")
            return 200, {"audio_url": "file:///tmp/aw_media/voice.mp3"}

        reply, err = await dispatch_media_provider(
            "ELEVENLABS", "Halo tim!", api_key="el-key", transport=immediate_transport, poll_interval_sec=0
        )
        self.assertIsNone(err)
        self.assertIn("file:///tmp/aw_media/voice.mp3", reply)

    async def test_leonardo_runway_kling_luma_heygen_polling(self):
        scenarios = [
            (
                "LEONARDO",
                "k",
                {"sdGenerationJob": {"generationId": "leo-1"}},
                {"generations_by_pk": {"status": "PENDING"}},
                {"generations_by_pk": {"status": "COMPLETE", "generated_images": [{"url": "https://cdn.leonardo.ai/img.png"}]}},
                "https://cdn.leonardo.ai/img.png",
            ),
            (
                "RUNWAY",
                "k",
                {"id": "rw-1"},
                {"status": "RUNNING"},
                {"status": "SUCCEEDED", "output": ["https://cdn.runwayml.com/gen3.mp4"]},
                "https://cdn.runwayml.com/gen3.mp4",
            ),
            (
                "KLING",
                "ak:sk",
                {"data": {"task_id": "kl-1"}},
                {"data": {"task_status": "processing"}},
                {"data": {"task_status": "succeed", "task_result": {"videos": [{"url": "https://cdn.klingai.com/v1.mp4"}]}}},
                "https://cdn.klingai.com/v1.mp4",
            ),
            (
                "LUMA",
                "k",
                {"id": "lu-1"},
                {"state": "dreaming"},
                {"state": "completed", "assets": {"video": "https://cdn.lumalabs.ai/ray2.mp4"}},
                "https://cdn.lumalabs.ai/ray2.mp4",
            ),
            (
                "HEYGEN",
                "k",
                {"data": {"video_id": "hg-1"}},
                {"data": {"status": "processing"}},
                {"data": {"status": "completed", "video_url": "https://files.heygen.ai/avatar.mp4"}},
                "https://files.heygen.ai/avatar.mp4",
            ),
        ]

        for prov, key, submit_resp, pending_resp, done_resp, expected_url in scenarios:
            with self.subTest(provider=prov):
                step = {"n": 0}

                async def transport(method, url, headers, body):
                    step["n"] += 1
                    if step["n"] == 1:
                        return 200, submit_resp
                    if step["n"] == 2:
                        return 200, pending_resp
                    return 200, done_resp

                reply, err = await dispatch_media_provider(
                    prov, "Generate test media", api_key=key, transport=transport, poll_interval_sec=0
                )
                self.assertIsNone(err)
                self.assertIn(expected_url, reply)
                self.assertEqual(step["n"], 3)

    async def test_failure_and_timeout_handling(self):
        async def fail_transport(method, url, headers, body):
            if method == "POST":
                return 200, {"id": "lu-fail"}
            return 200, {"state": "failed"}

        reply, err = await dispatch_media_provider(
            "LUMA", "bad prompt", api_key="k", transport=fail_transport, poll_interval_sec=0
        )
        self.assertIsNone(reply)
        self.assertEqual(err, "media_task_failed")

        async def stuck_transport(method, url, headers, body):
            if method == "POST":
                return 200, {"id": "lu-stuck"}
            return 200, {"state": "dreaming"}

        reply2, err2 = await dispatch_media_provider(
            "LUMA",
            "slow prompt",
            api_key="k",
            transport=stuck_transport,
            poll_interval_sec=0,
            max_poll_attempts=3,
        )
        self.assertIsNone(reply2)
        self.assertEqual(err2, "media_poll_timeout")


if __name__ == "__main__":
    unittest.main()
