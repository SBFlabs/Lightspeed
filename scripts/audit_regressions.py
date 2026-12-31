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

LOCALES = ["values", "values-es", "values-pt-rBR", "values-ar", "values-ru"]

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
    r"\b(?:ordnance|daemon|heuristic|payload|serialize|desync|instantiate|"
    r"initialization|initializing|acknowledge|commence|terminate|utilize|"
    r"leverage|seamless|delve|harness|empower|unleash|elevate|paramount|"
    r"reimagined|vertical\s+history|vitals\s+task|storage\s+hunter)\b",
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


def check_overlay_layout_direction() -> list[str]:
    """Ensure ComposeView overlays use LightspeedTheme and raw Dialog/Sheet/Popup windows preserve LocalLayoutDirection."""
    violations: list[str] = []
    window_call_re = re.compile(r"(?<!android\.app\.)\b(?:androidx\.compose\.ui\.window\.)?(?:Dialog|ModalBottomSheet|DropdownMenu|Popup)\s*\(")
    for path in sorted(KT_DIR.rglob("*.kt")):
        rel = path.relative_to(ROOT_DIR).as_posix()
        cleaned = strip_kotlin_comments(path.read_text(encoding="utf-8"))
        if "ComposeView(" in cleaned and "LightspeedTheme" not in cleaned:
            violations.append(
                f"[RTL_OVERLAY] {rel} -> ComposeView host must wrap setContent in LightspeedTheme to preserve in-app LayoutDirection"
            )
        lines = cleaned.splitlines()
        for match in window_call_re.finditer(cleaned):
            # Ignore DeckWindowDialog / DeckDialog / DeckAdaptiveBottomSheet / DeckThemedDropdownMenu implementations themselves
            if path.name in {"DeckControls.kt", "DeckAdaptiveBottomSheet.kt", "DeckSurfaceModifier.kt"}:
                continue
            line_no = cleaned.count("\n", 0, match.start()) + 1
            before_ctx = "\n".join(lines[max(0, line_no - 35):line_no - 1])
            after_ctx = "\n".join(lines[line_no - 1:min(len(lines), line_no + 60)])
            has_capture_before = "LocalLayoutDirection.current" in before_ctx
            has_provide_after = "LocalLayoutDirection provides" in after_ctx
            if not (has_capture_before and has_provide_after):
                violations.append(
                    f"[RTL_OVERLAY] {rel}:{line_no} -> raw {match.group(0).strip()} bypasses in-app LayoutDirection; use DeckWindowDialog/DeckThemedDropdownMenu or capture+provide LocalLayoutDirection"
                )
    return violations


def check_permission_intent_targeting() -> list[str]:
    """Ensure all permission Settings intents route through LightspeedPermissionIntents with deep-link/highlight targeting."""
    violations: list[str] = []
    helper_path = KT_DIR / "system" / "LightspeedPermissionIntents.kt"
    if not helper_path.exists():
        return ["[PERM_INTENT] Missing system/LightspeedPermissionIntents.kt"]

    helper_txt = helper_path.read_text(encoding="utf-8")
    for required in (":settings:fragment_args_key", ":settings:show_fragment_args", 'Uri.parse("package:'):
        if required not in helper_txt:
            violations.append(f"[PERM_INTENT] LightspeedPermissionIntents.kt must retain {required}")

    perm_action_re = re.compile(
        r"Intent\s*\(\s*(?:android\.provider\.)?Settings\.(?:"
        r"ACTION_USAGE_ACCESS_SETTINGS|"
        r"ACTION_ACCESSIBILITY_SETTINGS|"
        r"ACTION_NOTIFICATION_LISTENER_SETTINGS|"
        r"ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS|"
        r"ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS|"
        r"ACTION_MANAGE_WRITE_SETTINGS|"
        r"ACTION_MANAGE_OVERLAY_PERMISSION|"
        r"ACTION_REQUEST_SCHEDULE_EXACT_ALARM|"
        r"ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS|"
        r"ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS|"
        r"ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION|"
        r"ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION"
        r")\b"
    )
    allowed_files = {"LightspeedPermissionIntents.kt", "NativeSettingsLauncher.kt"}
    for path in sorted(KT_DIR.rglob("*.kt")):
        if path.name in allowed_files:
            continue
        rel = path.relative_to(ROOT_DIR).as_posix()
        cleaned = strip_kotlin_comments(path.read_text(encoding="utf-8"))
        for match in perm_action_re.finditer(cleaned):
            line_no = cleaned.count("\n", 0, match.start()) + 1
            violations.append(
                f"[PERM_INTENT] {rel}:{line_no} -> raw {match.group(0).strip()} bypasses LightspeedPermissionIntents deep-link/highlight targeting"
            )
    return violations


