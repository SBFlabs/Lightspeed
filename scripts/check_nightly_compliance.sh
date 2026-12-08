#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APP_DIR="$ROOT_DIR/app"

echo "=== Lightspeed Nightly-Only Build & Release Compliance Check ==="

# 1. Verify buildConfig = true in build.gradle.kts
if ! grep -q "buildConfig = true" "$APP_DIR/build.gradle.kts"; then
    echo "❌ ERROR: buildConfig = true is missing in app/build.gradle.kts"
    exit 1
fi
echo "✓ PASS: buildConfig = true enabled in app/build.gradle.kts"

# 2. Verify NightlyFeatures.kt exists and defines required gating
NIGHTLY_FEATURES_FILE="$APP_DIR/src/main/kotlin/com/sbf/lightspeed/system/NightlyFeatures.kt"
if [ ! -f "$NIGHTLY_FEATURES_FILE" ]; then
    echo "❌ ERROR: NightlyFeatures.kt missing at $NIGHTLY_FEATURES_FILE"
    exit 1
fi

REQUIRED_VARS=(
    "isCategoryCruiseHudWidgetsEnabled"
    "isWidgetStackEnabled"
    "isWarmupGateTesterEnabled"
    "isCoreSetupGateTesterEnabled"
    "IS_FOLDER_WIDGET_TAGGED_NIGHTLY"
    "IS_SPACE_POD_WIDGET_TAGGED_NIGHTLY"
    "IS_EYE_REST_TIMER_TAGGED_NIGHTLY"
    "isEyeRestTimerEnabled"
    "getNightlyFeatureInventory"
)

for var_name in "${REQUIRED_VARS[@]}"; do
    if ! grep -q "$var_name" "$NIGHTLY_FEATURES_FILE"; then
        echo "❌ ERROR: $var_name not found in NightlyFeatures.kt"
        exit 1
    fi
done
echo "✓ PASS: NightlyFeatures.kt defines all required feature gates and inventory hook"

# 3. Verify AndroidManifest.xml uses widgetStackEnabled and folderWidgetEnabled in release=false
MANIFEST="$APP_DIR/src/main/AndroidManifest.xml"
if ! grep -q 'android:enabled="${widgetStackEnabled}"' "$MANIFEST"; then
    echo "❌ ERROR: LightspeedStackWidgetProvider is not gated by widgetStackEnabled in AndroidManifest.xml"
    exit 1
fi
if ! grep -q 'android:enabled="${folderWidgetEnabled}"' "$MANIFEST"; then
    echo "❌ ERROR: LightspeedFolderWidgetProvider is not gated by folderWidgetEnabled in AndroidManifest.xml"
    exit 1
fi
if ! grep -q 'manifestPlaceholders\["widgetStackEnabled"\] = "false"' "$APP_DIR/build.gradle.kts"; then
    echo "❌ ERROR: widgetStackEnabled is not false in release buildType in build.gradle.kts"
    exit 1
fi
if ! grep -q 'manifestPlaceholders\["widgetStackEnabled"\] = "true"' "$APP_DIR/build.gradle.kts"; then
    echo "❌ ERROR: widgetStackEnabled is not true in debug buildType in build.gradle.kts"
    exit 1
fi
if ! grep -q 'manifestPlaceholders\["folderWidgetEnabled"\] = "false"' "$APP_DIR/build.gradle.kts"; then
    echo "❌ ERROR: folderWidgetEnabled is not false in release buildType in build.gradle.kts"
    exit 1
fi
if ! grep -q 'manifestPlaceholders\["folderWidgetLabel"\] = "@string/folder_widget_title_nightly"' "$APP_DIR/build.gradle.kts"; then
    echo "❌ ERROR: folderWidgetLabel does not carry [NIGHTLY] in debug buildType in build.gradle.kts"
    exit 1
fi
if ! grep -q 'manifestPlaceholders\["widgetStackLabel"\] = "@string/widget_stack_title_nightly"' "$APP_DIR/build.gradle.kts"; then
    echo "❌ ERROR: widgetStackLabel does not carry [NIGHTLY] in debug buildType in build.gradle.kts"
    exit 1
fi
ABOUT_FILE="$APP_DIR/src/main/kotlin/com/sbf/lightspeed/settings/AboutFeedbackSection.kt"
if ! grep -q "NightlyFeatures.isWarmupGateTesterEnabled" "$ABOUT_FILE"; then
    echo "❌ ERROR: Warm-up gate test button in AboutFeedbackSection.kt is not gated by NightlyFeatures.isWarmupGateTesterEnabled"
    exit 1
fi
if ! grep -q "NightlyFeatures.BADGE_SUFFIX" "$ABOUT_FILE"; then
    echo "❌ ERROR: Warm-up gate test button in AboutFeedbackSection.kt missing NightlyFeatures.BADGE_SUFFIX"
    exit 1
