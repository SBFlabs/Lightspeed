#!/usr/bin/env bash
# ==============================================================================
# LIGHTSPEED SECURITY, MANIFEST & LICENSING COMPLIANCE AUDIT (ZERO AI QUOTA)
# Verifies:
#   1. Zero unapproved PendingIntent.FLAG_MUTABLE usages
#   2. Strict AndroidManifest security (allowBackup="false", zero cleartext,
#      and strict android:exported="true" component allowlist)
#   3. Dynamic BroadcastReceiver Android 13/14+ flag compliance
#   4. Zero GPL/AGPL dependency or unattributed copyleft headers + CREDITS.md
# ==============================================================================
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

echo "[Audit] Running security, manifest, and licensing hygiene audit..."

python3 - <<'PY'
import pathlib
import re
import sys
import xml.etree.ElementTree as ET

root = pathlib.Path(".")
failures = []

# ------------------------------------------------------------------------------
# 1. PendingIntent.FLAG_MUTABLE Guard
# ------------------------------------------------------------------------------
for kt_file in (root / "app" / "src").rglob("*.kt"):
    text = kt_file.read_text(encoding="utf-8", errors="ignore")
    for idx, line in enumerate(text.splitlines(), 1):
        if "FLAG_MUTABLE" in line and "FLAG_IMMUTABLE" not in line:
            stripped = line.strip()
            if stripped.startswith("//") or stripped.startswith("*"):
                continue
            window = "\n".join(text.splitlines()[max(0, idx - 6):min(len(text.splitlines()), idx + 6)])
            if "setPendingIntentTemplate" in window or "RemoteInput" in window:
                continue
            failures.append(f"[PendingIntent] Unapproved FLAG_MUTABLE in {kt_file}:{idx}: {stripped}")

# ------------------------------------------------------------------------------
# 2. AndroidManifest Security & Strict Exported Allowlist
# ------------------------------------------------------------------------------
manifest_path = root / "app" / "src" / "main" / "AndroidManifest.xml"
ANDROID_NS = "{http://schemas.android.com/apk/res/android}"
tree = ET.parse(manifest_path)
manifest_root = tree.getroot()
app_elem = manifest_root.find("application")

if app_elem is None:
    failures.append("[Manifest] Missing <application> element")
else:
    allow_backup = app_elem.attrib.get(f"{ANDROID_NS}allowBackup")
    if allow_backup != "false":
        failures.append(f"[Manifest] android:allowBackup must be 'false' (found: {allow_backup!r})")

    cleartext = app_elem.attrib.get(f"{ANDROID_NS}usesCleartextTraffic")
    if cleartext == "true":
        failures.append("[Manifest] android:usesCleartextTraffic='true' is strictly forbidden")

    expected_exported = {
        ".MainActivity",
        ".LightspeedAccessibilityService",
        "rikka.shizuku.ShizukuProvider",
        ".system.LightspeedPowerGestureActivity",
        ".system.LightspeedNotificationListener",
        ".system.LightspeedDreamService",
        ".settings.MasterCutoffTileService",
        ".settings.SpacePodLongClickActivity",
        ".settings.SpacePodShortcutActivity",
        ".widget.SpacePodWidgetProvider",
        ".widget.LightspeedFolderWidgetProvider",
        ".system.LightspeedExternalAutomationReceiver",
        ".widget.LightspeedStackWidgetProvider",
        ".widget.LightspeedWidgetConfigActivity",
        ".LightspeedToggleActivity",
        ".search.SearchReminderReceiver",
    }

    found_exported = set()
    for tag in ("activity", "activity-alias", "service", "receiver", "provider"):
        for elem in app_elem.findall(tag):
            if elem.attrib.get(f"{ANDROID_NS}exported") == "true":
                name = elem.attrib.get(f"{ANDROID_NS}name", "<unnamed>")
                found_exported.add(name)

    unexpected = sorted(found_exported - expected_exported)
    missing = sorted(expected_exported - found_exported)
    if unexpected:
        failures.append(f"[Manifest] Unapproved android:exported='true' components: {unexpected}")
    if missing:
        failures.append(f"[Manifest] Expected exported components missing from allowlist check: {missing}")

