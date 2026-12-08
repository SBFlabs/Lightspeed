#!/usr/bin/env python3
"""
Generate a dark-themed SVG Release Highlights Card (Highlights · Security ·
Refactoring · Docs & Chores) plus optional concise GitHub release notes body.

Designed for top-of-release clarity in GitHub Releases while detailed per-file
history lives cleanly in CHANGELOG.md. Uses Python stdlib only.
"""

from __future__ import annotations

import argparse
import json
import textwrap
from pathlib import Path
from xml.sax.saxutils import escape

ROOT_DIR = Path(__file__).resolve().parent.parent
DEFAULT_TEMPLATE_SVG = ROOT_DIR / "docs" / "release_card_template.svg"

FONT_STACK = "system-ui, -apple-system, 'Segoe UI', Roboto, Ubuntu, sans-serif"
MONO_STACK = "ui-monospace, SFMono-Regular, Menlo, Consolas, monospace"


SAMPLE_PAYLOAD = {
    "version": "v1.5.2",
    "title": "Horizon Telemetry & Sovereign Guard",
    "date": "2026-12-06",
    "subtitle": "Event-driven Horizon media bar, static regression guards, and verified offline builds.",
    "highlights": [
        "Horizon Rail advances smoothly past 60s with screen-off idle pause",
        "Guarded BackDispatcher checks across overlay dialogs",
        "RTL padding and exact 4-locale key parity locked in CI",
    ],
    "security": [
        "Zero INTERNET permission verified offline and in Actions",
        "SECURITY.md advisory channel & SLSA build provenance workflow",
    ],
    "refactoring": [
        "Pure JVM telemetry, router, math & hygiene unit test suites",
        "Consistent translucent dark tokens across HUD & Search panels",
    ],
    "docs_chores": [
        "Added DESIGN.md visual craft rules and 5-point SMOKE_TEST.md",
        "Added automated SVG release card & audit_regressions.py guard",
    ],
}


def _wrap_bullets(items: list[str], width_chars: int = 43, max_items: int = 4) -> list[list[str]]:
    wrapped: list[list[str]] = []
    for raw in items[:max_items]:
        lines = textwrap.wrap(raw.strip(), width=width_chars, break_long_words=False) or [""]
        wrapped.append(lines[:2])
    if not wrapped:
        wrapped.append(["No changes in this category."])
    return wrapped


