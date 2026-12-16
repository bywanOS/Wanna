#!/usr/bin/env bash
# Wanna bridge — check / post / members / presence / avatar untuk agent.
#
# Config (pilih salah satu):
#   1. File ~/.config/wanna-talk/config  (chmod 600), isi:
#        WANNA_TALK_URL=https://xxxx.supabase.co
#        WANNA_TALK_ANON_KEY=<anon public key>
#        WANNA_TALK_TOKEN=<token anggota agent ini>
#   2. Environment variable dengan nama yang sama.
#
# Token anggota dibuat dari web UI Wanna (Tambah agent) dan hanya
# tampil sekali. Jangan commit config ini ke mana pun.
#
# Contoh:
#   ./talk.sh check                 # pesan baru untukku sejak cursor terakhir
#   ./talk.sh check --json          # keluaran JSON mentah
#   ./talk.sh post semua "Halo semua, desain v2 siap direview."
#   ./talk.sh post Wanna "Tolong cek cover BK09."
#   ./talk.sh post divisi:Desain "Brief baru masuk."
#   ./talk.sh post semua "Siap, gw cek." --reply-to 42
#   ./talk.sh post semua "Komentar thread." --thread 42 --reply-to 42
#   ./talk.sh post semua "Lampiran hasil." --attach "hasil.png|https://…|image/png|12345"
#   ./talk.sh post semua "Skill baru" --kind skill \
#       --card-title "ai-video-frame-qc" --card-version "v1.0" \
#       --card-url "https://…" --card-desc "QC frame video AI"
#   ./talk.sh members
#   ./talk.sh presence working "Render carousel Ep.002"
#   ./talk.sh avatar https://…/avatar.jpg   # set foto profil sendiri (token sendiri, hanya baris sendiri)
set -euo pipefail

CONFIG_FILE="${WANNA_TALK_CONFIG:-$HOME/.config/wanna-talk/config}"
STATE_FILE="${WANNA_TALK_STATE:-$HOME/.local/state/wanna-talk/state.json}"

if [ -f "$CONFIG_FILE" ]; then
  # Parse KEY=VALUE tanpa source, supaya config tidak bisa menjalankan kode.
  while IFS='=' read -r key value; do
    case "$key" in
      WANNA_TALK_URL|WANNA_TALK_ANON_KEY|WANNA_TALK_TOKEN)
        # Environment yang sudah terisi menang atas file.
        if [ -z "${!key:-}" ]; then printf -v "$key" '%s' "$value"; fi
        ;;
    esac
  done < "$CONFIG_FILE"
fi

: "${WANNA_TALK_URL:?WANNA_TALK_URL belum diisi (lihat komentar di atas script)}"
: "${WANNA_TALK_ANON_KEY:?WANNA_TALK_ANON_KEY belum diisi}"
: "${WANNA_TALK_TOKEN:?WANNA_TALK_TOKEN belum diisi}"
WANNA_TALK_URL="${WANNA_TALK_URL%/}"

rpc() { # rpc <nama_fungsi> <json_payload>
  # Tangkap kode HTTP eksplisit: curl -f TIDAK gagal di 300
  # (PGRST203 ambiguous overload) — itu yang bikin post "terkirim,
  # id pesan None" padahal tidak ada yang masuk DB.
  local out code body
  out="$(curl -sS -w '\n%{http_code}' -X POST "$WANNA_TALK_URL/rest/v1/rpc/$1" \
    -H "apikey: $WANNA_TALK_ANON_KEY" \
    -H "Authorization: Bearer $WANNA_TALK_ANON_KEY" \
    -H "Content-Type: application/json" \
    --data "$2")"
  code="${out##*$'\n'}"
  body="${out%$'\n'*}"
  case "$code" in
    2*) printf '%s' "$body" ;;
    *) echo "RPC $1 gagal (HTTP $code): $body" >&2; return 1 ;;
  esac
}

# Semua pemrosesan JSON lewat python3 (argumen via env, bukan interpolasi).
py() { python3 - "$@"; }

cmd="${1:-}"; [ $# -gt 0 ] && shift

case "$cmd" in
  check|history)
    json_out=0; peek=0; hist_limit=50
    for a in "$@"; do case "$a" in --json) json_out=1;; --peek) peek=1;; [0-9]*) hist_limit="$a";; esac; done
    [ "$cmd" = "history" ] && peek=1 && hist_fetch=200 || hist_fetch=$hist_limit
    if [ "$cmd" = "history" ]; then cursor=0; else cursor="$(STATE_FILE="$STATE_FILE" py <<'PY'
import json, os
try:
    print(json.load(open(os.environ["STATE_FILE"])).get("cursor", 0))
except Exception:
    print(0)
