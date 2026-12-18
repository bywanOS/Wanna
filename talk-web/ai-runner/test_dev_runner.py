#!/usr/bin/env python3
"""Tes Dev runner: validasi whitelist, diff, timeout, sesi tool-use.

Mock semua: tanpa jaringan, tanpa Supabase live, tanpa laptop.
Jalankan: python3 test_dev_runner.py  (dari folder ai-runner)
"""
import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
sys.path.insert(0, str(Path(__file__).resolve().parent.parent
                       / "gemini-agent"))
import dev_runner as dr
import render_oasis_status as ros

ROOT = r"E:\01. TITIPAN ALWAN\02. PROJECTS\Oasis"
PROJECT = {"name": "Oasis", "repo_url": "https://github.com/bywanOS/Oasis",
           "local_path": ROOT}


class ValidatePathTest(unittest.TestCase):
    def test_rel_diterima(self):
        self.assertEqual(
            dr.validate_dev_path(ROOT, r"src\main.rs"), "src/main.rs")

    def test_absolut_dalam_root_diterima(self):
        self.assertEqual(
            dr.validate_dev_path(ROOT, ROOT + r"\src\lib.rs"), "src/lib.rs")

    def test_traversal_ditolak(self):
        for p in (r"..\secret.txt", r"src\..\..\Windows\evil.txt",
                  r"E:\lain\file.txt", r"C:\Users\Pongo\file.txt"):
            with self.assertRaises(dr.DevError, msg=p):
                dr.validate_dev_path(ROOT, p)

    def test_sensitif_ditolak(self):
        for p in (".env", "config.local.json", "kunci.key", "a/token.txt",
                  ".git/config", "src/.env.local"):
            with self.assertRaises(dr.DevError, msg=p):
                dr.validate_dev_path(ROOT, p)

    def test_tanpa_proyek_ditolak(self):
        with self.assertRaises(dr.DevError):
            dr.validate_dev_path("", "src/main.rs")


class ValidateCommandTest(unittest.TestCase):
    def test_boleh(self):
        for argv in (["git", "diff"], ["git", "status"],
                     ["cargo", "test"], ["cargo", "check"],
                     ["python", "-m", "pytest", "-q"],
                     ["pytest", "tests/"], ["npm", "test"]):
            self.assertEqual(dr.validate_command(list(argv)), argv)

    def test_program_ditolak(self):
        for argv in (["rm", "-rf", "src"], ["curl", "http://x"],
                     ["del", "file"], ["powershell", "-c", "x"],
                     ["ssh", "host"]):
            with self.assertRaises(dr.DevError, msg=str(argv)):
                dr.validate_command(argv)

    def test_git_tulis_ditolak(self):
        for argv in (["git", "push"], ["git", "commit", "-m", "x"],
                     ["git", "add", "."], ["git", "reset", "--hard"],
                     ["git", "checkout", "main"]):
            with self.assertRaises(dr.DevError, msg=str(argv)):
                dr.validate_command(argv)

    def test_metachar_ditolak(self):
        for argv in (["cargo", "test; rm -rf /"], ["git", "log|cat"],
                     ["pytest", "$(whoami)"], ["git", "diff", "a&&b"]):
            with self.assertRaises(dr.DevError, msg=str(argv)):
                dr.validate_command(argv)

    def test_cargo_fmt_ditolak(self):
        with self.assertRaises(dr.DevError):
            dr.validate_command(["cargo", "fmt"])


class RolePolicyTest(unittest.TestCase):
    def test_reviewer_tulis_ditolak(self):
        with self.assertRaises(dr.DevError):
            dr.check_role_tool("Reviewer", "write_file", {"path": "a.rs"})
        with self.assertRaises(dr.DevError):
            dr.check_role_tool("Reviewer", "run_command",
                               {"argv": ["cargo", "test"]})
        dr.check_role_tool("Reviewer", "read_file", {"path": "a.rs"})
        dr.check_role_tool("Reviewer", "run_command",
                           {"argv": ["git", "diff"]})

    def test_tester_tulis_ditolak_tapi_uji_boleh(self):
        with self.assertRaises(dr.DevError):
            dr.check_role_tool("Tester", "write_file", {"path": "a.rs"})
        dr.check_role_tool("Tester", "run_command",
                           {"argv": ["cargo", "test"]})

    def test_developer_penuh(self):
        for tool in ("read_file", "write_file", "run_command", "list_dir",
                     "search_text"):
            dr.check_role_tool("Developer", tool, {"argv": ["git", "diff"]})

    def test_peran_tak_dikenal_baca_saja(self):
        with self.assertRaises(dr.DevError):
            dr.check_role_tool("???", "write_file", {"path": "a.rs"})
        dr.check_role_tool("???", "read_file", {"path": "a.rs"})


