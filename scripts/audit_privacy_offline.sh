#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APP_DIR="$ROOT_DIR/app"
MANIFEST="$APP_DIR/src/main/AndroidManifest.xml"
KOTLIN_SRC="$APP_DIR/src/main/kotlin"

echo "=== Lightspeed Zero-Network & Offline Privacy Audit ==="

# 1. Verify zero Internet / Wi-Fi / Network state permissions in AndroidManifest.xml
NET_PERMS=$(grep -nE "android\.permission\.(INTERNET|ACCESS_NETWORK_STATE|ACCESS_WIFI_STATE|CHANGE_WIFI_STATE|CHANGE_NETWORK_STATE)" "$MANIFEST" || true)
if [ -n "$NET_PERMS" ]; then
    echo "❌ ERROR: Forbidden network permission detected in AndroidManifest.xml:"
    echo "$NET_PERMS"
    exit 1
fi
echo "✓ PASS: Zero INTERNET / network state permissions in AndroidManifest.xml"

# 2. Verify zero networking / telemetry / analytics / ad SDK dependencies in app/build.gradle.kts
BAD_DEPS=$(grep -inE "okhttp|retrofit|ktor-client|volley|firebase|crashlytics|mixpanel|amplitude|sentry|admob|play-services-ads|appsflyer|branch\.io" "$APP_DIR/build.gradle.kts" || true)
if [ -n "$BAD_DEPS" ]; then
    echo "❌ ERROR: Forbidden network or analytics dependency found in app/build.gradle.kts:"
    echo "$BAD_DEPS"
    exit 1
fi
echo "✓ PASS: Zero network, crash-reporting, analytics, or ad SDK dependencies"

# 3. Verify zero HTTP / Socket client usage inside Kotlin source
NET_APIS=$(grep -rnE "\b(HttpURLConnection|HttpsURLConnection|OkHttpClient|Retrofit|java\.net\.Socket|ServerSocket|DatagramSocket|WebView)\b" "$KOTLIN_SRC" || true)
if [ -n "$NET_APIS" ]; then
    echo "❌ ERROR: Unexpected HTTP / Socket / WebView client usage in Kotlin source:"
    echo "$NET_APIS"
    exit 1
fi
echo "✓ PASS: Zero HTTP, Socket, or WebView network surfaces in Kotlin source"

# 4. Verify zero hardcoded local machine paths, LAN/Tailscale IPs, or private-repo leaks
DOC_TARGETS=(
    "$KOTLIN_SRC"
    "$ROOT_DIR/scripts"
    "$ROOT_DIR/docs"
    "$ROOT_DIR/fastlane"
    "$ROOT_DIR/.github/ISSUE_TEMPLATE"
    "$ROOT_DIR/README.md"
    "$ROOT_DIR/CHANGELOG.md"
    "$ROOT_DIR/CREDITS.md"
    "$ROOT_DIR/SECURITY.md"
    "$ROOT_DIR/DESIGN.md"
    "$ROOT_DIR/.gitignore"
)
EXISTING_DOCS=()
for p in "${DOC_TARGETS[@]}"; do
    [ -e "$p" ] && EXISTING_DOCS+=("$p")
done
PRIVACY_PATTERNS=(
    "/home/[A-Za-z0-9._-]+"
    "/Users/[A-Za-z0-9._-]+"
    "C:\\\\Users\\\\[A-Za-z0-9._-]+"
    "192\.168\.[0-9]+\.[0-9]+"
    "\b10\.[0-9]+\.[0-9]+\.[0-9]+\b"
    "\b172\.(1[6-9]|2[0-9]|3[01])\.[0-9]+\.[0-9]+\b"
    "\b100\.(6[4-9]|[7-9][0-9]|1[01][0-9]|12[0-7])\.[0-9]+\.[0-9]+\b"
    "@[A-Za-z0-9_-]+\.local\b"
    "Lightspeed[-_]Nightly"
)
PRIVACY_REGEX=$(IFS='|'; echo "${PRIVACY_PATTERNS[*]}")
LOCAL_LEAKS=$(grep -rnEI --exclude="audit_privacy_offline.sh" --exclude-dir="__pycache__" "$PRIVACY_REGEX" "${EXISTING_DOCS[@]}" || true)
if [ -n "$LOCAL_LEAKS" ]; then
    echo "❌ ERROR: Hardcoded local path, LAN/Tailscale IP, local hostname, or private-repo reference leaked:"
    echo "$LOCAL_LEAKS"
    exit 1
