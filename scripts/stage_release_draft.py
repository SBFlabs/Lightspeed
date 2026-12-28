#!/usr/bin/env python3
"""
Deterministic 1-command Lightspeed release staging helper (--draft ONLY).

Enforces the locked 3-block poster-only GitHub release layout:
1. Top Poster PNG (`vX.Y.Z-whats-new.png` on `assets` branch)
2. Two stacked full-width matching PNG buttons (`btn-infinity-5.png` + versionless `btn-full-changelog.png`)
3. Plain flat Markdown `### 🔑 SHA-256 Checksums & VirusTotal Scans (3 Signed APKs)` block

Hard guardrails:
- Runs `scripts/diff_public_vs_current.sh` against the latest public release tag first.
- Hard-fails if `<details>` or a text feature wall (`### ✨`, `### 🐛`, `## `) appears in the body.
- NEVER pushes to `public/master`, NEVER pushes tags, NEVER publishes a live GitHub release.
- Opt-in `--upload-assets` uploads ONLY `<tag>-whats-new.png` and `btn-full-changelog.png`
  to the `assets` branch of `SBFlabs/Lightspeed` via an isolated temporary worktree
  with anonymous author `SBF Labs <sflabs@gmail.com>` and `sbflabs-pilot` verification.
"""

from __future__ import annotations

import argparse
import hashlib
import os
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT_DIR = Path(__file__).resolve().parent.parent

INFINITY_BTN = (
    "[![Lightspeed Infinity — $5 Lifetime (Google Pay & Cards)]"
    "(https://raw.githubusercontent.com/SBFlabs/Lightspeed/assets/btn-infinity-5.png)]"
    "(https://buymeacoffee.com/sbflabs/e/579114)"
)
CHANGELOG_BTN = (
    "[![Changelog — Technical Release Notes]"
    "(https://raw.githubusercontent.com/SBFlabs/Lightspeed/assets/btn-full-changelog.png)]"
    "(https://github.com/SBFlabs/Lightspeed/blob/master/CHANGELOG.md)"
)


def read_gradle_version() -> tuple[str, int]:
    text = (ROOT_DIR / "app" / "build.gradle.kts").read_text(encoding="utf-8")
    vc = re.search(r"versionCode\s*=\s*(\d+)", text)
    vn = re.search(r'versionName\s*=\s*"([^"]+)"', text)
    if not vc or not vn:
        raise RuntimeError("Could not parse versionCode / versionName from app/build.gradle.kts")
    return vn.group(1), int(vc.group(1))


def detect_last_public_tag() -> str:
    res = subprocess.run(
        ["git", "describe", "--tags", "--abbrev=0", "public/master"],
        cwd=ROOT_DIR,
        capture_output=True,
        text=True,
    )
    if res.returncode == 0 and res.stdout.strip():
        return res.stdout.strip()
    return "public/master"


def run_public_diff_summary(base_ref: str) -> None:
    diff_script = ROOT_DIR / "scripts" / "diff_public_vs_current.sh"
    if diff_script.is_file():
        print(f"--- Public Delta Summary ({base_ref} -> HEAD) ---")
        subprocess.run(
            ["bash", str(diff_script), "--base", base_ref, "--target", "HEAD"],
            cwd=ROOT_DIR,
            check=False,
        )


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as fh:
        for chunk in iter(lambda: fh.read(65536), b""):
            digest.update(chunk)
    return digest.hexdigest()


def validate_release_body(notes_md: str, tag: str) -> None:
    """Hard-fail if the GitHub release body violates the locked 3-block poster-only format."""
    if "<details" in notes_md.lower() or "</details>" in notes_md.lower():
        raise ValueError("Release body MUST use plain flat Markdown for checksums (no <details>).")
    forbidden_headings = ("## ", "### ✨", "### 🐛", "### 🎨", "### 🛠️")
    for line in notes_md.splitlines():
        if line.startswith(forbidden_headings):
            raise ValueError(f"Release body MUST NOT contain a text feature wall heading: {line!r}")
    required_fragments = (
        f"assets/{tag}-whats-new.png",
        "assets/btn-infinity-5.png",
        "assets/btn-full-changelog.png",
        "### 🔑 SHA-256 Checksums & VirusTotal Scans (3 Signed APKs)",
    )
    for frag in required_fragments:
        if frag not in notes_md:
            raise ValueError(f"Release body missing required locked block fragment: {frag!r}")


