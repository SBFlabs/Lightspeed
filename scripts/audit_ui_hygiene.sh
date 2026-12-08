#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

python3 - "$ROOT_DIR" <<'PYEOF'
import re
import sys
from pathlib import Path

root_dir = Path(sys.argv[1])
src_dir = root_dir / "app" / "src" / "main" / "kotlin" / "com" / "sbf" / "lightspeed"

print("=== Lightspeed Tactical UI Hygiene & File-Size Audit ===")

# Supplementary pictographic emojis (U+1F300..U+1FAFF) are disallowed in tactical HUDs,
# widgets, Cockpit, Refueling, Sonic/Vista Decks, Flyouts, and Bots.
SMP_EMOJI_RE = re.compile(r"[\U0001F300-\U0001FAFF]")

TACTICAL_STRICT_PREFIXES = (
    "LightspeedCruise",
    "DeepSpace",
    "Cockpit",
    "Refueling",
    "Tactical",
    "widget/",
    "system/SonicDeck",
    "system/VistaDeck",
    "system/UnifiedSystemDeck",
    "system/Tactical",
    "system/display/",
    "system/hud/",
)

# Files allowed to carry expressive release/font/legacy badges if documented
# CockpitGearPickerAppRows.kt: non-tactical Action Selection Menu sub-accordions explicitly use scannability emojis (📱, 🏠)
TACTICAL_ALLOWLIST = {"CockpitGearPickerAppRows.kt"}

tactical_emoji_hits = []
settings_emoji_count = 0
oversize_fail = []   # >= 1050 lines fails build immediately (God class guard)
oversize_warn = []   # 750..1049 lines flagged for Phase 2 modularization

for p in sorted(src_dir.rglob("*.kt")):
    rel = p.relative_to(src_dir).as_posix()
    lines = p.read_text(encoding="utf-8").splitlines()
    line_count = len(lines)

    if line_count >= 1050:
        oversize_fail.append((line_count, rel))
    elif line_count >= 750:
        oversize_warn.append((line_count, rel))

    is_tactical = rel.startswith(TACTICAL_STRICT_PREFIXES) and rel not in TACTICAL_ALLOWLIST
    for idx, line in enumerate(lines, 1):
        s = line.strip()
        if s.startswith("//") or s.startswith("*") or "Log." in line:
            continue
        if SMP_EMOJI_RE.search(line):
            if is_tactical:
                tactical_emoji_hits.append((rel, idx, s[:90]))
            else:
                settings_emoji_count += 1

if tactical_emoji_hits:
    print("❌ FAILED: Found emoji pictographs inside tactical HUD / Cockpit / Refueling / Widget / Deck UI:")
    for rel, ln, txt in tactical_emoji_hits:
        print(f"  {rel}:{ln}: {txt}")
    sys.exit(1)
print("✓ PASS: Zero emoji pictographs in tactical HUDs, Cockpit, Refueling, Widgets & Decks")

if oversize_fail:
    print("❌ FAILED: God-class smoke limit exceeded (>= 1050 lines):")
    for cnt, rel in sorted(oversize_fail, reverse=True):
        print(f"  {cnt:4d} lines  {rel}")
    sys.exit(1)
print("✓ PASS: Zero files exceed critical 1050-line God-class ceiling")

if oversize_warn:
    print(f"ℹ Phase 2 Refactor Queue ({len(oversize_warn)} files between 750..1049 lines):")
    for cnt, rel in sorted(oversize_warn, reverse=True):
        print(f"  {cnt:4d} lines  {rel}")

if settings_emoji_count > 0:
    print(f"ℹ Informational: {settings_emoji_count} legacy pictograph lines remain in settings/helper pickers (non-tactical)")

print("=== All Tactical UI Hygiene checks passed! ===")
PYEOF
