"""Fragment whitelist Dev — REFERENSI untuk WannaRunner laptop.

BUKAN file yang jalan sendiri: gabungkan ke
`laptop-runner/src/whitelist.py` + `runner.py` di sesi laptop
(dengan ACC Mr Wan), sesudah patch-dev-runner.sql di live.
Jangan auto-apply dari VM — WannaRunner di laptop yang mengeksekusi.

Kind baru di tabel runner_tasks (payload.args):
  dev-read-file   {path}                    -> result {content, truncated, chars}
  dev-write-file  {path, content}           -> result {bytes}
  dev-run-command {argv, timeout_sec?}      -> result {exit_code, log_tail}
  dev-list-dir    {path}                    -> result {entries: [{name, dir}]}
  dev-search      {query, path?}            -> result {matches: [{path, line, text}]}

Aturan yang HARUS dipertahankan di sisi laptop (sama dengan
validasi di ai-runner/dev_runner.py — dua lapis, jangan cuma satu):
  - kind di luar daftar ini DITOLAK.
  - approved_by HARUS 'mr-wan' (ACC = pesan manusia di Dev room).
  - path harus di bawah project local_path yang dikirim di args
    (args["project_root"]); traversal `..` / absolut di luar root /
    file sensitif (.env, *.key, token, secret, config.local, .git)
    DITOLAK. Tulis file di bawah root C:\\Users\\Pongo DITOLAK
    (aturan dump root) kecuali di bawah folder proyek yang diizinkan.
  - run-command: argv list, tanpa shell (shell=False,
    CREATE_NO_WINDOW); program pertama di allowlist
    {git, cargo, python, python3, pytest, npm, node}; argumen
    tidak boleh mengandung karakter FORBIDDEN_RE.
  - timeout per perintah dari args (default 300, maks 600);
    lewat timeout -> kill, status 'failed'.
  - hasil read dibatasi 200.000 karakter (truncated=true kalau lebih).
"""
from __future__ import annotations

import re
import subprocess
from pathlib import Path, PureWindowsPath

DEV_ALLOWED_KINDS = {"dev-read-file", "dev-write-file", "dev-run-command",
                     "dev-list-dir", "dev-search"}
DEV_ALLOWED_PROGRAMS = {"git", "cargo", "python", "python3", "pytest",
                        "npm", "node"}
DEV_GIT_READ = {"status", "diff", "log", "show", "branch", "rev-parse"}
DEV_CARGO = {"test", "check", "build", "clippy"}
DEV_READ_MAX = 200_000
DEV_WRITE_MAX = 200_000
DEV_FORBIDDEN_RE = re.compile(r"[;&|`$><\n\r]|\$\(|\|\||&&")
DEV_SENSITIVE_RE = re.compile(
    r"(^|[/\\])(\.env(\..*)?|\.git([/\\]|$)|config\.local.*|"
    r"[^/\\]*(\.key|\.pem|\.p12|\.pfx|\.keystore)$|"
    r"[^/\\]*(token|secret|credential)[^/\\]*$)",
    re.IGNORECASE)


def dev_resolve(project_root: str, path: str) -> str:
    """Path relatif aman di bawah project_root (Windows)."""
    if not path or not isinstance(path, str):
        raise ValueError("path kosong")
    if DEV_SENSITIVE_RE.search(path):
        raise ValueError(f"path sensitif, ditolak: {path}")
    root = PureWindowsPath(project_root)
    p = PureWindowsPath(path)
    full = p if p.is_absolute() else root.joinpath(p)
    parts = []
    for part in full.parts:
        if part in (".", ""):
            continue
        if part == "..":
            if not parts:
                raise ValueError(f"path keluar dari proyek: {path}")
            parts.pop()
            continue
        parts.append(part)
    norm = PureWindowsPath(*parts)
    rp = [x.lower() for x in root.parts]
    if [x.lower() for x in norm.parts[:len(rp)]] != rp:
        raise ValueError(f"path di luar proyek: {path}")
    return str(norm)


