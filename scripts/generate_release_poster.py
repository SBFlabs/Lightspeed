#!/usr/bin/env python3
"""
Generate portrait single-column SVG, HTML, and PNG (via rsvg-convert) release
posters for Lightspeed matching the v1.6.0 / v1.6.1 mobile-first 1600x2000 layout,
plus the matching 1040x88 versionless `btn-full-changelog.png` button.

Guardrails:
- Always renders a single-column portrait stack of full-width dark cards (1600x2000)
  so every line reads cleanly on a portrait phone without pinching or zooming.
- Hard-fails if offline / zero-internet boilerplate creeps onto the poster.
- Keeps the footer clean: `Android 8.0–17 · Accessibility + optional Shizuku` (left)
  and `github.com/SBFlabs/Lightspeed` (right).

Outputs default to `release/` (gitignored). Uses Python stdlib only.
"""

from __future__ import annotations

import argparse
import json
import re
import shutil
import subprocess
import sys
from pathlib import Path
from xml.sax.saxutils import escape

ROOT_DIR = Path(__file__).resolve().parent.parent

FORBIDDEN_POSTER_PHRASES = (
    "100% offline",
    "zero internet",
    "zero_internet",
    "no internet permission",
    "zero telemetry",
)

FOOTER_LEFT = "Android 8.0–17 · Accessibility + optional Shizuku"
FOOTER_RIGHT = "github.com/SBFlabs/Lightspeed"

DEFAULT_PAYLOAD = {
    "version": "v1.6.2",
    "headline": "What's new in v1.6.2.",
    "subtitle": "4-chapter visual Guidebook, 3-finger gestures, App Touch Lock & unified controls.",
    "cards": [
        {
            "title": "4-Chapter Visual Guidebook & Animated Onboarding",
            "body": (
                "Swipeable mini-book (**Launch**, **Gestures**, **Decks**, **System**) with "
                "**Basics / Intermediate / Master** tiers, device-frame illustrations, integrated "
                "search & Chapters menu, and jump-back memory — plus an animated **Welcome Aboard** hero."
            ),
        },
        {
            "title": "Shizuku 3-Finger Multi-Touch Gestures (Experimental Labs)",
            "body": (
                "Opt-in system-wide **3-finger directional swipes** powered by Shizuku, with a "
                "dedicated **Live Sync** slice, live action picker wiring, and honest OEM conflict guidance."
            ),
        },
        {
            "title": "App Touch Lock, Refueling Studio & Safe Cache Cleaner",
            "body": (
                "System-wide **App Touch Lock** with pure black OLED dimming and interlocking-gears "
                "unlock, **Refueling Bay Aegis Prism** defaults + 15m burst/ghost graph + 3-tab Studio, "
                "and Culprit Hunter's safe **per-app Cache Cleaner** + geared wheels."
            ),
        },
        {
            "title": "Grouped Deflectors, My Lists, Quick-Hop & Russian (ru)",
            "body": (
                "Collapsible **Deflector gesture groups** with Standard / + Hold swap, reusable "
                "**My Lists**, **Temporary Action-Swap**, **Quick-Hop** dropdowns (incl. About), "
                "**Meditative** Airlock default + Browser/PWA rules, and full **Russian (ru)** localization."
            ),
        },
        {
            "title": "Performance, Rotation & Reliability Fixes",
            "body": (
                "Eliminated **Samsung reminder ANRs**, idle overlay GPU retention, and media-session "
                "floods; smoother **90Hz/120Hz** Central Command scrolling, zero **Telemetry HUD** "
                "rotation lag, better floating-window closing, and hardened theme/blueprint persistence."
            ),
        },
    ],
}


def validate_poster_payload(data: dict) -> None:
    """Hard-fail if offline / zero-internet boilerplate or bad card counts appear."""
    cards = data.get("cards") or []
    if not (3 <= len(cards) <= 5):
        raise ValueError(f"Poster requires 3..5 single-column cards; got {len(cards)}.")
    corpus_parts = [
        str(data.get("headline", "")),
        str(data.get("subtitle", "")),
    ]
    for c in cards:
        corpus_parts.append(str(c.get("title", "")))
        corpus_parts.append(str(c.get("body", "")))
    corpus = " ".join(corpus_parts).lower()
    for phrase in FORBIDDEN_POSTER_PHRASES:
        if phrase in corpus:
            raise ValueError(
                f"Forbidden offline/boilerplate phrase '{phrase}' found in poster copy. "
                "Keep the poster focused purely on release highlights."
            )


