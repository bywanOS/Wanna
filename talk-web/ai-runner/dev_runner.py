#!/usr/bin/env python3
"""Dev runner — perluasan ai-runner dengan tool-use (Dev room).

Satu Muse (Wanna) menjalankan peran Reviewer / Developer / Tester
sebagai sub-agent-nya sendiri: tiap peran adalah anggota Talk dengan
token masing-masing, runner di belakangnya yang mengeksekusi tool
(baca/tulis file, jalankan perintah) lalu mem-posting hasilnya
sebagai pesan card.dev (diff / terminal / task) ke Dev room.

Jalur eksekusi — kode jalan di LAPTOP via WannaRunner, bukan di VM:
  DevSession (VM, di runner.py) -> BridgeExecutor -> tabel Supabase
  `runner_tasks` (kind dev-*) -> WannaRunner di laptop mengeksekusi
  -> hasil kembali -> DevSession posting card.dev ke Talk.
LocalExecutor hanya untuk tes + pengembangan VM (aktif kalau env
WANNA_DEV_LOCAL_ROOT terisi); di produksi jalurnya selalu bridge.

Batas keamanan (mengikuti preseden WannaRunner, whitelist.py):
  - ACC = pesan manusia di Dev room yang menargetkan sub-agent Dev.
    Runner TIDAK PERNAH membuat task atas inisiatif sendiri, dan
    hanya pesan kind 'human' yang memicu DevSession.
  - approved_by tugas runner_tasks HARUS 'mr-wan'.
  - Semua path file harus berada di bawah project local_path
    (rooms.project); keluar dari root, traversal `..`, dan file
    sensitif (.env, *.key, token, secret, config.local, .git)
    DITOLAK sebelum dieksekusi.
  - Perintah tanpa shell (argv list): program pertama harus ada di
    allowlist, argumen tidak boleh mengandung karakter shell
    (`; & | ` $ > <`, newline, `$(`, `||`, `&&`).
  - Peran membatasi tool: Reviewer baca saja, Tester baca + uji,
    Developer penuh. Perintah git tulis (add/commit/push/pull)
    tidak ada di v1.
  - Artifact (§8): tool artifact_list / artifact_get / artifact_save
    lewat RPC talk_artifact_* (patch-artifact.sql); save yang
    berhasil mem-posting pointer card.dev='artifact'. Reviewer
    list/get saja, Tester list/get saja, Developer penuh.
    Batas 100 KB per versi, summary maks 200 karakter; konflik
    'versi sudah berubah' -> baca ulang, tanpa kunci tulis.
  - Live status Oasis: tool oasis_status (Developer saja) menyimpan
    artifact oasis_live_status dari tools/oasis-status.json +
    tools/oasis-status-template.html di root proyek. JSON-nya ditulis
    tools/oasis-status.ps1 yang dijalankan WannaRunner kind "audit"
    (baca-saja); tool ini TIDAK membaca proses sendiri — kalau JSON
    belum ada, gagal dengan jujur, jangan mengarang status.
  - Batas praktis card 16 KB: diff besar jadi lampiran
    (bucket talk-attachments), output terminal dipotong.

Aktif penuh sesudah `patch-dev-runner.sql` dijalankan di live
(ACC Mr Wan) + whitelist WannaRunner di laptop ditambah kind dev-*
(lihat laptop-whitelist-dev.py). Sebelum itu DevSession nonaktif
dan runner tetap membalas chat biasa.
"""
from __future__ import annotations

import difflib
import json
import re
import subprocess
import time
import urllib.request
import uuid
from pathlib import Path, PureWindowsPath

# --- Batas (mengikuti spek §5 + renderer app.js) -------------------
CARD_LIMIT = 16384          # batas praktis card jsonb (§5)
CARD_BUDGET = 15000         # anggaran isi card (sisakan headroom)
TERMINAL_CARD_OUTPUT = 12000  # output di card terminal (renderer potong 2000)
READ_MAX = 200_000          # baca file: maks karakter
WRITE_MAX = 200_000         # tulis file: maks karakter
ARTIFACT_MAX_BYTES = 102400  # isi artifact: maks 100 KB per versi (§8.8)
ARTIFACT_SUMMARY_MAX = 200   # ringkasan versi: maks 200 karakter (§8.2)
SEARCH_MAX_MATCHES = 50
CMD_TIMEOUT_DEFAULT = 300   # detik per perintah (maks 600 ikut protokol)
TASK_TIMEOUT_DEFAULT = 900  # detik per sesi tugas
MAX_STEPS = 12              # langkah tool-use per tugas
BRIDGE_POLL_INTERVAL = 5.0
BRIDGE_POLL_TIMEOUT = 660   # > timeout_sec task (600) + jeda
DEV_TASK_KINDS = {"dev-read-file", "dev-write-file", "dev-run-command",
                  "dev-list-dir", "dev-search"}

# Program yang boleh dijalankan (argv[0]); tanpa shell.
ALLOWED_PROGRAMS = {"git", "cargo", "python", "python3", "pytest",
                    "npm", "node"}
