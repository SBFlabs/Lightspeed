#!/usr/bin/env python3
"""
Lightspeed UI Color & 12-Theme / M3 / Hybrid Engine Audit.

Verifies that all UI components throughout the project derive their colors strictly
from the 12-Theme / Material 3 / Hybrid engine tokens rather than raw, hardcoded colors,
with the exception of an explicit architectural whitelist (e.g. Category Cruise starry backdrop,
Starry Airlock Overlay, and core theme palette definition engines).
"""

import os
import re
import sys
from pathlib import Path

ROOT_DIR = Path(__file__).resolve().parent.parent
SRC_DIR = ROOT_DIR / "app" / "src" / "main" / "kotlin"

# Explicit Architectural Whitelist:
# 1. Base theme token registries & engine definitions where palettes are declared.
# 2. Celestial / starry backdrops & canvas blur shaders (Category Cruise & Starry Overlay).
# 3. Hardware color-filter engines (ColorMatrix multipliers for night/eye care and black mask pixels).
WHITELIST_FILES = {
    "app/src/main/kotlin/com/sbf/lightspeed/ui/theme/LightspeedTokens.kt",
    "app/src/main/kotlin/com/sbf/lightspeed/ui/theme/ThemeDomains.kt",
    "app/src/main/kotlin/com/sbf/lightspeed/ui/theme/LightspeedTheme.kt",
    "app/src/main/kotlin/com/sbf/lightspeed/settings/DeckThemeSnapshot.kt",
    "app/src/main/kotlin/com/sbf/lightspeed/settings/DeckOpticalCacheBuilder.kt",
    "app/src/main/kotlin/com/sbf/lightspeed/settings/StyleLabBackdrops.kt",
    "app/src/main/kotlin/com/sbf/lightspeed/settings/StyleLabRenderer.kt",
    "app/src/main/kotlin/com/sbf/lightspeed/settings/StyleLabPreviewDialog.kt",
    "app/src/main/kotlin/com/sbf/lightspeed/system/display/LightspeedConsciousAirlockOverlay.kt",
    "app/src/main/kotlin/com/sbf/lightspeed/system/display/ConsciousAirlockContent.kt",
    "app/src/main/kotlin/com/sbf/lightspeed/system/display/LightspeedEyeCareEngine.kt",
    "app/src/main/kotlin/com/sbf/lightspeed/system/display/LightspeedSmartPixelsOverlay.kt",
    "app/src/main/kotlin/com/sbf/lightspeed/LightspeedCruiseOverlaySpatial.kt",
}

RAW_COLOR_PATTERNS = [
    re.compile(r"\bColor\(0x[0-9a-fA-F]{6,8}\b"),
]

# Raw Color.parseColor("#...") is disallowed in themed Compose settings, Cockpit, Refueling,
# Flyouts, Widgets, Decks, and App Menu (except user-hex parser in HorizonRailStyleSection.kt).
PARSE_COLOR_PATTERN = re.compile(r"Color\.parseColor\(\s*\"#")
PARSE_COLOR_GUARDED_PREFIXES = (
    "app/src/main/kotlin/com/sbf/lightspeed/settings/",
    "app/src/main/kotlin/com/sbf/lightspeed/widget/",
    "app/src/main/kotlin/com/sbf/lightspeed/system/SonicDeck",
    "app/src/main/kotlin/com/sbf/lightspeed/system/VistaDeck",
    "app/src/main/kotlin/com/sbf/lightspeed/system/UnifiedSystemDeck",
    "app/src/main/kotlin/com/sbf/lightspeed/system/Tactical",
    "app/src/main/kotlin/com/sbf/lightspeed/Cockpit",
    "app/src/main/kotlin/com/sbf/lightspeed/Refueling",
    "app/src/main/kotlin/com/sbf/lightspeed/Tactical",
)
PARSE_COLOR_EXACT_GUARDED = {
    "app/src/main/kotlin/com/sbf/lightspeed/LightspeedCruiseOverlayAppMenu.kt",
}
PARSE_COLOR_ALLOWLIST = {
    "app/src/main/kotlin/com/sbf/lightspeed/settings/HorizonRailStyleSection.kt",
}

