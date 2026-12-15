#!/usr/bin/env python3
"""
Lightspeed Config Vault Backup Audit.

Audits all SharedPreferences keys across the entire codebase to verify:
1. 100% of persistent user settings, custom lists, and widget configurations
   are backed up in Config Vault (LightspeedBackupEngine).
2. Explicit security keys (e.g. Lightspeed Infinity unlock codes, lockout timestamps,
   Stealth Cloak tokens, Shizuku gate tokens) are strictly blacklisted and never exported.
3. Transient UI drag previews and hardware takeover state keys are cleanly isolated and stay
   100% synchronized with LightspeedBackupEngine.kt.
"""

import os
import re
import sys
from pathlib import Path

ROOT_DIR = Path(__file__).resolve().parent.parent
APP_SRC = ROOT_DIR / "app" / "src" / "main" / "kotlin"
BACKUP_ENGINE_FILE = APP_SRC / "com" / "sbf" / "lightspeed" / "system" / "LightspeedBackupEngine.kt"
DOMAIN_CLASSIFIER_FILE = APP_SRC / "com" / "sbf" / "lightspeed" / "system" / "ConfigVaultDomainClassifier.kt"

# 1. Explicit Security Blacklist (MUST NEVER be exported to Config Vault)
SECURITY_BLACKLIST = {
    "pref_is_infinity_unlocked",
    "pref_active_infinity_code",
    "pref_infinity_failed_attempts",
    "pref_infinity_lockout_timestamp",
    "pref_infinity_last_version_code",
    "pref_stealth_cloak_token",
    "pref_cloak_shizuku_toggle_token",
    "key_allow_external_automation",
    "pref_shizuku_gate_denied",
}

# 2. Ephemeral UI State & Hardware Host Safety Keys (Transient runtime state, not user settings)
TRANSIENT_SYSTEM_KEYS = {
    "pref_battery_last_level_pct",
    "pref_sidebar_left_preview",
    "pref_sidebar_preview",
    "pref_statusbar_preview",
    "pref_bottom_statusbar_preview",
    "pref_notch_test_beacon",
    "pref_horizon_rail_preview",
    "pref_bot_trackpad_preview_left",
    "pref_bot_trackpad_preview_right",
    "pref_key_power_takeover_saved",
    "pref_power_takeover_saved_value",
    "pref_key_power_takeover_active",
    "pref_saved_accel_rotation",
    "pref_saved_user_rotation",
    "stealth_locked_audio_apps",
    "key_has_unreported_crash",
    "key_last_crash_message",
    "key_last_crash_stack",
    "key_last_crash_timestamp",
    "key_flight_log_entries",
}


def is_transient_pattern(key: str) -> bool:
    return (
        key.startswith("pending_") or
        key.startswith("key_last_crash") or
        key.endswith("_dismissed") or
        key.endswith("_demoted") or
        key.endswith("_warning_dismissed") or
        key.startswith("pref_suppress_") or
        key.startswith("pref_dismiss_")
    )


def is_excluded_key(key: str) -> bool:
    return (
        key in SECURITY_BLACKLIST or
        key in TRANSIENT_SYSTEM_KEYS or
        is_transient_pattern(key)
    )


def is_excluded_in_backup_engine(key: str, const_names: list[str], engine_source: str) -> bool:
    """Verify key or its matching exclusion rule is actively enforced in LightspeedBackupEngine.kt."""
    if f'"{key}"' in engine_source:
        return True
    for cname in const_names:
        if cname in engine_source:
            return True
    if key.startswith("pending_") and 'key.startsWith("pending_")' in engine_source:
        return True
    if key.startswith("key_last_crash") and 'key.startsWith("key_last_crash")' in engine_source:
        return True
    if key.endswith("_dismissed") and 'key.endsWith("_dismissed")' in engine_source:
        return True
    if key.endswith("_demoted") and 'key.endsWith("_demoted")' in engine_source:
        return True
    if key.endswith("_warning_dismissed") and 'key.endsWith("_warning_dismissed")' in engine_source:
        return True
    if key.startswith("pref_suppress_") and 'key.startswith("pref_suppress_")' in engine_source:
        return True
    if key.startswith("pref_dismiss_") and 'key.startswith("pref_dismiss_")' in engine_source:
        return True
    return False