# Subcommand git yang diizinkan: baca saja. Tulis (add/commit/push/
# pull/fetch/checkout) TIDAK ADA di v1.
GIT_READ_SUBCOMMANDS = {"status", "diff", "log", "show", "branch",
                        "rev-parse"}
CARGO_SUBCOMMANDS = {"test", "check", "build", "clippy"}
# Karakter shell yang selalu ditolak di argumen (sama FORBIDDEN_RE
# di laptop-runner whitelist.py).
FORBIDDEN_RE = re.compile(r"[;&|`$><\n\r]|\$\(|\|\||&&")
# Nama file yang tidak pernah boleh dibaca/ditulis runner.
SENSITIVE_RE = re.compile(
    r"(^|[/\\])(\.env(\..*)?|\.git([/\\]|$)|config\.local.*|"
    r"[^/\\]*(\.key|\.pem|\.p12|\.pfx|\.keystore)$|"
    r"[^/\\]*(token|secret|credential)[^/\\]*$)",
    re.IGNORECASE)


class DevError(RuntimeError):
    """Kegagalan Dev runner (validasi, timeout, bridge)."""


# --- Validasi --------------------------------------------------------
def validate_dev_path(project_root: str, path: str) -> str:
    """Kembalikan path relatif aman di bawah project_root (Windows).

    Menolak: path absolut di luar root, traversal `..`, dan file
    sensitif. Mengembalikan path relatif dengan `/` sebagai pemisah.
    """
    if not isinstance(path, str) or not path.strip():
        raise DevError("path kosong")
    if not project_root or not str(project_root).strip():
        raise DevError("proyek belum diketahui — Dev tools nonaktif")
    if SENSITIVE_RE.search(path):
        raise DevError(f"path sensitif, ditolak: {path}")
    root = PureWindowsPath(project_root)
    p = PureWindowsPath(path)
    if p.is_absolute():
        full = p
    else:
        full = root.joinpath(p)
    # Normalisasi .. tanpa menyentuh filesystem.
    parts = []
    for part in full.parts:
        if part in (".", ""):
            continue
        if part == "..":
            if not parts:
                raise DevError(f"path keluar dari proyek: {path}")
            parts.pop()
            continue
        parts.append(part)
    norm = PureWindowsPath(*parts)
    root_parts = [x.lower() for x in PureWindowsPath(root).parts]
    if [x.lower() for x in norm.parts[:len(root_parts)]] != root_parts:
        raise DevError(f"path di luar proyek: {path}")
    rel = "/".join(norm.parts[len(root_parts):])
    return rel  # "" = root proyek (boleh untuk list_dir/search saja)


def validate_command(argv) -> list:
    """Kembalikan argv yang lolos allowlist, atau raise DevError."""
    if not isinstance(argv, list) or not argv \
            or not all(isinstance(a, str) and a for a in argv):
        raise DevError("argv harus list string tak kosong")
    if len(argv) > 20 or any(len(a) > 500 for a in argv):
        raise DevError("argv terlalu panjang")
    for a in argv:
        if FORBIDDEN_RE.search(a):
            raise DevError(f"argumen mengandung karakter terlarang: {a!r}")
    prog = argv[0].lower()
    if prog not in ALLOWED_PROGRAMS:
        raise DevError(f"program tidak diizinkan: {argv[0]}")
    if prog == "git":
        if len(argv) < 2 or argv[1] not in GIT_READ_SUBCOMMANDS:
            raise DevError(
                "git hanya subcommand baca: "
                + ", ".join(sorted(GIT_READ_SUBCOMMANDS)))
        if "--" in argv[1:]:
            raise DevError("git: flag '--' ditolak")
    elif prog == "cargo":
        if len(argv) < 2 or argv[1] not in CARGO_SUBCOMMANDS:
            raise DevError(
                "cargo hanya: " + ", ".join(sorted(CARGO_SUBCOMMANDS)))
    elif prog in ("python", "python3"):
        if argv[1:3] != ["-m", "pytest"] \
                and argv[1:3] != ["-m", "py_compile"]:
            raise DevError("python hanya -m pytest / -m py_compile")
    elif prog == "npm":
        if len(argv) < 2 or argv[1] not in ("test", "run", "ls"):
            raise DevError("npm hanya test / run / ls")
    return list(argv)


# Peran -> tool yang boleh dipakai. Reviewer baca saja (run_command
# pun cuma git baca), Tester baca + uji, Developer penuh.
# Artifact (§8): Reviewer baca saja (list/get), Tester baca + uji
# (list/get — uji jalan lewat run_command, bukan lewat save),
# Developer penuh (save/get/list). Tanpa peran = baca file saja.
ROLE_TOOLS = {
    "developer": {"read_file", "write_file", "run_command", "list_dir",
                  "search_text", "artifact_save", "artifact_get",
                  "artifact_list", "oasis_status"},
    "tester": {"read_file", "run_command", "list_dir", "search_text",
               "artifact_get", "artifact_list"},
    "reviewer": {"read_file", "list_dir", "search_text", "run_command",
                 "artifact_get", "artifact_list"},
}
ROLE_READONLY_RUN = {"reviewer"}  # run_command cuma git baca