def check_airlock_saf_sync() -> list[str]:
    """Ensure Astrogation Airlock telemetry (App/Sector Time, Claw Tally Opens, and window mode) stays wired to SAF Sync."""
    violations: list[str] = []
    airlock = (KT_DIR / "system" / "display" / "LightspeedConsciousAirlockOverlay.kt").read_text(encoding="utf-8")
    workers = (KT_DIR / "system" / "sync" / "SafSyncDomainWorkers.kt").read_text(encoding="utf-8")
    if "getRemoteScreenTimeSnapshots" not in airlock:
        violations.append("[SAF_SYNC] LightspeedConsciousAirlockOverlay.kt must merge getRemoteScreenTimeSnapshots() for cross-device App/Sector Time")
    if "aggregateAppOpens" not in airlock:
        violations.append("[SAF_SYNC] LightspeedConsciousAirlockOverlay.kt must aggregate cross-device open counts via SafSyncMergeLogic.aggregateAppOpens()")
    if "scheduleDebouncedSync" not in airlock:
        violations.append("[SAF_SYNC] LightspeedConsciousAirlockOverlay.kt must call LightspeedSafSyncEngine.scheduleDebouncedSync() when toggling window mode")
    if "KEY_CONSCIOUS_AIRLOCK_WINDOW_MODE" not in workers:
        violations.append("[SAF_SYNC] SafSyncDomainWorkers.kt must sync KEY_CONSCIOUS_AIRLOCK_WINDOW_MODE in screentime_config.json")
    if '"opens24h"' not in workers or '"opens1d"' not in workers:
        violations.append("[SAF_SYNC] SafSyncDomainWorkers.kt must export opens1d and opens24h in multi-device Screen Time snapshots")
    return violations


def check_credits_link_neutrality() -> list[str]:
    """Never label Credits links as 'Free' to avoid undercutting developers' supporter/paid models."""
    violations: list[str] = []
    credits_path = KT_DIR / "settings" / "AboutCreditsAndLicensesDialogs.kt"
    txt = strip_kotlin_comments(credits_path.read_text(encoding="utf-8"))
    for m in re.finditer(r'"([^"]*free[^"]*)"\s+to\s+"https?://', txt, flags=re.IGNORECASE):
        line_no = txt.count("\n", 0, m.start()) + 1
        violations.append(
            f"[CREDITS] AboutCreditsAndLicensesDialogs.kt:{line_no} -> link label '{m.group(1)}' must stay neutral (do not tag links as Free)"
        )
    return violations


def check_overlay_surface_registry() -> list[str]:
    """Ensure every WindowManager/Dialog ComposeView overlay host is registered in OverlaySurfaceRegistry."""
    violations: list[str] = []
    registry_path = KT_DIR / "system" / "OverlaySurfaceRegistry.kt"
    if not registry_path.exists():
        return ["[OVERLAY_REGISTRY] Missing system/OverlaySurfaceRegistry.kt"]
    registry_txt = strip_kotlin_comments(registry_path.read_text(encoding="utf-8"))

    for path in sorted(KT_DIR.rglob("*.kt")):
        if path.name in {"DeckControls.kt", "OverlaySurfaceRegistry.kt"}:
            continue
        cleaned = strip_kotlin_comments(path.read_text(encoding="utf-8"))
        if "ComposeView(" not in cleaned:
            continue
        stem = path.stem
        if f'"{stem}"' not in registry_txt and f"{stem}." not in registry_txt:
            rel = path.relative_to(ROOT_DIR).as_posix()
            violations.append(
                f"[OVERLAY_REGISTRY] {rel} instantiates ComposeView(...) but is not registered in OverlaySurfaceRegistry.kt"
            )
    return violations