fi
echo "✓ PASS: Zero local paths, LAN/Tailscale IPs, or private-repo leaks in source, scripts, and public docs"

# 5. Verify zero personal-handle or local-username leaks in issue templates, CHANGELOG, and public docs
HANDLE_SCAN_TARGETS=(
    "$ROOT_DIR/.github/ISSUE_TEMPLATE"
    "$ROOT_DIR/CHANGELOG.md"
    "$ROOT_DIR/README.md"
    "$ROOT_DIR/docs"
    "$ROOT_DIR/CREDITS.md"
    "$ROOT_DIR/SECURITY.md"
    "$ROOT_DIR/DESIGN.md"
    "$ROOT_DIR/fastlane"
)
EXISTING_HANDLE_TARGETS=()
for p in "${HANDLE_SCAN_TARGETS[@]}"; do
    [ -e "$p" ] && EXISTING_HANDLE_TARGETS+=("$p")
done

DYNAMIC_PERSONAL_PATTERNS=()
LOCAL_USER="${USER:-$(whoami 2>/dev/null || true)}"
if [ -n "$LOCAL_USER" ] && [ "${#LOCAL_USER}" -ge 3 ]; then
    case "${LOCAL_USER,,}" in
        runner|root|ubuntu|ci|github|actions|nobody|user|admin|android|builder|devcontainer|vscode) ;;
        *) DYNAMIC_PERSONAL_PATTERNS+=("\b${LOCAL_USER}\b") ;;
    esac
fi

LOCAL_HOST="$(hostname -s 2>/dev/null || true)"
if [ -n "$LOCAL_HOST" ] && [ "${#LOCAL_HOST}" -ge 4 ]; then
    case "${LOCAL_HOST,,}" in
        localhost|runner*|fv-az*|ubuntu*|github*|codespaces*) ;;
        *) DYNAMIC_PERSONAL_PATTERNS+=("\b${LOCAL_HOST}(\.local)?\b") ;;
    esac
fi

# Also check any non-official local GitHub CLI handles (never hardcoding personal handles in public scripts)
if command -v gh >/dev/null 2>&1; then
    while IFS= read -r gh_user; do
        [ -z "$gh_user" ] && continue
        case "${gh_user,,}" in
            sbflabs|sbflabs-pilot|github-actions|dependabot*) ;;
            *) DYNAMIC_PERSONAL_PATTERNS+=("\b${gh_user}\b") ;;
        esac
    done < <(gh auth status 2>&1 | sed -nE 's/.*account ([A-Za-z0-9_-]+).*/\1/p' | sort -u || true)
fi

# Optionally load extra personal handles from an external, uncommitted local blocklist file
LOCAL_BLOCKLIST="${LIGHTSPEED_PRIVACY_BLOCKLIST:-${HOME}/.config/lightspeed/privacy_blocklist.txt}"
if [ -f "$LOCAL_BLOCKLIST" ]; then
    while IFS= read -r line || [ -n "$line" ]; do
        trimmed="$(echo "$line" | sed -e 's/^[[:space:]]*//' -e 's/[[:space:]]*$//')"
        [ -z "$trimmed" ] && continue
        [[ "$trimmed" == \#* ]] && continue
        DYNAMIC_PERSONAL_PATTERNS+=("$trimmed")
    done < "$LOCAL_BLOCKLIST"
fi

if [ "${#DYNAMIC_PERSONAL_PATTERNS[@]}" -gt 0 ] && [ "${#EXISTING_HANDLE_TARGETS[@]}" -gt 0 ]; then
    HANDLE_REGEX=$(IFS='|'; echo "${DYNAMIC_PERSONAL_PATTERNS[*]}")
    HANDLE_LEAKS=$(grep -rniE "$HANDLE_REGEX" "${EXISTING_HANDLE_TARGETS[@]}" || true)
    if [ -n "$HANDLE_LEAKS" ]; then
        echo "❌ ERROR: Personal handle or local username leaked in public docs / templates / CHANGELOG:"
        echo "$HANDLE_LEAKS"
        exit 1
    fi
fi
echo "✓ PASS: Zero personal-handle or local-username leaks in issue templates, CHANGELOG, and docs"

echo "=== All Zero-Network & Offline Privacy checks passed! ==="
exit 0
