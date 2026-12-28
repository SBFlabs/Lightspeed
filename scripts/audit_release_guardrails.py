#!/usr/bin/env python3
"""
Static Release Automation Guardrails (invoked by scripts/pre_release_check.sh).

Ensures future releases remain 1-shot compliant without hand-holding:
1. generate_release_poster.py defaults to portrait single-column 1600x2000 cards,
   keeps clean footer, and contains zero offline/zero-internet boilerplate.
2. stage_release_draft.py enforces the locked 3-block poster-only GitHub release
   body (poster PNG -> 2 stacked full-width PNG buttons -> plain flat Markdown
   SHA-256 + VirusTotal block, zero <details>, zero text feature wall), always
   stays --draft only, and integrates diff_public_vs_current.sh.
"""

from __future__ import annotations

import importlib.util
import sys
from pathlib import Path

ROOT_DIR = Path(__file__).resolve().parent.parent


def load_module(name: str, path: Path):
    spec = importlib.util.spec_from_file_location(name, path)
    if spec is None or spec.loader is None:
        raise RuntimeError(f"Unable to load {path}")
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


def main() -> int:
    errors: list[str] = []

    poster_path = ROOT_DIR / "scripts" / "generate_release_poster.py"
    stage_path = ROOT_DIR / "scripts" / "stage_release_draft.py"

    poster_mod = load_module("generate_release_poster", poster_path)
    stage_mod = load_module("stage_release_draft", stage_path)

    # 1. Poster guardrails
    try:
        poster_mod.validate_poster_payload(poster_mod.DEFAULT_PAYLOAD)
        svg = poster_mod.render_svg(poster_mod.DEFAULT_PAYLOAD)
        if 'width="1600" height="2000"' not in svg:
            errors.append("Poster SVG must default to single-column portrait 1600x2000.")
        if "Android 8.0–17 · Accessibility + optional Shizuku" not in svg:
            errors.append("Poster footer missing left tagline.")
        if "github.com/SBFlabs/Lightspeed" not in svg:
            errors.append("Poster footer missing right repo link.")
    except Exception as exc:
        errors.append(f"Poster validation failed: {exc}")

    # 2. Draft release body guardrails
    try:
        sample_notes = stage_mod.build_release_notes("v9.9.9", [], {}, True)
        stage_mod.validate_release_body(sample_notes, "v9.9.9")
        stage_src = stage_path.read_text(encoding="utf-8")
        if '"--draft"' not in stage_src:
            errors.append("stage_release_draft.py must always pass --draft to gh release create.")
        if "diff_public_vs_current.sh" not in stage_src:
            errors.append("stage_release_draft.py must integrate diff_public_vs_current.sh.")
        if "--upload-assets" not in stage_src:
            errors.append("stage_release_draft.py missing opt-in --upload-assets flag.")
    except Exception as exc:
        errors.append(f"Draft staging validation failed: {exc}")

    if errors:
        print("=== Lightspeed Release Automation Guardrails FAILED ===", file=sys.stderr)
        for err in errors:
            print(f"  ✗ {err}", file=sys.stderr)
        return 1

    print("=== Lightspeed Release Automation Guardrails ===")
    print("✓ PASS: Portrait 1600x2000 single-column poster, zero offline boilerplate, locked 3-block --draft release body & diff guard.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