def check_child_window_and_picker_layout() -> list[str]:
    """Ensure Central Command child windows share uniform 98% x 88% sizing, center when unbounded,
    and app pickers never use rigid list heights that crush footer buttons when IME opens."""
    violations: list[str] = []
    for rel in (
        "settings/WatchdogDefenseComponents.kt",
        "settings/BatteryExemptionDeckDialog.kt",
        "settings/LiquidGlassCustomizationDialog.kt",
    ):
        txt = strip_kotlin_comments((KT_DIR / rel).read_text(encoding="utf-8"))
        if "0.98f" not in txt or "0.88f" not in txt:
            violations.append(
                f"[CHILD_WINDOW] {rel} must match standard Central Command child window sizing (0.98f x 0.88f)"
            )
        if "overlayScrimDismiss" not in txt:
            violations.append(
                f"[CHILD_WINDOW] {rel} must wrap unbounded MATCH_PARENT dialog with overlayScrimDismiss centering Box"
            )
    picker_txt = strip_kotlin_comments((KT_DIR / "settings" / "ConsciousAirlockAppPickerDialog.kt").read_text(encoding="utf-8"))
    if re.search(r"\.height\s*\(\s*(?:listHeight|292\.dp)\s*\)", picker_txt):
        violations.append(
            "[PICKER_LAYOUT] ConsciousAirlockAppPickerDialog.kt must use weight(1f, fill = false) + heightIn(max = listHeight), not rigid .height()"
        )
    st_host_txt = strip_kotlin_comments((KT_DIR / "settings" / "ScreenTimeIgnoreOverlayHost.kt").read_text(encoding="utf-8"))
    if "overlayScrimDismiss" not in st_host_txt or "blockScrimPassthrough" not in st_host_txt:
        violations.append(
            "[CRUISE_MODAL] ScreenTimeIgnoreOverlayHost.kt must use overlayScrimDismiss and blockScrimPassthrough"
        )
    return violations


def check_overlay_bottom_sheet_and_receiver_anr() -> list[str]:
    """Ban raw Material3 ModalBottomSheet outside DeckAdaptiveBottomSheet.kt, enforce the canonical
    Full-Width Two-Stop (~70% -> 94%) Sliding Bottom Sheet physics inside DeckAdaptiveBottomSheet.kt
    (so Guidebook & Attitude sheets never regress to static un-draggable boxes), and ban synchronous
    SAF syncNow inside SearchReminderReceiver.onReceive."""
    violations: list[str] = []
    sheet_re = re.compile(r"\bModalBottomSheet\s*\(")
    for path in sorted(KT_DIR.rglob("*.kt")):
        if path.name == "DeckAdaptiveBottomSheet.kt":
            continue
        cleaned = strip_kotlin_comments(path.read_text(encoding="utf-8"))
        for match in sheet_re.finditer(cleaned):
            line_no = cleaned.count("\n", 0, match.start()) + 1
            rel = path.relative_to(ROOT_DIR).as_posix()
            violations.append(
                f"[OVERLAY_SHEET] {rel}:{line_no} -> raw ModalBottomSheet crashes in CentralCommandOverlayHost; use DeckAdaptiveBottomSheet"
            )

    sheet_host = KT_DIR / "settings" / "DeckAdaptiveBottomSheet.kt"
    if not sheet_host.exists():
        violations.append("[OVERLAY_SHEET] Missing settings/DeckAdaptiveBottomSheet.kt")
    else:
        host_txt = strip_kotlin_comments(sheet_host.read_text(encoding="utf-8"))
        for token in (
            "PARTIAL_VISIBLE_FRACTION = 0.70f",
            "NestedScrollConnection",
            "detectVerticalDragGestures",
            "Modifier.fillMaxWidth()",
        ):
            if token not in host_txt:
                violations.append(
                    f"[OVERLAY_SHEET] DeckAdaptiveBottomSheet.kt missing required sliding bottom-sheet invariant: {token}"
                )

    guidebook_path = KT_DIR / "settings" / "GuidebookBottomSheet.kt"
    if guidebook_path.exists():
        gb_txt = strip_kotlin_comments(guidebook_path.read_text(encoding="utf-8"))
        if "skipPartiallyExpanded = true" not in gb_txt:
            violations.append(
                "[OVERLAY_SHEET] GuidebookBottomSheet.kt must pass skipPartiallyExpanded = true so pressing the Guidebook button opens expanded"
            )

    receiver_path = KT_DIR / "search" / "SearchReminderReceiver.kt"
    if receiver_path.exists():
        receiver_txt = strip_kotlin_comments(receiver_path.read_text(encoding="utf-8"))
        if "goAsync()" not in receiver_txt or "LightspeedSafSyncEngine.syncNow(" in receiver_txt:
            violations.append(
                "[RECEIVER_ANR] search/SearchReminderReceiver.kt must use goAsync() and scheduleDebouncedSync (never blocking syncNow)"
            )
    return violations


