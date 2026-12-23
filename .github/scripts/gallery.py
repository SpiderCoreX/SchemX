#!/usr/bin/env python3
"""Regenerate the README showcase gallery between markers.

Rules:
- scan assets/images/ for png/jpg/jpeg/webp/gif (skip logo.png - it is the header logo)
- show only images NOT already referenced elsewhere in the README
  (so the hero image at the top never duplicates into the gallery)
- rewrite everything between <!-- gallery:start --> and <!-- gallery:end -->
"""
import re
from pathlib import Path

README = Path("README.md")
IMG_DIR = Path("assets/images")
START = "<!-- gallery:start -->"
END = "<!-- gallery:end -->"
SKIP = {"logo.png"}
EXTS = {".png", ".jpg", ".jpeg", ".webp", ".gif"}

text = README.read_text(encoding="utf-8")
if START not in text or END not in text:
    print("gallery markers missing - nothing to do")
    raise SystemExit(0)

before, rest = text.split(START, 1)
inside, after = rest.split(END, 1)

# references outside the gallery block (hero, logo, any manual mention)
outside = before + after
referenced = set(re.findall(r"assets/images/([A-Za-z0-9._\-]+)", outside))

files = sorted(
    (
        p
        for p in IMG_DIR.glob("*")
        if p.is_file()
        and p.suffix.lower() in EXTS
        and p.name not in SKIP
        and p.name not in referenced
    ),
    key=lambda p: p.name.lower(),
)

if not files:
    block = (
        "\n*drop any image into `assets/images/` and it appears here "
        "automatically*\n"
    )
else:
    rows = []
    paths = [f"assets/images/{p.name}" for p in files]
    for i in range(0, len(paths), 2):
        pair = paths[i : i + 2]
        cells = "\n".join(
            f'  <img src="{src}" width="49%" alt="{Path(src).stem}">'
            for src in pair
        )
        rows.append(f'<p align="center">\n{cells}\n</p>')
    captions = " · ".join(p.stem for p in files)
    block = (
        "\n"
        + "\n\n".join(rows)
        + f'\n\n<p align="center"><em>{captions}</em></p>\n'
    )

new_text = before + START + block + END + after
if new_text != text:
    README.write_text(new_text, encoding="utf-8")
    print(f"gallery updated: {len(files)} image(s) -> {', '.join(p.name for p in files)}")
else:
    print("gallery already up to date")
