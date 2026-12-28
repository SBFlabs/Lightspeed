<div align="center">

`EN` **English** · [`PT` Português (BR)](docs/README.pt-BR.md) · [`ES` Español](docs/README.es.md) · [`AR` العربية](docs/README.ar.md)

<img src="fastlane/metadata/android/en-US/images/icon.png" alt="Lightspeed App Icon" width="112" />

# 🚀 Lightspeed

**A meta-launcher, Android control layer, and workstation.**

![100% Offline](https://img.shields.io/badge/100%25_Offline-Zero_Internet_Permission-10B981?style=flat-square)
![Zero Telemetry](https://img.shields.io/badge/Zero_Telemetry-No_Ads_or_Trackers-0EA5E9?style=flat-square)
![Android 8.0 to 17](https://img.shields.io/badge/Android-8.0%E2%80%9317-3DDC84?style=flat-square&logo=android&logoColor=white)
[![Latest Release](https://img.shields.io/github/v/release/SBFlabs/Lightspeed?style=flat-square&label=Release&color=6366F1)](https://github.com/SBFlabs/Lightspeed/releases/latest)
![Source Available](https://img.shields.io/badge/Source_Available-Non--Commercial-6366F1?style=flat-square)

</div>

> **Take back control of Android — without replacing your home launcher.**  
> Lightspeed adds a 100% offline gesture launch pad, categorized app drawer, floating command palette, and hardware/system control layer on top of any Android OEM (phones &amp; tablets, Android 8.0–17).

<a id="download"></a>

<div align="center">

[![Download Latest APK](https://img.shields.io/github/downloads/SBFlabs/Lightspeed/total?style=for-the-badge&logo=github&logoColor=white&label=Download%20APK&color=238636)](https://github.com/SBFlabs/Lightspeed/releases/latest)
[![Add to Obtainium](https://img.shields.io/badge/Obtainium-Add_to_App-4A90E2?style=for-the-badge&logo=android&logoColor=white)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22com.sbf.lightspeed%22%2C%22url%22%3A%22https%3A//github.com/SBFlabs/Lightspeed%22%2C%22author%22%3A%22SBF%20Labs%22%2C%22name%22%3A%22Lightspeed%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3A%20false%2C%20%5C%22fallbackToOlderReleases%5C%22%3A%20true%7D%22%7D)
[![Watch on YouTube](https://img.shields.io/badge/YouTube-Showcases-FF0000?style=for-the-badge&logo=youtube&logoColor=white)](https://www.youtube.com/@SBFlabs)
[![Buy Me A Coffee](https://img.shields.io/badge/Buy_Me_A_Coffee-Lightspeed_∞-FFDD00?style=for-the-badge&logo=buy-me-a-coffee&logoColor=black)](https://buymeacoffee.com/sbflabs/e/579114)

[![Changelog — Technical Release Notes](https://raw.githubusercontent.com/SBFlabs/Lightspeed/assets/btn-full-changelog.png)](https://github.com/SBFlabs/Lightspeed/blob/master/CHANGELOG.md)

</div>

> [!TIP]
> **Install &amp; Auto-Update:** Download the signed APK directly from **GitHub Releases**, or tap **Add to Obtainium** (pre-configured for stable releases only). Also listed on [**ShizuStore**](https://shizustore.com/apps/lightspeed) and [**Orion Store**](https://rookieenough.github.io/Orion-Data/redirect.html?id=lightspeed) *(requires Orion Store installed)*.
>
> 🔐 **Verified Build:** Zero INTERNET Permission · GitHub Actions Signed + SLSA Provenance · 0/67 VirusTotal · In-App SHA-256 Inspector

<p align="center">
  <a href="#1-category-cruise"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/01_Category_Cruise_1st_jump.jpg" alt="Category Cruise" width="26%" /></a>
  &nbsp;&nbsp;
  <a href="#2-cockpit"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/05_Cockpit_Hangar_main.jpg" alt="Cockpit Hangar" width="26%" /></a>
  &nbsp;&nbsp;
  <a href="#3-central-command"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/07_Central_Command_HUD_STRIP.jpg" alt="Central Command" width="26%" /></a>
</p>

<p align="center">
  🚀&nbsp;<a href="https://github.com/SBFlabs/Lightspeed/releases/latest"><strong>Latest Release</strong></a> · 📖&nbsp;<a href="CHANGELOG.md"><strong>Changelog</strong></a> · 🙌&nbsp;<a href="CREDITS.md"><strong>Credits</strong></a> · 📄&nbsp;<a href="LICENSE"><strong>License</strong></a>
</p>

<a id="index"></a>
<details>
<summary><strong>🧭 Table of Contents (Tap to Expand)</strong></summary>

- [📥 Download &amp; Verification](#download)
- [🚀 One Launch Pad, Three Workstations](#one-launch-pad-three-workstations)
  - [🛰️ The Launch Pad](#the-launch-pad)
  - [1. 🌌 Category Cruise](#1-category-cruise)
  - [2. ⚙️ Cockpit](#2-cockpit)
  - [3. 🛰️ Central Command](#3-central-command)
- [📡 Gesture Sensor Areas (HUD STRIP & DEFLECTORS)](#gesture-sensor-areas)
  - [🪢 The Rope](#the-rope)
- [🌌 Advanced Flight Avionics](#advanced-flight-avionics)
  - [1. Sensor Area](#1-sensor-area)
  - [2. Info Beacons](#2-info-beacons)
  - [3. Hull & Ship Maneuvers](#3-hull-ship-maneuvers)
  - [4. System Overrides](#4-system-overrides)
  - [5. Config Vault](#5-config-vault)
  - [6. Experimental Labs](#6-experimental-labs)
  - [7. Decks, Trackpad, Sensor Areas & Master Cloak](#7-v140-highlights)
  - [8. Languages, HUD Widgets & Day-1 Polish](#8-v141-highlights)
  - [9. Search Hub, Culprit Hunter, Touch Lock & Live Sync](#9-v15-v16-highlights)
  - [10. 4-Chapter Guidebook & Unified Controls](#10-v162-highlights)
- [🔐 Permissions & Elevated Capabilities](#permissions-elevated-capabilities)
- [⚡ External Automation](#external-automation)
- [🆘 SOS &amp; Troubleshooting (Reset System Overrides)](#bad-state-recovery)
- [🛠️ Architecture & AI Development Notice](#architecture-ai-notice)
- [💬 Community, Issues & Support Policy](#community-support-policy)
- [💙 Free & Supporter Longevity Model](#free-supporter-model)
- [📄 License & Credits](#license-credits)

</details>

---

<a id="one-launch-pad-three-workstations"></a>
# 🚀 One Launch Pad, Three Workstations

<sup><a href="#index">[↑ Return to Index]</a></sup>

<a id="the-launch-pad"></a>
## 🛰️ The Launch Pad

<sup><a href="#index">[↑ Return to Index]</a></sup>

The **Astrogation Core** — or simply the sidebar — is your way into the three main areas of Lightspeed.

<a id="1-category-cruise"></a>
### 1. 🌌 Category Cruise

<sup><a href="#index">[↑ Return to Index]</a></sup>

The categorized app drawer.

To browse the categories, move your finger up and down the **Astrogation Core**. To browse a specific category, swipe horizontally while said category is in focus without lifting your finger.

Your position within the **Category Cruise**, or the focused item within the chosen category, is calculated relative to where your finger is on your specific screen dimensions. No matter where you're planning to make the jump from or back to the **Category Cruise**, you will always find it easy to navigate the whole app drawer with your thumb without lifting it.

To cancel the gesture at any point, swipe your finger back to the **Astrogation Core** or the edge of the screen.

At the top of Category Cruise sits a customizable **HUD Deck** (up to 3 slots in a row or swipeable stack) featuring the **Focused App Inspector**, **Screen Time & 24h Hourly Timeline**, **System Vitals & Task Hunter** (`BATTERY`, `SYSTEM`, `VITALS`, and `CHART` sub-views with a built-in `[HUNT ▸]` CPU/wakelock task manager and `1H`–`30D` history), **Alerts & Toast Firewall**, and an interactive **Android App Widget Slot**. The HUD widgets also include **Screen Time progress gauges** (with an **Ignore Apps** list) and a strictly opt-in, 100% offline **Next Calendar Event** countdown.

<br>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/01_Category_Cruise_1st_jump.jpg" alt="Category Cruise — kinetic app browsing with live icon grid" width="320" />
</p>

<p align="center"><sub>🌠 <em>Category Cruise — kinetic app browsing with live icon grid</em></sub></p>

<br>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/02_Category_Cruise_2nd_jump.jpg" alt="Category Cruise — 2nd jump browsing" width="320" />
</p>

<p align="center"><sub>🌠 <em>Category Cruise — 2nd jump browsing</em></sub></p>

<br>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/03_Category_Cruise_app_launching.jpg" alt="Category Cruise — app launching" width="320" />
</p>

<p align="center"><sub>🌠 <em>Category Cruise — app launching</em></sub></p>

<a id="2-cockpit"></a>
### 2. ⚙️ Cockpit

<sup><a href="#index">[↑ Return to Index]</a></sup>

A configurable workspace built around **Cockpit Gear Sets** and the **Action Selection Menu**.

Each Gear Set contains two gears with a rotating **Cockpit Hangar** at the center, represented by a rotating reticle. A separate fixed reticle remains non-rotating, dead locked onto the currently focused item.

The **Action Selection Menu** is Lightspeed's global selection interface for choosing what gestures, hardware maneuvers, or Gear Set items map to.

At the top is an accordion dedicated to **System Actions**, including actions that utilize Shizuku, such as gracefully closing an app and switching to the previous app. It also provides direct shortcuts to the **Perimeter Watchdog** and **Core Watchdog**.

Below that, frequently used apps can be pinned at the top for easier access. For example, **MacroDroid, Tasker, Key Mapper, and Shortcut Maker** are pinned by default if they are installed. Any app accordion can be pinned or unpinned by a long press.

For each app, Lightspeed attempts to provide its available app shortcuts, home-screen launcher shortcuts, and deep activities. An app can be launched directly by tapping its accordion title or icon, or its accordion can be expanded to choose from the aforementioned options.

The Action Selection Menu also features Lightspeed's distinctive take on an indexed scrollbar. It can be interacted with either by tapping the index or by sliding along it. While interacting with the index bar, a HUD displays the first two letters corresponding to the current alphabetical position, making it clear where you are within the app list.

<br>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/04_Cockpit_Gear_Sets.jpg" alt="Cockpit Gear Sets (favorite items)" width="320" />
</p>

<p align="center"><sub>⚙️ <em>Cockpit Gear Sets (favorite items)</em></sub></p>

<br>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/05_Cockpit_Hangar_main.jpg" alt="Cockpit Hangar — dual orbital gear rings with tactile controls" width="320" />
</p>

<p align="center"><sub>⚙️ <em>Cockpit Hangar — dual orbital gear rings with full tactile eject, rotate &amp; edit controls</em></sub></p>

<br>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/06_Cockpit_Hangar_edit_item.jpg" alt="Cockpit Hangar — editing hangar items" width="320" />
</p>

<p align="center"><sub>⚙️ <em>Cockpit Hangar — editing hangar items</em></sub></p>

<a id="3-central-command"></a>
### 3. 🛰️ Central Command

<sup><a href="#index">[↑ Return to Index]</a></sup>

Central Command can be accessed directly by tapping the **Lightspeed app icon**, or from the **Astrogation Core** via the configurable Category Cruise overscroll slot (Top slot on fresh installs, while Search Hub lives on the Bottom slot — both customizable in Search Hub Settings). Swipe past the edge of Category Cruise until you feel a subtle **haptic cue**, or swipe inward on the Central Command slot to jump directly into any of its three tabs via **Central Command Quick-Hop** (configured in Flight Control Deck).

<br>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/07_Central_Command_HUD_STRIP.jpg" alt="Central Command — HUD Strip, Sensor Area, Hull &amp; Ship Maneuvers, System Override &amp; Config Vault" width="320" />
</p>

<p align="center"><sub>🛰️ <em>Central Command — HUD Strip, Sensor Area, Hull &amp; Ship Maneuvers, System Override &amp; Config Vault</em></sub></p>

<br>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/08_Central_Command_lang.jpg" alt="Central Command — language settings" width="320" />
</p>

<p align="center"><sub>🛰️ <em>Central Command — language settings</em></sub></p>

The **Central Command floating window's header area** is interactive in three ways. You can swipe down on the header area to dismiss the floating window. The **Central Command title** can be single-tapped or long-tapped: a long tap quickly toggles the entire Lightspeed system on or off. The **Guidebook icon** can likewise be single-tapped or long-tapped. There is also the plain old **Expand/Collapse All** button for expanding or collapsing the accordions in the current tab.

For customizing the **Central Command theme**, tap the Central Command title. For organizing or changing how the accordions are arranged within a specific tab, tap the **tab title while it is in focus** — whether it is the **HUD STRIP, Left DEFLECTOR, or Right DEFLECTOR**.

The **Flight Control Deck** is organized into three cards. The first card contains the aforementioned **theme engine** for Central Command and different ways of toggling Lightspeed as a whole or in part.

<br>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/09_Flight_Control_Deck_main.jpg" alt="Flight Control Deck — main overview" width="320" />
</p>

<p align="center"><sub>🛰️ <em>Flight Control Deck — main overview</em></sub></p>

<br>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/10_Flight_Control_Deck_theme.jpg" alt="Flight Control Deck — theme selection" width="320" />
</p>

<p align="center"><sub>🛰️ <em>Flight Control Deck — theme selection</em></sub></p>

The second card contains the **Core Watchdog**. It keeps Lightspeed alive through two possible methods and includes the **Black Box**:

1. **Auto Revival** — when Lightspeed crashes, it triggers an auto-revival message utilizing Shizuku. **Enabled by default.**
2. **Periodic Check** — every 20 seconds, it checks whether Lightspeed is still alive and operational.
3. **Black Box** — keeps a lightweight record of the latest Lightspeed crash or action failure, which can be copied and pasted into GitHub issues for easier troubleshooting.

The **Core Watchdog** also contains a **Material 3 mini-card/button labeled “Services.”** Pressing it opens the **Perimeter Watchdog**, where the accessibility services of your apps can be toggled more conveniently than through Android's built-in settings page. Each service can also be **shielded** and have its battery exemption whitelisted or revoked using two dedicated buttons directly beneath it.

<br>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/11_Perimeter_watch.jpg" alt="Perimeter Watchdog — accessibility service monitoring" width="320" />
</p>

<p align="center"><sub>🛰️ <em>Perimeter Watchdog — accessibility service monitoring</em></sub></p>

The **Perimeter Watchdog** also contains a **light-blue Material 3 mini-card/button labeled “Exempt More Apps.”** Pressing it opens the **Exempt More Apps floating window**, providing a more accessible way to whitelist or revoke apps from Android's native battery-management exemption system.

<br>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/12_Battery_exemption_control.jpg" alt="Exempt More Apps — battery exemption control" width="320" />
</p>

<p align="center"><sub>🛰️ <em>Exempt More Apps — battery exemption control</em></sub></p>

**Both the Core Watchdog and Perimeter Watchdog are not 100% bulletproof and should be treated accordingly.**

There are also dedicated **System Actions** for launching the **Perimeter Watchdog** window and the **Core Watchdog** card directly. By default, these are assigned to the **left and right swipes of the HUD STRIP sensor area**, respectively, providing quick access without having to navigate through Central Command.

The **third card** provides another way to toggle Lightspeed as a whole or in part.

---

<a id="gesture-sensor-areas"></a>
## 📡 Gesture Sensor Areas (HUD STRIP & DEFLECTORS)

<sup><a href="#index">[↑ Return to Index]</a></sup>

The **HUD STRIP** tab contains the **Sensor Area** accordion for the status-bar gesture area. The **Left DEFLECTOR** and **Right DEFLECTOR** tabs contain the settings for the left and right edges of your screen, respectively. These are sensor areas for the gestures you perform along the edges of your screen.

There is a lot of customization and plenty to explore here, especially with the **Action Selection Menu**.

<a id="the-rope"></a>
### 🪢 The Rope

<sup><a href="#index">[↑ Return to Index]</a></sup>

Each DEFLECTOR has a **Unified Deflectors** accordion, reflecting how each side of the screen can be treated as either one unified gesture area or two separate controls.

Inside it, the **Unified Gesture Matrix** contains one entry for each gesture. Each gesture entry has its own **Rope**. When the Rope is tethered, that gesture is configured as one unified control across the upper and lower portions of the DEFLECTOR.

Tap the Rope to untether it. The gesture entry is then duplicated into separate **upper** and **lower** gesture entries, which move into the **Separate DEFLECTOR Controls** sub-accordion. From there, each half can be configured independently—for example, using the upper **tap-and-hold** gesture to control brightness and the lower one to control volume.

Long-pressing the Rope sends the current gesture mapping to the opposite DEFLECTOR. It is simply a one-time copy-and-paste operation—not a persistent mirror or synchronization.

---

<a id="advanced-flight-avionics"></a>
## 🌌 Advanced Flight Avionics

<sup><a href="#index">[↑ Return to Index]</a></sup>

The **HUD STRIP** comes with a set of configurable accordions for additional flight controls, information, and system tools. Their default arrangement is:

<a id="1-sensor-area"></a>
### 1. Sensor Area

<sup><a href="#index">[↑ Return to Index]</a></sup>

The **Sensor Area** is the status-bar gesture area described above. Its gestures are fully customizable through the **Action Selection Menu**.

<a id="2-info-beacons"></a>
### 2. Info Beacons

<sup><a href="#index">[↑ Return to Index]</a></sup>

**Info Beacons** lets you route telemetry to the **Horizon Rail**, the **Orbital Capsule**, or both.

The **Horizon Rail** is a progress line for downloads and currently playing media. It shows two lines by default and can be set to anywhere from one to three lines. It can also display the name of the currently playing media, which can be particularly useful on tablets and other larger displays where the center of the status bar provides additional space. **Horizon Rail is disabled by default.**

The **Orbital Capsule** is a lightweight implementation of an interactive capsule around the camera punch-hole. It offers several interactive features, but development has been deliberately deprioritized as many Android devices now provide their own implementations. It remains available for experimentation and may receive further development in the future. **Orbital Capsule is disabled by default, and its own settings live in Experimental Labs.**

<a id="3-hull-ship-maneuvers"></a>
### 3. Hull & Ship Maneuvers

<sup><a href="#index">[↑ Return to Index]</a></sup>

**Hull & Ship Maneuvers** provides the **Volume Key Matrix** and **Hull Tap Sensors** (back-tap) mappings.

It also includes safeguards intended to preserve Android's native volume- and power-button functions, including OEM-specific gestures such as screenshots and accessibility-service shortcuts. These behaviors vary between manufacturers and Android skins—for example, Samsung and Infinix XOS implement their accessibility shortcuts differently.

**Back-Tap battery behavior:** Back-Tap only holds a CPU wake lock when its scope is set to *Screen Off* or *Always* (both labeled High Drain). With *Screen On Only* (the default) no wake lock is used. The wake lock has a safety time cap and is automatically disabled at 20% battery or in battery saver.

<a id="4-system-overrides"></a>
### 4. System Overrides

<sup><a href="#index">[↑ Return to Index]</a></sup>

**System Overrides** contains **Native Edge Gesture Sovereignty**, which can neutralize Android's native edge gestures so that the **DEFLECTORS** have full control over those gesture areas.

It also provides controls for **Animation Speed**, **Display Metrics (DPI)**, and **Font Scale**. These three sliders require Shizuku. Without it they are disabled and Lightspeed shows a "Shizuku offline" banner.

Because these are native Android system settings commonly associated with Developer Options, Lightspeed treats their sliders cautiously. Tapping directly on a slider track to jump to a value is disabled by default. Long-press the value box to reveal the **Precision Control & Presets** mini window, which contains the **Tap to Jump on Track** toggle. This can then be enabled when desired.

The sliders also support fine adjustment. Moving a finger across the slider normally follows the default, coarse steps. Moving the finger vertically while scrubbing horizontally makes the adjustment finer.

Tapping the value box itself restores that setting to its default value.

<a id="5-config-vault"></a>
### 5. Config Vault

<sup><a href="#index">[↑ Return to Index]</a></sup>

**Config Vault** contains Lightspeed's backup, export, and factory-reset controls, allowing the configuration to be preserved, exported, or restored to its defaults.

<a id="6-experimental-labs"></a>
### 6. Experimental Labs

<sup><a href="#index">[↑ Return to Index]</a></sup>

**Experimental Labs** contains features that are **disabled by default** and should be used at the user's own discretion.

This includes experimental features such as **Cybernetic Trackpad Automation Previews**, **Orbital Capsule**, **Power Button Remapping**, **3-Finger Gestures (Shizuku)**, and **Core Cooling Schedule**. (**Search Hub**, **Sonic Deck**, **Vista Deck**, **Refueling Bay**, and **Astrogation Airlock** have graduated into first-class tools, and **Multi-Device Live SAF Sync (Beta)** lives in **Config Vault**.)

The **Refueling Bay** (now a first-class HUD Strip accordion) is an ambient charging-dock dashboard showing live charging wattage, temperature, and charging/discharge history graphs alongside your widgets and clock in both portrait and landscape layouts. It includes OLED burn-in drift protection and configurable sleep blackout / auto-sleep timeouts, and can be triggered automatically on charge or manually via any gesture.

**Power Button Remapping** and **3-Finger Gestures** operate via Shizuku's input stream without enabling TalkBack; when enabling 3-Finger Gestures, disable conflicting OEM 3-finger gestures (such as 3-finger screenshot) so the two do not compete.

The remaining experimental features are unfinished or currently non-functional and are best treated accordingly.

Experimental features are best treated as exactly that: experiments. The **HUD STRIP swipe-down gesture** may require making the Sensor Area thicker and keeping the swipe-down distance roughly equal to its thickness, so that Android's native status-bar pull-down gesture is not triggered unintentionally.

<a id="7-v140-highlights"></a>
### 7. Decks, Trackpad, Sensor Areas & Master Cloak

<sup><a href="#index">[↑ Return to Index]</a></sup>

- **3-Way Color Engine (`12-Theme`, `Material 3`, `Hybrid`)**: Choose between 12-Theme, Material 3 (Dynamic Wallpaper), and Hybrid color modes independently across Category Cruise (in the HUD edit tab), Cockpit Gear Sets, Cybernetic Trackpad & Cursor, and each individual Scrubber HUD (Brightness, Volume, Screen Timeout, Media Seek, Scroll Scrub), with a **Hold to Apply to All** (`HOLD ↗`) universal mode latch.
- **Category Cruise HUD Deck & Vitals Task Hunter**: Modular 3-slot HUD deck (`Focused App Inspector`, `Screen Time & 24h Hourly Timeline`, `System Vitals` with `BATTERY` / `SYSTEM` / `VITALS` / `CHART` sub-views, `Alerts & Toast Firewall`, and `App Widget Slot`) with a built-in **Vitals Task Hunter** (`[HUNT ▸]`) to inspect and force-stop background CPU/wakelock culprits, resident RAM vs. cold zRAM Swap separation, and `1H`–`30D` history charts.
- **18 Scrubber HUD Styles & Action Signature HUDs**: Categorized HUD style selector (`Action Signature HUD`, `Alpha-Shade HUDs`, `Modern Minimal HUDs`, `Circular Orbital HUDs`, `Rectangular & Bar HUDs`, plus `Interactive Timeline Scrubber Card`) with long-press live preview (`HOLD ↗`) and 1:1 hardware screenshot blur.
- **Cybernetic Trackpad**: Floating cursor navigation with customizable acceleration and haptics, robot-arm macro buttons, and polished chassis geometry (including the **Glass** style). Macro repeat modes (`1x`, `2x`, `5x`, `∞ Loop`) in the Bot Macro Editor are completely unlocked for all users, with seamless dual-flank cursor handoff and universal hardware key emergency cancel.
- **Master Cloak Quick Settings Tile**: Lightspeed's single Quick Settings tile. Tap to cloak or re-arm everything; long-press to choose other accessibility services to switch off alongside it. Expanded 8-item checklist supports stopping/restarting `Shizuku-Next` and `Shevery` (with auth token support), pausing Shizuku-Next Watchdog, suspending Sonic Deck audio loopback, and optionally resetting Overdrive Refresh Rate while cloaked for conflict-free banking app stealth.
- **Vista Deck**: Unified brightness, display optics, and hardware telemetry inside a 3-accordion modal (`Brightness and Beyond`, `Optics & Eye Care`, and `Overdrive Hz & Telemetry HUD`), alongside the standalone **Astrogation Airlock** accordion on the HUD Strip. Includes hardware-adaptive refresh rate targeting (`Adaptive` floor unlocking down to 10–24Hz video vs. `Locked` peak Hz, plus Transsion/XOS 144Hz uncap) and a per-app draggable `FPS · CPU · TEMP · RAM · BAT · WATT` micro-visor. Built into the 13-Theme Command Domain with interactive Blueprint wireframe reordering.
- **Sonic Deck**: Per-app volume mixer, multi-channel hardware routing, and 48 kHz neural voice isolation & background muffler (`libsonicdsp.so`) with `MAX`, `Custom`, and user-saved acoustic profiles. Built into the 13-Theme Command Domain with interactive Blueprint wireframe reordering.
- **Bottom Sensor Area**: Secondary edge gesture zone mirrored at the bottom edge with configurable span, thickness, offset, sensitivity, stealth idle glow, and full gesture action matrix.
- **Circle to Search / Screen Assist**: Direct gesture mapping to trigger Google Circle to Search or your default Assistant / Screen context tool.
- **Astrogation Airlock & Target Apps Pickers**: The 5-second mindful pause shows both App Time and Sector Time (total time today in that app's category), and both target-app pickers include a top collapsible `▸ SELECTED APPS (N)` summary accordion and an interactive `A–Z` alphabet fast-scroll rail.

<a id="8-v141-highlights"></a>
### 8. Languages, HUD Widgets & Day-1 Polish

<sup><a href="#index">[↑ Return to Index]</a></sup>

- **Multi-Language (`EN`, `PT-BR`, `ES`, `AR`, `RU`) & Decoupled RTL**: Lightspeed ships in English, Brazilian Portuguese, neutral Latin American Spanish, Modern Standard Arabic, and Russian, plus an independent **RTL / Left-Handed Layout** toggle that mirrors UI panels while keeping edge overlays anchored to their physical screen edges. Switching is 100% offline and instant — no restart, no downloads.
- **Real-World Bilingual Mode**: Pick a Primary and a Secondary language and Lightspeed shows both on main titles, accordion headers, and section headers (never on compact buttons, chips, or sliders). It pairs with the vocabulary modes, including a distinct **Lore + Plain** vocabulary pairing (Space Lore terms with plain-language clarification).
- **2-Axis Guidebook Switcher**: Long-press the **Guidebook icon**, then scrub **horizontally** for the vocabulary mode or **vertically** for the real-world language (Bilingual, `EN`, `PT`, `ES`, `AR`, `RU`). Languages are shown as neutral code badges, without flags. A matching language slider and Primary / Secondary pair editor live at the top of the Guidebook.
- **Category Cruise HUD Widgets**: **Screen Time** progress gauges with an **Ignore Apps** list, **Battery & System**, **Privacy**, and an interactive App Widget slot. The **Next Calendar Event** countdown is strictly opt-in and 100% offline: it reads your on-device calendar only after you grant `READ_CALENDAR`, and you can choose All, Work, Personal, or individual calendars.
- **System Vitals / Culprit Hunter Explainers**: Built-in explainers help you read the `BATTERY`, `SYSTEM`, `VITALS`, and `CHART` views and use `[HUNT ▸]` to find the CPU/wakelock culprits draining your battery.
- **Polished Day-1 Experience**: Material 3 controls, Hybrid blur defaults, **Signature HUDs** as the default style on every scrubber (Volume, Brightness, Screen Timeout, Media, Scroll), and a cleaner two-card **Arm Lightspeed Core** setup with the extra help folded into compact expandable rows. Existing installs are never modified by the new defaults.

<a id="9-v15-v16-highlights"></a>
### 9. Search Hub, Culprit Hunter, Touch Lock & Live Sync

<sup><a href="#index">[↑ Return to Index]</a></sup>

- **Search Hub**: Unified 100% offline command palette for instant app, shortcut, contact, calculator, and custom search-engine lookup, paired with built-in **Agenda**, **Tasks / Habits / Reminders**, and **Markdown Notes & Scratchpad** tabs.
- **Culprit Hunter + Safe Cache Cleaner**: Built-in live CPU/wakelock process inspector (`[HUNT ▸]`) paired with a safe, non-destructive cache cleaner to reclaim storage and tame background battery drain.
- **Refueling Bay & App Touch Lock**: Ambient OLED charging dashboard with live wattage/thermal telemetry and burn-in drift, plus system-wide **App Touch Lock** (assignable across gestures, Gear Sets, and Vista Deck) reusing Refueling Bay's exact OLED screen dimming and borderless interlocking-gears unlock gesture over games, videos, and readers.
- **Live Sync & Auto-Backup (SAF)**: 100% offline, zero-`INTERNET` single-device auto-backup and multi-device live sync for Notes, Actions, Screen Time, and granular Config Vault slices via any local, SD, Syncthing, Nextcloud, Koofr, or WebDAV SAF folder — with fleet-synced modular trigger toggles (App & Hub Open, Screen Unlock, Instant Push, and Live Folder Watcher).
- **Browser / PWA Airlock Rules**: Domain- and PWA-aware **Astrogation Airlock** guarding alongside rolling 24h/daily window tracking, pause countdowns, and synced Screen Time insights.

<a id="10-v162-highlights"></a>
### 10. 4-Chapter Guidebook & Unified Controls

<sup><a href="#index">[↑ Return to Index]</a></sup>

- **4-Chapter Swipeable Guidebook:** **Launch**, **Gestures**, **Decks**, and **System** with **Basics / Intermediate / Master** tiers, an integrated slim search bar + native tap/drag flyout menu (handedness-aligned with RTL), device-frame vector illustrations paused off-screen, and return-to-Guidebook session memory.
- **Overscroll, Quick-Hop & My Lists:** Top/Bottom Category Cruise overscroll slots in Category Cruise's Edit Panel (**Cruise** tab), Central Command Quick-Hop dropdown targets in Flight Control Deck, reusable **My Lists** inside the Action Selection Menu, and a 3-tab Search Hub (**Agenda**, **Tasks**, **Notes** + search bar).
- **Deflectors, Blueprints & Polish:** Grouped gesture accordions (`22`/`44` flank, `12` Top, `14` Bottom, `8` Volume, `2` Back-Tap), Temporary Action-Swap, smoother Rope Split transitions, full collapsed-state blueprint resets (including Sonic & Vista Decks), balanced 3-tab Refueling Studio, and clean Welcome Aboard hero pills.

---

<a id="permissions-elevated-capabilities"></a>
## 🔐 Permissions & Elevated Capabilities

<sup><a href="#index">[↑ Return to Index]</a></sup>

Lightspeed is designed to work as a **complete, first-class gesture launcher and overlay workspace using Android's Accessibility Service alone** (alongside standard user-granted permissions like **Modify System Settings**). Core navigation, **Category Cruise**, **Cockpit Gear Sets**, **HUD Strip**, **Deflectors**, **Cybernetic Trackpad & Bot Macros**, **Vista Deck** (brightness, extra dim, smart pixels, display refresh rate, and per-app telemetry HUD), **Astrogation Airlock**, and **Space Pods** all work without Shizuku.

For users who want deeper OS-level integration, **Shizuku** acts as an optional power-user multiplier—and many system toggles (such as **Master Cloak**, **Eye Care**, **Edge Back Gesture Suppression**, and **Face Auto-Rotate**) also work permanently without Shizuku running if `WRITE_SECURE_SETTINGS` is granted once via ADB or Shizuku.

### Accessibility Service

The Accessibility Service is the foundation of Lightspeed's gesture and overlay architecture. It allows Lightspeed to detect gestures across the screen, perform global navigation actions (**Back, Home, Recents, Notifications, Quick Settings, Split Screen, Screenshots, Lock Screen**), render zero-latency overlay workspaces (**Category Cruise, Cockpit, Vista Deck, Telemetry HUD, Cybernetic Trackpad**), and maintain gesture responsiveness while other applications are in the foreground.

### Shizuku (Optional Power-User Multiplier)

**Shizuku** is optional but recommended for users who want elevated Android shell capabilities without root.

When active, Shizuku unlocks additional system-level features:

- **Previous App Switching** — Switch directly between recent applications without passing through the launcher's **recent apps menu**.
- **Graceful Task Closer** — Close the active application through a graceful task-removal mechanism rather than relying on the OEM's recent-apps gesture. This distinction matters on heavily customized Android systems where swiping an application away from the recent apps menu may be interpreted as a **force stop**. Graceful Task Closer is intended to avoid that behavior where possible, which can be particularly useful for applications such as Termux that may otherwise be disrupted by aggressive OEM task-management behavior. The implementation is still **not 100% bulletproof against OEM task killing or other system-level process management**.
- **Split Screen & Pop-Up Windows** — Launch supported applications into split-screen or floating pop-up windows. Split screen and pop-up features are tested on Infinix XOS 16 and behavior may vary by device; OEM-specific pop-ups are not supported.
- **Lightspeed First-Time Onboarding** — Assist with enabling Lightspeed's Accessibility Service and completing its initial setup without requiring the user to manually navigate through multiple Android settings screens.
- **Action Selection Menu App Discovery** — Deep activities and "create shortcut" entries are discovered without Shizuku. Home-screen launcher shortcuts and dynamic app shortcuts are normally only exposed by Android to the default launcher, so Lightspeed asks Android directly first and uses Shizuku to fill the gap.

### User-Granted Permissions

Most of Lightspeed's permissions do not require additional interaction from the user. The permissions that require user action are primarily tied to specific features:

- **Modify System Settings** — Required when using Lightspeed to modify settings such as **screen brightness** or **screen timeout**.
- **Notification Listener** — Required when enabling **Info Beacons** features that depend on notification access, such as media playback or download-progress information.
- **Ignore Battery Optimizations** — Used for Lightspeed's battery-management and watchdog functionality where supported.
- **Post Notifications** — Used for notification-based status and controls, including the ability to toggle the **DEFLECTORS** and Lightspeed as a whole.
- **Usage Access** — Required for **Screen Time** HUD widgets and the Astrogation Airlock's App Time / Sector Time.
- **Calendar (`READ_CALENDAR`)** — **Strictly opt-in.** Only requested if you enable the **Next Calendar Event** countdown. Events are read locally on your device and never leave it.
- **Call Phone** — Requested for direct contact calling via Home Screen launcher shortcuts; if not granted, Lightspeed dials through the Shizuku shell instead.

### Other Permissions

The following permissions are declared by Lightspeed but do not require a separate user-granted permission prompt under normal Android permission handling:

- **Query All Packages** — Allows Lightspeed to discover installed applications for **Category Cruise**, the **Action Selection Menu**, and related app-launching functionality.
- **Vibrate** — Provides haptic feedback throughout the interface.
- **Internet** — **Not declared.** Lightspeed has no `android.permission.INTERNET` permission and therefore has no network access through the standard Android networking APIs.
- **Write Secure Settings** — Used for camera auto-rotate. It's a protected permission, so it must be granted through Shizuku or ADB.
- **Wake Lock** — Used by Back-Tap (only in Screen Off or Always scope) and for brief 3-second screen wake-ups by Power Button Remapping and the Refueling Bay.

---

<a id="external-automation"></a>
## ⚡ External Automation

<sup><a href="#index">[↑ Return to Index]</a></sup>

Lightspeed supports external automation via broadcast intents (Tasker, MacroDroid and similar apps, via broadcast intents).

### Opt-In Setting
External automation is disabled by default. To allow external apps and ADB to send commands, enable the toggle:
- **Central Command → Flight Control Deck → External Automation**

### Supported Broadcast Actions
- `com.sbf.lightspeed.action.TOGGLE_FLIGHT_MODE`
- `com.sbf.lightspeed.action.SET_FLIGHT_MODE`
- `com.sbf.lightspeed.action.TOGGLE_DEFLECTORS`
- `com.sbf.lightspeed.action.TOGGLE_LEFT_DEFLECTOR`
- `com.sbf.lightspeed.action.TOGGLE_RIGHT_DEFLECTOR`
- `com.sbf.lightspeed.action.SET_DEFLECTOR`
- `com.sbf.lightspeed.action.GRAVITY_OVERRIDE_360`
- `com.sbf.lightspeed.action.TOGGLE_AUTO_ROTATE`
- `com.sbf.lightspeed.action.RESET_GRAVITY`
- `com.sbf.lightspeed.ACTION_STEALTH_CLOAK`

---

<a id="bad-state-recovery"></a>
## 🆘 SOS &amp; Troubleshooting (Reset System Overrides)

<sup><a href="#index">[↑ Return to Index]</a></sup>

> [!IMPORTANT]
> **Only run the commands for settings you changed.** If a display or input override leaves your device in an awkward state (or after uninstalling Lightspeed while overrides were active), run the matching command below from a computer via `adb`, or directly from Shizuku's terminal if the screen is still usable.

### ⚡ Most Common Fixes (Display Scale &amp; Blank Screen)
```bash
# Reset Display Density (DPI) & Font Scale
adb shell wm density reset
adb shell settings put system font_scale 1.0

# Wake hardware-blanked display panel
adb shell cmd display power-on 0

# Reset global animation scales
adb shell settings put global window_animation_scale 1.0
adb shell settings put global transition_animation_scale 1.0
adb shell settings put global animator_duration_scale 1.0
```

<details>
<summary><strong>📺 Refresh Rate, Brightness, Timeout, Eye Care &amp; Freeform</strong></summary>

```bash
# Display Refresh Rate Overdrive & Transsion 144Hz Uncap
adb shell settings delete system peak_refresh_rate
adb shell settings delete system min_refresh_rate
adb shell settings delete system user_refresh_rate
adb shell settings put system tran_refresh_mode 0
adb shell device_config delete display_manager peak_refresh_rate_default

# Brightness & Auto-Brightness (Android 14+ & legacy)
adb shell cmd display reset-brightness-configuration
adb shell settings put system screen_brightness 128
adb shell settings put system screen_brightness_mode 1

# Screen Timeout & Stay Awake (typical defaults)
adb shell settings put system screen_off_timeout 60000
adb shell settings put global stay_on_while_plugged_in 0

# Vista Deck Eye Care (Extra Dim & Night Light)
adb shell settings put secure reduce_bright_colors_activated 0
adb shell settings put secure night_display_activated 0
adb shell settings put system blue_light_filter 0

# Freeform Windows (typical defaults)
adb shell settings put global enable_freeform_support 0
adb shell settings put global force_resizable_activities 0
```

</details>

<details>
<summary><strong>👆 Gestures, Power Key, Orientation &amp; Touch Latency</strong></summary>

```bash
# Power Button Long-Press Takeover
adb shell settings delete global power_button_long_press

# Native Edge Back Gesture Insets
adb shell settings put secure back_gesture_inset_scale_left 1.0
adb shell settings put secure back_gesture_inset_scale_right 1.0

# System Touch Long-Press Timeout (typical default)
adb shell settings put secure long_press_timeout 400

# Auto-Rotate, Fixed Rotation & Face-Oriented Rotate
adb shell settings put system accelerometer_rotation 1
adb shell settings put system user_rotation 0
adb shell settings put secure camera_autorotate 0
```

</details>

<details>
<summary><strong>🔐 Master Cloak, Power, DND &amp; Sonic Deck Audio</strong></summary>

```bash
# Developer Options & USB Debugging (Master Cloak)
adb shell settings put global development_settings_enabled 1
adb shell settings put global adb_enabled 1

# Battery Saver Constants (Core Cooling Tuner) & Do Not Disturb
adb shell settings delete global battery_saver_constants
adb shell settings put global zen_mode 0

# Multi-Audio Focus & Transsion Zero-Sound App List
adb shell settings put system multi_audio_focus_enabled 0
adb shell settings put global multi_audio_focus_enabled 0
adb shell settings delete global audio.zerosound.applist

# Non-Ducking Audio AppOps (replace <pkg> with package name)
adb shell cmd appops set <pkg> TAKE_AUDIO_FOCUS default
adb shell cmd appops set <pkg> CONTROL_AUDIO default
adb shell cmd appops set <pkg> CONTROL_AUDIO_PARTIAL default
adb shell dumpsys deviceidle whitelist -<pkg>
```

</details>

---

<a id="architecture-ai-notice"></a>
## 🛠️ Architecture & AI Development Notice

<sup><a href="#index">[↑ Return to Index]</a></sup>

Lightspeed is built as a modular Android application, with its gesture system, configuration interface, action mapping, watchdogs, and experimental features separated into distinct components.

The project goes through regular cycles of implementation, testing, and refactoring. As part of that process, source files exceeding **400 lines** and **750 lines** are used as smoke detectors. They flag components that may be carrying too many responsibilities and put them on the list for the next refactoring cycle. They are not strict limits, and size alone never decides a split: the responsibilities a file carries decide whether and how it is divided.

### AI-Assisted Development

Lightspeed has been developed with substantial assistance from modern AI tools. This is deliberately documented here for transparency.

Different models are used for different parts of the development process:

- **High-capacity reasoning models (Gemini Pro & Claude Sonnet tiers)** — primarily used for **refactoring audits, feature architecture, and multi-system planning**, helping analyze the structure of the project and design clean modular boundaries.
- **Fast execution models (Gemini Flash tier)** — primarily used for **surgical implementation, UI polish, and targeted bug fixes** guided by the architectural plan.

This is not intended to suggest that AI independently designed or developed Lightspeed. The architecture, requirements, priorities, testing decisions, and final direction remain driven by the project's creator.

The creator does not necessarily consider themselves a traditional developer. Lightspeed began with a **dream, a need, and a perceived gap in the Android community**: a source-available tool that could provide a different approach to system-wide gestures, navigation, customization, and Android automation.

AI made it possible to turn that idea into a functioning project while making the process of learning, experimenting, refactoring, and iterating considerably more accessible.

The use of AI is therefore part of the project's development story, not something being hidden or presented as conventional software-development experience. The resulting source code remains the final authority on what Lightspeed actually does, and real-device testing remains essential—particularly for Android accessibility behavior, OEM-specific system implementations, battery management, task handling, and other areas where behavior can vary significantly between devices.

The project continues to go through regular refactoring cycles as features are added and the codebase evolves. The intention is not simply to make Lightspeed work, but to keep its implementation understandable and maintainable as it grows.

### Tested Devices

**Primary Test Fleet** (daily real-device testing across updates):

- **Infinix Note 50s 5G+ (Global)** — a highly modified mid-range Chinese OEM with aggressive battery management. Dimensity 7300 Ultimate, 8 GB RAM, Android 16.
- **Samsung Galaxy A24** — a mid-range device running One UI 9. Helio G99, 6 GB RAM, Android 17.
- **Lenovo Tab One (aka Lenovo Tab K9)** — an entry-level, near-stock OEM tablet. Helio G85, 4 GB RAM, Android 15.
- **TCL NXTPAPER 11 Plus** — a budget or low-midrange, near-stock OEM tablet. Helio G100, 8 GB RAM, Android 15.

**Lightly / Smoke-Tested Devices** (verified install and core gestures; not tested on every daily build):

- **Huawei Nova 3i** — legacy device running **EMUI 9** (Android 9).
- **Tecno Spark Go 1** — entry-level **64-bit** device (`arm64-v8a`) running **Android 14 (Go Edition)**.

---

<a id="community-support-policy"></a>
## 💬 Community, Issues & Support Policy

<sup><a href="#index">[↑ Return to Index]</a></sup>

Because of a demanding offline profession, **there is no real-time chat support (Discord/Telegram). Official discussion lives on [XDA Forums](https://xdaforums.com/t/4804419/) (with secondary community posts on Reddit & YouTube); Reddit comments/DMs are not monitored for ongoing technical triage.**

All communication, bug reporting, and regression tracking are handled strictly asynchronously via **GitHub Issues**:
- Tracking reproducible **bugs and hardware edge cases**.
- Catching **regressions** across Android OEM distributions.
- Submitting crash logs captured via the built-in crash logger in Central Command.

Feature suggestions will be cataloged into the development backlog for future milestone deployment rather than immediate release.

---

<a id="free-supporter-model"></a>
## 💙 Free & Supporter Longevity Model

<sup><a href="#index">[↑ Return to Index]</a></sup>

[![Buy Me A Coffee](https://img.shields.io/badge/Buy_Me_A_Coffee-Lightspeed_∞-FFDD00?style=for-the-badge&logo=buy-me-a-coffee&logoColor=black)](https://buymeacoffee.com/sbflabs/e/579114)

The vast majority of Lightspeed is and will remain free forever. Core gesture navigation, app launching, deflectors, system overrides, and backup reliability have zero paywalls.

The **Lightspeed Infinity** tier is a **$5** one-time lifetime unlock on [Buy Me a Coffee](https://buymeacoffee.com/sbflabs/e/579114) (no Buy Me a Coffee account required — **Cards &amp; Google Pay** supported) designed as a voluntary thank-you incentive for supporters. It uses a **server-free offline RSA key**: zero accounts, zero servers, and zero `INTERNET` permission. Supporters also receive a free Google Play code if/when Lightspeed launches there. Core gesture navigation, app launching, deflectors, system overrides, and backups stay free forever; Infinity unlocks cosmetic perks, the 10 extra optical themes (3 are free), custom reticle collimators, Multi-Device Live SAF Sync, and unlimited Cockpit Gear sets (free users get 2; includes a 7-day offline trial — if a trial ends, SAF files, custom themes, and extra Gear Sets remain safely saved on-device). If Lightspeed helps your workflow, starring the repo and sharing/upvoting the original posts on XDA, Reddit, or YouTube helps just as much.

---

<a id="license-credits"></a>
## 📄 License & Credits

<sup><a href="#index">[↑ Return to Index]</a></sup>

- **License**: Source-available for personal, non-commercial use. See [LICENSE](LICENSE).
- **Credits & Inspirations**: Open public iteration thanks to independent builders including **Hari Prabhu (`@hari161008`)**, **`@thejaustin` (`Shizuku+ / ShizukuPlus`)**, and **MiXplorer**. Full third-party acknowledgments and permissive license notices (including Shizuku API MIT) live in [CREDITS.md](CREDITS.md).
