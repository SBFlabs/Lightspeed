#!/usr/bin/env python3
"""
Static anti-regression guard for Lightspeed.

Enforces invariants that previously regressed across releases:
  1. RTL/LTR Compose padding discipline (ban padding(left=...), padding(right=...),
     PaddingValues(left/right=...), and Modifier.absolutePadding in Compose source).
  2. Ban promotional "100% offline" copy (and localized equivalents) in strings.xml
     and Kotlin UI string literals while leaving code docstrings untouched.
  3. Exact 4-locale strings.xml key parity across values, values-es, values-pt-rBR,
     and values-ar (excluding keys marked translatable="false").
  4. Ban Activity-only Compose APIs (rememberLauncherForActivityResult, unguarded
     BackHandler without LocalOnBackPressedDispatcherOwner.current != null) in
     *Overlay*.kt and SearchHubOverlayHost.kt.
"""

from __future__ import annotations

import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT_DIR = Path(__file__).resolve().parent.parent
KT_DIR = ROOT_DIR / "app" / "src" / "main" / "kotlin" / "com" / "sbf" / "lightspeed"
RES_DIR = ROOT_DIR / "app" / "src" / "main" / "res"

LOCALES = ["values", "values-es", "values-pt-rBR", "values-ar"]

RTL_PADDING_RE = re.compile(
    r"\b(?:padding|PaddingValues)\s*\([^)]*\b(?:left|right)\s*="
    r"|\bModifier\s*\.\s*absolutePadding\s*\(",
    re.DOTALL,
)

BANNED_COPY_KT_RE = re.compile(r"100\s*%\s*offline", re.IGNORECASE)
BANNED_COPY_XML_RE = re.compile(
    r"100\s*%\s*(?:offline|sin\s+conexi[oó]n|دون\s+اتصال)"
    r"|دون\s+اتصال\s*(?:بنسبة\s*)?100\s*%"
    r"|بدون\s+إنترنت\s*100\s*%",
    re.IGNORECASE,
)
BANNED_AI_SLOP_XML_RE = re.compile(
    r"\b(?:vertical\s+history|seamless|delve|reimagined|paramount|unleash)\b",
    re.IGNORECASE,
)

LAUNCHER_API_RE = re.compile(r"\brememberLauncherForActivityResult\b")
BACK_HANDLER_RE = re.compile(r"\bBackHandler\s*(?:\(|\{)")
OWNER_GUARD_TOKEN = "LocalOnBackPressedDispatcherOwner.current"
RIGID_OVERLAY_WIDTH_RE = re.compile(r"\.\s*width\s*\(\s*(\d+(?:\.\d+)?)\s*\.\s*dp\s*\)")
RIGID_OVERLAY_HEIGHT_RE = re.compile(r"\.\s*height\s*\(\s*(\d+(?:\.\d+)?)\s*\.\s*dp\s*\)")

BLOCK_COMMENT_RE = re.compile(r"/\*.*?\*/", re.DOTALL)
STRING_LITERAL_RE = re.compile(r'"""(.*?)"""|"([^"\\]*(?:\\.[^"\\]*)*)"', re.DOTALL)


def strip_kotlin_comments(text: str) -> str:
    """Replace comments with line-preserving spaces so reported line numbers stay exact."""
    def _mask_block(match: re.Match[str]) -> str:
        return "".join("\n" if ch == "\n" else " " for ch in match.group(0))

    no_block = BLOCK_COMMENT_RE.sub(_mask_block, text)
    out_lines: list[str] = []
    for line in no_block.splitlines():
        in_str = False
        escaped = False
        cut = len(line)
        i = 0
        while i < len(line):
            ch = line[i]
            if in_str:
                if escaped:
                    escaped = False
                elif ch == "\\":
                    escaped = True
                elif ch == '"':
                    in_str = False
            else:
                if ch == '"':
                    in_str = True
                elif ch == "/" and i + 1 < len(line) and line[i + 1] == "/":
                    cut = i
                    break
            i += 1
        out_lines.append(line[:cut])
    return "\n".join(out_lines) + ("\n" if text.endswith("\n") else "")


def check_rtl_padding() -> list[str]:
    violations: list[str] = []
    for path in sorted(KT_DIR.rglob("*.kt")):
        rel = path.relative_to(ROOT_DIR).as_posix()
        cleaned = strip_kotlin_comments(path.read_text(encoding="utf-8"))
        for match in RTL_PADDING_RE.finditer(cleaned):
            line_no = cleaned.count("\n", 0, match.start()) + 1
            snippet = cleaned.splitlines()[line_no - 1].strip()
            violations.append(f"[RTL] {rel}:{line_no} -> use start/end instead of left/right: {snippet}")
    return violations