class DiffCardTest(unittest.TestCase):
    def test_entries_nomor_baris_dan_stat(self):
        old = "a\nb\nc\n"
        new = "a\nB\nc\nd\n"
        entries, adds, dels = dr.build_diff_entries(old, new)
        self.assertEqual((adds, dels), (2, 1))
        self.assertEqual([(e["n"], e["t"]) for e in entries],
                         [(2, "-"), (2, "+"), (4, "+")])
        card = dr.diff_card("src/x.rs", "rust", entries, adds, dels)
        self.assertEqual(card["dev"], "diff")
        self.assertEqual(card["file"], "src/x.rs")
        self.assertEqual(card["total_lines"], 3)
        self.assertEqual(card["additions"], 2)
        self.assertEqual(card["deletions"], 1)

    def test_diff_besar_dipotong_tapi_total_utuh(self):
        old = ""
        new = "\n".join(f"baris {i} " + "x" * 60 for i in range(500))
        entries, adds, dels = dr.build_diff_entries(old, new)
        card = dr.diff_card("big.rs", "rust", entries, adds, dels)
        self.assertLessEqual(len(json.dumps(card, ensure_ascii=False)),
                             dr.CARD_BUDGET)
        self.assertEqual(card["total_lines"], 500)
        self.assertLess(len(card["lines"]), 500)
        full = dr.full_diff_text(old, new, "big.rs")
        self.assertGreater(len(full.encode()), dr.CARD_BUDGET)

    def test_terminal_task_card_cocok_renderer(self):
        t = dr.terminal_card("cargo test", "ok\n" * 10, 0)
        self.assertEqual(
            set(t), {"dev", "command", "output", "exit_code"})
        self.assertEqual(t["dev"], "terminal")
        long_out = "y" * 20000
        t2 = dr.terminal_card("cmd", long_out, 1)
        self.assertLess(len(t2["output"]), 20000)
        self.assertIn("dipotong", t2["output"])
        c = dr.task_card("done", 2, 1, 1, 14000)
        self.assertEqual(c, {"dev": "task", "state": "done", "commands": 2,
                             "reads": 1, "searches": 1,
                             "duration_ms": 14000})


class LocalExecutorTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.ex = dr.LocalExecutor(self.tmp.name)
        Path(self.tmp.name, "src").mkdir()
        Path(self.tmp.name, "src", "main.rs").write_text("fn main() {}\n")

    def tearDown(self):
        self.tmp.cleanup()

    def test_baca_tulis_bulat(self):
        r = self.ex.execute("read_file", {"path": "src/main.rs"})
        self.assertTrue(r["ok"])
        self.assertIn("fn main", r["content"])
        w = self.ex.execute("write_file", {"path": "src/lib.rs",
                                           "content": "pub fn x() {}\n"})
        self.assertTrue(w["ok"])
        self.assertTrue(Path(self.tmp.name, "src", "lib.rs").exists())

    def test_tulis_sensitif_ditolak(self):
        r = self.ex.execute("write_file", {"path": ".env",
                                           "content": "K=1"})
        self.assertFalse(r["ok"])

    def test_baca_keluar_root_ditolak(self):
        r = self.ex.execute("read_file", {"path": "../rahasia.txt"})
        self.assertFalse(r["ok"])

    def test_run_timeout(self):
        r = self.ex.execute(
            "run_command",
            {"argv": ["node", "-e", "setTimeout(function(){},5000)"]},
            timeout_sec=1)
        self.assertFalse(r["ok"])
        self.assertTrue(r.get("timeout"))

    def test_run_program_ditolak(self):
        r = self.ex.execute("run_command", {"argv": ["rm", "-rf", "."]})
        self.assertFalse(r["ok"])

    def test_search(self):
        r = self.ex.execute("search_text", {"query": "main"})
        self.assertTrue(r["ok"])
        self.assertEqual(len(r["matches"]), 1)
        self.assertEqual(r["matches"][0]["line"], 1)


