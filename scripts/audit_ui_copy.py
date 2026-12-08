#!/usr/bin/env python3
"""
Zero-quota local UI copy heuristic scanner (Domain 8 companion).
Scans Kotlin UI strings (Text, drawText, Toast, dialog titles/labels) for
robotic AI phrasing, cryptic dev jargon, or awkward capitalization so natural
US/UK/AU readability can be reviewed during Phase 2 without burning deploy quota.
Always exits 0 (advisory report only).
"""

import argparse
import re
import subprocess
from pathlib import Path

ROOT_DIR = Path(__file__).resolve().parent.parent
SRC_DIR = ROOT_DIR / "app" / "src" / "main" / "kotlin" / "com" / "sbf" / "lightspeed"

# Quoted string literals in UI call sites
UI_STRING_RE = re.compile(
    r'(?:Text\s*\(\s*(?:text\s*=\s*)?|drawText\s*\(|Toast\.makeText\s*\([^,]+,\s*|setTitle\s*\(|setMessage\s*\()'
    r'"([^"\\]*(?:\\.[^"\\]*)*)"'
)

JARGON_RE = re.compile(
    r'\b(ordnance|daemon|heuristic|payload|manifest|serialize|'
    r'desync|instantiate|initialization|initializing|acknowledge|commence|terminate|'
    r'utilize|leverage|seamless|delve|harness|empower|unleash|elevate|paramount|reimagined|'
    r'vertical\s+history|vitals\s+task|storage\s+hunter)\b',
    re.IGNORECASE,
)

BRACKET_UI_RE = re.compile(r'^\[[A-Z0-9\s✕▶◀▸▾]{1,16}\]$')
SHOUTY_SENTENCE_RE = re.compile(r'^[A-Z][A-Z0-9\s:,.\-/]{28,}$')


def get_changed_files() -> set[Path]:
    out = subprocess.check_output(
        ["git", "-C", str(ROOT_DIR), "status", "--porcelain"],
        text=True,
    )
    changed = set()
    for line in out.splitlines():
        if not line.strip():
            continue
        rel = line[3:].strip().split(" -> ")[-1]
        p = ROOT_DIR / rel
        if p.suffix == ".kt" and p.exists():
            changed.add(p)
    return changed


def main() -> None:
    parser = argparse.ArgumentParser(description="Advisory UI copy naturalness checker")
    parser.add_argument("--changed", action="store_true", help="Scan only modified Kotlin files")
    args = parser.parse_args()

    files = sorted(get_changed_files()) if args.changed else sorted(SRC_DIR.rglob("*.kt"))
    findings: list[tuple[str, str, int, str]] = []

    for path in files:
        if not path.exists() or not str(path).startswith(str(SRC_DIR)):
            continue
        rel = path.relative_to(SRC_DIR).as_posix()
        for idx, line in enumerate(path.read_text(encoding="utf-8", errors="ignore").splitlines(), 1):
            stripped = line.strip()
            if stripped.startswith("//") or stripped.startswith("*") or "Log." in line:
                continue
            for m in UI_STRING_RE.finditer(line):
                text = m.group(1)
                if not text or "${" in text and len(text.replace("${", "").strip()) < 4:
                    continue
                clean = re.sub(r'\$\{[^}]+\}|\$[A-Za-z_]\w*', '', text).strip()
                if not clean:
                    continue
                if JARGON_RE.search(clean):
                    word = JARGON_RE.search(clean).group(0)
                    findings.append(("Jargon/AI-tone", rel, idx, f'"{text}" (term: {word})'))
                elif BRACKET_UI_RE.match(clean):
                    findings.append(("Bracketed badge/btn", rel, idx, f'"{text}"'))
                elif SHOUTY_SENTENCE_RE.match(clean) and len(clean.split()) >= 4:
                    findings.append(("Long ALL-CAPS copy", rel, idx, f'"{text}"'))

    strings_xml = ROOT_DIR / "app" / "src" / "main" / "res" / "values" / "strings.xml"
    if strings_xml.exists():
        xml_entry_re = re.compile(r'<string\s+name="([^"]+)"[^>]*>(.*?)</string>')
        for idx, line in enumerate(strings_xml.read_text(encoding="utf-8", errors="ignore").splitlines(), 1):
            m = xml_entry_re.search(line)
            if not m:
                continue
            val = m.group(2)
            jm = JARGON_RE.search(val)
            if jm:
                findings.append(("XML AI-slop/jargon", "values/strings.xml", idx, f'{m.group(1)}="{val}" (term: {jm.group(0)})'))

    print("=== Lightspeed Zero-Quota UI Copy Readability Scan ===")
    print(f"Scanned {len(files)} Kotlin files + values/strings.xml | Findings: {len(findings)}")
    for kind, rel, ln, detail in findings[:80]:
        print(f"  [{kind}] {rel}:{ln} -> {detail}")
    if len(findings) > 80:
        print(f"  ... and {len(findings) - 80} more")
    print("Note: Advisory local scan only (0 AI tokens used). Review top hits in Phase 2.")


if __name__ == "__main__":
    main()
