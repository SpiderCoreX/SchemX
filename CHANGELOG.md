# Changelog

All notable changes to SchemX are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

<!-- Release dates appear as "Unreleased" until the corresponding GitHub Release is published. -->
<!-- Pre-2.0.0 development history: no verified release information is available, so it is not listed here. -->

## [Unreleased]

## [2.0.0] - Unreleased

First public release under the GNU GPL-3.0 license.

### Added

- Private, per-player ghost preview of WorldEdit schematics, rendered with
  packet-based block changes — no blocks are ever placed in the world.
- Seven hotbar control items for positioning: move forward, backward, up and
  down, rotate, confirm, and cancel (right-click to use; items already in
  those slots are set aside and restored when the preview ends).
- Settings GUI (`/schemx settings`) with three sections: movement step
  distance, rotation angle and direction, and private/public visibility.
- Public preview mode — players within 128 blocks of the preview anchor see
  the same live-updating hologram.
- Confirm flow that pastes through the official WorldEdit API, so `//undo`
  and `//redo` keep working normally.
- Schematic loading from WorldEdit's own schematics folder, including
  sub-folders (`/schemx load houses/cottage`).
- Commands: `load`, `list`, `at`, `flip <x|y>`, `settings`, `confirm`,
  `cancel`, `maxblocks`, `reload`, `info`, `help` (alias `/sx`).
- Permissions: `schemx.use` (default true), `schemx.reload`, `schemx.admin`,
  and `schemx.*`.
- Safety limits with sensible defaults: `max-blocks` 100,000,
  `max-volume` 5,000,000, `max-file-size-mb` 64; `maxblocks` can be changed
  live between 1,000 and 1,000,000.
- `config.yml` generated on first run, with player-facing messages that
  support `&` color codes and `%placeholders%`.
- Test suite of 35 tests, run in CI against two profiles: main
  (Paper 26.4.1 + WorldEdit 7.4.6) and compatibility (Paper 1.21.1 +
  WorldEdit 7.3.6).

### Notes

- Requires a Paper (or compatible) server, Java 21+, and WorldEdit
  installed separately — WorldEdit is a `provided` dependency and is never
  bundled.
- Maintainer-verified on Minecraft 1.21.11.

[Unreleased]: https://github.com/SpiderCoreX/SchemX/compare/v2.0.0...HEAD
[2.0.0]: https://github.com/SpiderCoreX/SchemX/releases/tag/v2.0.0