def role_tools(role: str) -> set:
    return set(ROLE_TOOLS.get((role or "").strip().lower(),
                              {"read_file", "list_dir", "search_text"}))


def check_role_tool(role: str, tool: str, args: dict) -> None:
    """Raise DevError kalau peran tidak boleh memakai tool itu."""
    if tool not in role_tools(role):
        raise DevError(f"peran {role or '?'} tidak boleh memakai {tool}")
    if tool == "run_command" \
            and (role or "").strip().lower() in ROLE_READONLY_RUN:
        argv = (args or {}).get("argv") or []
        if not argv or argv[0].lower() != "git":
            raise DevError("Reviewer hanya boleh git baca (diff/status/log)")


# --- Builder card (harus cocok dengan renderer talk-web/app.js) -----
def build_diff_entries(old_text: str, new_text: str):
    """Daftar baris berubah {n, t, text} + jumlah tambah/hapus.

    n = nomor baris di file yang relevan (baru untuk '+'/' ',
    lama untuk '-'). Hanya baris berubah yang masuk card;
    konteks penuh ada di teks diff lengkap.
    """
    old_lines = (old_text or "").splitlines()
    new_lines = (new_text or "").splitlines()
    sm = difflib.SequenceMatcher(a=old_lines, b=new_lines, autojunk=False)
    entries, additions, deletions = [], 0, 0
    for tag, i1, i2, j1, j2 in sm.get_opcodes():
        if tag == "equal":
            continue
        if tag in ("delete", "replace"):
            for k in range(i2 - i1):
                entries.append({"n": i1 + k + 1, "t": "-",
                                "text": old_lines[i1 + k]})
                deletions += 1
        if tag in ("insert", "replace"):
            for k in range(j2 - j1):
                entries.append({"n": j1 + k + 1, "t": "+",
                                "text": new_lines[j1 + k]})
                additions += 1
    return entries, additions, deletions


def full_diff_text(old_text: str, new_text: str, path: str) -> str:
    """Unified diff lengkap (konteks 3 baris) — isi lampiran."""
    diff = difflib.unified_diff(
        (old_text or "").splitlines(keepends=True),
        (new_text or "").splitlines(keepends=True),
        fromfile=f"a/{path}", tofile=f"b/{path}", n=3)
    return "".join(diff)


def diff_card(path: str, lang: str, entries, additions: int,
              deletions: int):
    """Card diff di bawah CARD_BUDGET; total_lines tetap penuh."""
    total = len(entries)
    lines = list(entries)
    card = {"dev": "diff", "file": path, "lang": lang or "",
            "lines": lines, "total_lines": total,
            "additions": additions, "deletions": deletions,
            "collapsed": True}
    while lines and len(json.dumps(card, ensure_ascii=False)) > CARD_BUDGET:
        lines = lines[:-1]
        card["lines"] = lines
    return card


def terminal_card(command: str, output: str, exit_code):
    out = str(output or "")
    if len(out) > TERMINAL_CARD_OUTPUT:
        out = out[:TERMINAL_CARD_OUTPUT] + (
            f"\n… output dipotong ({len(output)} karakter)")
    return {"dev": "terminal", "command": command,
            "output": out, "exit_code": exit_code}


def task_card(state: str, commands: int, reads: int, searches: int,
              duration_ms: int):
    return {"dev": "task", "state": state, "commands": commands,
            "reads": reads, "searches": searches,
            "duration_ms": duration_ms}


def artifact_card(artifact_id, version, summary):
    """Pointer artifact di pesan (§8.2) — HARUS cocok dengan renderer
    talk-web/app.js devArtifactCardEl: hanya pointer kecil, isi penuh
    TIDAK PERNAH masuk pesan (hemat egress, §8.5)."""
    return {"dev": "artifact", "artifact_id": artifact_id,
            "version": version, "summary": summary or ""}


def lang_of(path: str) -> str:
    ext = (path.rsplit(".", 1)[-1].lower() if "." in path else "")
    return {"rs": "rust", "py": "python", "js": "javascript",
            "ts": "typescript", "json": "json", "toml": "toml",
            "md": "markdown", "html": "html", "css": "css",
            "sql": "sql"}.get(ext, "")