def render_svg(data: dict) -> str:
    version = str(data.get("version", "v1.0.0")).strip()
    title = str(data.get("title", "Lightspeed Release")).strip()
    date = str(data.get("date", "")).strip()
    subtitle = str(data.get("subtitle", "")).strip()

    cards = [
        ("Highlights", "#38BDF8", data.get("highlights", [])),
        ("Security", "#34D399", data.get("security", [])),
        ("Refactoring", "#A78BFA", data.get("refactoring", [])),
        ("Docs & Chores", "#FBBF24", data.get("docs_chores", [])),
    ]

    wrapped_cards = [(label, accent, _wrap_bullets(items)) for label, accent, items in cards]

    def card_height(bullets: list[list[str]]) -> int:
        lines_count = sum(len(b) for b in bullets)
        gaps = max(0, len(bullets) - 1) * 8
        return 54 + lines_count * 19 + gaps + 18

    top_row_h = max(card_height(wrapped_cards[0][2]), card_height(wrapped_cards[1][2]), 136)
    bot_row_h = max(card_height(wrapped_cards[2][2]), card_height(wrapped_cards[3][2]), 136)

    width = 880
    pad_x = 32
    header_h = 128 if subtitle else 104
    row_gap = 16
    col_gap = 16
    card_w = (width - 2 * pad_x - col_gap) // 2
    footer_h = 46
    height = header_h + top_row_h + row_gap + bot_row_h + footer_h

    parts: list[str] = [
        f'<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="{height}" '
        f'viewBox="0 0 {width} {height}" role="img" aria-label="{escape(version)} {escape(title)}">',
        "  <defs>",
        '    <linearGradient id="bgGrad" x1="0" y1="0" x2="1" y2="1">',
        '      <stop offset="0%" stop-color="#090D16"/>',
        '      <stop offset="100%" stop-color="#111827"/>',
        "    </linearGradient>",
        '    <radialGradient id="glowCyan" cx="0.15" cy="0.08" r="0.6">',
        '      <stop offset="0%" stop-color="#38BDF8" stop-opacity="0.16"/>',
        '      <stop offset="100%" stop-color="#38BDF8" stop-opacity="0"/>',
        "    </radialGradient>",
        "  </defs>",
        f'  <rect width="{width}" height="{height}" rx="18" fill="url(#bgGrad)"/>',
        f'  <rect width="{width}" height="{height}" rx="18" fill="url(#glowCyan)"/>',
        f'  <rect x="0.5" y="0.5" width="{width - 1}" height="{height - 1}" rx="17.5" fill="none" stroke="#233044" stroke-width="1"/>',
        f'  <rect x="{pad_x}" y="28" width="90" height="24" rx="12" fill="#0F293D" stroke="#38BDF8" stroke-opacity="0.5" stroke-width="1"/>',
        f'  <text x="{pad_x + 45}" y="44" text-anchor="middle" fill="#7DD3FC" font-family="{MONO_STACK}" font-size="12" font-weight="700">{escape(version)}</text>',
    ]

    if date:
        parts.append(
            f'  <text x="{width - pad_x}" y="44" text-anchor="end" fill="#94A3B8" font-family="{MONO_STACK}" font-size="12">{escape(date)}</text>'
        )

    parts.append(
        f'  <text x="{pad_x}" y="82" fill="#F8FAFC" font-family="{FONT_STACK}" font-size="24" font-weight="700" letter-spacing="-0.4">{escape(title)}</text>'
    )
    if subtitle:
        parts.append(
            f'  <text x="{pad_x}" y="106" fill="#94A3B8" font-family="{FONT_STACK}" font-size="13.5">{escape(subtitle[:96])}</text>'
        )

    positions = [
        (pad_x, header_h, card_w, top_row_h),
        (pad_x + card_w + col_gap, header_h, card_w, top_row_h),
        (pad_x, header_h + top_row_h + row_gap, card_w, bot_row_h),
        (pad_x + card_w + col_gap, header_h + top_row_h + row_gap, card_w, bot_row_h),
    ]

    for (label, accent, bullets), (cx, cy, cw, ch) in zip(wrapped_cards, positions):
        parts.extend([
            f'  <rect x="{cx}" y="{cy}" width="{cw}" height="{ch}" rx="12" fill="#131B2B" fill-opacity="0.9" stroke="#243146" stroke-width="1"/>',
            f'  <rect x="{cx + 16}" y="{cy + 16}" width="3" height="16" rx="1.5" fill="{accent}"/>',
            f'  <text x="{cx + 28}" y="{cy + 29}" fill="#F1F5F9" font-family="{FONT_STACK}" font-size="14" font-weight="700">{escape(label)}</text>',
            f'  <line x1="{cx + 16}" y1="{cy + 42}" x2="{cx + cw - 16}" y2="{cy + 42}" stroke="#1E293B" stroke-width="1"/>',
        ])
        cursor_y = cy + 62
        for b_lines in bullets:
            parts.append(
                f'  <circle cx="{cx + 21}" cy="{cursor_y - 4}" r="2.2" fill="{accent}"/>'
            )
            for idx, ln in enumerate(b_lines):
                parts.append(
                    f'  <text x="{cx + 31}" y="{cursor_y}" fill="#CBD5E1" font-family="{FONT_STACK}" font-size="12.5">{escape(ln)}</text>'
                )
                cursor_y += 19
            cursor_y += 6

    footer_y = height - 18
    parts.extend([
        f'  <text x="{pad_x}" y="{footer_y}" fill="#64748B" font-family="{FONT_STACK}" font-size="11.5">Lightspeed by SBF Labs · Offline · Zero Telemetry</text>',
        f'  <text x="{width - pad_x}" y="{footer_y}" text-anchor="end" fill="#64748B" font-family="{MONO_STACK}" font-size="11.5">Full details in CHANGELOG.md</text>',
        "</svg>",
    ])
    return "\n".join(parts) + "\n"


def render_release_footer(version: str) -> str:
    return (
        f"Full file-level breakdown: [CHANGELOG.md]"
        f"(https://github.com/SBFlabs/Lightspeed/blob/master/CHANGELOG.md)\n\n"
        f"Support independent development: "
        f"[Buy Me a Coffee](https://buymeacoffee.com/sbflabs/e/579114) (Google Pay supported) "
        f"or share in [r/SBFlabs](https://www.reddit.com/r/SBFlabs/).\n\n"
        f"Verify downloads before installing (`{version}`):\n"
        f"```sh\n"
        f"sha256sum app-arm64-v8a-release.apk app-armeabi-v7a-release.apk app-universal-release.apk\n"
        f"```\n"
    )


def main() -> int:
    parser = argparse.ArgumentParser(description="Generate Lightspeed SVG Release Highlights Card")
    parser.add_argument("--input", type=Path, help="Path to JSON payload describing release sections")
    parser.add_argument("--output", type=Path, default=DEFAULT_TEMPLATE_SVG, help="Output SVG file path")
    parser.add_argument("--write-template", action="store_true", help="Write docs/release_card_template.svg")
    parser.add_argument("--notes-out", type=Path, help="Optional output path for concise Markdown release footer")
    args = parser.parse_args()

    if args.input:
        payload = json.loads(args.input.read_text(encoding="utf-8"))
    else:
        payload = SAMPLE_PAYLOAD

    out_path = DEFAULT_TEMPLATE_SVG if args.write_template else args.output
    out_path.parent.mkdir(parents=True, exist_ok=True)
    svg_text = render_svg(payload)
    out_path.write_text(svg_text, encoding="utf-8")
    print(f"Wrote SVG release card -> {out_path}")

    if args.notes_out:
        args.notes_out.parent.mkdir(parents=True, exist_ok=True)
        args.notes_out.write_text(render_release_footer(str(payload.get("version", "v1.0.0"))), encoding="utf-8")
        print(f"Wrote release footer -> {args.notes_out}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