def check_central_command_window_layering() -> list[str]:
    """Ensure Central Command stays hosted in CentralCommandActivity (TYPE_BASE_APPLICATION)
    rather than TYPE_ACCESSIBILITY_OVERLAY so Android Toasts, Samsung's native Screenshot
    Toolbar (long screenshots), system permission dialogs, and Deflector/Sensor previews
    are never covered, and enforce out-of-bounds ACTION_DOWN outside-tap dismissal."""
    violations: list[str] = []
    disallowed_delegators = (
        "settings/CentralCommandActivity.kt",
        "MainActivity.kt",
        "system/ActionDispatcher.kt",
        "LightspeedCruiseOverlayActions.kt",
        "LightspeedCruiseOverlaySettingsButton.kt",
        "system/SonicDeckSections.kt",
    )
    for rel in disallowed_delegators:
        path = KT_DIR / rel
        if not path.exists():
            continue
        cleaned = strip_kotlin_comments(path.read_text(encoding="utf-8"))
        if "CentralCommandOverlayHost.show(" in cleaned:
            violations.append(
                f"[CC_LAYERING] {rel} must launch CentralCommandActivity (not CentralCommandOverlayHost.show) so Toasts, Screenshot Toolbars, system dialogs & previews stay visible"
            )
    cc_path = KT_DIR / "settings" / "CentralCommandActivity.kt"
    cc_txt = strip_kotlin_comments(cc_path.read_text(encoding="utf-8"))
    if "TYPE_ACCESSIBILITY_OVERLAY" in cc_txt:
        violations.append("[CC_LAYERING] CentralCommandActivity.kt must never elevate its window to TYPE_ACCESSIBILITY_OVERLAY")
    if "isOutsideWindowTouch(" not in cc_txt:
        violations.append("[CC_LAYERING] CentralCommandActivity.kt must handle out-of-bounds ACTION_DOWN via BackdropBlurModeManager.isOutsideWindowTouch")
    for banned_flag in ("FLAG_LAYOUT_IN_SCREEN", "FLAG_LAYOUT_NO_LIMITS", "fitInsetsTypes = 0"):
        if banned_flag in cc_txt:
            violations.append(
                f"[CC_LAYERING] CentralCommandActivity.kt must not set {banned_flag} on floating Activity window (causes solid black system bars on OEM Android 15 ROMs)"
            )

    surface_mod = KT_DIR / "settings" / "DeckSurfaceModifier.kt"
    if surface_mod.exists():
        sm_txt = strip_kotlin_comments(surface_mod.read_text(encoding="utf-8"))
        dropdown_idx = sm_txt.find("fun DeckThemedDropdownMenu(")
        if dropdown_idx != -1 and "isBlurAvailable = true" in sm_txt[dropdown_idx:dropdown_idx + 4500]:
            violations.append(
                "[WINDOW_BLUR] DeckThemedDropdownMenu must never hardcode isBlurAvailable = true (breaks Glass Lava legibility on PopupWindow)"
            )

    main_screen = KT_DIR / "settings" / "MainSettingsScreen.kt"
    if main_screen.exists():
        ms_txt = strip_kotlin_comments(main_screen.read_text(encoding="utf-8"))
        if ms_txt.count(".blockScrimPassthrough()") < 3:
            violations.append(
                "[MORPH_TOUCH] MainSettingsScreen.kt must apply .blockScrimPassthrough() on morphed Flight Control Deck & Guidebook overlays so taps never leak to Central Command underneath"
            )
    return violations