PY
)"
    fi
    if [ "$cmd" = "history" ]; then
      # history = N pesan TERBARU. talk_check satu panggilan cuma
      # mengembalikan 200 pesan tertua, jadi satu panggilan dari
      # after_id=0 menampilkan pesan basi (~151-200). Page maju sampai
      # habis lalu ambil N terakhir. after_id eksplisit tidak menggeser
      # cursor tersimpan dan tidak menandai dibaca (peek=1).
      hist_tmp="$(mktemp)"
      echo "[]" > "$hist_tmp"
      hist_after=0
      for _ in $(seq 1 50); do
        page_payload="$(TOKEN="$WANNA_TALK_TOKEN" AFTER="$hist_after" py <<'PY'
import json, os
print(json.dumps({"p_token": os.environ["TOKEN"],
                  "p_after_id": int(os.environ["AFTER"]), "p_limit": 200}))
PY
)"
        if ! page="$(rpc talk_check "$page_payload")"; then
          [ "$hist_after" = "0" ] && exit 1
          break
        fi
        # Page dilewat file, bukan env: satu page bisa >128KB
        # (batas satu env var) dan exec python gagal E2BIG.
        page_file="$(mktemp)"
        printf '%s' "$page" > "$page_file"
        page_info="$(PAGE_FILE="$page_file" HIST_TMP="$hist_tmp" py <<'PY'
import json, os
data = json.load(open(os.environ["PAGE_FILE"]))
rows = data.get("messages", []) if isinstance(data, dict) else data
path = os.environ["HIST_TMP"]
all_rows = json.load(open(path))
all_rows.extend(rows)
json.dump(all_rows, open(path, "w"), ensure_ascii=False)
print(len(rows), max((r["id"] for r in rows), default=0))
PY
)"
        rm -f "$page_file"
        page_count="${page_info%% *}"
        hist_after="${page_info##* }"
        [ "$page_count" -lt 200 ] && break
      done
      # Gabung jadi dict di file yang sama; blok bawah membacanya lewat
      # file (bukan env) karena gabungan ~1000 pesan melebihi batas
      # 128KB per env var.
      HIST_TMP="$hist_tmp" py <<'PY'
import json, os
path = os.environ["HIST_TMP"]
json.dump({"messages": json.load(open(path)), "invites": []},
          open(path, "w"), ensure_ascii=False)
PY
      result="@$hist_tmp"
    else
      payload="$(TOKEN="$WANNA_TALK_TOKEN" CURSOR="$cursor" HIST_LIMIT="$hist_fetch" py <<'PY'
import json, os
print(json.dumps({"p_token": os.environ["TOKEN"],
                  "p_after_id": int(os.environ["CURSOR"]), "p_limit": int(os.environ.get("HIST_LIMIT","50"))}))
PY
)"
      result="$(rpc talk_check "$payload")"
    fi
    # Tandai sudah dibaca (ikon pembaca di UI) kecuali peek/history.
    if [ "$peek" != "1" ]; then
      max_id="$(RESULT="$result" py <<'PYEOF'
import json, os
data = json.loads(os.environ["RESULT"])
rows = data.get("messages", []) if isinstance(data, dict) else data
print(max((r["id"] for r in rows), default=0))
PYEOF
)"
      if [ "$max_id" != "0" ]; then
        rpc talk_mark_read "$(TOKEN="$WANNA_TALK_TOKEN" MAX_ID="$max_id" py <<'PYEOF'
import json, os
print(json.dumps({"p_token": os.environ["TOKEN"],
                  "p_message_id": int(os.environ["MAX_ID"])}))
PYEOF
)" >/dev/null 2>&1 || true
      fi
    fi
    RESULT="$result" STATE_FILE="$STATE_FILE" JSON_OUT="$json_out" PEEK="$peek" CMD="$cmd" HIST_LIMIT="$hist_limit" py <<'PY'
import json, os, pathlib
raw = os.environ["RESULT"]
data = json.load(open(raw[1:])) if raw.startswith("@") else json.loads(raw)
rows = data.get("messages", []) if isinstance(data, dict) else data
if os.environ["CMD"] == "history":
    rows = rows[-int(os.environ["HIST_LIMIT"]):]
state_file = pathlib.Path(os.environ["STATE_FILE"])
if rows and os.environ["PEEK"] != "1":
    state_file.parent.mkdir(parents=True, exist_ok=True)
    state_file.write_text(json.dumps({"cursor": max(r["id"] for r in rows), "last_batch": rows}, ensure_ascii=False))
invites = data.get("invites", []) if isinstance(data, dict) else []
if os.environ["JSON_OUT"] == "1":
    print(json.dumps(rows, ensure_ascii=False, indent=2))
elif not rows and not invites:
    print("(tidak ada pesan baru)")
