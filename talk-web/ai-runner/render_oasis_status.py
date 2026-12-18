#!/usr/bin/env python3
"""Render artifact "live status Oasis dari laptop" dari JSON status.

Dipakai dua arah:
  1. Parent (chat):  python3 render_oasis_status.py template.html status.json
     -> HTML siap simpan jadi versi artifact oasis_live_status.
  2. Dev runner: tool `oasis_status` di dev_runner.py mengimpor
     render_status_html() dari modul ini.

Aturan jujur (jangan dilanggar):
  - Kalau status "tidak jalan", PID/RAM/uptime tampil "-" — TIDAK ADA
    angka karangan. Data yang tidak ada TIDAK diisi tebakan.
  - Output: satu file HTML statis, tanpa JS, tanpa request eksternal
    (tanpa http/https/img/script/link), maks 100 KB per versi artifact.

Skema JSON status (dari tools/oasis-status.ps1):
  running: bool, process_name, process_count: int,
  pid: int|null, exe_path: str|null, version: str|null,
  working_set_mb: float|null, private_mb: float|null,
  started_at: "2026-12-18T01:30:00+07:00"|null,
  uptime_sec: int|null, checked_at: "...",
  installed_version: str|null, installed_path: str|null,
  installed_exists: bool (true = file exe ada; bedakan "file ada tapi
  tanpa info versi" dari "file tidak ada" — jangan samakan keduanya)
"""
from __future__ import annotations

import html
import json
import re
import sys
from pathlib import Path

ARTIFACT_NAME = "oasis_live_status"
OASIS_ROOM_ID = "32b24dbb-a79e-4569-86fd-e3a9f8b6210e"
ARTIFACT_MAX_BYTES = 102400

# Placeholder yang WAJIB ada di template ({{nama}}).
REQUIRED_PLACEHOLDERS = (
    "status_class", "status_text", "status_line", "pid", "version",
    "exe_path", "ws_mb", "private_mb", "started_at", "uptime",
    "checked_at", "installed_version", "process_note", "stopped_note",
)


def format_mb(value) -> str:
    """99.0 -> '99,0 MB' (koma desimal gaya Indonesia). None -> '-'."""
    if value is None:
        return "-"
    return f"{float(value):.1f}".replace(".", ",") + " MB"


def format_uptime(sec) -> str:
    """5400 -> '1j 30m'; 45 -> '45d'; None -> '-'."""
    if sec is None:
        return "-"
    sec = int(sec)
    if sec < 0:
        return "-"
    if sec < 60:
        return f"{sec}d"
    minutes, _s = divmod(sec, 60)
    if minutes < 60:
        return f"{minutes}m"
    hours, minutes = divmod(minutes, 60)
    return f"{hours}j {minutes}m"


def format_wib(iso) -> str:
    """'2026-12-18T16:35:00+07:00' -> '2026-12-18 16:35 WIB'; None -> '-'."""
    if not iso:
        return "-"
    text = str(iso).strip()
    m = re.match(r"^(\d{4}-\d{2}-\d{2})T(\d{2}:\d{2})", text)
    if not m:
        return text  # di-escape belakangan oleh render_status_html
    return f"{m.group(1)} {m.group(2)} WIB"


def parse_status(data) -> dict:
    """Validasi + normalisasi JSON status. Raise ValueError kalau janggal.

    Aturan: kalau running=False, field proses (pid/version/RAM/mulai/
    uptime) HARUS kosong — data bertentangan ditolak, bukan ditampilkan.
    """
    if not isinstance(data, dict):
        raise ValueError("status harus objek JSON")
    running = data.get("running")
    if not isinstance(running, bool):
        raise ValueError("status.running harus true/false")
    checked_at = data.get("checked_at")
    if not checked_at or not isinstance(checked_at, str):
        raise ValueError("status.checked_at wajib diisi")
    process_count = data.get("process_count", 1 if running else 0)
    if not isinstance(process_count, int) or process_count < 0:
        raise ValueError("status.process_count harus angka >= 0")
    if running and process_count < 1:
        raise ValueError("running=true tapi process_count 0")
    if not running and process_count != 0:
        raise ValueError("running=false tapi process_count bukan 0")

    def _num(key):
        value = data.get(key)
        if value is None:
            return None
        if isinstance(value, bool) or not isinstance(value, (int, float)):
            raise ValueError(f"status.{key} harus angka")
        if value < 0:
            raise ValueError(f"status.{key} tidak boleh negatif")
        return value

    def _str(key):
        value = data.get(key)
        if value is None:
            return None
        if not isinstance(value, str) or not value.strip():
            raise ValueError(f"status.{key} harus string tak kosong")
        return value.strip()

    pid = data.get("pid")
    if pid is not None and (not isinstance(pid, int) or isinstance(pid, bool)
                            or pid <= 0):
        raise ValueError("status.pid harus angka > 0")
    installed_exists = data.get("installed_exists")
    if (installed_exists is not None
            and not isinstance(installed_exists, bool)):
        raise ValueError("status.installed_exists harus true/false")
    version = _str("version")
    exe_path = _str("exe_path")
    started_at = _str("started_at")
    uptime_sec = _num("uptime_sec")
    if uptime_sec is not None:
        uptime_sec = int(uptime_sec)
    if not running and any(v is not None for v in
                           (pid, version, exe_path, started_at, uptime_sec,
                            _num("working_set_mb"), _num("private_mb"))):
        raise ValueError("running=false tapi ada data proses — ditolak")
    if running and pid is None:
        raise ValueError("running=true tapi pid kosong")

    return {
        "running": running,
        "process_name": _str("process_name") or "Oasis",
        "process_count": process_count,
        "pid": pid,
        "exe_path": exe_path,
        "version": version,
        "working_set_mb": _num("working_set_mb"),
        "private_mb": _num("private_mb"),
        "started_at": started_at,
        "uptime_sec": uptime_sec,
        "checked_at": checked_at,
        "installed_version": _str("installed_version"),
        "installed_exists": installed_exists,
        "installed_path": _str("installed_path"),
    }


