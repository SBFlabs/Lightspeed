# Security Policy

## Reporting a Vulnerability

**SBF Labs** maintains **Lightspeed** as an offline-only Android launcher and control layer declaring zero `INTERNET` or network permissions.

If you discover a security issue—such as an exported component bypass, privilege escalation, Accessibility overlay spoofing risk, Shizuku binder flaw, Config Vault deserialization issue, or accidental permission/network regression—please report it privately:

- **Preferred:** Use [GitHub Private Vulnerability Reporting](https://github.com/SBFlabs/Lightspeed/security/advisories/new) on `SBFlabs/Lightspeed`.
- Please **do not** open public GitHub Issues or forum threads containing exploit details before a fix and signed release are published.

## What to Include

- Affected version / tag (e.g., `v1.6.2`) and Android version / device model
- Component, Intent action, or preference path involved
- Minimal steps to reproduce and potential impact

## Scope & Verification

- Official releases (`com.sbf.lightspeed`) are signed exclusively by **SBF Labs** (`CN=SBF Labs, OU=Lightspeed, O=SBF Labs`) and ship as reproducible ABIs (`app-arm64-v8a-release.apk`, `app-armeabi-v7a-release.apk`, and ARM-only `app-universal-release.apk`).
- Verify every downloaded APK against the `SHA-256` checksums published in the GitHub Release notes before installing.
- You can also inspect and verify the installed build's signing certificate `SHA-256` fingerprint 100% offline directly inside the app via **Central Command → About → Build Verification & Official Sources**.
- Release provenance attestations are generated via GitHub Actions (`actions/attest-build-provenance`).