# ------------------------------------------------------------------------------
# 3. Dynamic registerReceiver() RECEIVER_NOT_EXPORTED / RECEIVER_EXPORTED Guard
# ------------------------------------------------------------------------------
def iter_register_calls(source: str):
    idx = 0
    pattern = re.compile(r"\bregisterReceiver\s*\(")
    while True:
        m = pattern.search(source, idx)
        if not m:
            break
        start = m.end() - 1
        depth = 0
        pos = start
        in_str = None
        escape = False
        while pos < len(source):
            ch = source[pos]
            if in_str:
                if escape:
                    escape = False
                elif ch == "\\":
                    escape = True
                elif ch == in_str:
                    in_str = None
            else:
                if ch in ('"', "'"):
                    in_str = ch
                elif ch == "(":
                    depth += 1
                elif ch == ")":
                    depth -= 1
                    if depth == 0:
                        yield m.start(), source[start + 1:pos]
                        break
            pos += 1
        idx = pos + 1

for kt_file in (root / "app" / "src").rglob("*.kt"):
    text = kt_file.read_text(encoding="utf-8", errors="ignore")
    for offset, args in iter_register_calls(text):
        stripped_args = re.sub(r"\s+", " ", args).strip()
        # Sticky intent peek calls registerReceiver(null, filter) require no receiver flag
        if stripped_args.startswith("null,"):
            continue
        if "RECEIVER_NOT_EXPORTED" not in args and "RECEIVER_EXPORTED" not in args:
            line_no = text[:offset].count("\n") + 1
            failures.append(
                f"[Receiver] Dynamic registerReceiver at {kt_file}:{line_no} is missing RECEIVER_NOT_EXPORTED/RECEIVER_EXPORTED"
            )

# ------------------------------------------------------------------------------
# 4. Dependency & Header Copyleft (GPL/AGPL) + Attribution Guard
# ------------------------------------------------------------------------------
gradle_text = (root / "app" / "build.gradle.kts").read_text(encoding="utf-8", errors="ignore")
forbidden_dep_patterns = [
    r"(?i)\bgpl\b",
    r"(?i)\bagpl\b",
    r"(?i)org\.gnu\.",
]
for pat in forbidden_dep_patterns:
    if re.search(pat, gradle_text):
        failures.append(f"[Licensing] Suspicious copyleft token matching {pat!r} in app/build.gradle.kts")

header_patterns = [
    re.compile(r"(?i)GNU GENERAL PUBLIC LICENSE"),
    re.compile(r"(?i)GNU AFFERO GENERAL PUBLIC LICENSE"),
    re.compile(r"(?i)GNU LESSER GENERAL PUBLIC LICENSE"),
    re.compile(r"(?i)Version\s+[23],\s+.*Free Software Foundation"),
]
for src_file in (root / "app" / "src").rglob("*"):
    if src_file.suffix not in (".kt", ".java", ".c", ".cpp", ".h", ".xml"):
        continue
    head = "\n".join(src_file.read_text(encoding="utf-8", errors="ignore").splitlines()[:40])
    for pat in header_patterns:
        if pat.search(head):
            failures.append(f"[Licensing] Copyleft header {pat.pattern!r} detected in {src_file}")

credits_path = root / "CREDITS.md"
if not credits_path.exists():
    failures.append("[Licensing] CREDITS.md is missing")
else:
    credits_text = credits_path.read_text(encoding="utf-8", errors="ignore")
    for token in ("Apache", "MIT", "Shizuku", "ONNX Runtime"):
        if token not in credits_text:
            failures.append(f"[Licensing] Expected attribution token {token!r} missing from CREDITS.md")

# ------------------------------------------------------------------------------
# 5. Material 3 / Vector Asset Hygiene
# ------------------------------------------------------------------------------
for xml_file in (root / "app" / "src" / "main" / "res" / "drawable").rglob("*.xml"):
    content = xml_file.read_text(encoding="utf-8", errors="ignore")
    if "Copyright" in content or "GNU" in content:
        failures.append(f"[Assets] Third-party copyright/GNU header inside drawable {xml_file}")

if failures:
    print("FAILURES DETECTED:")
    for item in failures:
        print("  ✗", item)
    sys.exit(1)

print("✓ Security, PendingIntent, Manifest, Dynamic Receiver, and Licensing checks passed cleanly.")
PY