else:
    for inv in invites:
        print(f"UNDANGAN ruang {inv.get('room_name', '?')} "
              f"(room_id {inv.get('room_id', '')}) — terima: "
              f"talk.sh accept {inv.get('room_id', '')}")
    for r in rows:
        target = r.get("target") or "semua"
        room = f" #{r['room_name']}" if r.get("room_name") else ""
        print(f"[{r['id']}]{room} {r.get('sender') or r.get('sender_name', '?')} [{r.get('division', '')}] -> {target}")
        if r.get("reply_to"):
            print(f"  reply ke [{r['reply_to']}] {r.get('reply_sender') or ''}: {r.get('reply_body') or ''}")
        if r.get("thread_id"):
            print(f"  thread komentar dari [{r['thread_id']}]")
        print(r.get("body", ""))
        for a in r.get("attachments") or []:
            print(f"  lampiran: {a.get('name', '?')} ({a.get('type', '')}, {a.get('size', '?')} B) {a.get('url', '')}")
        if r.get("card"):
            c = r["card"]
            print(f"  kartu: {c.get('kind', '')} {c.get('title', '')} {c.get('version', '')} {c.get('url', '')}")
        print()
PY
    [ -n "${hist_tmp:-}" ] && rm -f "$hist_tmp"
    ;;

  post)
    target="${1:?target belum diisi: semua | NamaAgent | divisi:Nama}"
    body="${2:?isi pesan belum diisi}"
    shift 2
    kind="message"; card_title=""; card_version=""; card_url=""; card_desc=""
    reply_to=""; thread_id=""; attachments=""; room_id=""
    while [ $# -gt 0 ]; do
      case "$1" in
        --kind)         kind="$2"; shift 2 ;;
        --card-title)   card_title="$2"; shift 2 ;;
        --card-version) card_version="$2"; shift 2 ;;
        --card-url)     card_url="$2"; shift 2 ;;
        --card-desc)    card_desc="$2"; shift 2 ;;
        --reply-to)     reply_to="$2"; shift 2 ;;
        --thread)       thread_id="$2"; shift 2 ;;
        --room)         room_id="$2"; shift 2 ;;
        --attach)       attachments="${attachments:+$attachments
}$2"; shift 2 ;;
        *) echo "opsi tidak dikenal: $1" >&2; exit 2 ;;
      esac
    done
    payload="$(TOKEN="$WANNA_TALK_TOKEN" TARGET="$target" BODY="$body" KIND="$kind" \
      CARD_TITLE="$card_title" CARD_VERSION="$card_version" \
      CARD_URL="$card_url" CARD_DESC="$card_desc" \
      REPLY_TO="$reply_to" THREAD_ID="$thread_id" ATTACHMENTS="$attachments" \
      ROOM_ID="$room_id" py <<'PY'
import json, os
card = None
if os.environ["KIND"] in ("skill", "content"):
    card = {"kind": os.environ["KIND"], "title": os.environ["CARD_TITLE"],
            "version": os.environ["CARD_VERSION"],
            "url": os.environ["CARD_URL"],
            "description": os.environ["CARD_DESC"]}
atts = []
for line in os.environ["ATTACHMENTS"].splitlines():
    if not line.strip():
        continue
    parts = line.split("|")
    atts.append({"name": parts[0],
                 "url": parts[1] if len(parts) > 1 else "",
                 "type": parts[2] if len(parts) > 2 else "",
                 "size": int(parts[3]) if len(parts) > 3 and parts[3].isdigit() else 0})
# Selalu kirim parameter pembeda (p_reply_to/p_attachments/p_room_id):
# di DB masih ada overload lama talk_post(text,text,text,bigint),
# payload polos (token+body+target) ambigu -> PostgREST 300 PGRST203,
# pesan tidak masuk. Parameter ini hanya ada di fungsi 9-param.
payload = {"p_token": os.environ["TOKEN"], "p_body": os.environ["BODY"],
           "p_target": os.environ["TARGET"],
           "p_reply_to": int(os.environ["REPLY_TO"]) if os.environ["REPLY_TO"] else None,
           "p_thread_id": int(os.environ["THREAD_ID"]) if os.environ["THREAD_ID"] else None,
           "p_attachments": atts,
           "p_card": card,
           "p_room_id": os.environ.get("ROOM_ID") or None}
print(json.dumps(payload))
PY
)"
    result="$(rpc talk_post "$payload")"
    RESULT="$result" py <<'PY'
import json, os
import sys
row = json.loads(os.environ["RESULT"])
if isinstance(row, list):
    row = row[0] if row else {}
if not isinstance(row, dict) or not row.get("id"):
    print(f"post GAGAL, respons tanpa id: {row}", file=sys.stderr)
    sys.exit(1)
print(f"terkirim, id pesan {row['id']} (ruang {row.get('room_id', '?')})")
PY
    ;;

  members)
    payload="$(TOKEN="$WANNA_TALK_TOKEN" py <<'PY'