def tokenize_bold(text: str) -> list[tuple[str, bool]]:
    """Split text with **bold** markers into (token, is_bold) pairs, preserving punctuation."""
    tokens: list[tuple[str, bool]] = []
    # Match either a **bold** span (with optional trailing punctuation attached) or regular whitespace-delimited words
    parts = re.split(r"(\*\*[^*]+\*\*)", text)
    for part in parts:
        if not part:
            continue
        is_bold = part.startswith("**") and part.endswith("**")
        clean = part[2:-2] if is_bold else part
        for raw_word in clean.split(" "):
            if raw_word == "":
                continue
            # Attach leading punctuation like "," or ")" to the previous token if it was standalone
            if tokens and raw_word in (",", ".", ";", ":", ")", "—") and not is_bold:
                prev_w, prev_b = tokens[-1]
                tokens[-1] = (prev_w + raw_word, prev_b)
            elif tokens and tokens[-1][0] == "(" and not tokens[-1][1]:
                tokens[-1] = ("(" + raw_word, is_bold)
            else:
                tokens.append((raw_word, is_bold))
    return tokens


def wrap_rich_lines(text: str, max_chars: int) -> list[list[tuple[str, bool]]]:
    tokens = tokenize_bold(text)
    lines: list[list[tuple[str, bool]]] = []
    cur: list[tuple[str, bool]] = []
    cur_len = 0
    for word, is_bold in tokens:
        add_len = len(word) + (1 if cur else 0)
        if cur and cur_len + add_len > max_chars:
            lines.append(cur)
            cur = [(word, is_bold)]
            cur_len = len(word)
        else:
            cur.append((word, is_bold))
            cur_len += add_len
    if cur:
        lines.append(cur)
    return lines


def render_rich_tspan(line_tokens: list[tuple[str, bool]]) -> str:
    """Group consecutive tokens of the same weight into crisp SVG <tspan> runs with librsvg-safe spacing."""
    runs: list[tuple[str, bool]] = []
    for word, is_bold in line_tokens:
        if runs and runs[-1][1] == is_bold:
            runs[-1] = (runs[-1][0] + " " + word, is_bold)
        else:
            runs.append((word, is_bold))
    out = []
    for idx, (chunk, is_bold) in enumerate(runs):
        dx = ' dx="8"' if idx > 0 else ""
        if is_bold:
            out.append(f'<tspan{dx} fill="#F1F5F9" font-weight="700">{escape(chunk)}</tspan>')
        else:
            out.append(f'<tspan{dx} fill="#9FB0C7" font-weight="400">{escape(chunk)}</tspan>')
    return "".join(out)