SWITCH_COLORS_CALL_RE = re.compile(r"\bSwitchDefaults\.colors\s*\(")
UNSAFE_SWITCH_THUMB_RE = re.compile(
    r"checkedThumbColor\s*=\s*([^,\)\n]+)"
)
UNSAFE_THUMB_TOKENS_RE = re.compile(
    r"(textPrimary|onSurface|onBackground|\bColor\.White\b)"
)


def find_unsafe_switch_colors(full_text: str, rel_path: str) -> list[tuple[str, int, str]]:
    """Flag SwitchDefaults.colors(...) calls that hardcode light/white checkedThumbColor without luminance contrast."""
    hits: list[tuple[str, int, str]] = []
    for match in SWITCH_COLORS_CALL_RE.finditer(full_text):
        start_idx = match.start()
        depth = 0
        end_idx = len(full_text)
        for pos in range(match.end() - 1, len(full_text)):
            ch = full_text[pos]
            if ch == "(":
                depth += 1
            elif ch == ")":
                depth -= 1
                if depth == 0:
                    end_idx = pos + 1
                    break
        block = full_text[start_idx:end_idx]
        if ".luminance()" in block:
            continue
        thumb_match = UNSAFE_SWITCH_THUMB_RE.search(block)
        if thumb_match and UNSAFE_THUMB_TOKENS_RE.search(thumb_match.group(1)):
            line_no = full_text.count("\n", 0, start_idx) + 1
            hits.append((
                rel_path,
                line_no,
                f"Unsafe checkedThumbColor in SwitchDefaults.colors (use deckSwitchColors()): {thumb_match.group(0).strip()}",
            ))
    return hits


def main() -> int:
    print("=== Lightspeed 12-Theme / M3 / Hybrid UI Color Audit ===")

    stale_whitelist = [p for p in sorted(WHITELIST_FILES) if not (ROOT_DIR / p).exists()]
    if stale_whitelist:
        print("\n❌ FAILED: Whitelist contains non-existent files (keep whitelist curated):")
        for p in stale_whitelist:
            print(f"  {p}")
        return 1

    total_files = 0
    audited_files = 0
    whitelisted_files = 0
    violations = []

    for root, _, files in os.walk(SRC_DIR):
        for file in files:
            if not file.endswith(".kt"):
                continue

            total_files += 1
            full_path = Path(root) / file
            rel_path = full_path.relative_to(ROOT_DIR).as_posix()

            if rel_path in WHITELIST_FILES:
                whitelisted_files += 1
                try:
                    raw_text = full_path.read_text(encoding="utf-8")
                    violations.extend(find_unsafe_switch_colors(raw_text, rel_path))
                except Exception as e:
                    print(f"Error reading {rel_path}: {e}", file=sys.stderr)
                continue

            audited_files += 1
            try:
                with open(full_path, "r", encoding="utf-8") as fp:
                    lines = fp.readlines()
            except Exception as e:
                print(f"Error reading {rel_path}: {e}", file=sys.stderr)
                continue

            violations.extend(find_unsafe_switch_colors("".join(lines), rel_path))

            check_parse_color = (
                (rel_path in PARSE_COLOR_EXACT_GUARDED or rel_path.startswith(PARSE_COLOR_GUARDED_PREFIXES))
                and rel_path not in PARSE_COLOR_ALLOWLIST
            )

            for idx, line in enumerate(lines, 1):
                stripped = line.strip()
                if stripped.startswith("//") or stripped.startswith("*"):
                    continue

                for pat in RAW_COLOR_PATTERNS:
                    if pat.search(line):
                        violations.append((rel_path, idx, stripped))

                if check_parse_color and PARSE_COLOR_PATTERN.search(line):
                    violations.append((rel_path, idx, stripped))

    print(f"✓ Total Kotlin files scanned: {total_files}")
    print(f"✓ UI files audited: {audited_files}")
    print(f"✓ Architectural whitelist files: {whitelisted_files}")

    if violations:
        print("\n❌ FAILED: Found unapproved raw color literals outside whitelist:")
        for rel_path, line_no, content in violations:
            print(f"  {rel_path}:{line_no}: {content}")
        return 1

    print("✓ PASS: 100% of UI components follow 12-Theme / M3 / Hybrid engine tokens!")
    return 0


if __name__ == "__main__":
    sys.exit(main())