def check_search_tasks_two_half_layout() -> list[str]:
    """Ensure Search Hub Tasks tab keeps its clean two-half layout (2-col Morning/Afternoon/Night left + Anytime right; Reminders bottom) with zero Rituals header toggle creep."""
    violations: list[str] = []
    rows_txt = strip_kotlin_comments((KT_DIR / "search" / "SearchTasksRows.kt").read_text(encoding="utf-8"))
    tab_txt = strip_kotlin_comments((KT_DIR / "search" / "SearchTasksTab.kt").read_text(encoding="utf-8"))
    if "HabitsRitualsHeaderBar" in tab_txt or "HabitsRitualsHeaderBar" in rows_txt:
        violations.append("[SEARCH_TASKS] HabitsRitualsHeaderBar toggle must stay removed from SearchTasksTab / SearchTasksRows")
    cols_idx = rows_txt.find("fun HabitsDayPhaseColumns(")
    if cols_idx == -1:
        violations.append("[SEARCH_TASKS] Missing HabitsDayPhaseColumns in SearchTasksRows.kt")
    else:
        block = rows_txt[cols_idx:cols_idx + 2200]
        for token in ("Row(", "HabitDayPhase.MORNING", "HabitDayPhase.AFTERNOON", "HabitDayPhase.NIGHT", "HabitDayPhase.ANYTIME"):
            if token not in block:
                violations.append(f"[SEARCH_TASKS] HabitsDayPhaseColumns missing 2-column invariant token: {token}")
    return violations


def check_guidebook_and_locale_hygiene() -> list[str]:
    """Guard Guidebook & MainSettingsScreen against RTL-breaking raw Unicode arrows, muddy Color.Black washes,
    trademarked 'Circle to Search', and injected parentheticals inside pure Space Lore strings."""
    violations: list[str] = []
    arrow_targets = sorted((KT_DIR / "settings").glob("Guidebook*.kt")) + [KT_DIR / "settings" / "MainSettingsScreen.kt"]
    for path in arrow_targets:
        if not path.exists():
            continue
        cleaned = strip_kotlin_comments(path.read_text(encoding="utf-8"))
        rel = path.relative_to(ROOT_DIR).as_posix()
        if "◀" in cleaned or "▶" in cleaned:
            violations.append(f"[RTL_ARROW] {rel} contains raw Unicode arrow literal; use Icons.AutoMirrored.* instead")
        if path.name.startswith("Guidebook") and "Color.Black.copy(" in cleaned:
            violations.append(f"[GUIDEBOOK_THEME] {rel} contains muddy Color.Black.copy(...) wash; use theme tokens instead")

    locale_txt = strip_kotlin_comments((KT_DIR / "system" / "LightspeedLocaleEngine.kt").read_text(encoding="utf-8"))
    url_idx = locale_txt.find("fun readmeUrl(")
    if url_idx != -1:
        url_block = locale_txt[url_idx:url_idx + 500]
        for lang in ("AppLanguage.PT", "AppLanguage.ES", "AppLanguage.AR", "AppLanguage.RU"):
            if lang not in url_block:
                violations.append(f"[LOCALE_README] LightspeedLocaleEngine.readmeUrl() missing mapping for {lang}")

    # Trademark & single-mode Space Lore parenthetical leak check across all 5 locales
    en_tree = ET.parse(RES_DIR / "values" / "strings.xml").getroot()
    en_map = {
        el.attrib.get("name", ""): "".join(el.itertext()).strip()
        for el in en_tree.findall("string")
        if el.attrib.get("translatable", "true").lower() != "false"
    }
    trademark_re = re.compile(r"Circle to Search|Rodea para Buscar|Circule para Pesquisar", re.IGNORECASE)
    for loc in LOCALES:
        xml_path = RES_DIR / loc / "strings.xml"
        rel = xml_path.relative_to(ROOT_DIR).as_posix()
        root = ET.parse(xml_path).getroot()
        for el in root.findall("string"):
            k = el.attrib.get("name", "")
            val = "".join(el.itertext()).strip()
            if trademark_re.search(val):
                violations.append(f"[TRADEMARK] {rel} ({k}) contains third-party marketing trademark '{val}'")
            if loc != "values" and (k.startswith("vocab_lore_") or k.startswith("act_")):
                en_val = en_map.get(k, "")
                if en_val and "(" not in en_val and "(" in val and len(en_val) <= 18:
                    violations.append(
                        f"[LORE_PAREN] {rel} ({k}) injects parenthetical explanation '{val}' into pure single-mode string '{en_val}'"
                    )
    return violations


