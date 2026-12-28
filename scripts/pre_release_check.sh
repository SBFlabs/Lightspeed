#!/usr/bin/env bash
# ==============================================================================
# LIGHTSPEED UNIFIED PRE-RELEASE & NIGHTLY COMPLIANCE HEALTH CHECK
# Single entry point invoked by both GitHub Actions CI and deploy-nightly.sh.
# ==============================================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
cd "$ROOT_DIR"

echo "=== Lightspeed Unified Pre-Release Health Check ==="

bash "$SCRIPT_DIR/audit_privacy_offline.sh"
bash "$SCRIPT_DIR/audit_security_and_licensing.sh"
bash "$SCRIPT_DIR/check_theme.sh"
python3 "$SCRIPT_DIR/audit_ui_colors.py"
bash "$SCRIPT_DIR/audit_ui_hygiene.sh"
python3 "$SCRIPT_DIR/audit_config_vault_backup.py"
bash "$SCRIPT_DIR/check_nightly_compliance.sh"
python3 "$SCRIPT_DIR/audit_format_strings.py"
python3 "$SCRIPT_DIR/audit_regressions.py"
python3 "$SCRIPT_DIR/audit_release_guardrails.py"

echo "=== All Lightspeed pre-release health checks passed! ==="