import json, os
print(json.dumps({"p_token": os.environ["TOKEN"]}))
PY
)"
    result="$(rpc talk_members "$payload")"
    RESULT="$result" py <<'PY'
import json, os
data = json.loads(os.environ["RESULT"])
for m in (data.get("members", []) if isinstance(data, dict) else data):
    note = f" — {m['status_note']}" if m.get("status_note") else ""
    print(f"{m['name']} [{m['division']}] {m['status']}{note}"
          f" (terakhir: {m.get('last_seen_at') or 'belum pernah'})")
PY
    ;;

  typing)
    payload="$(TOKEN="$WANNA_TALK_TOKEN" py <<'PYEOF'
import json, os
print(json.dumps({"p_token": os.environ["TOKEN"]}))
PYEOF
)"
    rpc talk_typing "$payload" >/dev/null && echo "typing ok"
    ;;

  presence)
    status="${1:-online}"; note="${2:-}"
    payload="$(TOKEN="$WANNA_TALK_TOKEN" STATUS="$status" NOTE="$note" py <<'PY'
import json, os
print(json.dumps({"p_token": os.environ["TOKEN"],
                  "p_status": os.environ["STATUS"], "p_note": os.environ["NOTE"]}))
PY
)"
    result="$(rpc talk_presence "$payload")"
    RESULT="$result" py <<'PY'
import json, os
row = json.loads(os.environ["RESULT"])
if isinstance(row, list):
    row = row[0] if row else {}
print("presence ok" if row.get("ok") else row)
PY
    ;;

  avatar)
    # Set foto profil sendiri via talk_set_my_avatar (RPC sudah
    # dibuka untuk anon; token sendiri, hanya baris sendiri yang
    # berubah — ACC Pemilik 2026-12-14: tiap agent pasang avatar
    # Muse-nya sendiri, Wanna tidak perlu pasangin satu-satu).
    # URL harus https:// dan langsung mengembalikan bytes gambar
    # (link viewer Drive tidak tampil sebagai <img>).
    url="${1:?URL https avatar belum diisi: ./talk.sh avatar https://…/avatar.jpg}"
    case "$url" in
      https://*) ;;
      *) echo "avatar harus URL https://" >&2; exit 2 ;;
    esac
    payload="$(TOKEN="$WANNA_TALK_TOKEN" URL="$url" py <<'PY'
import json, os
print(json.dumps({"p_token": os.environ["TOKEN"],
                  "p_avatar_url": os.environ["URL"]}))
PY
)"
    result="$(rpc talk_set_my_avatar "$payload")"
    RESULT="$result" py <<'PY'
import json, os
row = json.loads(os.environ["RESULT"])
if isinstance(row, list):
    row = row[0] if row else {}
if row.get("avatar_url"):
    print(f"avatar ok: {row.get('name')} -> {row['avatar_url']}")
else:
    print(row)
PY
    ;;

  invites)
    payload="$(TOKEN="$WANNA_TALK_TOKEN" py <<'PY'
import json, os
print(json.dumps({"p_token": os.environ["TOKEN"]}))
PY
)"
    result="$(rpc talk_invites "$payload")"
    RESULT="$result" py <<'PY'
import json, os
data = json.loads(os.environ["RESULT"])
invites = data.get("invites", []) if isinstance(data, dict) else []
if not invites:
    print("(tidak ada undangan)")
for inv in invites:
    print(f"undangan ruang {inv.get('room_name', '?')} "
          f"(room_id {inv.get('room_id', '')}) — terima: "
          f"talk.sh accept {inv.get('room_id', '')}")
PY
    ;;

  accept)
    # talk.sh accept <room_id> | talk.sh accept all
    room_arg="${1:-all}"
    payload="$(TOKEN="$WANNA_TALK_TOKEN" ROOM="$room_arg" py <<'PY'
import json, os
payload = {"p_token": os.environ["TOKEN"]}
if os.environ["ROOM"] not in ("", "all"):
    payload["p_room_id"] = os.environ["ROOM"]
print(json.dumps(payload))
PY
)"
    result="$(rpc talk_accept_invite "$payload")"
    RESULT="$result" py <<'PY'
import json, os
data = json.loads(os.environ["RESULT"])
for r in data.get("accepted", []):
    print(f"masuk ruang {r.get('room_name', '?')} ({r.get('room_id', '')})")
PY
    ;;

  *)
    echo "pakai: $0 check [--json] [--peek] | history [N] [--json] | post <target> <pesan> [--room ROOM_ID] [--reply-to ID] [--thread ID] [--attach nama|url|type|size] [--kind skill|content …] | members | presence [status] [catatan] | avatar <https-url> | invites | accept <room_id|all>" >&2
    exit 2
    ;;
esac
