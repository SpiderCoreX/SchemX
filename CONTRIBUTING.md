# Contributing to SchemX

Thanks for helping improve SchemX! This document explains how to report
problems, propose changes, and get your pull request merged.

By contributing, you agree that your contributions will be licensed under
the [GNU GPL-3.0](LICENSE), the same license as the project.

## Where to start

- **Found a bug?** Open an issue with the **Bug Report** template. Fill in
  every environment field — the output of `/sx info` helps a lot.
- **Have an idea?** Open an issue with the **Feature Request** template and
  tick the scope boxes.
- **Bigger change?** Open the issue first and discuss it before writing
  code — it saves everyone time.

Please search existing issues before posting a new one.

## Development setup

**Requirements**

- JDK 25 (the build toolchain; the plugin itself targets Java 21)
- Git
- A Paper server with WorldEdit for manual in-game testing

**Build**

```bash
git clone https://github.com/SpiderCoreX/SchemX.git
cd SchemX
bash ./mvnw -B clean package
```

The jar lands in `target/SchemX-2.0.0.jar`.

> Always run the wrapper as `bash ./mvnw` — the script is not marked
> executable in this repository.

**Compatibility profile** (Paper 1.21.1 + WorldEdit 7.3.6):

```bash
bash ./mvnw -B -Pcompat clean package
```

## Testing

- Every change must keep the suite green: **35/35** tests on the main
  profile and **35/35** on the compat profile.
- Bug fixes need a regression test; new behavior needs test coverage.
- `PasteConsistencyTest` proves the ghost and the real paste are identical
  across all rotation and flip combinations — do not weaken it.
- Tests run headless; no Minecraft server is needed for `mvn package`.

## Coding guidelines

- Java 21 language level — the compiler uses `--release 21`; never lower it.
- Match the style of the surrounding code.
- Keep Paper and WorldEdit as `provided` dependencies — never bundle or
  shade them.
- No new dependencies (including test frameworks) without prior discussion
  in an issue.
- Preserve the core guarantees: the ghost always equals the paste, and
  rotations are 90° multiples only.
- Config updates must not use `Bukkit.saveConfig()` — edit only the
  targeted line so user comments and edits survive.
- Keep it lean: minimal logging, no duplicate tasks or listeners, and
  release everything on confirm, cancel, disconnect, and shutdown.
- Never commit build output, IDE files, or jars (see `.gitignore`).

## Pull requests

1. Fork the repository and create your branch from `main`:

   ```bash
   git checkout -b fix/short-description
   ```

2. Keep each PR focused — one problem per PR.
3. Fill in the pull request template completely.
4. Make sure the **Build** workflow is green (both jobs).
5. Link the related issue (`Closes #123`).
6. If commands, permissions, or config keys changed, update `README.md` in
   the same PR.

## Versioning

The version lives in `pom.xml` and is managed by the maintainer for
releases — please don't bump it in feature PRs.

Questions? Open an issue and ask — happy to help.