fi
if ! grep -q "NightlyFeatures.isCoreSetupGateTesterEnabled" "$ABOUT_FILE"; then
    echo "❌ ERROR: Core Setup gate test button in AboutFeedbackSection.kt is not gated by NightlyFeatures.isCoreSetupGateTesterEnabled"
    exit 1
fi
if ! grep -q 'IS_FOLDER_WIDGET_TAGGED_NIGHTLY = true' "$NIGHTLY_FEATURES_FILE"; then
    echo "❌ ERROR: IS_FOLDER_WIDGET_TAGGED_NIGHTLY must be true in NightlyFeatures.kt"
    exit 1
fi
if ! grep -q 'IS_EYE_REST_TIMER_TAGGED_NIGHTLY = true' "$NIGHTLY_FEATURES_FILE"; then
    echo "❌ ERROR: IS_EYE_REST_TIMER_TAGGED_NIGHTLY must be true in NightlyFeatures.kt"
    exit 1
fi
AIRLOCK_FILE="$APP_DIR/src/main/kotlin/com/sbf/lightspeed/settings/HudAstrogationAirlockSection.kt"
EYE_REST_MONITOR_FILE="$APP_DIR/src/main/kotlin/com/sbf/lightspeed/system/display/LightspeedEyeRestMonitor.kt"
if ! grep -q "NightlyFeatures.isEyeRestTimerEnabled" "$AIRLOCK_FILE"; then
    echo "❌ ERROR: 20-20-20 Eye Rest Timer in HudAstrogationAirlockSection.kt is not gated by NightlyFeatures.isEyeRestTimerEnabled"
    exit 1
fi
if ! grep -q "NightlyFeatures.BADGE_SUFFIX" "$AIRLOCK_FILE"; then
    echo "❌ ERROR: 20-20-20 Eye Rest Timer in HudAstrogationAirlockSection.kt missing NightlyFeatures.BADGE_SUFFIX"
    exit 1
fi
if ! grep -q "NightlyFeatures.isEyeRestTimerEnabled" "$EYE_REST_MONITOR_FILE"; then
    echo "❌ ERROR: LightspeedEyeRestMonitor.kt does not check NightlyFeatures.isEyeRestTimerEnabled"
    exit 1
fi
echo "✓ PASS: Home Screen Widget Stack, Folder Widget & 20-20-20 Eye Rest Timer are strictly enabled in debug and disabled in release builds"

# 4. Verify Category Cruise HUD widgets gating (graduated to Public Stable in v1.4.0)
HUD_PODS="$APP_DIR/src/main/kotlin/com/sbf/lightspeed/LightspeedCruiseHudPods.kt"
if ! grep -q "NightlyFeatures.isCategoryCruiseHudWidgetsEnabled" "$HUD_PODS"; then
    echo "❌ ERROR: LightspeedCruiseHudPods does not reference NightlyFeatures.isCategoryCruiseHudWidgetsEnabled"
    exit 1
fi
echo "✓ PASS: Category Cruise HUD widgets properly wired through NightlyFeatures (enabled for v1.4.0 Stable)"

# 5. Verify [NIGHTLY] badges on Widget Stack
STACK_PROVIDER="$APP_DIR/src/main/kotlin/com/sbf/lightspeed/widget/LightspeedStackWidgetProvider.kt"
if ! grep -q '\[NIGHTLY\]' "$STACK_PROVIDER"; then
    echo "❌ ERROR: LightspeedStackWidgetProvider does not carry [NIGHTLY] badges on debug pages"
    exit 1
fi
echo "✓ PASS: Home Screen Widget Stack pages carry visible [NIGHTLY] badges"

# 6. Verify Manifest Sync Across All 5 Agent Manifests
MANIFESTS=(
    "$ROOT_DIR/AGENTS.md"
    "$ROOT_DIR/GEMINI.md"
    "$ROOT_DIR/.github/copilot-instructions.md"
    "$ROOT_DIR/OPENCODE.md"
    "$ROOT_DIR/RULES.md"
)

RULE_KEYWORD="Strict 'Nightly-Only' Build Guideline"
if [ ! -f "$ROOT_DIR/AGENTS.md" ]; then
    echo "ℹ INFO: Internal AI manifests absent (sanitized master/public tree); skipping manifest sync check."
else
    for m in "${MANIFESTS[@]}"; do
        if ! grep -q "$RULE_KEYWORD" "$m"; then
            echo "❌ ERROR: Manifest $m missing '$RULE_KEYWORD'"
            exit 1
        fi
    done
    echo "✓ PASS: All 5 agent manifests strictly synchronized with Nightly-Only build guidelines"
fi

if [ -f "$ROOT_DIR/scripts/audit_hardcoded_ui_strings.py" ]; then
    python3 "$ROOT_DIR/scripts/audit_hardcoded_ui_strings.py" --summary
fi

echo "=== All Nightly-Only compliance checks passed successfully! ==="
exit 0
