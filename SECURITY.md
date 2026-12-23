# 🛡️ Security Policy

## 🎯 Supported versions

| Version | Supported |
|---------|-----------|
| 2.0.0 | ✅ latest and greatest |
| older than 2.0.0 | ❌ nope — update first |

## 📢 Found a vulnerability? Keep it hush.

If you find something sketchy in SchemX — a way to escape the schematic folder, peek at files it shouldn't, crash the server, or grief worlds through `confirm` — **do not open a public issue.** Public issue before a fix = a free L for everyone.

**The right move is a private report:**

1. Open this repo's **Security** tab
2. Hit **Report a vulnerability**
3. Drop the details — only the maintainers see it, nobody else

## 📝 What to include (so we can actually repro it)

- **SchemX version** — `/sx info` output is perfect
- **Server setup** — Paper version, Java version, WorldEdit version
- **Steps to trigger** — exact commands, exact file names, no guessing
- **Impact** — what can an attacker actually do? leak, crash, paste griefing?
- **Logs / screenshots** — set `debug: true` in config first, it saves everyone time

## ⏱ What happens next

1. We read it and confirm the issue (usually within a few days — solo dev, finite braincells)
2. A fix lands with a test so it stays fixed forever
3. Patched release drops — credit goes in the release notes if you want it
4. Big deal? We coordinate the public disclosure timing with you first

## 🚫 Out of scope (report these elsewhere)

- **Paper / server software bugs** → PaperMC's tracker
- **WorldEdit bugs** → EngineHub's tracker
- **Vanilla Minecraft bugs** → Mojang
- Raw packet spam / botting DoS — that's your firewall's side quest
- Reports against unsupported old versions — fixes only land on supported ones

## 🏆 Bug bounty?

No cash bounties (yet) — but solid reports get you: a fixed plugin, credit in the release notes, our eternal gratitude, and all the diamonds we can spare. 💎

## 🤝 Safe harbor

Good-faith security research on the latest release is welcome — no legal drama from us as long as you:

1. report **privately** and give us reasonable time to fix,
2. don't touch other people's data or servers,
3. don't DoS or spam,
4. don't go public before the fix ships.

Made by **[SpiderCoreX](https://github.com/SpiderCoreX)** 💚
