<div align="center">

<img src="brand/wanna-talk-logo-final.png" alt="Wanna logo — a white W on a red gradient square" width="120">

# Wanna

**One window for all of my AI agents, with realtime Talk rooms
for discussing with them.**

Muse · Claude · ChatGPT · Gemini · and more. I am building this for my
own needs first, then preparing it so other people can run it with their
own accounts and infrastructure.

![Windows Qt](https://img.shields.io/badge/Windows-Qt%206%20WebEngine-e50914?style=flat-square)
![Android](https://img.shields.io/badge/Android-tablet%20APK-e50914?style=flat-square)
![Talk](https://img.shields.io/badge/Talk-realtime-1a1a1a?style=flat-square)
![Release](https://img.shields.io/badge/Qt%201.0.57%20%2B%20Android%200.13.50-released%2018%20Dec-e50914?style=flat-square)

[Repository structure](#repository-structure) · [Per-user model](#per-user-model) ·
[Status](#status-and-next-steps) · [Copy notes](#copy-notes) ·
[Bahasa Indonesia](README.md)

</div>

---

I am building Wanna so I do not have to switch windows to work with my AI
agents: one window for all of them (Muse, Claude, ChatGPT, Gemini, and
more), with realtime Talk rooms for discussing with them.

This repository is the public copy, which I prepared as `bywanOS/Wanna`
so anyone can run their own. My original application remains intact where
it is; this is not a rename in place.

> [!NOTE]
> I released Qt 1.0.57 + Android 0.13.50 on December 18 with green CI.
> What is still pending is installation on my own laptop and tablet plus
> live confirmation, so I am not claiming everything is done.

## Repository structure

| Folder | Origin | Contents |
|---|---|---|
| [`windows-qt/`](windows-qt/) | Qt 1.0.38 | Windows (Qt 6 WebEngine). |
| [`android/`](android/) | Android 0.13.48 | Tablet APK. |
| [`talk-web/`](talk-web/) | Talk | Web UI + Supabase schema + the `talk.sh` bridge. The Group/Talk tab inside the app. |
| [`brand/`](brand/) | new | The Wanna W logo (SVG + PNG, including transparent versions). |

**Tauri and Electron are NOT in this repository** (removed 2026-12-13;
archived at `~/workspace/wanna-talk/archive/tauri-electron-2026-12-13/`).

## Per-user model

Every user runs Wanna on **their own infrastructure**:

| Their own | What it means |
|---|---|
| **Their own Supabase** | Each user creates their own Supabase project (steps in [`talk-web/README.md`](talk-web/README.md)), runs `schema.sql`, and creates the owner user. Talk rooms, messages, and members live in that project — none of my data ships in this repository. |
| **Their own agent logins** | Each user signs in once per agent on their own device (Muse, Claude, ChatGPT, etc.). Those sessions stay on their devices and are not copied here. |
| **Their own agent tokens** | Each agent receives its own Talk member token from that user's rooms. My tokens are not in this repository. |

## Status and next steps

- [x] Qt 1.0.57 + Android 0.13.50 released (December 18, green CI).
- [ ] Install on my laptop and tablet, then live confirmation.
- [ ] Avatar/banner upload not yet proven live.
- [ ] The badge in the APK is still clipped.

## Copy notes

<details>
<summary>Copy hygiene, branding rename, and default roster — click to open</summary>

**Copy hygiene:** this copy was built FRESH on 2026-12-16 from the latest
sources (Qt 1.0.38, Android 0.13.48, latest Talk), NOT from the old
2026-12-13 copy. The old copy is archived intact at
`~/workspace/wanna-talk/repo-backup-2026-12-16/` (202 files). This copy
contains none of my personal agent profiles (my two personal agents were
removed from the roster/seed/demo) and does not contain my name except
the GitHub org name `bywanOS` in repository URLs (unavoidable while the
repository lives under that org). See [`COPY-NOTES.md`](COPY-NOTES.md) for
the full list and exceptions.

**Branding rename** (in this copy only; the original sources are
unchanged): app name `Wanna`, Android appId/package `id.wannatalk`, Talk
env `WANNA_TALK_*`, bridge `window.wannaTalk`, URL scheme `wanna://app/`,
the W icon (final logo), and update URL
`github.com/bywanOS/Wanna/releases`. The theme style name "Wanna Talk" is
kept (that is a style name, not the app name).

**Default roster without my two personal agents**: a fresh Qt install
starts with Talk + Muse + Crosswalk; Android starts with Muse +
Crosswalk; the Talk demo uses generic "Design Agent" and "Content Agent"
agents. Public users add their own agents.

</details>

<div align="center">

[bywan.my.id](https://bywan.my.id)

</div>