def render_svg(data: dict) -> str:
    validate_poster_payload(data)

    version = str(data["version"])
    headline = str(data.get("headline") or f"What's new in {version}.")
    subtitle = str(data["subtitle"])
    cards = data["cards"]

    width = 1600
    height = 2000
    margin_x = 110
    card_w = width - 2 * margin_x  # 1380

    # Header ends cleanly around y = 390; footer starts at y = 1860 -> 1440px vertical stage
    stage_top = 415
    stage_bottom = 1835
    gap = 26
    n = len(cards)
    card_h = (stage_bottom - stage_top - gap * (n - 1)) // n  # ~263px for 5 cards

    # Adapt typography gracefully for 4 vs 5 cards
    title_size = 38 if n >= 5 else 42
    body_size = 27 if n >= 5 else 29
    line_step = 39 if n >= 5 else 42
    max_chars = 74 if n >= 5 else 68

    card_svg_parts = []
    for idx, card in enumerate(cards):
        cy = stage_top + idx * (card_h + gap)
        title = str(card["title"])
        body = str(card["body"])
        rich_lines = wrap_rich_lines(body, max_chars)[:4]

        title_y = cy + 62
        body_start_y = cy + 112
        lines_svg = []
        for li, tok_line in enumerate(rich_lines):
            ly = body_start_y + li * line_step
            lines_svg.append(
                f'<text x="{margin_x + 48}" y="{ly}" font-size="{body_size}" '
                f'font-family="DejaVu Sans, Liberation Sans, Arial, sans-serif">'
                f'{render_rich_tspan(tok_line)}</text>'
            )

        card_svg_parts.append(
            f'<rect x="{margin_x}" y="{cy}" width="{card_w}" height="{card_h}" rx="24" '
            f'fill="#0D1523" fill-opacity="0.92" stroke="#1E2D42" stroke-width="1.6"/>'
            f'<text x="{margin_x + 48}" y="{title_y}" fill="#F8FAFC" font-size="{title_size}" '
            f'font-weight="700" letter-spacing="-0.4" '
            f'font-family="DejaVu Sans, Liberation Sans, Arial, sans-serif">{escape(title)}</text>'
            + "".join(lines_svg)
        )

    return f'''<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="{height}" viewBox="0 0 {width} {height}" role="img" aria-label="Lightspeed {escape(version)} Release Poster">
  <defs>
    <linearGradient id="bg" x1="0" y1="0" x2="0.4" y2="1">
      <stop offset="0%" stop-color="#060B14"/>
      <stop offset="55%" stop-color="#070D17"/>
      <stop offset="100%" stop-color="#050810"/>
    </linearGradient>
    <radialGradient id="topGlow" cx="0.86" cy="0.12" r="0.52">
      <stop offset="0%" stop-color="#0E4A5C" stop-opacity="0.55"/>
      <stop offset="55%" stop-color="#092938" stop-opacity="0.22"/>
      <stop offset="100%" stop-color="#060B14" stop-opacity="0"/>
    </radialGradient>
  </defs>
  <rect width="{width}" height="{height}" fill="url(#bg)"/>
  <rect width="{width}" height="{height}" fill="url(#topGlow)"/>

  <!-- Masthead -->
  <text x="{margin_x}" y="148" fill="#00D8FF" font-size="30" font-weight="700" font-family="DejaVu Sans, Liberation Sans, Arial, sans-serif">SBF Labs · Lightspeed</text>
  <rect x="{width - margin_x - 252}" y="108" width="252" height="58" rx="29" fill="#0E1A2B" stroke="#233954" stroke-width="1.5"/>
  <text x="{width - margin_x - 126}" y="146" text-anchor="middle" fill="#D5E3F0" font-size="25" font-weight="600" font-family="DejaVu Sans, Liberation Sans, Arial, sans-serif">{escape(version)} release</text>

  <!-- Hero Headline -->
  <text x="{margin_x}" y="276" fill="#FFFFFF" font-size="96" font-weight="800" letter-spacing="-2.4" font-family="DejaVu Sans, Liberation Sans, Arial, sans-serif">{escape(headline)}</text>
  <text x="{margin_x}" y="352" fill="#94A3B8" font-size="32" font-weight="400" font-family="DejaVu Sans, Liberation Sans, Arial, sans-serif">{escape(subtitle)}</text>

  <!-- Single-Column Portrait Cards -->
  {''.join(card_svg_parts)}

  <!-- Clean Footer -->
  <line x1="{margin_x}" y1="1868" x2="{width - margin_x}" y2="1868" stroke="#182538" stroke-width="1.5"/>
  <text x="{margin_x}" y="1928" fill="#8D9FB5" font-size="27" font-weight="400" font-family="DejaVu Sans, Liberation Sans, Arial, sans-serif">{escape(FOOTER_LEFT)}</text>
  <text x="{width - margin_x}" y="1928" text-anchor="end" fill="#00D8FF" font-size="27" font-weight="700" font-family="DejaVu Sans, Liberation Sans, Arial, sans-serif">{escape(FOOTER_RIGHT)}</text>
</svg>
'''


def render_html(svg: str, version: str, headline: str) -> str:
    return f"""<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <title>Lightspeed {escape(version)} — {escape(headline)}</title>
  <style>
    body {{ margin: 0; background: #050810; display: grid; place-items: center; min-height: 100vh; padding: 24px; box-sizing: border-box; }}
    svg {{ max-width: 800px; width: 100%; height: auto; box-shadow: 0 24px 80px rgba(0,0,0,0.6); border-radius: 16px; }}
  </style>
</head>
<body>
{svg}
</body>
</html>
"""