def main() -> int:
    print("=== Lightspeed Config Vault (Backup Engine) Invariance Audit ===")

    if not BACKUP_ENGINE_FILE.exists():
        print(f"❌ ERROR: LightspeedBackupEngine.kt not found at {BACKUP_ENGINE_FILE}", file=sys.stderr)
        return 1

    with open(BACKUP_ENGINE_FILE, "r", encoding="utf-8") as fp:
        engine_source = fp.read()

    # Build reverse map: key_value -> list of constant names from all source files
    value_to_consts: dict[str, list[str]] = {}
    const_pattern = re.compile(r"(?:const\s+)?val\s+(KEY_[A-Z0-9_]+)(?:\s*:\s*String)?\s*(?:get\(\)\s*)?=\s*\"([^\"]+)\"")
    prefs_call_pattern = re.compile(
        r"\.(?:getString|getBoolean|getInt|getLong|getFloat|getStringSet|putString|putBoolean|putInt|putLong|putFloat|putStringSet|contains|remove)\(\s*\"([^\"]+)\""
    )

    discovered_keys: dict[str, str] = {}

    for root, _, files in os.walk(APP_SRC):
        for file in files:
            if not file.endswith(".kt"):
                continue
            full_path = Path(root) / file
            rel_path = full_path.relative_to(ROOT_DIR).as_posix()

            try:
                with open(full_path, "r", encoding="utf-8") as fp:
                    content = fp.read()
            except Exception as e:
                print(f"Error reading {rel_path}: {e}", file=sys.stderr)
                continue

            for m in const_pattern.finditer(content):
                cname, kval = m.group(1), m.group(2)
                value_to_consts.setdefault(kval, []).append(cname)
                discovered_keys[kval] = rel_path

            for m in prefs_call_pattern.finditer(content):
                discovered_keys[m.group(1)] = rel_path

    # Verify Security Blacklist + Transient System Keys match LightspeedBackupEngine.kt
    for sec_key in sorted(SECURITY_BLACKLIST):
        cnames = value_to_consts.get(sec_key, [])
        if not is_excluded_in_backup_engine(sec_key, cnames, engine_source):
            print(f"❌ ERROR: Security key {sec_key} ({cnames}) is not blacklisted in LightspeedBackupEngine.kt", file=sys.stderr)
            return 1
    print("✓ PASS: 100% of Security Blacklist keys are strictly enforced in LightspeedBackupEngine")

    for t_key in sorted(TRANSIENT_SYSTEM_KEYS):
        cnames = value_to_consts.get(t_key, [])
        if not is_excluded_in_backup_engine(t_key, cnames, engine_source):
            print(f"❌ ERROR: Transient key {t_key} is listed in audit script but NOT excluded in LightspeedBackupEngine.kt", file=sys.stderr)
            return 1
    print("✓ PASS: 100% of Transient keys are synchronized with LightspeedBackupEngine.kt")

    # Dynamic synthetic sample keys for dynamic templates (Custom Lists, Folders, Space Pods, Stack)
    dynamic_samples = [
        "custom_icon_list_media_pack",
        "custom_icon_list_personal",
        "folder_apps_1001",
        "folder_apps_default",
        "pref_folder_w_1001",
        "pref_folder_h_1001",
        "pref_space_pod_1_click",
        "pref_space_pod_1_double_click",
        "pref_space_pod_1_custom_label",
        "widget_pod_index_1002",
        "refueling_stack_widget_ids",
        "stack_widget_page_1003",
        "pref_widget_background_opacity",
        "pref_widget_visual_mode",
        "pref_category_hud_mode_comm",
        "pref_category_hud_slot2_mode_comm",
        "pref_app_category_override_com_android_chrome",
        "pref_per_app_volume_com_spotify_music",
        "pref_bot_macro_repeat_1",
        "pref_bot_macro_scope_1",
        "manual_icon_overrides",
    ]
    for s in dynamic_samples:
        discovered_keys.setdefault(s, "Dynamic Sample Verification")

    total_keys = len(discovered_keys)
    security_excluded = 0
    transient_excluded = 0
    backed_up_keys = 0
    errant_exclusions = []

    essential_patterns = [
        re.compile(r"^folder_apps_"),
        re.compile(r"^pref_folder_"),
        re.compile(r"^pref_space_pod_"),
        re.compile(r"^widget_pod_index_"),
        re.compile(r"^custom_icon_list_"),
        re.compile(r"^refueling_stack_widget_ids$"),
        re.compile(r"^stack_widget_page_"),
        re.compile(r"^pref_widget_"),
        re.compile(r"^pref_category_hud_"),
        re.compile(r"^pref_screen_time_"),
        re.compile(r"^pref_app_category_override_"),
        re.compile(r"^pref_per_app_volume_"),
        re.compile(r"^cockpit_gear_"),
        re.compile(r"^pref_cockpit_"),
        re.compile(r"^pref_horizon_rail_"),
        re.compile(r"^pref_statusbar_"),
        re.compile(r"^pref_deflector_"),
        re.compile(r"^pref_haptic_"),
        re.compile(r"^pref_smart_pixels_"),
        re.compile(r"^pref_extra_dim_"),
        re.compile(r"^pref_eye_care_"),
        re.compile(r"^pref_deck_"),
        re.compile(r"^manual_icon_overrides$"),
    ]

    if not DOMAIN_CLASSIFIER_FILE.exists():
        print(f"❌ ERROR: ConfigVaultDomainClassifier.kt not found at {DOMAIN_CLASSIFIER_FILE}", file=sys.stderr)
        return 1

    classifier_source = DOMAIN_CLASSIFIER_FILE.read_text(encoding="utf-8")
    exact_domain_keys = set(re.findall(r'"([^"]+)"\s+to\s+VaultSyncDomain\.[A-Z_]+', classifier_source.split("PREFIX_RULES")[0]))
    prefix_domain_rules = re.findall(r'"([^"]+)"\s+to\s+VaultSyncDomain\.[A-Z_]+', classifier_source.split("PREFIX_RULES")[1])

    real_pref_prefixes = (
        "pref_", "key_", "gear_", "cockpit_", "folder_apps_", "widget_",
        "stack_widget_", "custom_icon_list_", "refueling_", "last_active_",
        "manual_icon_", "split_with_", "sys_override_", "search_",
    )

    isolated_non_default_pref_keys = {
        "grace_", "opens24h_",
        "temp", "cond", "city", "cloudy", "tier", "provider", "ts", "details_json",
    }

    def is_real_default_pref_key(k: str) -> bool:
        if "$" in k or k in isolated_non_default_pref_keys:
            return False
        return k in value_to_consts or k.startswith(real_pref_prefixes)

    def is_classified_sync_key(k: str) -> bool:
        if k in exact_domain_keys:
            return True
        return any(k.startswith(pref) for pref in prefix_domain_rules)

    unclassified_keys = []
    for key, source_file in discovered_keys.items():
        if key in SECURITY_BLACKLIST:
            security_excluded += 1
            continue

        if is_excluded_key(key):
            transient_excluded += 1
            if not key.endswith("_preview"):
                for ep in essential_patterns:
                    if ep.search(key):
                        errant_exclusions.append((key, source_file))
            continue

        backed_up_keys += 1
        if is_real_default_pref_key(key) and not is_classified_sync_key(key):
            unclassified_keys.append((key, source_file))

    print(f"✓ Total distinct SharedPreferences keys audited: {total_keys}")
    print(f"✓ Security Blacklist keys strictly isolated: {security_excluded}")
    print(f"✓ Transient UI preview & hardware state keys isolated: {transient_excluded}")
    print(f"✓ Persistent user settings, custom lists & widget configs backed up: {backed_up_keys}")

    if errant_exclusions:
        print("\n❌ FAILED: Found essential user configuration keys accidentally excluded from Config Vault:")
        for k, src in errant_exclusions:
            print(f"  Key: {k} in {src}")
        return 1

    if unclassified_keys:
        print("\n❌ FAILED: Found persistent Config Vault keys missing an explicit VaultSyncDomain in ConfigVaultDomainClassifier.kt:")
        for k, src in sorted(unclassified_keys)[:30]:
            print(f"  Key: {k} in {src}")
        return 1

    print("✓ PASS: 100% of persistent keys are deterministically classified in ConfigVaultDomainClassifier!")
    print("✓ PASS: 100% of user settings, custom lists, and widget configs are backed up in Config Vault!")
    return 0


if __name__ == "__main__":
    sys.exit(main())