# --- Executor --------------------------------------------------------
class LocalExecutor:
    """Eksekusi langsung di filesystem lokal (tes + dev VM saja).

    Aktif hanya kalau operator mengisi WANNA_DEV_LOCAL_ROOT.
    Validasi path/perintah SAMA dengan jalur bridge.
    """

    def __init__(self, root):
        self.root = Path(root)

    def _resolve(self, path: str) -> Path:
        rel = validate_dev_path(str(self.root), path)
        return self.root.joinpath(*rel.split("/"))

    def execute(self, tool: str, args: dict, timeout_sec: int = 300):
        try:
            return self._execute_inner(tool, args, timeout_sec)
        except DevError as e:
            return {"ok": False, "error": str(e)}

    def _execute_inner(self, tool: str, args: dict, timeout_sec: int = 300):
        args = dict(args or {})
        if tool == "read_file":
            p = self._resolve(args["path"])
            try:
                text = p.read_text(encoding="utf-8", errors="replace")
            except FileNotFoundError:
                return {"ok": False, "error": f"file tidak ada: {args['path']}"}
            except OSError as e:
                return {"ok": False, "error": str(e)}
            truncated = len(text) > READ_MAX
            return {"ok": True, "content": text[:READ_MAX],
                    "truncated": truncated, "chars": len(text)}
        if tool == "write_file":
            content = args.get("content", "")
            if not isinstance(content, str) or len(content) > WRITE_MAX:
                return {"ok": False,
                        "error": f"content harus string <= {WRITE_MAX} karakter"}
            try:
                p = self._resolve(args["path"])
                p.parent.mkdir(parents=True, exist_ok=True)
                p.write_text(content, encoding="utf-8")
            except OSError as e:
                return {"ok": False, "error": str(e)}
            return {"ok": True, "bytes": len(content.encode("utf-8"))}
        if tool == "list_dir":
            p = self._resolve(args.get("path") or ".")
            try:
                entries = [{"name": e.name, "dir": e.is_dir()}
                           for e in sorted(p.iterdir(), key=lambda e: e.name)]
            except FileNotFoundError:
                return {"ok": False, "error": f"folder tidak ada: {args.get('path')}"}
            except OSError as e:
                return {"ok": False, "error": str(e)}
            return {"ok": True, "entries": entries}
        if tool == "search_text":
            query = args.get("query", "")
            if not isinstance(query, str) or not query:
                return {"ok": False, "error": "query kosong"}
            base = self._resolve(args.get("path") or ".")
            skip = {".git", "target", "node_modules", "__pycache__",
                    "dist", "build"}
            matches = []
            try:
                for f in sorted(base.rglob("*")):
                    if len(matches) >= SEARCH_MAX_MATCHES:
                        break
                    if not f.is_file() or any(s in f.parts for s in skip):
                        continue
                    if f.stat().st_size > 1_000_000:
                        continue
                    try:
                        lines = f.read_text(encoding="utf-8",
                                            errors="strict").splitlines()
                    except (UnicodeDecodeError, OSError):
                        continue
                    for i, line in enumerate(lines, 1):
                        if query in line:
                            matches.append({
                                "path": str(f.relative_to(self.root)),
                                "line": i, "text": line[:300]})
                            if len(matches) >= SEARCH_MAX_MATCHES:
                                break
            except OSError as e:
                return {"ok": False, "error": str(e)}
            return {"ok": True, "matches": matches}
        if tool == "run_command":
            try:
                argv = validate_command(args.get("argv"))
            except DevError as e:
                return {"ok": False, "error": str(e)}
            try:
                proc = subprocess.run(
                    argv, cwd=str(self.root), capture_output=True,
                    text=True, timeout=timeout_sec, shell=False)
            except subprocess.TimeoutExpired:
                return {"ok": False,
                        "error": f"timeout {timeout_sec} dtk",
                        "timeout": True}
            except OSError as e:
                return {"ok": False, "error": str(e)}
            out = (proc.stdout or "") + (proc.stderr or "")
            return {"ok": proc.returncode == 0,
                    "exit_code": proc.returncode, "output": out[-4000:]}
        return {"ok": False, "error": f"tool tidak dikenal: {tool}"}


