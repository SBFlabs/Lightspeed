### ✨ Features
- **Background Power & Idle Wakeup Optimization:** Dynamically toggles deep Accessibility flags only while Trackpad, Bot, or Scroll Helper scans are active, skips window inspection during Picture-in-Picture, notification-shade pulls, keyboard popups, and screen-off idle states, pauses Horizon Rail, Smart Pixels, and Telemetry Micro-HUD loops when the display turns off, and gates hardware/charging listeners on demand—without losing Notification History, Toast History, or Airlock responsiveness.
- **Config Vault 3rd-Party Widget Backup & Restore:** Exports and restores hosted 3rd-party Android widgets across **Category Cruise** and **Refueling Bay** inside `.lsvault` backups, rebinding widgets silently through Shizuku when active or displaying a 1-tap **Tap to Restore Widget** card in-slot when system confirmation or setup is needed.
- **Cumulative 7-Day Battery %, SD Mount Health & High-Capacity Thresholds:** Updates 7-day per-app battery drain to report cumulative % of full battery capacity (matching Samsung One UI), adds live external SD / USB mount-health status (`HEALTHY`, `READ-ONLY`, `CORRUPT/UNMOUNTABLE`, `CHECKING`) with high-capacity-friendly color thresholds, and aligns corrected `BATTERY ↗` and `USAGE ↗` shortcuts to native Android battery screens.
- **Action Picker Live Long-Press Preview & Arabic Documentation:** Restores long-press-to-test inside the Action Selection Menu for both System Actions and app shortcuts without closing the picker (using foreground launch permissions with Shizuku fallback for unexported shortcuts), adds a full Arabic Guidebook at [`docs/README.ar.md`](https://github.com/SBFlabs/Lightspeed/blob/master/docs/README.ar.md), and organizes translated READMEs (`docs/README.ar.md`, `docs/README.es.md`, `docs/README.pt-BR.md`) under [`docs/`](https://github.com/SBFlabs/Lightspeed/tree/master/docs).

### 🐛 Bug Fixes
- **Android 9 (`API 28`) DisplayCutout Crash & Culprit Hunter Exit Fix:** Fixed a `NoSuchMethodError` (`DisplayCutout.getBoundingRectTop()`) crash on Android 9 devices when opening Category Cruise, and fixed dismissing Culprit Hunter (or Alerts / Firewall modals) from non-grid Category Cruise HUD views so the full category app grid and widgets restore cleanly.
- **Perimeter Watchdog Live Rebind & Back Tap Impulse Filtering:** Upgraded Perimeter Watchdog to verify live bound AccessibilityService runtime state and automatically revive stuck third-party services (such as Bitwarden after OEM background kills), and hardened Back Tap with Z-axis dominance, impulse-decay gating, screen-on gyroscope rotation rejection, and touch/key suppression.
- **Astrogation Airlock Shade/Splash Resilience & PiP / Game Micro-HUD:** Prevented notification-shade pulls and Android 12+ splash-screen transitions from resetting or double-triggering active Airlock sessions, fixed Telemetry Micro-HUD freezes when exiting fullscreen video to Picture-in-Picture, and restored Micro-HUD rendering inside DroidDeck games.
- **System Deck Live States, Smart Pixels Rotation & Refueling Bay Wake:** Made Sonic Deck **Mute All**, **DND**, and **Silent** pills reflect live OS ringer/stream state with Shizuku fallbacks, stepped **Smart Pixels** evenly across its full 2D burn-in grid, synced Vista Eye Care sliders smoothly with system Quick Settings (disabling Samsung adaptive warmth on manual drags), and fixed Refueling Bay wake timeouts, double-tap exit, and Welcome Aboard pill layout.

### 💙 Love Lightspeed? Help It Grow
[![Buy Me A Coffee](https://img.shields.io/badge/Buy_Me_A_Coffee-Lightspeed_∞-FFDD00?style=for-the-badge&logo=buy-me-a-coffee&logoColor=black)](https://buymeacoffee.com/sbflabs/e/579114)

- **Show it off**: On Android subreddits or [XDA Forums](https://xdaforums.com/t/4804419/), if you find users talking about third-party launchers breaking gestures, or looking for a full-fledged gesture app or launcher-agnostic meta-launcher & workstation, show Lightspeed off! A screenshot, quick clip, or recommendation goes a long way — or simply direct them to [r/SBFlabs](https://www.reddit.com/r/SBFlabs/) and [YouTube (@SBFlabs)](https://www.youtube.com/@SBFlabs) for video showcases and screenshots.
- **Star the repo**: A star on [GitHub](https://github.com/SBFlabs/Lightspeed) helps more users discover Lightspeed.
- **Buy me a coffee**: [buymeacoffee.com/sbflabs](https://buymeacoffee.com/sbflabs/e/579114) — $1.99 one-time Founder's License (globally friendly pricing · Google Pay supported) unlocks unlimited flight decks and all signature themes, helps keep 100% offline development thriving, and includes a free Google Play code if/when a Play Store version launches. The $1.99 Founder's Rate runs through v1.5.x before stepping up in v1.6.0 with Trackpad Automation, and early Founders keep lifetime access forever.

---
📖 **Full changelog:** [CHANGELOG.md](https://github.com/SBFlabs/Lightspeed/blob/master/CHANGELOG.md)  
🛠️ **Code Refactoring:** Centralized dynamic AccessibilityService flag arbitration in a dedicated coordinator, extracted Config Vault hosted-widget manifest serialization and pending restore state into a standalone helper, routed Android 9–16 display cutout insets through a single compatibility layer, and unified Cruise-to-pinned-grid promotion across multi-touch and modal transitions.

🛡️ **VirusTotal Verification (0 Detections):**
- `app-arm64-v8a-release.apk`: `0/67` detections (`malicious=0, suspicious=0`) — [Report](https://www.virustotal.com/gui/file/7fa105f5b452f2cf6e2b2aa09901e6b054a239f2469b11ec2f9c5a5a282de814)
- `app-armeabi-v7a-release.apk`: `0/65` detections (`malicious=0, suspicious=0`) — [Report](https://www.virustotal.com/gui/file/2be7da23fe509318a7c91bae03a39102c958e4ae022a7b54ab06887aeaccc7f2)
- `app-universal-release.apk`: `0/61` detections (`malicious=0, suspicious=0`) — [Report](https://www.virustotal.com/gui/file/d92765aaa28eb0f5df96fbaccd3b19a0076d1177589d282a9bf400ac8029bb62)

🔑 **SHA-256 Checksum:**
- `app-arm64-v8a-release.apk`: `7fa105f5b452f2cf6e2b2aa09901e6b054a239f2469b11ec2f9c5a5a282de814`
- `app-armeabi-v7a-release.apk`: `2be7da23fe509318a7c91bae03a39102c958e4ae022a7b54ab06887aeaccc7f2`
- `app-universal-release.apk`: `d92765aaa28eb0f5df96fbaccd3b19a0076d1177589d282a9bf400ac8029bb62`