def check_banned_copy() -> list[str]:
    violations: list[str] = []
    for path in sorted(KT_DIR.rglob("*.kt")):
        rel = path.relative_to(ROOT_DIR).as_posix()
        cleaned = strip_kotlin_comments(path.read_text(encoding="utf-8"))
        for m in STRING_LITERAL_RE.finditer(cleaned):
            literal = m.group(1) if m.group(1) is not None else m.group(2)
            if BANNED_COPY_KT_RE.search(literal):
                line_no = cleaned.count("\n", 0, m.start()) + 1
                violations.append(f'[COPY] {rel}:{line_no} -> banned "100% offline" phrase in UI literal')

    for locale in LOCALES:
        xml_path = RES_DIR / locale / "strings.xml"
        rel = xml_path.relative_to(ROOT_DIR).as_posix()
        for idx, line in enumerate(xml_path.read_text(encoding="utf-8").splitlines(), 1):
            if BANNED_COPY_XML_RE.search(line):
                violations.append(f'[COPY] {rel}:{idx} -> banned "100% offline" copy in XML resource')
            if locale == "values":
                slop = BANNED_AI_SLOP_XML_RE.search(line)
                if slop:
                    violations.append(f'[COPY] {rel}:{idx} -> robotic/AI-slop copy "{slop.group(0)}" in XML resource')
    return violations


def _extract_string_keys(xml_path: Path) -> tuple[set[str], set[str], list[str]]:
    tree = ET.parse(xml_path)
    root = tree.getroot()
    all_keys: set[str] = set()
    translatable_keys: set[str] = set()
    duplicates: list[str] = []
    for elem in root:
        if elem.tag not in ("string", "plurals"):
            continue
        name = elem.attrib.get("name")
        if not name:
            continue
        if name in all_keys:
            duplicates.append(name)
        all_keys.add(name)
        if elem.attrib.get("translatable", "true").lower() != "false":
            translatable_keys.add(name)
    return all_keys, translatable_keys, duplicates


def check_locale_parity() -> list[str]:
    violations: list[str] = []
    base_path = RES_DIR / "values" / "strings.xml"
    _, base_translatable, base_dups = _extract_string_keys(base_path)
    if base_dups:
        violations.append(f"[LOCALE] values/strings.xml has duplicate keys: {', '.join(sorted(base_dups)[:10])}")

    for locale in LOCALES[1:]:
        xml_path = RES_DIR / locale / "strings.xml"
        if not xml_path.exists():
            violations.append(f"[LOCALE] Missing {locale}/strings.xml")
            continue
        loc_all, _, loc_dups = _extract_string_keys(xml_path)
        if loc_dups:
            violations.append(
                f"[LOCALE] {locale}/strings.xml has duplicate keys: {', '.join(sorted(loc_dups)[:10])}"
            )
        missing = sorted(base_translatable - loc_all)
        extra = sorted(loc_all - base_translatable)
        if missing:
            preview = ", ".join(missing[:8]) + (" ..." if len(missing) > 8 else "")
            violations.append(
                f"[LOCALE] {locale}/strings.xml missing {len(missing)} key(s) from values: {preview}"
            )
        if extra:
            preview = ", ".join(extra[:8]) + (" ..." if len(extra) > 8 else "")
            violations.append(
                f"[LOCALE] {locale}/strings.xml has {len(extra)} extra key(s) absent from values: {preview}"
            )
    return violations


def _is_guarded_back_handler(lines: list[str], target_idx: int) -> bool:
    start = max(0, target_idx - 6)
    window = "\n".join(lines[start : target_idx + 1])
    return re.search(rf"{re.escape(OWNER_GUARD_TOKEN)}\s*!=\s*null", window) is not None


def check_overlay_activity_apis() -> list[str]:
    violations: list[str] = []
    candidates = sorted(
        p for p in KT_DIR.rglob("*.kt")
        if "Overlay" in p.name or p.name == "SearchHubOverlayHost.kt"
    )
    for path in candidates:
        rel = path.relative_to(ROOT_DIR).as_posix()
        cleaned = strip_kotlin_comments(path.read_text(encoding="utf-8"))
        lines = cleaned.splitlines()
        for idx, line in enumerate(lines, 1):
            if LAUNCHER_API_RE.search(line):
                violations.append(
                    f"[OVERLAY_API] {rel}:{idx} -> rememberLauncherForActivityResult disallowed in overlay/host file"
                )
            if BACK_HANDLER_RE.search(line) and not _is_guarded_back_handler(lines, idx - 1):
                violations.append(
                    f"[OVERLAY_API] {rel}:{idx} -> unguarded BackHandler without {OWNER_GUARD_TOKEN} != null"
                )
    return violations


