#!/usr/bin/env bash
set -euo pipefail

# Compare latest public release tag (default: v1.6.1) against HEAD or an ADB device.
# Usage:
#   bash scripts/diff_public_vs_current.sh [--base <tag>] [--target <ref|adb:<serial>>] [--stat-only] [--dry-run]

BASE_TAG="v1.6.1"
TARGET="HEAD"
STAT_ONLY=0
DRY_RUN=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --base) BASE_TAG="${2:-}"; shift 2 ;;
    --target) TARGET="${2:-}"; shift 2 ;;
    --stat-only) STAT_ONLY=1; shift ;;
    --dry-run) DRY_RUN=1; shift ;;
    -h|--help)
      echo "Usage: $0 [--base <tag>] [--target <ref|adb:<serial>>] [--stat-only] [--dry-run]"
      exit 0
      ;;
    *) echo "Unknown arg: $1" >&2; exit 2 ;;
  esac
done

if ! git rev-parse --verify "${BASE_TAG}^{commit}" >/dev/null 2>&1; then
  BASE_TAG="$(git tag --sort=-creatordate | grep -E '^v[0-9]+' | head -n1 || true)"
fi
if [[ -z "$BASE_TAG" ]]; then
  echo "ERROR: Could not find a public release tag." >&2
  exit 1
fi

echo "=== Lightspeed Diff: ${BASE_TAG} -> ${TARGET} ==="

if [[ "$TARGET" == adb:* ]]; then
  SERIAL="${TARGET#adb:}"
  if [[ "$DRY_RUN" -eq 1 ]]; then
    echo "[dry-run] Would inspect installed package on ADB serial: ${SERIAL}"
    exit 0
  fi
  echo "Inspecting device ${SERIAL}:"
  adb -s "$SERIAL" shell "dumpsys package com.sbf.lightspeed.nightly | grep -E 'versionCode|versionName|lastUpdateTime' | head -n 6"
  echo "--- Comparing ${BASE_TAG}..HEAD locally ---"
  TARGET="HEAD"
fi

if [[ "$DRY_RUN" -eq 1 ]]; then
  echo "[dry-run] Would run: git log --oneline ${BASE_TAG}..${TARGET}"
  echo "[dry-run] Would run: git diff --stat ${BASE_TAG}..${TARGET}"
  exit 0
fi

COMMIT_COUNT="$(git rev-list --count "${BASE_TAG}..${TARGET}")"
echo "Commits since ${BASE_TAG}: ${COMMIT_COUNT}"
echo ""
git diff --shortstat "${BASE_TAG}..${TARGET}"

if [[ "$STAT_ONLY" -eq 0 ]]; then
  echo ""
  echo "--- Area Breakdown (changed files) ---"
  python3 - "$BASE_TAG" "$TARGET" <<'PY'
import subprocess, sys
from collections import Counter

base, target = sys.argv[1], sys.argv[2]
out = subprocess.check_output(["git", "diff", "--name-only", f"{base}..{target}"], text=True)
buckets = Counter()
for line in out.splitlines():
    p = line.strip()
    if not p:
        continue
    if "Guidebook" in p or "Onboarding" in p or "Welcome" in p:
        buckets["Guidebook & Onboarding"] += 1
    elif "Cruise" in p:
        buckets["Category Cruise"] += 1
    elif "Cockpit" in p or "DefaultsCockpit" in p:
        buckets["Cockpit & Hangar"] += 1
    elif "Refueling" in p:
        buckets["Refueling Bay"] += 1
    elif "Search" in p or p.startswith("app/src/main/kotlin/com/sbf/lightspeed/search/"):
        buckets["Search Hub"] += 1
    elif "res/values" in p:
        buckets["Locales & Strings"] += 1
    elif p.startswith("scripts/") or p.startswith(".github/"):
        buckets["Scripts & CI"] += 1
    elif p.endswith(".md"):
        buckets["Docs"] += 1
    elif "CentralCommand" in p or "Deck" in p or "Settings" in p:
        buckets["Central Command & Themes"] += 1
    else:
        buckets["Core / Other"] += 1

for k, v in buckets.most_common():
    print(f"  {k:<26} {v}")
PY
  echo ""
  echo "--- Recent Commits (up to 15) ---"
  git log --oneline -n 15 "${BASE_TAG}..${TARGET}"
fi
