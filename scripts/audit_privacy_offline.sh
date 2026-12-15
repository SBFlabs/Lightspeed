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
    "192\.168\.[0-9]+\.[0-9]+"
    "\b10\.[0-9]+\.[0-9]+\.[0-9]+\b"
    "\b172\.(1[6-9]|2[0-9]|3[01])\.[0-9]+\.[0-9]+\b"
    "\b100\.(6[4-9]|[7-9][0-9]|1[01][0-9]|12[0-7])\.[0-9]+\.[0-9]+\b"
    "Lightspeed[-_]Nightly"
)
PRIVACY_REGEX=$(IFS='|'; echo "${PRIVACY_PATTERNS[*]}")
LOCAL_LEAKS=$(grep -rnE --exclude="audit_privacy_offline.sh" "$PRIVACY_REGEX" "${EXISTING_DOCS[@]}" || true)
if [ -n "$LOCAL_LEAKS" ]; then
    echo "❌ ERROR: Hardcoded local path, LAN/Tailscale IP, or private-repo reference leaked:"
    echo "$LOCAL_LEAKS"
    exit 1
fi
echo "✓ PASS: Zero local paths, LAN/Tailscale IPs, or private-repo leaks in source, scripts, and public docs"

echo "=== All Zero-Network & Offline Privacy checks passed! ==="
exit 0