def build_release_notes(
    tag: str,
    apk_checksums: list[tuple[str, str]],
    vt_scores: dict[str, str],
    ci_apks_pending: bool,
) -> str:
    poster_url = f"https://raw.githubusercontent.com/SBFlabs/Lightspeed/assets/{tag}-whats-new.png"
    lines = [
        f"![Lightspeed {tag}]({poster_url})",
        "",
        INFINITY_BTN,
        "",
        CHANGELOG_BTN,
        "",
        "### 🔑 SHA-256 Checksums & VirusTotal Scans (3 Signed APKs)",
        "",
    ]
    if ci_apks_pending:
        lines.append(
            "- *(Pending CI release build: push tag `"
            + tag
            + "` to trigger GitHub Actions signed + SLSA-attested APKs, run VirusTotal scan, then attach the 3 APKs and update checksums here before publishing.)*"
        )
    elif apk_checksums:
        for name, digest in apk_checksums:
            vt_label = vt_scores.get(name, "Pending VT scan")
            lines.append(f"- `{name}` — [[{vt_label}]](https://www.virustotal.com/gui/file/{digest})")
            lines.append(f"  `{digest}`")
    else:
        lines.append("- *(No signed release APKs found yet under `app/build/outputs/apk/release/`)*")
    notes_md = "\n".join(lines) + "\n"
    validate_release_body(notes_md, tag)
    return notes_md


def upload_assets_to_public_assets_branch(tag: str, out_dir: Path, dry_run: bool) -> int:
    """Upload ONLY `<tag>-whats-new.png` and `btn-full-changelog.png` to `public/assets`."""
    poster_src = out_dir / f"lightspeed-{tag}-poster.png"
    btn_src = out_dir / "btn-full-changelog.png"
    for p in (poster_src, btn_src):
        if not p.is_file():
            print(f"ERROR: Required asset missing: {p}", file=sys.stderr)
            return 1

    if dry_run:
        print(f"[dry-run] Would upload ONLY {poster_src.name} -> {tag}-whats-new.png and {btn_src.name} -> btn-full-changelog.png to public/assets.")
        return 0

    auth = subprocess.run(["gh", "auth", "status"], capture_output=True, text=True)
    if "sbflabs-pilot" not in auth.stdout + auth.stderr or "Active account: true" not in auth.stdout + auth.stderr:
        print("ERROR: Active gh account must be sbflabs-pilot before pushing to SBFlabs/Lightspeed assets.", file=sys.stderr)
        return 1

    subprocess.run(["git", "fetch", "public", "assets"], cwd=ROOT_DIR, check=True)
    tmp_dir = Path(tempfile.mkdtemp(prefix="ls-assets-"))
    try:
        subprocess.run(["git", "worktree", "add", "--detach", str(tmp_dir), "public/assets"], cwd=ROOT_DIR, check=True)
        shutil.copy2(poster_src, tmp_dir / f"{tag}-whats-new.png")
        shutil.copy2(btn_src, tmp_dir / "btn-full-changelog.png")
        subprocess.run(["git", "-C", str(tmp_dir), "add", f"{tag}-whats-new.png", "btn-full-changelog.png"], check=True)
        diff_check = subprocess.run(["git", "-C", str(tmp_dir), "diff", "--cached", "--quiet"])
        if diff_check.returncode == 0:
            print("Assets branch already up to date (identical PNGs); nothing to push.")
            return 0
        env = dict(os.environ)
        env.update({
            "GIT_AUTHOR_NAME": "SBF Labs",
            "GIT_AUTHOR_EMAIL": "sflabs@gmail.com",
            "GIT_COMMITTER_NAME": "SBF Labs",
            "GIT_COMMITTER_EMAIL": "sflabs@gmail.com",
        })
        subprocess.run(
            ["git", "-C", str(tmp_dir), "commit", "-m", f"Update {tag} release poster and versionless changelog button"],
            env=env,
            check=True,
        )
        subprocess.run(["git", "-C", str(tmp_dir), "push", "public", "HEAD:refs/heads/assets"], check=True)
        print(f"Uploaded {tag}-whats-new.png & btn-full-changelog.png to public/assets (public/master untouched).")
        return 0
    finally:
        subprocess.run(["git", "worktree", "remove", "--force", str(tmp_dir)], cwd=ROOT_DIR, check=False)
        shutil.rmtree(tmp_dir, ignore_errors=True)


def parse_vt_scores(raw_items: list[str]) -> dict[str, str]:
    scores: dict[str, str] = {}
    for item in raw_items:
        if "=" in item:
            name, score = item.split("=", 1)
            scores[name.strip()] = score.strip()
    return scores