class BridgeExecutorTest(unittest.TestCase):
    def test_enqueue_poll_done(self):
        calls = []

        def http(method, path, body=None):
            calls.append((method, path, body))
            if method == "POST":
                self.assertEqual(body["kind"], "dev-read-file")
                self.assertEqual(body["approved_by"], "mr-wan")
                self.assertEqual(body["payload"]["approved_by"], "mr-wan")
                return [{"id": 42}]
            return [{"id": 42, "status": "done",
                     "result": {"exit_code": 0, "content": "isi"}}]

        ex = dr.BridgeExecutor("https://x.supabase.co", "anon",
                               poll_interval=0, poll_timeout=5, http=http)
        r = ex.execute("read_file", {"path": "src/main.rs"})
        self.assertTrue(r["ok"])
        self.assertEqual(r["content"], "isi")
        self.assertEqual(calls[0][0], "POST")
        self.assertIn("runner_tasks", calls[0][1])

    def test_rejected_diteruskan(self):
        def http(method, path, body=None):
            if method == "POST":
                return [{"id": 7}]
            return [{"id": 7, "status": "rejected",
                     "result": {"error": "belum di-ACC"}}]

        ex = dr.BridgeExecutor("https://x.supabase.co", "anon",
                               poll_interval=0, poll_timeout=5, http=http)
        r = ex.execute("write_file", {"path": "a.rs", "content": "x"})
        self.assertFalse(r["ok"])
        self.assertIn("ditolak", r["error"])

    def test_poll_timeout(self):
        def http(method, path, body=None):
            if method == "POST":
                return [{"id": 9}]
            return [{"id": 9, "status": "running", "result": {}}]

        ex = dr.BridgeExecutor("https://x.supabase.co", "anon",
                               poll_interval=0, poll_timeout=0.01, http=http)
        with self.assertRaises(dr.DevError):
            ex.execute("read_file", {"path": "a.rs"})

    def test_kind_tak_dikenal(self):
        ex = dr.BridgeExecutor("https://x.supabase.co", "anon",
                               poll_interval=0, poll_timeout=5,
                               http=lambda *a, **k: [])
        with self.assertRaises(dr.DevError):
            ex.enqueue("hapus-semua", {}, 60)


class FakeTalk:
    def __init__(self):
        self.posts = []
        self.rpc_calls = []
        self.rpc_responses = {}
        self.rpc_errors = {}
        self.presence_calls = []
        self.token = "tok-uji"

    def post(self, body, room_id=None, reply_to=None, attachments=None,
             card=None):
        self.posts.append({"body": body, "card": card,
                           "attachments": attachments,
                           "reply_to": reply_to})
        return {"ok": True, "id": len(self.posts)}

    def presence(self, status, note=""):
        self.presence_calls.append((status, note))

    def rpc(self, name, payload):
        self.rpc_calls.append((name, dict(payload)))
        if name in self.rpc_errors:
            raise RuntimeError(self.rpc_errors[name])
        return self.rpc_responses.get(name, {"ok": True})

    def upload(self, room_id, name, data, mime, cfg):
        return {"name": name, "url": "https://contoh/" + name,
                "type": mime, "size": len(data)}


class DevSessionTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.ex = dr.LocalExecutor(self.tmp.name)
        Path(self.tmp.name, "src").mkdir()
        Path(self.tmp.name, "src", "main.rs").write_text("fn main() {}\n")
        self.talk = FakeTalk()

    def tearDown(self):
        self.tmp.cleanup()

    def _session(self, role, replies):
        it = iter(replies)

        def text_fn(prompt, history=None):
            return next(it)

        return dr.DevSession(
            role=role, project={**PROJECT, "local_path": self.tmp.name},
            executor=self.ex, text_fn=text_fn, talk=self.talk,
            room_id="room-1", task_msg={"id": 99, "body": "tugas",
                                        "kind": "human"},
            max_steps=6, task_timeout=60)

    def test_developer_tulis_lalu_diff_task(self):
        replies = [
            json.dumps({"tool": "read_file",
                        "args": {"path": "src/main.rs"}}),
            json.dumps({"tool": "write_file",
                        "args": {"path": "src/main.rs",
                                 "content": "fn main() {\n    println!(\"hi\");\n}\n"}}),
            json.dumps({"tool": "run_command",
                        "args": {"argv": ["git", "status"]}}),
            json.dumps({"done": True, "summary": "Beres, ditambah print."}),
        ]
        s = self._session("Developer", replies)
        out = s.run("tambah print di main")
        self.assertEqual(out["state"], "done")
        self.assertEqual(out["changed"], ["src/main.rs"])
        self.assertEqual(out["commands"], 1)
        self.assertEqual(out["reads"], 1)
        cards = [p["card"] for p in self.talk.posts if p["card"]]
        kinds = [c["dev"] for c in cards]
        self.assertIn("diff", kinds)
        self.assertIn("task", kinds)
        task = [c for c in cards if c["dev"] == "task"][-1]
        self.assertEqual(task["state"], "done")
        self.assertEqual(task["commands"], 1)
        diff = [c for c in cards if c["dev"] == "diff"][0]
        self.assertEqual(diff["additions"], 3)
        self.assertEqual(diff["deletions"], 1)

    def test_whitelist_ditolak_lalu_model_perbaiki(self):
        replies = [
            json.dumps({"tool": "run_command",
                        "args": {"argv": ["rm", "-rf", "src"]}}),
            json.dumps({"tool": "read_file",
                        "args": {"path": "src/main.rs"}}),
            json.dumps({"done": True, "summary": "Cuma baca saja."}),
        ]
        s = self._session("Developer", replies)
        out = s.run("cek main")
        self.assertEqual(out["state"], "done")
        self.assertEqual(out["commands"], 0)
        self.assertEqual(out["reads"], 1)

    def test_reviewer_tidak_bisa_tulis(self):
        replies = [
            json.dumps({"tool": "write_file",
                        "args": {"path": "src/main.rs", "content": "x"}}),
            json.dumps({"done": True, "summary": "Tidak jadi tulis."}),
        ]
        s = self._session("Reviewer", replies)
        out = s.run("tinjau main")
        self.assertEqual(out["state"], "done")
        self.assertEqual(out["changed"], [])
        self.assertEqual(
            Path(self.tmp.name, "src", "main.rs").read_text(),
            "fn main() {}\n")

    def test_model_tanpa_json_gagal(self):
        s = self._session("Developer", ["halo, saya tidak pakai json",
                                        "masih bukan json"])
        out = s.run("tugas aneh")
        self.assertEqual(out["state"], "failed")
        cards = [p["card"] for p in self.talk.posts if p["card"]]
        task = [c for c in cards if c["dev"] == "task"][-1]
        self.assertEqual(task["state"], "failed")

    def test_diff_besar_jadi_lampiran(self):
        big = "\n".join(f"baris {i} " + "y" * 60 for i in range(500))
        replies = [
            json.dumps({"tool": "write_file",
                        "args": {"path": "big.rs", "content": big}}),
            json.dumps({"done": True, "summary": "File besar ditulis."}),
        ]
        s = self._session("Developer", replies)
        out = s.run("tulis file besar")
        self.assertEqual(out["state"], "done")
        diff_posts = [p for p in self.talk.posts
                      if p["card"] and p["card"]["dev"] == "diff"]
        self.assertEqual(len(diff_posts), 1)
        self.assertIsNotNone(diff_posts[0]["attachments"])
        self.assertEqual(diff_posts[0]["attachments"][0]["name"],
                         "dev-diff-big.rs.diff")


class ArtifactRoleTest(unittest.TestCase):
    def test_reviewer_baca_saja(self):
        dr.check_role_tool("Reviewer", "artifact_list", {})
        dr.check_role_tool("Reviewer", "artifact_get",
                           {"artifact_id": "x"})
        with self.assertRaises(dr.DevError):
            dr.check_role_tool("Reviewer", "artifact_save", {})

    def test_tester_baca_saja(self):
        dr.check_role_tool("Tester", "artifact_list", {})
        dr.check_role_tool("Tester", "artifact_get",
                           {"artifact_id": "x"})
        with self.assertRaises(dr.DevError):
            dr.check_role_tool("Tester", "artifact_save", {})

    def test_developer_penuh(self):
        for tool in ("artifact_list", "artifact_get", "artifact_save"):
            dr.check_role_tool("Developer", tool, {})

    def test_peran_tak_dikenal_tanpa_artifact(self):
        with self.assertRaises(dr.DevError):
            dr.check_role_tool("???", "artifact_list", {})


class ArtifactCardTest(unittest.TestCase):
    def test_pointer_cocok_renderer(self):
        c = dr.artifact_card("art-1", 3, "tambah fungsi X")
        self.assertEqual(c, {"dev": "artifact", "artifact_id": "art-1",
                             "version": 3, "summary": "tambah fungsi X"})


class ArtifactToolsTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.talk = FakeTalk()

    def tearDown(self):
        self.tmp.cleanup()

    def _session(self, role, replies=()):
        it = iter(replies)

        def text_fn(prompt, history=None):
            return next(it)

        return dr.DevSession(
            role=role, project={**PROJECT, "local_path": self.tmp.name},
            executor=dr.LocalExecutor(self.tmp.name), text_fn=text_fn,
            talk=self.talk, room_id="room-1",
            task_msg={"id": 99, "body": "tugas", "kind": "human"},
            max_steps=6, task_timeout=60)

    def test_save_berhasil_posting_pointer(self):
        self.talk.rpc_responses["talk_artifact_save"] = {
            "ok": True, "artifact_id": "art-1", "version": 3,
            "name": "x.py"}
        replies = [
            json.dumps({"tool": "artifact_save",
                        "args": {"artifact_id": "art-1", "base_version": 2,
                                 "content": "print(1)\n",
                                 "summary": "tambah print"}}),
            json.dumps({"done": True, "summary": "Artifact disimpan."}),
        ]
        s = self._session("Developer", replies)
        out = s.run("simpan artifact")
        self.assertEqual(out["state"], "done")
        names = [c[0] for c in self.talk.rpc_calls]
        self.assertIn("talk_artifact_save", names)
        payload = [c[1] for c in self.talk.rpc_calls
                   if c[0] == "talk_artifact_save"][0]
        self.assertEqual(payload["p_base_version"], 2)
        self.assertEqual(payload["p_content"], "print(1)\n")
        self.assertEqual(payload["p_token"], "tok-uji")
        self.assertEqual(payload["p_room_id"], "room-1")
        self.assertIn(("working", "sedang mengedit v3"),
                      self.talk.presence_calls)
        cards = [p["card"] for p in self.talk.posts if p["card"]]
        ptr = [c for c in cards if c["dev"] == "artifact"]
        self.assertEqual(len(ptr), 1)
        self.assertEqual(ptr[0]["artifact_id"], "art-1")
        self.assertEqual(ptr[0]["version"], 3)
        self.assertEqual(ptr[0]["summary"], "tambah print")

    def test_save_konflik_diteruskan_tanpa_pointer(self):
        self.talk.rpc_errors["talk_artifact_save"] = "versi sudah berubah"
        replies = [
            json.dumps({"tool": "artifact_save",
                        "args": {"artifact_id": "art-1", "base_version": 1,
                                 "content": "x", "summary": "coba"}}),
            json.dumps({"done": True, "summary": "Konflik, baca ulang."}),
        ]
        s = self._session("Developer", replies)
        out = s.run("simpan artifact basi")
        self.assertEqual(out["state"], "done")
        self.assertEqual(len(self.talk.rpc_calls), 1)
        cards = [p["card"] for p in self.talk.posts if p["card"]]
        self.assertFalse([c for c in cards if c["dev"] == "artifact"])

    def test_save_terlalu_besar_ditolak_lokal(self):
        s = self._session("Developer")
        r = s._run_tool("artifact_save",
                        {"artifact_id": "art-1", "base_version": 2,
                         "content": "x" * (dr.ARTIFACT_MAX_BYTES + 1),
                         "summary": "kegedean"})
        self.assertFalse(r["ok"])
        self.assertIn("100 KB", r["error"])
        self.assertEqual(self.talk.rpc_calls, [])

    def test_summary_kepanjangan_ditolak_lokal(self):
        s = self._session("Developer")
        r = s._run_tool("artifact_save",
                        {"artifact_id": "art-1", "base_version": 2,
                         "content": "x", "summary": "s" * 201})
        self.assertFalse(r["ok"])
        self.assertIn("200 karakter", r["error"])
        self.assertEqual(self.talk.rpc_calls, [])

    def test_buat_baru_kirim_nama_tipe(self):
        self.talk.rpc_responses["talk_artifact_save"] = {
            "ok": True, "artifact_id": "art-9", "version": 1,
            "name": "baru.py"}
        s = self._session("Developer")
        r = s._run_tool("artifact_save",
                        {"artifact_id": None, "name": "baru.py",
                         "type": "code", "base_version": 0,
                         "content": "x = 1\n", "summary": "v1"})
        self.assertTrue(r["ok"])
        self.assertEqual(r["version"], 1)
        payload = self.talk.rpc_calls[0][1]
        self.assertIsNone(payload["p_artifact_id"])
        self.assertEqual(payload["p_name"], "baru.py")
        self.assertEqual(payload["p_type"], "code")
        self.assertEqual(payload["p_room_id"], "room-1")

    def test_get_dan_list(self):
        self.talk.rpc_responses["talk_artifact_list"] = {
            "ok": True, "room_id": "room-1",
            "artifacts": [{"id": "art-1", "name": "x.py", "type": "code",
                           "current_version": 2}]}
        self.talk.rpc_responses["talk_artifact_get"] = {
            "ok": True, "artifact_id": "art-1", "version": 2,
            "content": "isi v2", "versions": []}
        s = self._session("Reviewer")
        lst = s._run_tool("artifact_list", {})
        self.assertTrue(lst["ok"])
        self.assertEqual(len(lst["artifacts"]), 1)
        self.assertNotIn("content", lst)
        got = s._run_tool("artifact_get",
                          {"artifact_id": "art-1", "version": 2})
        self.assertTrue(got["ok"])
        self.assertEqual(got["content"], "isi v2")
        self.assertEqual(got["version"], 2)
        by_name = {c[0]: c[1] for c in self.talk.rpc_calls}
        self.assertEqual(by_name["talk_artifact_list"]["p_room_id"],
                         "room-1")
        self.assertEqual(by_name["talk_artifact_get"]["p_room_id"],
                         "room-1")

    def test_ketiga_tool_kirim_p_room_id(self):
        # Follow-up patch artifact room fix (2026-12-18): jalur
        # agent-token mengabaikan p_room_id kalau tidak dikirim —
        # ketiga RPC artifact harus selalu membawa room tugas ini.
        self.talk.rpc_responses["talk_artifact_list"] = {
            "ok": True, "room_id": "room-1", "artifacts": []}
        self.talk.rpc_responses["talk_artifact_get"] = {
            "ok": True, "artifact_id": "art-1", "version": 1,
            "content": "x", "versions": []}
        self.talk.rpc_responses["talk_artifact_save"] = {
            "ok": True, "artifact_id": "art-1", "version": 2,
            "name": "x.py"}
        s = self._session("Developer")
        self.assertTrue(s._run_tool("artifact_list", {})["ok"])
        self.assertTrue(s._run_tool(
            "artifact_get", {"artifact_id": "art-1"})["ok"])
        self.assertTrue(s._run_tool(
            "artifact_save",
            {"artifact_id": "art-1", "base_version": 1,
             "content": "x", "summary": "v2"})["ok"])
        self.assertEqual(len(self.talk.rpc_calls), 3)
        for name, payload in self.talk.rpc_calls:
            self.assertEqual(payload["p_room_id"], "room-1",
                             name + " tanpa p_room_id")

    def test_reviewer_tidak_bisa_save_lewat_sesi(self):
        s = self._session("Reviewer")
        r = s._run_tool("artifact_save",
                        {"artifact_id": "art-1", "base_version": 2,
                         "content": "x", "summary": "coba"})
        self.assertFalse(r["ok"])
        self.assertEqual(self.talk.rpc_calls, [])

    def test_tester_tidak_bisa_save_lewat_sesi(self):
        s = self._session("Tester")
        r = s._run_tool("artifact_save",
                        {"artifact_id": "art-1", "base_version": 2,
                         "content": "x", "summary": "coba"})
        self.assertFalse(r["ok"])
        self.assertEqual(self.talk.rpc_calls, [])


