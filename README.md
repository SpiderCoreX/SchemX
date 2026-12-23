<div align="center">

<img src="assets/images/logo.png" width="160" alt="SchemX logo">

<h1 align="center">⛏️SchemX</h1>

<h3 align="center">3D Schematic Ghost Previews for Minecraft</h3>

Float a schematic in front of you as a hologram, walk around it, nudge it into the perfect spot — and only when you're happy do you press **confirm**. Nothing touches the world while you're positioning, and because the paste itself goes through WorldEdit's API, `//undo` works exactly like you'd expect.

<br>

[![Build](https://github.com/SpiderCoreX/SchemX/actions/workflows/build.yml/badge.svg?style=plastic)](https://github.com/SpiderCoreX/SchemX/actions/workflows/build.yml)
[![Tests](https://img.shields.io/badge/tests-35%2F35-4c1?style=plastic)](#-tests)
[![Version](https://img.shields.io/badge/version-2.0.0-2f6fed?style=plastic)](https://github.com/SpiderCoreX/SchemX/releases)
[![Minecraft](https://img.shields.io/badge/Minecraft-1.21.11%2B-4caf50?style=plastic)](https://minecraft.net)
[![Paper](https://img.shields.io/badge/Paper-26.4.1-2e7d32?style=plastic)](https://papermc.io)
[![WorldEdit](https://img.shields.io/badge/WorldEdit-7.4.6-9c27b0?style=plastic)](https://worldedit.enginehub.org)
[![Java](https://img.shields.io/badge/Java-21%2B-f57c00?style=plastic)](https://adoptium.net)
[![License](https://img.shields.io/badge/License-GPL%20v3.0-blue?style=plastic)](LICENSE)

<br>

**[🚀 Install](#-install) · [🎮 Controls](#-controls) · [⌨️ Commands](#%EF%B8%8F-commands) · [🎛️ Settings](#%EF%B8%8F-settings-gui) · [🔑 Permissions](#-permissions) · [⚙️ Config](#%EF%B8%8F-config) · [🧪 Tests](#-tests) · [🧱 Build](#-build)**

</div>

---

## 🖼️ Showcase


<!-- gallery:start -->
<p align="center">
  <img src="assets/images/preview-1.png" width="49%" alt="preview-1">
  <img src="assets/images/preview-2.png" width="49%" alt="preview-2">
</p>

<p align="center">
  <img src="assets/images/preview-3.png" width="49%" alt="preview-3">
</p>

<p align="center"><em>preview-1 · preview-2 · preview-3</em></p>
<!-- gallery:end -->

---

## ✨ Features

| | |
|---|---|
| 👻 **Private Ghost** | the preview is sent to you alone as packets — nobody else sees it, and no blocks are ever placed |
| 🎮 **7 Control Items** | four directions, rotate, confirm and cancel land in your hotbar; right-click does the work |
| 👁 **Public Mode** | flip it to public and anyone within 128 blocks sees the same hologram, updating live as you move it |
| ⚙️ **Settings GUI** | `/schemx settings` opens a small 3-row menu for distance, rotation and visibility — every click applies right away |
| ✅ **Real Paste, Real Undo** | confirm pastes through WorldEdit's API and records it in your session, so `//undo` and `//redo` behave exactly as you'd expect |
| 🧩 **No Duplication** | it reads straight from WorldEdit's own schematics folder, so there's nothing extra to upload or keep in sync |
| 🛡️ **Sensible Limits** | size limits keep oversized files from hurting the server, and everything is released when a preview ends |

---

## 🎮 Controls

Load a schematic and seven items appear in slots 1–7 of your hotbar. Right-click to use them — that's the whole control scheme.

<table>
<tr>
<td align="center" width="14%"><kbd>1</kbd><br><br>🏹<br><sub><b>Forward</b></sub></td>
<td align="center" width="14%"><kbd>2</kbd><br><br>✨<br><sub><b>Backward</b></sub></td>
<td align="center" width="14%"><kbd>3</kbd><br><br>🍬<br><sub><b>Up</b></sub></td>
<td align="center" width="14%"><kbd>4</kbd><br><br>🏖<br><sub><b>Down</b></sub></td>
<td align="center" width="14%"><kbd>5</kbd><br><br>⏰<br><sub><b>Rotate</b></sub></td>
<td align="center" width="14%"><kbd>6</kbd><br><br>💎<br><sub><b>Confirm</b></sub></td>
<td align="center" width="14%"><kbd>7</kbd><br><br>🧱<br><sub><b>Cancel</b></sub></td>
</tr>
</table>

### how a session goes

| step | what you do |
|:---:|---|
| **1️⃣** | `/schemx load <file>` — the ghost appears and the seven items drop into your hotbar |
| **2️⃣** | walk around and use the items to nudge, lift and rotate the hologram until it sits right |
| **3️⃣** | optionally open `/schemx settings` to change step distance, rotation angle or visibility |
| **4️⃣** | right-click the **emerald** — the blocks land exactly where the ghost was. Changed your mind? `//undo` reverses it |

A few things worth knowing:

- If those hotbar slots already held your own items, they're set aside and handed back when the preview ends. Nothing is ever deleted, and while a preview is running you can't drop, craft or move the control items.
- The hologram and the final paste are guaranteed to match — the test suite compares all 16 rotation and flip combinations block by block.

---

## 🚀 Install

| step | do this |
|:---:|---|
| **1** | drop **WorldEdit** (7.4.x for current Paper, 7.3.x also accepted) into `plugins/` — it's required, but not bundled |
| **2** | drop **`SchemX-2.0.0.jar`** in next to it |
| **3** | start the server — the console should show SchemX enabling with no errors |
| **4** | join and run `/schemx load <name>` |

```
plugins/
├── WorldEdit.jar
├── SchemX-2.0.0.jar        ← this plugin
└── WorldEdit/
    └── schematics/         ← your .schem files live here
```

SchemX looks for schematics in WorldEdit's own folder. Make them with `//schem save <name>`, and sub-folders work too (`/schemx load houses/cottage`). It only ever reads from that folder — nothing is written, renamed or deleted.

> ✅ It also runs on older servers: tested on **Minecraft 1.21.11**, where loading, previewing and pasting all behave as they should. (`api-version: 1.21`, Java 21+)

---

## ⌨️ Commands

> runs as **`/schemx`** or the short form **`/sx`** · tab-completion everywhere, with file-name suggestions for `load`

| command | what it does |
|---|---|
| `/schemx load <file>` | spawn the ghost and the 7 control items (file extension optional) |
| `/schemx list [page]` | show the schematics WorldEdit can see |
| `/schemx at <x> <y> <z>` | move the ghost's corner to exact coordinates (clamped to ±30M) |
| `/schemx flip <x\|y>` | mirror it horizontally or vertically |
| `/schemx settings` | open the settings menu |
| `/schemx confirm` | paste through the WorldEdit API (undoable) |
| `/schemx cancel` | remove the ghost and free its memory — the world stays untouched |
| `/schemx maxblocks <n>` | change `max-blocks` live and save it to config (1,000–1,000,000) |
| `/schemx reload` | reload the config; active previews are canceled safely first |
| `/schemx info` | show versions, the detected folder and current limits |
| `/schemx help` | in-game help |

There's deliberately no `move`, `rotate`, `set` or `aim` command — the hotbar items and the settings menu already cover all of that.

---

## 🎛️ Settings GUI

`/schemx settings` opens the **SchemX Settings** menu. Three rows, and every click takes effect immediately:

| row | section | what you can change |
|:---:|---|---|
| 1 | **🏃 Movement** | presets `1 / 5 / 10 / 20`, or type a custom value from 1 to 100 in chat (only you see the prompt) |
| 2 | **🔄 Rotation** | `90° / 180° / 270°` presets, a custom angle (any multiple of 90), and the CW/CCW direction |
| 3 | **👁 Visibility** | switch between **private** (only you) and **public** (everyone within 128 blocks) |

Settings reset when you rejoin. The menu is display-only, so you can't walk off with a button, and typed input gives up after 30 seconds.

---

## 🔑 Permissions

| permission | default | grants |
|---|:---:|---|
| `schemx.use` | everyone | load, control items, move / rotate / flip / confirm / cancel |
| `schemx.reload` | op | `reload` and `maxblocks` |
| `schemx.admin` | op | `info` (includes use and reload) |
| `schemx.*` | op | everything |

Pasting also needs WorldEdit's `worldedit.clipboard.paste`, which ops already have by default.

---

## ⚙️ Config

`plugins/SchemX/config.yml` is created on first run with safe defaults — you only need to touch what you want to change:

```yaml
preview:
  max-blocks: 100000        # hard cap on preview size
  max-volume: 5000000
  max-file-size-mb: 64
  batch-size: 500           # ghost blocks per packet
  blocks-per-tick: 2000     # smoother ghost? lower this
controls:
  interactive-controls: false
  prevent-real-block-edits: true
debug: false
```

`/schemx maxblocks 250000` updates the running server immediately and rewrites only that one line in the file, so your comments stay intact. Player-facing text lives under `messages:` with `&` color codes and placeholders like `%file%` or `%x%` — edit it freely, and if you delete a key the built-in English text takes over. Set `debug: true` when you need logs for a bug report.

---

## 🛡️ Safety & Performance

How it keeps things safe:

- Path validation runs in three layers (plus WorldEdit's own safe-file checks), so traversal attempts like `../` or `/etc/passwd` are rejected — there are unit tests proving it.
- No command execution, no console dispatch, no parsing chat as commands. Everything goes through WorldEdit's Java API.
- File size, volume and block count are checked before anything is parsed, and large files are read off the main thread.
- Control items are tagged in the item data itself, so renaming one can't fake it.

And how it stays fast:

- Only changed blocks are re-sent after the first render, so standing still costs nothing.
- Sends are batched per tick and file I/O happens off-thread, so big previews don't stall the server.
- Everything — schematic data, buffers, set-aside items — is released on confirm, cancel, quit, world change, reload and shutdown.
- Unloaded chunks are never force-loaded just to draw a ghost.

---

## 🧪 Tests

```bash
bash ./mvnw -B clean package     # 35/35 ✅
bash ./mvnw -B -Pcompat package  # 35/35 ✅  (Paper 1.21.1 + WorldEdit 7.3.6)
```

Every build runs 35 tests on the main profile and another 35 against the older Paper 1.21.1 + WorldEdit 7.3.6 line. The important one is `PasteConsistencyTest`: it renders the ghost *and* runs WorldEdit's real paste pipeline for all 16 rotation and flip combinations, then compares them block for block — stair directions, log axes, sign rotations, wall connections, structure-void skipping. If the ghost and the paste ever disagreed, this test would fail.

CI (`.github/workflows/build.yml`) runs both profiles on every push with Java 25, and uploads `SchemX-2.0.0` as an artifact.

---

## 🧱 Build

You'll need **JDK 25**; the jar runs on **Java 21+**.

```bash
git clone https://github.com/SpiderCoreX/SchemX.git
cd SchemX
bash ./mvnw -B clean package
```

The result is `target/SchemX-2.0.0.jar` — a single self-contained file. Paper and WorldEdit stay compile-time only; they're never bundled inside.

---

## ⚠️ Limitations

<details>
<summary><b>What SchemX doesn't do (click to expand)</b></summary>

<br>

- Rotation works in **90° steps only** — same as WorldEdit's `//rotate`, since a voxel grid can't represent arbitrary angles.
- No mouse-dragging; that would require a client mod.
- Public previews reach **128 blocks** around the ghost's anchor point.
- Air isn't drawn (this matches `//paste -a`), so you see the real world through the empty parts of a schematic.
- Unloaded chunks aren't rendered and are never loaded for you — walk over and they'll appear.
- One preview per player; loading a new file replaces the current one.

</details>

> 🆘 Something not working? Run `/schemx info` with `debug: true` — that output is the best thing to include in a bug report.

---

## 📜 License

GNU GPL v3.0 — see [LICENSE](LICENSE).

Made by **[SpiderCoreX](https://github.com/SpiderCoreX)** · Licensed under GNU GPL v3.0
Not affiliated with Mojang, WorldEdit/EngineHub or PaperMC — install those from their official sources. 💚