def check_overlay_attach_layout_guard() -> list[str]:
    """Ensure initial post-addView resize works before first attach pass (prevents Right Deflector 48px full-height freeze) and standalone Flight Control Deck stays floating on non-native-blur devices."""
    violations: list[str] = []
    cruise_metrics = (KT_DIR / "LightspeedCruiseOverlayMetrics.kt").read_text(encoding="utf-8")
    if "if (!isAttachedToWindow && parent == null) return" not in cruise_metrics:
        violations.append(
            "[OVERLAY_ATTACH] LightspeedCruiseOverlayMetrics.safeUpdateViewLayout must allow parent != null right after addView() so Right Deflector resizes before first attach frame"
        )
    dlg_comp = (KT_DIR / "settings" / "SettingsDialogComponents.kt").read_text(encoding="utf-8")
    if "fillParentContainer: Boolean = false" not in dlg_comp or "if (useBoundedNativeDialog || !useOwnWindow)" in dlg_comp:
        violations.append(
            "[STANDALONE_DECK] CentralCommandDeckDialog must use explicit fillParentContainer (not !useOwnWindow) so standalone Flight Control Deck floats cleanly on screenshot-blur & opaque M3 devices"
        )
    # Guard Left/Right flank mirroring for 2-step gesture finger-progress motifs
    sb_overlay = (KT_DIR / "LightspeedStatusBarOverlay.kt").read_text(encoding="utf-8")
    sb_draw = (KT_DIR / "LightspeedStatusBarOverlayDraw.kt").read_text(encoding="utf-8")
    left_wing = (KT_DIR / "LightspeedLeftWingOverlay.kt").read_text(encoding="utf-8")
    right_macro = (KT_DIR / "touch" / "CruiseMacroGestureHandler.kt").read_text(encoding="utf-8")
    if "isLeftFlank: Boolean" not in sb_overlay or "inwardSwipeFromLeftFlank" not in sb_draw:
        violations.append(
            "[GESTURE_MIRROR] LightspeedStatusBarOverlay & Draw must propagate isLeftFlank so 2-step gesture motifs mirror cleanly between Left and Right Deflectors"
        )
    if "isLeftFlank = true" not in left_wing or "isLeftFlank = false" not in right_macro:
        violations.append(
            "[GESTURE_MIRROR] Left Deflector must pass isLeftFlank = true and Right Deflector must pass isLeftFlank = false to gesture finger-progress bars"
        )
    # Guard Central Command edge-to-edge system bar scrim & zero-slop outside tap + long-press dismiss
    cc_act = (KT_DIR / "settings" / "CentralCommandActivity.kt").read_text(encoding="utf-8")
    if "WindowCompat.setDecorFitsSystemWindows(window, false)" not in cc_act or "FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS" not in cc_act:
        violations.append(
            "[CENTRAL_COMMAND_EDGE_TO_EDGE] CentralCommandActivity must call WindowCompat.setDecorFitsSystemWindows(window, false) and FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS so status & nav bars dim cleanly on tablets"
        )
    if "val targetWindowDim = if (useNative)" in cc_act or "BackdropBlurModeManager.applyWindowDimAmount(window, 0f)\n            return 0" in cc_act:
        violations.append(
            "[CC_M3_EDGE_TO_EDGE_DIM] CentralCommandActivity must drive WindowManager FLAG_DIM_BEHIND for BOTH native-blur AND Material 3 / non-native-blur themes so the backdrop covers status & nav bars edge-to-edge"
        )
    main_screen_txt = strip_kotlin_comments((KT_DIR / "settings" / "MainSettingsScreen.kt").read_text(encoding="utf-8"))
    if "val useComposeOuterScrim = CentralCommandOverlayHost.isShowing()" not in main_screen_txt:
        violations.append(
            "[CC_M3_EDGE_TO_EDGE_DIM] MainSettingsScreen must only paint a Compose Color.Black outer backdrop when hosted in CentralCommandOverlayHost (never clipping over Activity FLAG_DIM_BEHIND in Material 3)"
        )
    if "LightspeedOverlayDismissCoordinator.dismissAll" not in cc_act:
        violations.append(
            "[OUTSIDE_TOUCH_LONG_PRESS] CentralCommandActivity must preserve long-press outside-window dismissAll alongside short-tap dismiss"
        )
    settings_theme = (KT_DIR / "settings" / "SettingsTheme.kt").read_text(encoding="utf-8")
    if "x < -slop" in settings_theme or "x > viewWidth + slop" in settings_theme:
        violations.append(
            "[OUTSIDE_TOUCH_NO_SLOP] SettingsTheme.isOutsideWindowTouch must use exact 0px bounds (never +/- slop dead zone) so narrow side/bottom margins outside Central Command always dismiss"
        )
    airlock_sec = (KT_DIR / "settings" / "HudAstrogationAirlockSection.kt").read_text(encoding="utf-8")
    if '"$label ★"' in airlock_sec or '"$label ∞"' in airlock_sec or "Icons.Filled.Lock" not in airlock_sec:
        violations.append(
            "[INFINITY_GOLDEN_LOCK] HudAstrogationAirlockSection must render locked Infinity themes with the canonical golden Icons.Filled.Lock + accentGold outline (matching DeckStylePickerComponents)"
        )
    inf_dlg = (KT_DIR / "settings" / "LightspeedInfinityDialog.kt").read_text(encoding="utf-8")
    if 'icon = "♥"' in inf_dlg or 'Text("∞"' in inf_dlg and "LIGHTSPEED INFINITY" in inf_dlg:
        violations.append(
            "[INFINITY_DIALOG_HYGIENE] LightspeedInfinityDialog must use tinted Material vector icons (never raw Unicode ♥) and header 'LIGHTSPEED ∞' (never duplicate '∞ LIGHTSPEED INFINITY')"
        )
    en_strings = (RES_DIR / "values" / "strings.xml").read_text(encoding="utf-8")
    for banned in ("Zero accounts", "Zero INTERNET permission", "Free Google Play code included"):
        if banned in en_strings:
            violations.append(
                f"[INFINITY_COPY_HYGIENE] values/strings.xml contains banned copy {banned!r}; use clean honest wording"
            )
    # Guard against pre-VSync WindowManager orphan/duplicate overlay leaks (v1.6.2 Samsung S26 Ultra bug):
    # Bare `isAttachedToWindow` (without `parent != null` or `isAddedToWindowManager()`) is false right
    # after `wm.addView()` until next VSync, causing duplicate Left Deflector / Top Edge windows to stack.
    wm_lifecycle_files = [
        KT_DIR / "LightspeedOverlaySurfaceLifecycle.kt",
        KT_DIR / "LightspeedAccessibilityOverlays.kt",
        KT_DIR / "system" / "bot" / "LightspeedBotTrackpadOverlay.kt",
    ]
    bare_remove_re = re.compile(r"if\s*\([^)]*\.isAttachedToWindow\s*\)[^{;\n]*removeView")
    bare_recreate_re = re.compile(r"==\s*null\s*\|\|\s*(?:![\w.]+\.isAttachedToWindow|[\w.?]+\.isAttachedToWindow\s*==\s*false)")
    for path in wm_lifecycle_files:
        cleaned = strip_kotlin_comments(path.read_text(encoding="utf-8"))
        rel = path.relative_to(ROOT_DIR).as_posix()
        for m in bare_remove_re.finditer(cleaned):
            if "parent" not in m.group(0):
                ln = cleaned.count("\n", 0, m.start()) + 1
                violations.append(
                    f"[WM_ORPHAN_GUARD] {rel}:{ln} -> removeView guarded by bare isAttachedToWindow; use isAddedToWindowManager() / safeRemoveFromWindowManager()"
                )
        for m in bare_recreate_re.finditer(cleaned):
            ln = cleaned.count("\n", 0, m.start()) + 1
            violations.append(
                f"[WM_ORPHAN_GUARD] {rel}:{ln} -> overlay attach check uses bare isAttachedToWindow without parent != null; use isAddedToWindowManager()"
            )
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
    violations.extend(check_overlay_layout_direction())
    violations.extend(check_permission_intent_targeting())
    violations.extend(check_airlock_saf_sync())
    violations.extend(check_credits_link_neutrality())
    violations.extend(check_overlay_surface_registry())
    violations.extend(check_child_window_and_picker_layout())
    violations.extend(check_overlay_bottom_sheet_and_receiver_anr())
    violations.extend(check_central_command_window_layering())
    violations.extend(check_search_tasks_two_half_layout())
    violations.extend(check_guidebook_and_locale_hygiene())
    violations.extend(check_overlay_attach_layout_guard())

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
