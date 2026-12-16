#!/usr/bin/env python3
"""Tes mock runner AI API: tanpa jaringan/key asli."""
import unittest

import runner


class KeyPoolTest(unittest.TestCase):
    def keys(self):
        return [{"id": "k1", "key": "secret-one"},
                {"id": "k2", "key": "secret-two"}]

    def test_quota_pindah_key(self):
        pool = runner.KeyPool(self.keys(), clock=lambda: 1000.0)
        calls = []

        def fn(key):
            calls.append(key)
            if key == "secret-one":
                raise RuntimeError("HTTP 429 quota")
            return "ok"

        self.assertEqual(pool.call(fn), "ok")
        self.assertEqual(calls, ["secret-one", "secret-two"])
        self.assertEqual(pool.status["k1"], "quota")

    def test_invalid_pindah_key_dan_sanitize(self):
        pool = runner.KeyPool(self.keys(), clock=lambda: 1000.0)

        def fn(key):
            raise RuntimeError(f"HTTP 401 key {key} salah")

        with self.assertRaises(RuntimeError) as ctx:
            pool.call(fn)
        self.assertNotIn("secret-one", str(ctx.exception))
        self.assertNotIn("secret-two", str(ctx.exception))

    def test_error_bukan_key_tidak_muter(self):
        pool = runner.KeyPool(self.keys(), clock=lambda: 1000.0)
        calls = []

        def fn(key):
            calls.append(key)
            raise RuntimeError("HTTP 400 request jelek")

        with self.assertRaises(RuntimeError):
            pool.call(fn)
        self.assertEqual(len(calls), 1)


class SyncTest(unittest.TestCase):
    def test_sync_hanya_enabled_bertoken_berkey(self):
        env = {"WANNA_TALK_URL": "https://x.supabase.co",
               "WANNA_TALK_ANON_KEY": "anon",
               "WANNA_AI_RUNNER_SECRET": "s"}
        r = runner.Runner(env)
        rows = [
            {"id": "a1", "provider": "groq", "name": "Groq",
             "division": "Teknis", "role": "", "models": {"text": "m"},
             "base_url": None, "enabled": True, "token": "tok",
             "keys": [{"id": "k1", "key": "kk"}]},
            {"id": "a2", "provider": "gemini", "name": "Gemini",
             "division": "Konten", "role": "", "models": {},
             "base_url": None, "enabled": False, "token": "tok",
             "keys": [{"id": "k2", "key": "kk"}]},
            {"id": "a3", "provider": "openai", "name": "GPT",
             "division": "Umum", "role": "", "models": {},
             "base_url": None, "enabled": True, "token": None,
             "keys": [{"id": "k3", "key": "kk"}]},
        ]
        r.rpc = lambda name, payload: rows
        r.sync()
        self.assertEqual(list(r.agents), ["a1"])
        # Nonaktif di sync berikutnya = berhenti.
        rows[0]["enabled"] = False
        r.sync()
        self.assertEqual(r.agents, {})


if __name__ == "__main__":
    unittest.main()