class TalkPostCardTest(unittest.TestCase):
    def test_post_teruskan_p_card(self):
        import gemini_agent as ga
        seen = {}

        def fake_rpc(name, payload):
            seen.update(payload)
            return {"ok": True, "id": 1}

        talk = ga.Talk.__new__(ga.Talk)
        talk.url = "https://x.supabase.co"
        talk.anon = "anon"
        talk.token = "tok"
        talk.rpc = fake_rpc
        talk.post("halo", room_id="r1",
                  card={"dev": "task", "state": "done"})
        self.assertEqual(seen["p_card"],
                         {"dev": "task", "state": "done"})
        self.assertEqual(seen["p_body"], "halo")
        seen.clear()
        talk.post("biasa", room_id="r1")
        self.assertNotIn("p_card", seen)


class OasisStatusToolTest(unittest.TestCase):
    """Tool oasis_status (dev_runner.py) + render_oasis_status.py.

    Data contoh: angka PID/RAM/versi dari pembacaan nyata Oasis
    2026-12-18 02:03 WIB (PID 29256, WS 99 / Private 116,3 MB,
    0.1.56); started_at/uptime di fixture ini ilustratif.
    """
    RUNNING = {
        "running": True, "process_name": "Oasis", "process_count": 1,
        "pid": 29256,
        "exe_path": ("C:\\Users\\Pongo\\AppData\\Local\\Programs\\Oasis"
                     "\\Oasis.exe"),
        "version": "0.1.56", "working_set_mb": 99.0,
        "private_mb": 116.3, "started_at": "2026-12-18T01:30:00+07:00",
        "uptime_sec": 5400, "checked_at": "2026-12-18T02:03:00+07:00",
        "installed_version": "0.1.56",
        "installed_path": ("C:\\Users\\Pongo\\AppData\\Local\\Programs"
                           "\\Oasis\\Oasis.exe"),
    }
    STOPPED = {
        "running": False, "process_name": "Oasis", "process_count": 0,
        "pid": None, "exe_path": None, "version": None,
        "working_set_mb": None, "private_mb": None, "started_at": None,
        "uptime_sec": None, "checked_at": "2026-12-18T16:30:00+07:00",
        "installed_version": "0.1.56",
        "installed_path": ("C:\\Users\\Pongo\\AppData\\Local\\Programs"
                           "\\Oasis\\Oasis.exe"),
    }

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.talk = FakeTalk()
        tools = Path(self.tmp.name, "tools")
        tools.mkdir()
        (tools / "oasis-status.json").write_text(
            json.dumps(self.RUNNING), encoding="utf-8")
        template = Path(__file__).resolve().parent / "oasis_status_template.html"
        (tools / "oasis-status-template.html").write_text(
            template.read_text(encoding="utf-8"), encoding="utf-8")

    def tearDown(self):
        self.tmp.cleanup()

    def _session(self, role):
        return dr.DevSession(
            role=role, project={**PROJECT, "local_path": self.tmp.name},
            executor=dr.LocalExecutor(self.tmp.name), text_fn=lambda p, h=None: "{}",
            talk=self.talk, room_id="room-1",
            task_msg={"id": 99, "body": "tugas", "kind": "human"},
            max_steps=6, task_timeout=60)

    def _save_payload(self):
        return [c[1] for c in self.talk.rpc_calls
                if c[0] == "talk_artifact_save"][0]

    def test_create_baru(self):
        self.talk.rpc_responses["talk_artifact_save"] = {
            "ok": True, "artifact_id": "art-status", "version": 1,
            "name": "oasis_live_status"}
        s = self._session("Developer")
        r = s._run_tool("oasis_status", {})
        self.assertTrue(r["ok"], r)
        self.assertEqual(r["artifact_id"], "art-status")
        self.assertEqual(r["version"], 1)
        self.assertTrue(r["running"])
        self.assertEqual(r["checked_at"], "2026-12-18T02:03:00+07:00")
        payload = self._save_payload()
        self.assertIsNone(payload["p_artifact_id"])
        self.assertEqual(payload["p_name"], "oasis_live_status")
        self.assertEqual(payload["p_type"], "html")
        self.assertEqual(payload["p_room_id"], "room-1")
        self.assertEqual(payload["p_base_version"], 0)
        content = payload["p_content"]
        self.assertIn("JALAN", content)
        self.assertIn("29256", content)
        self.assertIn("99,0 MB", content)
        self.assertIn("116,3 MB", content)
        self.assertIn("1j 30m", content)
        self.assertNotIn("{{", content)
        self.assertLess(len(content.encode("utf-8")), dr.ARTIFACT_MAX_BYTES)
        cards = [p["card"] for p in self.talk.posts if p["card"]]
        ptr = [c for c in cards if c["dev"] == "artifact"]
        self.assertEqual(len(ptr), 1)
        self.assertEqual(ptr[0]["artifact_id"], "art-status")

    def test_update_pakai_base_version(self):
        self.talk.rpc_responses["talk_artifact_get"] = {
            "ok": True, "artifact_id": "art-status", "current_version": 2,
            "version": 2, "name": "oasis_live_status", "type": "html",
            "content": "lama"}
        self.talk.rpc_responses["talk_artifact_save"] = {
            "ok": True, "artifact_id": "art-status", "version": 3,
            "name": "oasis_live_status"}
        s = self._session("Developer")
        r = s._run_tool("oasis_status", {"artifact_id": "art-status"})
        self.assertTrue(r["ok"], r)
        self.assertEqual(r["version"], 3)
        payload = self._save_payload()
        self.assertEqual(payload["p_artifact_id"], "art-status")
        self.assertEqual(payload["p_base_version"], 2)

    def test_tester_ditolak(self):
        s = self._session("Tester")
        r = s._run_tool("oasis_status", {})
        self.assertFalse(r["ok"])
        self.assertEqual(self.talk.rpc_calls, [])

    def test_json_tidak_ada(self):
        Path(self.tmp.name, "tools", "oasis-status.json").unlink()
        s = self._session("Developer")
        r = s._run_tool("oasis_status", {})
        self.assertFalse(r["ok"])
        self.assertIn("refresh", r["error"])
        self.assertEqual(self.talk.rpc_calls, [])

    def test_status_mati_tidak_mengarang(self):
        (Path(self.tmp.name, "tools", "oasis-status.json")
         .write_text(json.dumps(self.STOPPED), encoding="utf-8"))
        self.talk.rpc_responses["talk_artifact_save"] = {
            "ok": True, "artifact_id": "art-status", "version": 1,
            "name": "oasis_live_status"}
        s = self._session("Developer")
        r = s._run_tool("oasis_status", {})
        self.assertTrue(r["ok"], r)
        self.assertFalse(r["running"])
        content = self._save_payload()["p_content"]
        self.assertIn("TIDAK JALAN", content)
        self.assertNotIn("29256", content)
        self.assertNotIn("116,3 MB", content)

    def test_template_tidak_ada(self):
        Path(self.tmp.name, "tools", "oasis-status-template.html").unlink()
        s = self._session("Developer")
        r = s._run_tool("oasis_status", {})
        self.assertFalse(r["ok"])
        self.assertEqual(self.talk.rpc_calls, [])