def check_responsive_overlay_containers() -> list[str]:
    """Flag rigid phone-only width (>=260.dp) or fixed-height (>=420.dp) non-scrollable overlay containers."""
    violations: list[str] = []
    candidates = sorted(
        p for p in KT_DIR.rglob("*.kt")
        if "Overlay" in p.name or p.name in {"SearchHubOverlayHost.kt", "SearchHubScreen.kt", "SearchDashboard.kt"}
    )
    for path in candidates:
        rel = path.relative_to(ROOT_DIR).as_posix()
        cleaned = strip_kotlin_comments(path.read_text(encoding="utf-8"))
        for m in RIGID_OVERLAY_WIDTH_RE.finditer(cleaned):
            dp_val = float(m.group(1))
            if dp_val >= 260.0:
                line_no = cleaned.count("\n", 0, m.start()) + 1
                violations.append(
                    f"[RESPONSIVE] {rel}:{line_no} -> rigid fixed width({m.group(1)}.dp) in overlay; use fillMaxWidth/widthIn/BoxWithConstraints"
                )
        for m in RIGID_OVERLAY_HEIGHT_RE.finditer(cleaned):
            dp_val = float(m.group(1))
            if dp_val >= 420.0:
                line_no = cleaned.count("\n", 0, m.start()) + 1
                violations.append(
                    f"[RESPONSIVE] {rel}:{line_no} -> rigid fixed height({m.group(1)}.dp) in overlay; use heightIn/weight/scroll"
                )
    return violations


def check_gear_set_persistence() -> list[str]:
    violations: list[str] = []
    repo = (KT_DIR / "system" / "CockpitGearRepository.kt").read_text(encoding="utf-8")
    if '"last"' not in repo or '?: "default"' in repo:
        violations.append("[GEAR] CockpitGearRepository.getFlankLaunchBehavior must default to \"last\"")
    for rel in ("touch/CockpitHangarAccordionTouch.kt", "touch/CockpitHangarTouchHandler.kt"):
        txt = (KT_DIR / rel).read_text(encoding="utf-8")
        if "persistActiveGearSetIndex()" not in txt:
            violations.append(f"[GEAR] {rel} must call persistActiveGearSetIndex() on gear set mutations")
    backup = (KT_DIR / "system" / "LightspeedBackupEngine.kt").read_text(encoding="utf-8")
    if "KEY_LAST_ACTIVE_SET_INDEX" in backup.split("TRANSIENT_KEYS")[1].split(")")[0]:
        violations.append("[GEAR] KEY_LAST_ACTIVE_SET_INDEX* must not be stripped in TRANSIENT_KEYS")
    return violations


def check_battery_cycle_split() -> list[str]:
    violations: list[str] = []
    store = KT_DIR / "LightspeedBatteryCycleStore.kt"
    if not store.exists():
        violations.append("[BATTERY] LightspeedBatteryCycleStore.kt missing")
        return violations
    store_txt = store.read_text(encoding="utf-8")
    if "sysClean > 1" not in store_txt:
        violations.append("[BATTERY] LightspeedBatteryCycleStore Auto mode must filter <=1 OS stubs")
    poller_txt = (KT_DIR / "LightspeedCruiseHudTelemetryPoller.kt").read_text(encoding="utf-8")
    if "LightspeedBatteryCycleStore.resolveCycleDisplay" not in poller_txt:
        violations.append("[BATTERY] LightspeedCruiseHudTelemetryPoller must use LightspeedBatteryCycleStore.resolveCycleDisplay")
    backup_txt = (KT_DIR / "system" / "LightspeedBackupEngine.kt").read_text(encoding="utf-8")
    if "KEY_BATTERY_TRACKED_MILLICYCLES" not in backup_txt:
        violations.append("[BATTERY] LightspeedBackupEngine must handle KEY_BATTERY_TRACKED_MILLICYCLES")
    return violations