class BridgeExecutor:
    """Eksekusi via tabel Supabase runner_tasks -> WannaRunner laptop.

    Enqueue task kind dev-* (approved_by='mr-wan'), poll sampai
    status final. Tanpa shell di sisi laptop (lihat fragment
    laptop-whitelist-dev.py yang harus ditambah ke WannaRunner).
    """

    def __init__(self, url: str, anon_key: str,
                 poll_interval: float = BRIDGE_POLL_INTERVAL,
                 poll_timeout: float = BRIDGE_POLL_TIMEOUT,
                 http=None):
        self.url = url.rstrip("/")
        self.anon = anon_key
        self.poll_interval = poll_interval
        self.poll_timeout = poll_timeout
        self._http = http or self._http_default

    def _http_default(self, method, path, body=None):
        req = urllib.request.Request(
            self.url + "/rest/v1/" + path,
            data=json.dumps(body).encode() if body is not None else None,
            method=method)
        req.add_header("apikey", self.anon)
        req.add_header("Authorization", "Bearer " + self.anon)
        req.add_header("Content-Type", "application/json")
        req.add_header("Prefer", "return=representation")
        with urllib.request.urlopen(req, timeout=30) as resp:
            return json.loads(resp.read() or b"[]")

    def enqueue(self, kind: str, args: dict, timeout_sec: int):
        if kind not in DEV_TASK_KINDS:
            raise DevError(f"kind runner_tasks tidak dikenal: {kind}")
        payload = {"id": f"dev-{uuid.uuid4().hex[:12]}", "kind": kind,
                   "approved_by": "mr-wan",
                   "approved_at": time.strftime("%Y-%m-%dT%H:%M:%S+00:00",
                                                time.gmtime()),
                   "source_chat": "Dev",
                   "args": args, "timeout_sec": timeout_sec}
        rows = self._http("POST", "runner_tasks",
                          {"kind": kind, "payload": payload,
                           "approved_by": "mr-wan", "status": "pending"})
        if not rows:
            raise DevError("enqueue runner_tasks: tidak ada baris kembali")
        return rows[0]["id"]

    def wait(self, row_id, timeout_sec: float):
        deadline = time.monotonic() + timeout_sec
        while True:
            rows = self._http(
                "GET",
                f"runner_tasks?id=eq.{row_id}&select=status,result")
            if rows and rows[0].get("status") in (
                    "done", "failed", "rejected"):
                return rows[0]
            if time.monotonic() >= deadline:
                raise DevError(
                    f"timeout menunggu runner_tasks id={row_id}")
            time.sleep(self.poll_interval)

    def execute(self, tool: str, args: dict, timeout_sec: int = 300):
        kind = {"read_file": "dev-read-file",
                "write_file": "dev-write-file",
                "run_command": "dev-run-command",
                "list_dir": "dev-list-dir",
                "search_text": "dev-search"}.get(tool)
        if kind is None:
            return {"ok": False, "error": f"tool tidak dikenal: {tool}"}
        row_id = self.enqueue(kind, dict(args or {}),
                              min(timeout_sec, 600))
        row = self.wait(row_id, self.poll_timeout)
        status = row.get("status")
        result = row.get("result") or {}
        if status == "rejected":
            return {"ok": False,
                    "error": f"ditolak laptop: {result.get('error', '')}"}
        if status != "done":
            return {"ok": False,
                    "error": f"task gagal: {result.get('error', '')}"}
        out = {"ok": True}
        out.update(result)
        return out


# --- Sesi tool-use ---------------------------------------------------
TOOL_SPEC = (
    "Kamu sub-agent Dev di Wanna Talk. Balas HANYA satu JSON per giliran:\n"
    "  {\"tool\": \"read_file\", \"args\": {\"path\": \"src/main.rs\"}}\n"
    "  {\"tool\": \"write_file\", \"args\": {\"path\": \"...\", \"content\": \"...\"}}\n"
    "  {\"tool\": \"run_command\", \"args\": {\"argv\": [\"cargo\", \"test\"], \"timeout_sec\": 120}}\n"
    "  {\"tool\": \"list_dir\", \"args\": {\"path\": \"src\"}}\n"
    "  {\"tool\": \"search_text\", \"args\": {\"query\": \"fn main\", \"path\": \"src\"}}\n"
    "  {\"tool\": \"artifact_list\", \"args\": {}}\n"
    "  {\"tool\": \"artifact_get\", \"args\": {\"artifact_id\": \"...\", \"version\": 3}}\n"
    "  {\"tool\": \"artifact_save\", \"args\": {\"artifact_id\": \"...\", \"base_version\": 2, \"content\": \"...\", \"summary\": \"tambah fungsi X\"}}\n"
    "  {\"tool\": \"oasis_status\", \"args\": {\"artifact_id\": \"...\"}}\n"
    "  {\"done\": true, \"summary\": \"ringkasan singkat hasil kerja\"}\n"
    "  {\"ask\": \"pertanyaan kalau tugas tidak jelas / butuh keputusan\"}\n"
    "Aturan: path relatif terhadap root proyek, tanpa shell, tanpa "
    "perintah di luar allowlist. Tulis file hanya sesudah membaca versi "
    "lamanya. Artifact baru: artifact_id kosong + name + type "
    "(code/doc/html). Simpan artifact selalu dari versi yang terakhir "
    "dibaca (base_version); kalau ditolak 'versi sudah berubah', baca "
    "ulang dulu (artifact_get) lalu gabung manual. oasis_status hanya "
    "Developer: baca tools/oasis-status.json + template dari proyek — "
    "kalau JSON belum ada (belum di-refresh audit), laporkan, jangan "
    "mengarang status. Selesai kalau tugas beres atau jelas tidak bisa — "
    "jangan mengulang tool yang sama lebih dari 2 kali."
)

_JSON_RE = re.compile(r"\{.*\}", re.DOTALL)


def parse_model_reply(text: str) -> dict:
    """Ambil satu objek JSON dari balasan model (toleran teks di sekitar)."""
    m = _JSON_RE.search(text or "")
    if not m:
        raise DevError("model tidak membalas JSON")
    try:
        obj = json.loads(m.group(0))
    except json.JSONDecodeError as e:
        raise DevError(f"JSON model rusak: {e}")
    if not isinstance(obj, dict):
        raise DevError("balasan model bukan objek JSON")
    return obj