def generate_changelog_button(out_dir: Path) -> Path:
    """Generate the reusable 1040x88 versionless CHANGELOG | TECHNICAL RELEASE NOTES PNG button."""
    w, h, split_x, rx = 1040, 88, 360, 10
    left_hex, right_hex = "#2b2b2b", "#00d8ff"
    left_cx = split_x / 2
    right_cx = split_x + (w - split_x) / 2

    svg = f'''<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 {w} {h}" role="img" aria-label="Changelog — Technical Release Notes">
  <defs>
    <clipPath id="pill">
      <rect x="0" y="0" width="{w}" height="{h}" rx="{rx}" ry="{rx}"/>
    </clipPath>
  </defs>
  <g clip-path="url(#pill)">
    <rect x="0" y="0" width="{split_x}" height="{h}" fill="{left_hex}"/>
    <rect x="{split_x}" y="0" width="{w - split_x}" height="{h}" fill="{right_hex}"/>
  </g>
  <text x="{left_cx:.1f}" y="55" text-anchor="middle" fill="#FFFFFF" font-size="27" font-weight="800" letter-spacing="2.4" font-family="DejaVu Sans, Liberation Sans, Arial, sans-serif">CHANGELOG</text>
  <text x="{right_cx:.1f}" y="55" text-anchor="middle" fill="#0A0F1A" font-size="25" font-weight="800" letter-spacing="2.0" font-family="DejaVu Sans, Liberation Sans, Arial, sans-serif">TECHNICAL RELEASE NOTES</text>
</svg>
'''
    out_dir.mkdir(parents=True, exist_ok=True)
    svg_path = out_dir / "btn-full-changelog.svg"
    png_path = out_dir / "btn-full-changelog.png"
    svg_path.write_text(svg, encoding="utf-8")
    rsvg = shutil.which("rsvg-convert")
    if not rsvg:
        raise RuntimeError("rsvg-convert is required to render btn-full-changelog.png")
    subprocess.run([rsvg, "-w", str(w), "-h", str(h), str(svg_path), "-o", str(png_path)], check=True)
    svg_path.unlink(missing_ok=True)
    print(f"Wrote BTN  -> {png_path}")
    return png_path


def main() -> int:
    parser = argparse.ArgumentParser(description="Generate Lightspeed portrait single-column release posters.")
    parser.add_argument("--version", default=DEFAULT_PAYLOAD["version"])
    parser.add_argument("--headline", help="Hero headline override (defaults to \"What's new in <version>.\").")
    parser.add_argument("--subtitle", default=DEFAULT_PAYLOAD["subtitle"])
    parser.add_argument("--json", help="Optional JSON file overriding cards/headline/subtitle.")
    parser.add_argument("--out-dir", default="release", help="Output directory (gitignored).")
    parser.add_argument("--with-changelog-btn", action="store_true", help="Also regenerate release/btn-full-changelog.png.")
    parser.add_argument("--dry-run", action="store_true", help="Validate and print output paths without writing.")
    args = parser.parse_args()

    payload = dict(DEFAULT_PAYLOAD)
    if args.json:
        payload.update(json.loads(Path(args.json).read_text(encoding="utf-8")))
    payload["version"] = args.version
    payload["headline"] = args.headline or f"What's new in {args.version}."
    payload["subtitle"] = args.subtitle

    validate_poster_payload(payload)

    out_dir = (ROOT_DIR / args.out_dir).resolve()
    stem = f"lightspeed-{payload['version']}-poster"
    svg_path = out_dir / f"{stem}.svg"
    html_path = out_dir / f"{stem}.html"
    png_path = out_dir / f"{stem}.png"

    svg = render_svg(payload)
    html = render_html(svg, str(payload["version"]), str(payload["headline"]))

    if args.dry_run:
        print(f"[dry-run] Validated portrait 1600x2000 single-column poster ({len(payload['cards'])} cards).")
        print(f"[dry-run] Would write SVG  -> {svg_path}")
        print(f"[dry-run] Would write HTML -> {html_path}")
        print(f"[dry-run] Would write PNG  -> {png_path}")
        if args.with_changelog_btn:
            print(f"[dry-run] Would write BTN  -> {out_dir / 'btn-full-changelog.png'}")
        return 0

    out_dir.mkdir(parents=True, exist_ok=True)
    svg_path.write_text(svg, encoding="utf-8")
    html_path.write_text(html, encoding="utf-8")
    print(f"Wrote SVG  -> {svg_path}")
    print(f"Wrote HTML -> {html_path}")

    rsvg = shutil.which("rsvg-convert")
    if rsvg:
        subprocess.run([rsvg, "-w", "1600", "-h", "2000", str(svg_path), "-o", str(png_path)], check=True)
        print(f"Wrote PNG  -> {png_path}")
    else:
        print("NOTE: rsvg-convert not found; open the generated HTML or SVG to export PNG.", file=sys.stderr)

    if args.with_changelog_btn:
        generate_changelog_button(out_dir)

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