def main() -> int:
    parser = argparse.ArgumentParser(description="Stage a draft Lightspeed release (never auto-publishes).")
    parser.add_argument("--version", help="Release tag/version override (e.g. v1.6.2). Defaults to build.gradle.kts.")
    parser.add_argument("--emoji", default="📘", help="Leading emoji for the release title.")
    parser.add_argument("--title", default="4-Chapter Guidebook & Unified Controls", help="User-facing release subtitle.")
    parser.add_argument("--repo", default=os.environ.get("LIGHTSPEED_RELEASE_REPO", "SBFlabs/Lightspeed"), help="Target GitHub repo for --draft staging.")
    parser.add_argument("--out-dir", default="release", help="Local staging directory (gitignored).")
    parser.add_argument("--skip-checks", action="store_true", help="Skip running scripts/pre_release_check.sh.")
    parser.add_argument("--skip-diff", action="store_true", help="Skip running scripts/diff_public_vs_current.sh.")
    parser.add_argument("--ci-apks", action="store_true", help="Stage draft without local APKs (awaiting GitHub Actions signed + SLSA-attested build on tag push).")
    parser.add_argument("--vt-score", action="append", default=[], help="Optional verified VirusTotal score override as apk_name=0/67 (repeatable).")
    parser.add_argument("--upload-assets", action="store_true", help="Upload ONLY <tag>-whats-new.png and btn-full-changelog.png to public/assets (never touches master/tags).")
    parser.add_argument("--dry-run", action="store_true", help="Preview staging artifacts and gh command without creating a release.")
    parser.add_argument("--execute-draft", action="store_true", help="Create a DRAFT GitHub release via gh (human publishes later).")
    args = parser.parse_args()

    gradle_ver, version_code = read_gradle_version()
    tag = args.version or f"v{gradle_ver}"
    if not tag.startswith("v"):
        tag = f"v{tag}"

    release_title = f"{args.emoji} Lightspeed {tag} — {args.title}"
    out_dir = (ROOT_DIR / args.out_dir).resolve()
    notes_path = out_dir / f"release_notes_{tag}.md"
    sums_path = out_dir / "SHA256SUMS.txt"

    print(f"=== Lightspeed Draft Release Staging ({tag} / versionCode={version_code}) ===")
    print(f"Title: {release_title}")
    print(f"Target repo (draft only): {args.repo}")

    if not args.skip_diff:
        run_public_diff_summary(detect_last_public_tag())

    if not args.skip_checks:
        if args.dry_run:
            print("[dry-run] Would run: bash scripts/pre_release_check.sh")
        else:
            res = subprocess.run(["bash", "scripts/pre_release_check.sh"], cwd=ROOT_DIR)
            if res.returncode != 0:
                print("ERROR: pre_release_check.sh failed; aborting staging.", file=sys.stderr)
                return res.returncode

    fastlane_file = ROOT_DIR / "fastlane" / "metadata" / "android" / "en-US" / "changelogs" / f"{version_code}.txt"
    print(f"Fastlane changelog mirror ({version_code}.txt): {'FOUND' if fastlane_file.exists() else 'MISSING (add before public push)'}")

    apk_dir = ROOT_DIR / "app" / "build" / "outputs" / "apk" / "release"
    apk_names = [
        "app-arm64-v8a-release.apk",
        "app-armeabi-v7a-release.apk",
        "app-universal-release.apk",
    ]
    found_apks = [] if args.ci_apks else [apk_dir / name for name in apk_names if (apk_dir / name).exists()]
    checksums = [(p.name, sha256_file(p)) for p in found_apks]
    if args.ci_apks:
        print("APK mode: CI-signed + SLSA-attested on tag push (0 local APKs attached)")
    else:
        print(f"Signed release APKs found: {len(found_apks)}/{len(apk_names)}")

    vt_scores = parse_vt_scores(args.vt_score)
    notes_md = build_release_notes(tag, checksums, vt_scores, args.ci_apks)

    if not args.dry_run:
        out_dir.mkdir(parents=True, exist_ok=True)
        notes_path.write_text(notes_md, encoding="utf-8")
        if checksums:
            sums_path.write_text("\n".join(f"{d}  {n}" for n, d in checksums) + "\n", encoding="utf-8")
        print(f"Staged release notes -> {notes_path}")
        if checksums:
            print(f"Staged checksums     -> {sums_path}")
    else:
        print(f"[dry-run] Would write notes -> {notes_path}")
        if checksums:
            print(f"[dry-run] Would write sums  -> {sums_path}")

    if args.upload_assets:
        rc = upload_assets_to_public_assets_branch(tag, out_dir, args.dry_run)
        if rc != 0:
            return rc

    gh_cmd = [
        "gh", "release", "create", tag,
        "--repo", args.repo,
        "--draft",
        "--title", release_title,
        "--notes-file", str(notes_path),
    ] + [str(p) for p in found_apks]
    if checksums:
        gh_cmd.append(str(sums_path))

    print("\nPrepared human-gated DRAFT command:")
    print("  " + " ".join(gh_cmd))
    print("Safety gate: ALWAYS `--draft` only. Verify APKs + VirusTotal, then publish manually.")

    if args.execute_draft and not args.dry_run:
        if not shutil.which("gh"):
            print("ERROR: gh CLI not installed.", file=sys.stderr)
            return 1
        if not args.ci_apks and len(found_apks) != 3:
            print("ERROR: Expected all 3 signed release APKs before creating draft release (or pass --ci-apks).", file=sys.stderr)
            return 1
        res = subprocess.run(gh_cmd, cwd=ROOT_DIR)
        return res.returncode

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