def check_no_media_polling() -> list[str]:
    violations: list[str] = []
    for rel in (
        "system/HorizonMediaTelemetryEngine.kt",
        "LightspeedStatusBarOverlay.kt",
        "system/LightspeedNotificationListener.kt",
    ):
        p = KT_DIR / rel
        if not p.exists():
            continue
        cleaned = strip_kotlin_comments(p.read_text(encoding="utf-8"))
        if re.search(r"scheduleAtFixedRate|mediaPollRunnable|postDelayed\s*\([^)]*5000L?", cleaned):
            violations.append(f"[MEDIA] {rel} contains banned media polling call")
    return violations


def check_whats_new_and_pricing_parity() -> list[str]:
    violations: list[str] = []
    gradle = (ROOT_DIR / "app" / "build.gradle.kts").read_text(encoding="utf-8")
    vc_m = re.search(r"versionCode\s*=\s*(\d+)", gradle)
    vn_m = re.search(r'versionName\s*=\s*"([^"]+)"', gradle)
    if vc_m:
        vc = vc_m.group(1)
        cl = ROOT_DIR / "fastlane" / "metadata" / "android" / "en-US" / "changelogs" / f"{vc}.txt"
        if not cl.exists():
            violations.append(f"[VERSION] Missing fastlane changelog {cl.relative_to(ROOT_DIR)}")
    if vn_m and vn_m.group(1) >= "1.6.0":
        stale_re = re.compile(r"\$1\.99|US\$\s*1[.,]99|1\.99\s*دولار|Trackpad Automation|Automatizaci[oó]n del Trackpad|Automa[çc][aã]o do Trackpad|أتمتة لوحة اللمس|Sentinel Equilibrium", re.IGNORECASE)
        for locale in LOCALES:
            xml_path = RES_DIR / locale / "strings.xml"
            txt = xml_path.read_text(encoding="utf-8")
            if stale_re.search(txt):
                violations.append(f"[PARITY] {locale}/strings.xml contains stale v1.5.x pricing or What's New copy")
    return violations


def check_backup_sync_isolation() -> list[str]:
    violations: list[str] = []
    backup_txt = (KT_DIR / "system" / "LightspeedBackupEngine.kt").read_text(encoding="utf-8")
    transient_block = backup_txt.split("TRANSIENT_KEYS")[1].split(")")[0]
    for token in ("KEY_SAF_SYNC_ENABLED", "KEY_SAF_SYNC_TREE_URI", "pref_is_infinity_unlocked", "pref_active_infinity_code"):
        if token not in transient_block:
            violations.append(f"[BACKUP] {token} must remain isolated in TRANSIENT_KEYS")
    return violations


def check_vista_refresh_rate_guard() -> list[str]:
    violations: list[str] = []
    engine_txt = (KT_DIR / "system" / "display" / "LightspeedRefreshRateEngine.kt").read_text(encoding="utf-8")
    if "myLooper() == android.os.Looper.getMainLooper()" in engine_txt and "return emptyList()" in engine_txt.split("getNativeModesCached")[1].split("fun ")[0]:
        violations.append("[VISTA] getNativeModesCached must not return emptyList() on main thread")
    if engine_txt.count("tran_refresh_mode") < 3:
        violations.append("[VISTA] applyRefreshRate must write tran_refresh_mode in both WRITE_SETTINGS and Shizuku paths")
    if "targetHz >= 120) 10000" in engine_txt:
        violations.append("[VISTA] applyRefreshRate must not map >120Hz (e.g. 144Hz) to XOS Auto 10000")
    vista_txt = (KT_DIR / "system" / "hud" / "VistaTelemetryHudSection.kt").read_text(encoding="utf-8")
    if re.search(r"remember\s*\{\s*LightspeedRefreshRateEngine\.getSupportedRefreshRates", vista_txt):
        violations.append("[VISTA] VistaTelemetryHudSection must key supportedRates remember() on modeCacheVersion")
    return violations


def main() -> int:
    violations: list[str] = []
    violations.extend(check_rtl_padding())
    violations.extend(check_banned_copy())
    violations.extend(check_locale_parity())
    violations.extend(check_overlay_activity_apis())
    violations.extend(check_responsive_overlay_containers())
    violations.extend(check_gear_set_persistence())
    violations.extend(check_battery_cycle_split())
    violations.extend(check_no_media_polling())
    violations.extend(check_whats_new_and_pricing_parity())
    violations.extend(check_backup_sync_isolation())
    violations.extend(check_vista_refresh_rate_guard())

    print("=== Lightspeed Regression Audit ===")
    if violations:
        print(f"FAIL ({len(violations)} violation(s)):")
        for item in violations:
            print(f"  - {item}")
        return 1
    print("PASS: RTL padding, banned copy, 4-locale key parity, overlay API, and responsive overlay guards all clean.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