class DevSession:
    """Satu tugas Dev: loop model -> validasi -> eksekusi -> card.dev."""

    def __init__(self, role: str, project: dict, executor, text_fn,
                 talk, room_id, task_msg: dict,
                 max_steps: int = MAX_STEPS,
                 task_timeout: int = TASK_TIMEOUT_DEFAULT):
        self.role = role or ""
        self.project = project or {}
        self.executor = executor
        self.text_fn = text_fn  # (prompt, history) -> str
        self.talk = talk        # ga.Talk (post/presence/upload)
        self.room_id = room_id
        self.task_msg = task_msg or {}
        self.max_steps = max_steps
        self.task_timeout = task_timeout
        self.commands = 0
        self.reads = 0
        self.searches = 0
        self.started = time.monotonic()
        self.changed = {}       # path -> (old_text, new_text)
        self.terminals = []     # (command, output, exit_code)

    # -- posting ------------------------------------------------------
    def _post(self, body, card=None, reply_to=None, attachments=None):
        return self.talk.post(body, room_id=self.room_id,
                              reply_to=reply_to, card=card,
                              attachments=attachments)

    def _post_task_card(self, state: str):
        ms = int((time.monotonic() - self.started) * 1000)
        self._post("", card=task_card(state, self.commands, self.reads,
                                      self.searches, ms),
                   reply_to=self.task_msg.get("id"))

    def _post_diffs(self):
        for path, (old, new) in self.changed.items():
            entries, adds, dels = build_diff_entries(old, new)
            card = diff_card(path, lang_of(path), entries, adds, dels)
            full = full_diff_text(old, new, path)
            attachments = None
            if len(full.encode("utf-8")) > CARD_BUDGET:
                name = "dev-diff-" + Path(path).name + ".diff"
                try:
                    attachments = [self.talk.upload(
                        self.room_id, name, full.encode("utf-8"),
                        "text/plain",
                        {"GEMINI_ATTACH_FALLBACK_DATA_URL_MAX": "3000000"})]
                except Exception:
                    attachments = None
            body = ("lampiran" if attachments else
                    f"Diff {path}: +{adds} -{dels}")
            self._post(body, card=card, attachments=attachments,
                       reply_to=self.task_msg.get("id"))

    def _post_terminals(self):
        for cmd, out, code in self.terminals[:3]:
            self._post("", card=terminal_card(cmd, out, code),
                       reply_to=self.task_msg.get("id"))

    # -- loop ---------------------------------------------------------
    def run(self, task_text: str) -> dict:
        """Jalankan tugas; kembalikan ringkasan + posting semua card."""
        project = self.project
        task_id = self.task_msg.get("id")
        try:
            self.talk.presence("working",
                                f"{self.role or 'Dev'} lagi kerja")
        except Exception:
            pass
        try:
            self._post_task_card("working")
        except Exception:
            pass
        history = []
        prompt = (
            f"Proyek: {project.get('name', '?')} "
            f"({project.get('repo_url', '-')}). "
            f"Root lokal: {project.get('local_path', '-')}. "
            f"Peranmu: {self.role or 'Developer'}. "
            f"Tugas dari Pemilik: {task_text}\n\n{TOOL_SPEC}")
        state, summary = "failed", "tugas tidak selesai"
        try:
            state, summary = self._loop(prompt, history)
        except DevError as e:
            summary = str(e)[:300]
        except Exception as e:  # noqa: BLE001 - jangan bocorkan key
            summary = f"gagal: {str(e)[:200]}"
        finally:
            try:
                self._post_diffs()
                self._post_terminals()
                self._post_task_card(state)
                self._post(summary, reply_to=task_id)
                self.talk.presence("done" if state == "done" else "error",
                                   summary[:160])
            except Exception:
                pass
        return {"state": state, "summary": summary,
                "commands": self.commands, "reads": self.reads,
                "searches": self.searches,
                "changed": sorted(self.changed),
                "duration_ms": int((time.monotonic() - self.started) * 1000)}

    def _loop(self, prompt: str, history: list):
        consecutive_bad = 0
        deadline = time.monotonic() + self.task_timeout
        reply = None
        for _ in range(self.max_steps):
            if time.monotonic() > deadline:
                return "failed", "timeout tugas tercapai"
            reply = self.text_fn(prompt, history)
            history.append({"sender": self.role or "Dev", "body": reply[:4000]})
            try:
                call = parse_model_reply(reply)
            except DevError:
                if consecutive_bad >= 1:
                    return "failed", "model tidak membalas JSON tool-call"
                consecutive_bad += 1
                prompt = ("Balas HANYA satu objek JSON tool-call "
                          "atau {\"done\": true, ...}. Tanpa teks lain.")
                continue
            consecutive_bad = 0
            if call.get("done"):
                return "done", str(call.get("summary") or "Selesai.")[:1000]
            if call.get("ask"):
                return "done", f"Butuh jawaban Pemilik: {call['ask']}"[:1000]
            tool, args = call.get("tool"), call.get("args") or {}
            if not tool:
                return "failed", "balasan model tanpa tool/done/ask"
            result = self._run_tool(tool, args)
            history.append({"sender": "sistem",
                            "body": json.dumps(result, ensure_ascii=False)[:2000]})
            prompt = "Hasil tool di atas. Lanjutkan: JSON tool berikutnya atau done."
        return "failed", "langkah tool-use habis (maks 12)"


    def _run_tool(self, tool: str, args: dict):
        try:
            check_role_tool(self.role, tool, args)
            if tool in ("read_file", "write_file", "list_dir",
                        "search_text"):
                rel = validate_dev_path(
                    self.project.get("local_path", ""), args.get("path") or ".")
                if tool in ("read_file", "write_file") and not rel:
                    raise DevError("path menunjuk root proyek, bukan file")
            if tool in ("artifact_list", "artifact_get", "artifact_save"):
                return self._run_artifact_tool(tool, args)
            if tool == "oasis_status":
                return self._run_oasis_status_tool(args)
            if tool == "run_command":
                validate_command(args.get("argv"))
            if tool == "write_file":
                old = self._read_old(args.get("path"))
                result = self.executor.execute(
                    tool, args, timeout_sec=CMD_TIMEOUT_DEFAULT)
                if result.get("ok"):
                    self.changed[args["path"]] = (
                        old, args.get("content", ""))
                return result
            if tool == "read_file":
                result = self.executor.execute(
                    tool, args, timeout_sec=60)
                if result.get("ok"):
                    self.reads += 1
                return result
            if tool == "search_text":
                result = self.executor.execute(
                    tool, args, timeout_sec=120)
                if result.get("ok"):
                    self.searches += 1
                return result
            if tool == "run_command":
                result = self.executor.execute(
                    tool, args,
                    timeout_sec=int(args.get("timeout_sec")
                                    or CMD_TIMEOUT_DEFAULT))
                self.commands += 1
                if result.get("ok") or "output" in result:
                    self.terminals.append((
                        " ".join(args.get("argv") or []),
                        result.get("output", result.get("log_tail", "")),
                        result.get("exit_code")))
                return result
            result = self.executor.execute(tool, args)
            return result
        except DevError as e:
            return {"ok": False, "error": str(e)}

    def _run_artifact_tool(self, tool: str, args: dict):
        """Tool artifact (§8): RPC talk_artifact_* via Talk client.

        Peran sudah dicek _run_tool (ROLE_TOOLS); di sini dicek lagi
        supaya pemanggilan langsung tetap aman. Ketiga RPC selalu
        membawa p_room_id (room tugas ini) — jalur agent-token di
        SQL mengabaikan p_room_id kalau tidak dikirim, jadi tanpa
        ini list/get/save bisa jatuh ke room yang salah (patch
        artifact room fix, 2026-12-18). Save yang berhasil langsung
        mem-posting pointer card.dev='artifact' ke room (timeline +
        realtime), supaya panel pemilik ikut ter-update. Konflik
        ('versi sudah berubah') dikembalikan sebagai error biasa —
        model wajib baca ulang lalu gabung manual.
        """
        try:
            check_role_tool(self.role, tool, args)
        except DevError as e:
            return {"ok": False, "error": str(e)}
        rpc = getattr(self.talk, "rpc", None)
        if rpc is None:
            return {"ok": False,
                    "error": "Talk client tanpa rpc — artifact nonaktif"}
        token = getattr(self.talk, "token", None)
        try:
            if tool == "artifact_list":
                data = rpc("talk_artifact_list", {
                    "p_token": token, "p_room_id": self.room_id})
                if not isinstance(data, dict) or not data.get("ok"):
                    return {"ok": False, "error": "daftar artifact gagal"}
                out = {"ok": True, "room_id": data.get("room_id"),
                       "artifacts": data.get("artifacts") or []}
                return out
            if tool == "artifact_get":
                artifact_id = (args.get("artifact_id")
                               or args.get("id") or "")
                if not artifact_id:
                    return {"ok": False, "error": "artifact_id wajib diisi"}
                version = args.get("version")
                if version is not None:
                    try:
                        version = int(version)
                    except (TypeError, ValueError):
                        return {"ok": False,
                                "error": "version harus angka"}
                data = rpc("talk_artifact_get", {
                    "p_token": token, "p_artifact_id": artifact_id,
                    "p_room_id": self.room_id,
                    "p_version": version})
                if not isinstance(data, dict) or not data.get("ok"):
                    return {"ok": False, "error": "baca artifact gagal"}
                return {"ok": True,
                        **{k: v for k, v in data.items() if k != "ok"}}
            # artifact_save
            content = args.get("content", "")
            if not isinstance(content, str):
                return {"ok": False, "error": "content harus string"}
            if len(content.encode("utf-8")) > ARTIFACT_MAX_BYTES:
                return {"ok": False, "error":
                        "artifact terlalu besar (maks 100 KB per versi)"}
            summary = str(args.get("summary") or "")
            if len(summary) > ARTIFACT_SUMMARY_MAX:
                return {"ok": False,
                        "error": "ringkasan maks 200 karakter"}
            try:
                base = int(args.get("base_version", 0))
            except (TypeError, ValueError):
                return {"ok": False, "error": "base_version harus angka"}
            artifact_id = args.get("artifact_id") or None
            try:
                self.talk.presence(
                    "working", f"sedang mengedit v{base + 1}")
            except Exception:
                pass
            data = rpc("talk_artifact_save", {
                "p_token": token, "p_artifact_id": artifact_id,
                "p_room_id": self.room_id,
                "p_base_version": base, "p_content": content,
                "p_summary": summary,
                "p_name": args.get("name"),
                "p_type": args.get("type") or "code"})
            if not isinstance(data, dict) or not data.get("ok"):
                return {"ok": False, "error": str(
                    (data or {}).get("error") or "save artifact gagal")}
            version = data.get("version")
            try:
                self._post(
                    "", card=artifact_card(data.get("artifact_id"),
                                           version, summary),
                    reply_to=self.task_msg.get("id"))
            except Exception:
                pass
            return {"ok": True, "artifact_id": data.get("artifact_id"),
                    "version": version, "name": data.get("name")}
        except DevError as e:
            return {"ok": False, "error": str(e)}
        except Exception as e:  # noqa: BLE001 - RPC gagal -> error tool
            return {"ok": False, "error": str(e)[:300]}

    def _run_oasis_status_tool(self, args: dict):
        """Tool oasis_status: simpan artifact live-status Oasis.

        Alur (lihat oasis-live-status.md di workspace):
          1. WannaRunner kind "audit" sudah menjalankan
             tools/oasis-status.ps1 di laptop -> tools/oasis-status.json
             (JSON status) terbarui di root proyek.
          2. Tool ini membaca JSON + template HTML dari root proyek
             (executor read_file), me-render, lalu menyimpan artifact
             oasis_live_status via _run_artifact_tool (pointer ikut
             ter-posting; buat baru kalau artifact_id kosong, update
             kalau ada — base_version dibaca dulu).
        Hanya Developer (artifact_save). Tool ini TIDAK membaca proses
        sendiri — kalau JSON belum ada, gagal dengan jujur, jangan
        mengarang status.
        """
        try:
            check_role_tool(self.role, "oasis_status", args)
        except DevError as e:
            return {"ok": False, "error": str(e)}
        root = self.project.get("local_path", "")
        json_path = args.get("json_path") or "tools/oasis-status.json"
        template_path = (args.get("template_path")
                         or "tools/oasis-status-template.html")
        try:
            validate_dev_path(root, json_path)
            validate_dev_path(root, template_path)
        except DevError as e:
            return {"ok": False, "error": str(e)}
        jres = self.executor.execute("read_file", {"path": json_path},
                                     timeout_sec=60)
        if not jres.get("ok"):
            return {"ok": False,
                    "error": "status Oasis belum dibaca — jalankan refresh "
                             "(audit tools/oasis-status.ps1) dulu"}
        try:
            status = json.loads(jres.get("content") or "")
        except (TypeError, ValueError):
            return {"ok": False,
                    "error": "tools/oasis-status.json rusak (bukan JSON)"}
        tres = self.executor.execute("read_file", {"path": template_path},
                                     timeout_sec=60)
        if not tres.get("ok"):
            return {"ok": False,
                    "error": "template status belum ada di proyek "
                             "(tools/oasis-status-template.html)"}
        try:
            from render_oasis_status import (  # noqa: E402 - impor malas
                render_status_html, summary_for)
        except ImportError as e:
            return {"ok": False,
                    "error": "modul render_oasis_status tidak tersedia: "
                             + str(e)}
        try:
            content = render_status_html(tres.get("content") or "", status)
            summary = str(args.get("summary") or summary_for(status))
        except ValueError as e:
            return {"ok": False, "error": str(e)}
        artifact_id = args.get("artifact_id") or None
        base = 0
        if artifact_id:
            got = self._run_artifact_tool(
                "artifact_get", {"artifact_id": artifact_id})
            if not got.get("ok"):
                return {"ok": False,
                        "error": "baca artifact gagal: "
                                 + str(got.get("error") or "")}
            try:
                base = int(got.get("current_version") or 0)
            except (TypeError, ValueError):
                return {"ok": False,
                        "error": "current_version artifact tidak terbaca"}
        save = self._run_artifact_tool("artifact_save", {
            "artifact_id": artifact_id, "base_version": base,
            "content": content, "summary": summary,
            "name": args.get("name") or "oasis_live_status",
            "type": "html"})
        if not save.get("ok"):
            return save
        return {"ok": True, "artifact_id": save.get("artifact_id"),
                "version": save.get("version"),
                "running": bool(status.get("running")),
                "checked_at": status.get("checked_at")}

    def _read_old(self, path: str) -> str:
        try:
            res = self.executor.execute(
                "read_file", {"path": path}, timeout_sec=60)
            if res.get("ok"):
                return res.get("content", "")
        except Exception:
            pass
        return ""