class RenderOasisStatusTest(unittest.TestCase):
    def setUp(self):
        template = Path(__file__).resolve().parent / "oasis_status_template.html"
        self.template = template.read_text(encoding="utf-8")

    def test_render_jalan(self):
        out = ros.render_status_html(
            self.template, OasisStatusToolTest.RUNNING)
        self.assertIn("JALAN", out)
        self.assertIn("29256", out)
        self.assertIn("99,0 MB", out)
        self.assertIn("116,3 MB", out)
        self.assertIn("1j 30m", out)
        self.assertIn("2026-12-18 02:03 WIB", out)
        self.assertNotIn("{{", out)
        self.assertLess(len(out.encode("utf-8")), 102400)
        self.assertNotIn("http://", out)
        self.assertNotIn("https://", out)
        self.assertNotIn("<script", out.lower())

    def test_render_mati(self):
        out = ros.render_status_html(
            self.template, OasisStatusToolTest.STOPPED)
        self.assertIn("TIDAK JALAN", out)
        self.assertNotIn("29256", out)
        self.assertIn("tidak jalan di laptop", out)

    def test_data_tidak_konsisten_ditolak(self):
        bad = dict(OasisStatusToolTest.STOPPED, pid=123)
        with self.assertRaises(ValueError):
            ros.render_status_html(self.template, bad)
        bad = dict(OasisStatusToolTest.RUNNING, pid=None)
        with self.assertRaises(ValueError):
            ros.render_status_html(self.template, bad)
        bad = dict(OasisStatusToolTest.RUNNING)
        del bad["checked_at"]
        with self.assertRaises(ValueError):
            ros.render_status_html(self.template, bad)

    def test_escape(self):
        data = dict(OasisStatusToolTest.RUNNING,
                    exe_path='C:\\x\\<b>&"y.exe')
        out = ros.render_status_html(self.template, data)
        self.assertIn("&lt;b&gt;", out)
        self.assertNotIn('<b>&"y.exe', out)

    def test_format(self):
        self.assertEqual(ros.format_uptime(5400), "1j 30m")
        self.assertEqual(ros.format_uptime(45), "45d")
        self.assertEqual(ros.format_uptime(90), "1m")
        self.assertEqual(ros.format_uptime(None), "-")
        self.assertEqual(ros.format_mb(116.3), "116,3 MB")
        self.assertEqual(ros.format_mb(None), "-")
        self.assertEqual(ros.format_wib("2026-12-18T16:35:00+07:00"),
                         "2026-12-18 16:35 WIB")

    def test_summary(self):
        s = ros.summary_for(OasisStatusToolTest.RUNNING)
        self.assertIn("jalan", s)
        self.assertIn("116,3 MB", s)
        self.assertLessEqual(len(s), 200)

    def test_installed_ada_tanpa_info_versi(self):
        # File exe ada tapi tanpa FileVersion -> jangan klaim hilang.
        data = dict(OasisStatusToolTest.STOPPED,
                    installed_version=None, installed_exists=True)
        out = ros.render_status_html(self.template, data)
        self.assertIn("ada (tanpa info versi)", out)
        # File exe tetap tampil (jalur terinstal) walau tidak jalan.
        self.assertIn("C:\\Users\\Pongo\\AppData\\Local\\Programs\\Oasis"
                      "\\Oasis.exe", out)

    def test_installed_tidak_ditemukan(self):
        data = dict(OasisStatusToolTest.STOPPED,
                    installed_version=None, installed_exists=False,
                    installed_path=None)
        out = ros.render_status_html(self.template, data)
        self.assertIn("tidak ditemukan", out)

    def test_installed_json_lama_tanpa_flag(self):
        # JSON lama tanpa installed_exists -> "tidak tercatat".
        data = dict(OasisStatusToolTest.STOPPED, installed_version=None)
        out = ros.render_status_html(self.template, data)
        self.assertIn("tidak tercatat", out)


if __name__ == "__main__":
    unittest.main()
