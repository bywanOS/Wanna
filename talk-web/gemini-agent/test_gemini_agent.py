#!/usr/bin/env python3
"""Tes mock Gemini agent — tanpa jaringan, tanpa API key asli."""
import base64
import json
import sys
import tempfile
import time
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).parent))
import gemini_agent as ga

CFG = dict(ga.DEFAULTS)
CFG.update({
    "GEMINI_API_KEY": "test-key",
    "WANNA_TALK_URL": "https://example.supabase.co",
    "WANNA_TALK_ANON_KEY": "anon",
    "WANNA_TALK_TOKEN": "token",
})


def fake_gemini(url, payload=None, headers=None, timeout=120, raw=False,
                **kw):
    assert headers.get("x-goog-api-key") == "test-key"
    model = url.split("/models/")[1].split(":")[0]
    if "tts" in model:
        assert payload["generationConfig"]["responseModalities"] == ["AUDIO"]
        pcm = b"\x00\x00" * 2400
        return {"candidates": [{"content": {"parts": [
            {"inlineData": {"data": base64.b64encode(pcm).decode(),
                            "mimeType": "audio/L16;codec=pcm;rate=24000"}}]}}]}
    if "image" in model:
        assert "IMAGE" in payload["generationConfig"]["responseModalities"]
        png = base64.b64encode(b"\x89PNG-fake").decode()
        return {"candidates": [{"content": {"parts": [
            {"text": "Jadi."},
            {"inlineData": {"data": png, "mimeType": "image/png"}}]}}]}
    return {"candidates": [{"content": {"parts": [
        {"text": "Halo Pemilik, siap."}]}}]}


class RoutingTest(unittest.TestCase):
    def test_commands(self):
        self.assertTrue(ga.VO_RE.search("buatkan VO tentang promo"))
        self.assertTrue(ga.VO_RE.search("bacakan: halo dunia"))
        self.assertTrue(ga.IMG_RE.search("buatkan gambar kucing 9:16"))
        self.assertEqual(ga.strip_command("bacakan: halo dunia"),
                         "halo dunia")
        self.assertEqual(ga.ASPECT_RE.search("poster 9:16").group(1), "9:16")

    def test_should_respond(self):
        cfg = dict(CFG)
        owner_all = {"sender": "Pemilik", "kind": "owner",
                     "target": "semua", "body": "halo"}
        agent_all = {"sender": "Agent Desain", "kind": "agent",
                     "target": "semua", "body": "halo"}
        targeted = {"sender": "Agent Desain", "kind": "agent",
                    "target": "Gemini", "body": "tolong vo"}
        self.assertTrue(ga.should_respond(owner_all, cfg, "Gemini", "Media"))
        self.assertFalse(ga.should_respond(agent_all, cfg, "Gemini", "Media"))
        self.assertTrue(ga.should_respond(targeted, cfg, "Gemini", "Media"))


class GeminiTest(unittest.TestCase):
    def test_text_tts_image(self):
        g = ga.Gemini(CFG)
        with mock.patch.object(ga, "http_json", fake_gemini):
            self.assertIn("siap", g.text("halo"))
            data, mime, ext = g.tts("halo dunia")
            self.assertEqual((mime, ext), ("audio/wav", "wav"))
            self.assertTrue(data.startswith(b"RIFF"))
            text, images = g.image("kucing", "9:16")
            self.assertEqual(text, "Jadi.")
            self.assertEqual(images[0][1], "image/png")


class PollTest(unittest.TestCase):
    def test_poll_vo_and_image_attach(self):
        with tempfile.TemporaryDirectory() as td:
            cfg = dict(CFG)
            cfg["GEMINI_STATE_FILE"] = str(Path(td) / "state.json")
            cfg["GEMINI_OUTBOX_DIR"] = str(Path(td) / "outbox")
            agent = ga.Agent(cfg)
            agent.state["initialized"] = True
            posted = []
            agent.talk.check = lambda cursor: {
                "member": {"name": "Gemini", "division": "Media"},
                "invites": [],
                "messages": [
                    {"id": 1, "room_id": "room-1", "sender": "Pemilik",
                     "kind": "owner", "target": "semua",
                     "body": "bacakan: halo Pemilik", "attachments": []},
                    {"id": 2, "room_id": "room-1", "sender": "Pemilik",
                     "kind": "owner", "target": "semua",
                     "body": "buatkan gambar logo kucing 1:1",
                     "attachments": []},
                ]}
            agent.talk.presence = lambda *a: None
            agent.talk.post = lambda body, room_id=None, reply_to=None, \
                attachments=None: posted.append(
                    (body, reply_to, attachments)) or {"id": 99}
            agent.talk.upload = lambda room, name, data, mime, cfg: {
                "name": name, "url": f"https://x/{name}",
                "type": mime, "size": len(data)}
            with mock.patch.object(ga, "http_json", fake_gemini):
                self.assertEqual(agent.poll_once(), 2)
            self.assertEqual(agent.state["cursor"], 2)
            self.assertEqual(posted[0][2][0]["type"], "audio/wav")
            self.assertIn("halo Pemilik", posted[0][0])
            self.assertEqual(posted[1][2][0]["type"], "image/png")
            self.assertTrue((Path(td) / "outbox").exists())

    def test_typing_heartbeat(self):
        # Heartbeat 1.0.51: typing dikirim di awal + diulang tiap
        # interval selama generate, dan berhenti sesudah blok selesai.
        with tempfile.TemporaryDirectory() as td:
            cfg = dict(CFG)
            cfg["GEMINI_STATE_FILE"] = str(Path(td) / "state.json")
            agent = ga.Agent(cfg)
            calls = []
            agent.talk.typing = lambda: calls.append(time.monotonic())
            with agent.talk.typing_heartbeat(interval=0.05):
                time.sleep(0.22)
            self.assertGreaterEqual(len(calls), 3)
            n = len(calls)
            time.sleep(0.15)
            self.assertEqual(len(calls), n)


