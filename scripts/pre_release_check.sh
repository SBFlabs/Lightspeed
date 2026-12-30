#!/usr/bin/env bash
# ==============================================================================
# LIGHTSPEED UNIFIED PRE-RELEASE & NIGHTLY COMPLIANCE HEALTH CHECK
# Single entry point invoked by GitHub Actions CI, deploy-nightly.sh, and hooks.
# ==============================================================================
set -euo pipefail
export PYTHONDONTWRITEBYTECODE=1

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
python3 "$SCRIPT_DIR/audit_format_strings.py"
python3 "$SCRIPT_DIR/audit_regressions.py"

if [ -f "$SCRIPT_DIR/internal/check_nightly_compliance.sh" ]; then
    bash "$SCRIPT_DIR/internal/check_nightly_compliance.sh"
fi
if [ -f "$SCRIPT_DIR/internal/audit_release_guardrails.py" ]; then
    python3 "$SCRIPT_DIR/internal/audit_release_guardrails.py"
fi

echo "=== All Lightspeed pre-release health checks passed! ==="
