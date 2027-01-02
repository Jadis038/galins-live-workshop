<div align="center">

# Galina Live Workshop · Галин的实况工坊

[简体中文](README.md) | **English**

[![Release](https://img.shields.io/badge/Release-v3.9-007AFF?style=flat-square)](../../releases/latest)
[![Android](https://img.shields.io/badge/Android-5.0%2B%20(API%2021--36)-34C759?style=flat-square)](../../releases/latest)
[![License](https://img.shields.io/badge/License-GPL--3.0-5856D6?style=flat-square)](LICENSE)
[![Offline](https://img.shields.io/badge/100%25%20Offline-No%20Ads-FF375F?style=flat-square)](#)

**A lightweight, fully offline, free & ad-free Android Live Photo / Motion Photo maker and extractor.**  
Convert any video into brand-native Motion Photos with custom covers and trimming, or losslessly extract the full-resolution JPEG cover and embedded MP4 video from existing Live Photos.

**Author: Галин · App Icon: Ho Wing Own**  
**Developed with DeepSeek v4.1 Flash**

</div>

---

## Real-Device Screenshots

> Captured on **Samsung Galaxy S24 Ultra (SM-S9280 · Android 17 · 1440×3120)** running v3.9 with the Apple Liquid Glass UI.

| Home (Empty State) | Timeline & Cover Workbench | Liquid Glass Settings | Format Picker Dialog |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/01_home.png" width="210" alt="Home Screen" /> | <img src="docs/screenshots/02_editor.png" width="210" alt="Timeline & Cover Workbench" /> | <img src="docs/screenshots/03_settings.png" width="210" alt="Liquid Glass Settings" /> | <img src="docs/screenshots/04_format_picker.png" width="210" alt="Format Picker Dialog" /> |

---

## Key Features

### 1. Video → Live Photo / Motion Photo Export

- **Quick Import**: Tap the empty preview stage or the top-right **选视频 (Pick Video)** capsule to pick directly from the gallery (MP4 / MOV / MKV; H.264, H.265/HEVC, AV1, etc.).
- **Interactive Timeline & Precision Stepping**:
  - Drag the glass trim handles with **live cut-edge frame preview**;
  - Drag the middle of the selected range to pan while preserving length;
  - **Hold-to-repeat** `±1s / ±1 frame` stepping with subtle haptic feedback.
- **Clip Duration Presets**: **Full Video (default) / 3s / 5s / 10s** via a sliding glass segmented control. Selecting 3/5/10s caps the trim window (2.9/4.9/9.9s internally for container margin) so it can only be shortened, never exceeded.
- **Custom Cover Frame**:
  - Lock the current frame (**设为封面**) or upload a local cover image (**上传封面**);
  - Interactive top-left cover status badge showing lock time & rotation angle — **tap to jump back to locked cover, long-press to unlock**;
  - Rotate 90° and drag-crop with rule-of-thirds guides and live pixel dimension pill.
- **Quality / Cover / Audio Controls**:
  - Quality: **Original (source bitrate)** or **Low (~50% bitrate)**; no silent downscaling;
  - Cover Resolution: follows video by default, or **keep original image resolution** when using a custom image;
  - Audio: **Original / Mute / Custom Audio (experimental, with trim dialog)**.
- **Automatic Brand Detection + Manual Override**: Automatically detects device brand and writes the matching container format (OPPO/OnePlus/realme, vivo/iQOO, Xiaomi/Redmi/POCO, Samsung Galaxy, Honor/Huawei, Google Pixel/Sony Xperia/Meizu), with a custom high-contrast Liquid Glass format picker dialog to override manually.

### 2. Live Photo / Motion Photo Extractor

- Tap **选实况 (Pick Live)** to select an existing Live Photo and automatically inspect its container format;
- Losslessly extracts the **full-resolution cover JPEG** (byte-copy, zero recompression) and the **embedded MP4 video**;
- Saves both cleanly into `DCIM/LivePhoto/` inside a matching Apple Liquid Glass screen.

### 3. WYSIWYG Preview

- Tap **预览实况 (Preview)** to transcode the exact trim window with the same parameters used for export (falling back to lossless remux when needed) and play directly inside the optical preview stage.
- Tap **停止预览 (Stop)** or press Back anytime to stop.

### 4. Apple Liquid Glass UI & Performance

- Pure Android SDK optical rendering: 1/8-scale dual-pass blur, 1.04× background lensing, top specular sheen, inner bottom bounce reflection, and diagonal Fresnel rim highlights.
- **Media-Adaptive Ambient Backdrop**: Smoothly tints background light orbs to harmonize with the loaded video or cover.
- **120Hz-Friendly Optimizations**: O(1) `WeakReference` backdrop caching, cached gradient shaders, and reused `RectF` buffers minimize GC overhead during scrolling.
- **Edge-to-Edge Immersion & Smart Back Key**: Transparent status/navigation bars (Android 5.0–17); Back exits crop mode or stops preview before leaving the app.

### 5. In-App Updater

- Checks `version.json` on startup: **mirrors first by default** (`gh-proxy` / `ghfast` / `ghproxy` / `jsDelivr`), automatically prioritizing **GitHub direct when a VPN is active**.
- Prompts before downloading; long-press **导出实况 (Export)** anytime to check manually.

---

## Quick Start

1. Download `GalinaLiveWorkshop-v3.9.apk` (~0.8 MB) from [Releases](../../releases/latest).
2. Allow "Install unknown apps" and install.
3. Grant "All files access" when prompted for the smoothest gallery read/write compatibility.
4. Pick a video → trim & choose/crop your cover → tune inline settings → tap **导出实况** to save to `DCIM/LivePhoto/`.

---

## Compatibility Matrix

| Brand / Family | Format Details | Export | Extract |
| --- | --- | --- | --- |
| OPPO / OnePlus / realme | Big-endian EXIF `Oplus_8388608` + XMP + 190B OLive trailer | ✅ Verified | ✅ |
| vivo / iQOO | Big-endian EXIF + VCamera XMP + 460B `uuid` trailer | ✅ Verified | ✅ |
| Xiaomi / Redmi / POCO | Google Motion Photo XMP + MPF (legacy `MicroVideoOffset` also extracted) | ✅ Verified | ✅ |
| Samsung Galaxy | Google XMP + MPF + 92B SEF trailer (HEIC `mpvd` extracted too) | ✅ Verified (S24 Ultra) | ✅ |
| Honor / Huawei (native) | No XMP, 60B `LIVE_` trailer | ⚠️ Struct-verified | ✅ |
| Google Pixel / Sony Xperia | Google Motion Photo 1.0 | ✅ Standard | ✅ |
| Meizu Flyme | Google Motion Photo 1.0 (unverified on device) | ⚠️ Unverified | ⚠️ Unverified |
| nubia / RedMagic | No public spec or sample available | ❌ Unsupported | — |
| Apple single HEIC | iOS stores HEIC + separate MOV; no video inside single HEIC | — | Cover only |

> **WeChat Note**: When Android WeChat sends an iPhone/Huawei Live Photo as "Live + Original", it re-muxes it into OPPO's OLive container (`MotionPhotoOwner="oplus"`).

---

## Build from Source (No Gradle / AndroidX)

```powershell
# Requires JDK 17/21, Android SDK build-tools 36, and platform android-36
powershell -NoProfile -ExecutionPolicy Bypass -File build.ps1
# Output: build\LivePhotoStudio-<version>.apk
```

Runs `aapt2 compile/link` → `javac` → `d8` → `zipalign` → `apksigner` directly, automatically staging in an ASCII temp directory when the repo path contains non-ASCII characters.

---

## License & Disclaimer

Licensed under **GNU General Public License v3.0 (GPL-3.0)** — see [LICENSE](LICENSE).

- Unofficial open-source tool with **no affiliation** to OPPO, vivo, Xiaomi, Samsung, Honor, Huawei, Google, Sony, or Apple. Contains no proprietary code, SDKs, or keys.
- Use only on media you legally own. Provided "as is" without warranty; keep backups of important originals.
- **Privacy**: Zero ads, zero tracking, zero uploads. The only network call is checking `version.json` for updates.

---

## Changelog

- **v3.9 (2027-01-03)**: Zero-GC Liquid Glass rendering optimizations; custom high-contrast Liquid Glass format picker & audio trim dialogs; hold-to-repeat frame stepping; live trim-edge preview; haptic feedback; interactive cover lock badge (tap/long-press/rotation); smart Back key; fading scroll edge; verified on Samsung Galaxy S24 Ultra (Android 17); added bilingual README with real-device screenshots.
- **v3.8 (2026-12-28)**: Full Apple Liquid Glass UI & usability redesign; unified vector icons; sliding segmented controls; redesigned SplitActivity; fixed custom audio fallback message.
- **v3.7 (2026-12-07)**: Default mirror-first update checking & APK downloads; GitHub direct when VPN is detected.
- **v3.6 (2026-12-07)**: 3-state audio (Original / Mute / Custom experimental), bitrate-matched quality modes, keep-original-cover mode, direct gallery pickers, and Samsung/HEVC reliability fixes.

---

## Acknowledgements

- App Icon: **Ho Wing Own**
- Testing Support: 阿舍儿、对方正在输入…、猫沐恋风、无暇之人、野原新之助
- Free forever · Made by Галин