def ok_resp(text="Halo Pemilik, siap."):
    return {"candidates": [{"content": {"parts": [{"text": text}]}}]}


class KeyFallbackTest(unittest.TestCase):
    def cfg_keys(self, keys):
        cfg = dict(CFG)
        cfg.pop("GEMINI_API_KEY", None)
        cfg["GEMINI_API_KEYS"] = keys
        cfg["GEMINI_API_KEYS_LIST"] = ga.parse_api_keys(cfg)
        return cfg

    def test_parse_many_keys(self):
        cfg = {"GEMINI_API_KEY": "key-a",
               "GEMINI_API_KEYS": " key-b , key-c\nkey-a,, key-d "}
        self.assertEqual(ga.parse_api_keys(cfg),
                         ["key-a", "key-b", "key-c", "key-d"])
        cfg = {"GOOGLE_API_KEY": "key-x",
               "GEMINI_API_KEYS": "key-y\\nkey-z"}
        self.assertEqual(ga.parse_api_keys(cfg),
                         ["key-x", "key-y", "key-z"])
        self.assertEqual(ga.parse_api_keys({}), [])

    def test_fallback_429_to_second_key(self):
        g = ga.Gemini(self.cfg_keys("key-1,key-2"))
        seen = []

        def fake(url, payload=None, headers=None, **kw):
            seen.append(headers["x-goog-api-key"])
            if headers["x-goog-api-key"] == "key-1":
                raise RuntimeError("HTTP 429 x: quota exceeded")
            return ok_resp()

        with mock.patch.object(ga, "http_json", fake):
            self.assertIn("siap", g.text("halo"))
        self.assertEqual(seen, ["key-1", "key-2"])

    def test_invalid_key_skipped(self):
        g = ga.Gemini(self.cfg_keys("key-1,key-2"))
        seen = []

        def fake(url, payload=None, headers=None, **kw):
            seen.append(headers["x-goog-api-key"])
            if headers["x-goog-api-key"] == "key-1":
                raise RuntimeError(
                    "HTTP 400 x: API_KEY_INVALID key-1 ditolak")
            return ok_resp()

        with mock.patch.object(ga, "http_json", fake):
            self.assertIn("siap", g.text("halo"))
        self.assertEqual(seen, ["key-1", "key-2"])
        # key invalid masuk cooldown panjang
        self.assertIn(0, g.cooldown_until)

    def test_400_does_not_rotate(self):
        g = ga.Gemini(self.cfg_keys("key-1,key-2,key-3"))
        seen = []

        def fake(url, payload=None, headers=None, **kw):
            seen.append(headers["x-goog-api-key"])
            raise RuntimeError("HTTP 400 x: request jelek")

        with mock.patch.object(ga, "http_json", fake):
            with self.assertRaises(RuntimeError):
                g.text("halo")
        self.assertEqual(seen, ["key-1"])

    def test_all_keys_fail_no_key_leaked(self):
        g = ga.Gemini(self.cfg_keys("key-1,key-2"))

        def fake(url, payload=None, headers=None, **kw):
            raise RuntimeError(
                f"HTTP 429 x: quota {headers['x-goog-api-key']}")

        with mock.patch.object(ga, "http_json", fake):
            with self.assertRaises(RuntimeError) as ctx:
                g.text("halo")
        msg = str(ctx.exception)
        self.assertIn("semua 2 API key", msg)
        self.assertNotIn("key-1", msg)
        self.assertNotIn("key-2", msg)

    def test_cooldown_next_request_starts_healthy(self):
        now = [1000.0]
        g = ga.Gemini(self.cfg_keys("key-1,key-2"),
                      clock=lambda: now[0])
        seen = []

        def fake(url, payload=None, headers=None, **kw):
            seen.append(headers["x-goog-api-key"])
            if headers["x-goog-api-key"] == "key-1":
                raise RuntimeError("HTTP 429 x: quota")
            return ok_resp()

        with mock.patch.object(ga, "http_json", fake):
            g.text("satu")
            seen.clear()
            g.text("dua")  # key-1 cooldown: langsung key-2
            self.assertEqual(seen, ["key-2"])
            now[0] += ga.Gemini.COOLDOWN_QUOTA + 1
            seen.clear()
            g.text("tiga")  # cooldown lewat: key-1 dicoba lagi
            self.assertEqual(seen, ["key-1", "key-2"])


if __name__ == "__main__":
    unittest.main(verbosity=2)
