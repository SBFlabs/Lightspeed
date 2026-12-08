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

# 4. Verify zero hardcoded local machine paths or personal build host strings inside app/src and docs
DOC_TARGETS=("$KOTLIN_SRC" "$ROOT_DIR/README.md" "$ROOT_DIR/CHANGELOG.md" "$ROOT_DIR/.gitignore")
EXISTING_DOCS=()
for p in "${DOC_TARGETS[@]}"; do
    [ -e "$p" ] && EXISTING_DOCS+=("$p")
done
LOCAL_LEAKS=$(grep -rnE "/home/[A-Za-z0-9._-]+|s-arch\.local" "${EXISTING_DOCS[@]}" || true)
if [ -n "$LOCAL_LEAKS" ]; then
    echo "❌ ERROR: Hardcoded local machine path or hostname leaked in source/public docs:"
    echo "$LOCAL_LEAKS"
    exit 1
fi
echo "✓ PASS: Zero local machine paths or hostnames in app source and public docs"

echo "=== All Zero-Network & Offline Privacy checks passed! ==="
exit 0