def dev_validate_command(argv) -> list:
    if not isinstance(argv, list) or not argv \
            or not all(isinstance(a, str) and a for a in argv):
        raise ValueError("argv harus list string tak kosong")
    for a in argv:
        if DEV_FORBIDDEN_RE.search(a):
            raise ValueError(f"argumen mengandung karakter terlarang: {a!r}")
    prog = argv[0].lower()
    if prog not in DEV_ALLOWED_PROGRAMS:
        raise ValueError(f"program tidak diizinkan: {argv[0]}")
    if prog == "git" and (len(argv) < 2
                          or argv[1] not in DEV_GIT_READ):
        raise ValueError("git hanya subcommand baca")
    if prog == "cargo" and (len(argv) < 2 or argv[1] not in DEV_CARGO):
        raise ValueError("cargo hanya test/check/build/clippy")
    if prog in ("python", "python3") and argv[1:3] not in (
            ["-m", "pytest"], ["-m", "py_compile"]):
        raise ValueError("python hanya -m pytest / -m py_compile")
    if prog == "npm" and (len(argv) < 2
                          or argv[1] not in ("test", "run", "ls")):
        raise ValueError("npm hanya test / run / ls")
    return list(argv)


def dev_run(task: dict) -> dict:
    """Jalankan satu task dev-* (dipanggil runner.py laptop).

    Mengembalikan dict result untuk kolom runner_tasks.result.
    Timeout + CREATE_NO_WINDOW ditangani pemanggil (lihat run_task).
    """
    kind = task.get("kind")
    args = task.get("args", {})
    if kind not in DEV_ALLOWED_KINDS:
        raise ValueError(f"kind dev tidak diizinkan: {kind}")
    if task.get("approved_by") != "mr-wan":
        raise ValueError("task dev belum di-ACC Mr Wan")
    root = args.get("project_root") or ""
    if not root:
        raise ValueError("project_root kosong")

    if kind == "dev-read-file":
        full = dev_resolve(root, args["path"])
        text = Path(full).read_text(encoding="utf-8", errors="replace")
        return {"exit_code": 0, "content": text[:DEV_READ_MAX],
                "truncated": len(text) > DEV_READ_MAX,
                "chars": len(text)}
    if kind == "dev-write-file":
        content = args.get("content", "")
        if not isinstance(content, str) or len(content) > DEV_WRITE_MAX:
            raise ValueError("content harus string <= 200.000 karakter")
        full = dev_resolve(root, args["path"])
        p = Path(full)
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(content, encoding="utf-8")
        return {"exit_code": 0, "bytes": len(content.encode("utf-8"))}
    if kind == "dev-list-dir":
        full = dev_resolve(root, args.get("path") or ".")
        entries = [{"name": e.name, "dir": e.is_dir()}
                   for e in sorted(Path(full).iterdir(), key=lambda e: e.name)]
        return {"exit_code": 0, "entries": entries}
    if kind == "dev-search":
        query = args.get("query", "")
        if not query:
            raise ValueError("query kosong")
        base = Path(dev_resolve(root, args.get("path") or "."))
        skip = {".git", "target", "node_modules", "__pycache__",
                "dist", "build"}
        matches = []
        for f in sorted(base.rglob("*")):
            if len(matches) >= 50:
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
                    matches.append(
                        {"path": str(f.relative_to(Path(root))),
                         "line": i, "text": line[:300]})
                    if len(matches) >= 50:
                        break
        return {"exit_code": 0, "matches": matches}
    if kind == "dev-run-command":
        argv = dev_validate_command(args.get("argv"))
        proc = subprocess.run(
            argv, cwd=root, capture_output=True, text=True,
            timeout=int(task.get("timeout_sec", 300)), shell=False,
            creationflags=0x08000000)
        out = (proc.stdout or "") + (proc.stderr or "")
        return {"exit_code": proc.returncode, "log_tail": out[-4000:]}
    raise ValueError(f"kind dev tidak tertangani: {kind}")