def render_status_html(template: str, status: dict) -> str:
    """Isi template dengan data status (sudah divalidasi)."""
    st = parse_status(status)
    running = st["running"]
    if running:
        status_class, status_text = "on", "JALAN"
        status_line = ("Oasis sedang jalan di laptop Mr Wan — "
                       "data di bawah ini dibaca langsung dari prosesnya.")
        stopped_note = ""
    else:
        status_class, status_text = "off", "TIDAK JALAN"
        status_line = ("Oasis sedang tidak jalan di laptop Mr Wan — "
                       "tidak ada proses Oasis yang ditemukan saat dicek.")
        stopped_note = (
            '<div class="note"><b>Oasis mati.</b> Terakhir terlihat jalan: '
            "lihat versi artifact sebelumnya — riwayat versi menyimpan "
            "status terakhir saat Oasis jalan.</div>")
    process_note = ""
    if running and st["process_count"] > 1:
        process_note = (f" Ada {st['process_count']} proses Oasis — "
                        "yang ditampilkan yang terinstal.")
    if st["installed_version"]:
        installed_version = st["installed_version"]
    elif st.get("installed_exists") is True:
        installed_version = "ada (tanpa info versi)"
    elif st.get("installed_exists") is False:
        installed_version = "tidak ditemukan"
    else:  # JSON lama tanpa installed_exists: jangan klaim hilang
        installed_version = "tidak tercatat"
    values = {
        "status_class": status_class,
        "status_text": status_text,
        "status_line": status_line,
        "pid": str(st["pid"]) if st["pid"] is not None else "-",
        "version": st["version"] or "-",
        # Tidak jalan: tidak ada exe proses — tampilkan jalur terinstal.
        "exe_path": st["exe_path"] or st["installed_path"] or "-",
        "ws_mb": format_mb(st["working_set_mb"]),
        "private_mb": format_mb(st["private_mb"]),
        "started_at": format_wib(st["started_at"]),
        "uptime": format_uptime(st["uptime_sec"]),
        "checked_at": format_wib(st["checked_at"]),
        "installed_version": installed_version,
        "process_note": process_note,
        "stopped_note": stopped_note,
    }
    missing = [p for p in REQUIRED_PLACEHOLDERS if "{{" + p + "}}" not in template]
    if missing:
        raise ValueError(f"template kehilangan placeholder: {missing}")
    out = template
    for key, value in values.items():
        # stopped_note + process_note adalah HTML/narasi dari modul ini
        # (bukan data luar) — sisanya di-escape.
        safe = value if key in ("stopped_note", "process_note") \
            else html.escape(value)
        out = out.replace("{{" + key + "}}", safe)
    if "{{" in out or "}}" in out:
        raise ValueError("template masih punya placeholder tak terisi")
    if len(out.encode("utf-8")) > ARTIFACT_MAX_BYTES:
        raise ValueError("hasil render melebihi 100 KB")
    for bad in ("http://", "https://", "<script", "<img", "<link",
                "javascript:", "localStorage", "fetch("):
        if bad in out.lower():
            raise ValueError(f"hasil render mengandung yang terlarang: {bad}")
    return out


def summary_for(status: dict) -> str:
    """Ringkasan versi (<= 200 karakter) untuk artifact_save."""
    st = parse_status(status)
    state = "jalan" if st["running"] else "tidak jalan"
    text = (f"Live status Oasis — {state} "
            f"(dicek {format_wib(st['checked_at'])})")
    if st["running"] and st["private_mb"] is not None:
        text += f", Private {format_mb(st['private_mb'])}"
    return text[:200]


def main(argv) -> int:
    if len(argv) != 3:
        print("pakai: render_oasis_status.py template.html status.json",
              file=sys.stderr)
        return 2
    template = Path(argv[1]).read_text(encoding="utf-8")
    status = json.loads(Path(argv[2]).read_text(encoding="utf-8"))
    print(render_status_html(template, status))
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
