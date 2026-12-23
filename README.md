# Liquid Navbar

An iOS 26–inspired Liquid Glass floating pill tab bar built in **Expo SDK 54 / React Native 0.81.5**, featuring real backdrop blur and coherent AGSL refraction via a custom Android native module (`liquid-glass-refraction`) plus a built-in GitHub Releases APK updater (`app-updater`).

> **Platform scope:** Both custom native modules (`liquid-glass-refraction` and `app-updater`) are Android-only. On Android API 33+, the full hardware `RenderNode` + AGSL shader runs; below API 33, the bar falls back to `expo-blur` with a translucent active pill.

## Features

- **Real Backdrop Refraction (`GlassView`)** — Captures a single shared half-resolution horizontal strip behind the navbar (`SharedBackdrop`, 16dp margin, 16dp height-bucketed) while hiding the navbar root so the glass never refracts itself. Renders through a hardware `RenderNode` with a blur-first `RenderEffect.createChainEffect(material, blur)` pipeline.
- **iOS 26 Liquid Glass Optics** — Coherent single-sample capsule SDF rim refraction (no rainbow fringe), interior color vibrancy boost, ambient scene-accent caustic bounce, subtle 3D pill thickness bevel, and a continuous hairline Fresnel rim with top-left and bottom-right specular highlights (`EdgeLight`).
- **Cached Rendering** — Uses a 6×5 sampled pixel hash and scale-free layout-rect dirty checking to skip unnecessary captures/repaints on static frames, and caches `RenderEffect` instances + synthetic blur scratch bitmaps to eliminate per-frame allocations.
- **Build 16+ Droplet & Icon Model** — Single front `IconRow` fixed above the droplet (`zIndex: 3` vs `2`). Icons never raise, never scale, and are never duplicated in the back strip capture. Active state fades continuously by proximity (`1 - |dropletPos - index|`) on the UI thread.
- **Gestures & Motion** — `Gesture.Exclusive(pan, tap)` handles relative dragging with mid-drag hover activation (`HOVER_THRESHOLD = 0.28`), a 150ms hold gate (`HOLD_SCALE = 1.4` uniform enlargement, clear crystal meniscus lens on hold), subtle water-like **slosh & settle** (`MAX_STRETCH = 0.08`, gentle volume-preserving bulge, landing ripple, and soft edge flattening), and `450ms` `Easing.out(Easing.exp)` glides that activate on landing.
- **Scroll to Shrink** — Scrolling down past 60px collapses labels and shrinks the bar (`64dp` → `50dp`); scrolling up expands it again.
- **In-App APK Updater (`app-updater`)** — Silent launch check and manual check in Settings against `build-<N>` GitHub Releases, resumable download with progress/cancel, size + streamed SHA-256 verification, unknown-sources permission flow, and `FileProvider` install intent (accepting both `file://` URIs and plain paths).

## Default Glass Parameters

| Setting | Default | Notes |
| --- | --- | --- |
| `barBlur` | `45` (`2.7dp`) | Blur-first chain radius (`barBlur * 0.06`) |
| `refractionStrength` | `0.65` | Rim refraction gate, caustic glow, and specular strength |
| `edgeLight` | `0.85` | Continuous Fresnel hairline + corner radial highlights |
| `legibilityVeil` | `0.16` | Light adaptive veil so scene colors glow through |
| `mode` | `'dark'` | Supports `dark` and `light` modes |

## Structure

- [App.tsx](App.tsx) — Loads Inter fonts and mounts `DemoScreen`.
- [src/screens/DemoScreen.tsx](src/screens/DemoScreen.tsx) — Scrolling demo cards, 9 backgrounds, `SettingsSheet`, and `UpdateModal`.
- [src/components/LiquidNavbar.tsx](src/components/LiquidNavbar.tsx) — Floating pill navbar, droplet physics/gestures, proximity icon fade, and Fresnel `EdgeLight`.
- [src/components/SettingsSheet.tsx](src/components/SettingsSheet.tsx) — Controls for Blur, Refraction, Edge light, Veil, Mode, Background, and update checks.
- [src/settings/settings.ts](src/settings/settings.ts) — Settings types and defaults.
- [src/data/backgrounds.ts](src/data/backgrounds.ts) — 9 portrait test photos with `accent` colors wired into the glass rim/caustic.
- [src/updates/](src/updates/) — GitHub Release checker, `useAppUpdate` state machine, and `UpdateModal`.
- [modules/liquid-glass-refraction/](modules/liquid-glass-refraction/) — Local Expo native module (`GlassView.kt`, `SharedBackdrop.kt`, `LiquidGlassRefractionModule.kt`). GPL-3.0 (displacement model adapted from Anivio / `react-native-liquid-glassmorphism`).
- [modules/app-updater/](modules/app-updater/) — Local Expo native module (`AppUpdaterModule.kt`, `FileProvider` manifest/paths) for in-place APK installs.
- [plugins/withReleaseSigning.js](plugins/withReleaseSigning.js) — Expo config plugin enforcing release keystore signing for in-place upgrades.

## CI / Build

- [`.github/workflows/android-apk.yml`](.github/workflows/android-apk.yml) — Runs `npm ci`, `npx expo prebuild --platform android --clean`, restores the release keystore from GitHub Secrets, builds `arm64-v8a` release APK, verifies `REQUEST_INSTALL_PACKAGES`, `appupdater.fileprovider`, and the signing fingerprint via `aapt2`/`apksigner`, and publishes a `build-<versionCode>` release with `.sha256`.
- [`.github/workflows/screenshot.yml`](.github/workflows/screenshot.yml) — Manual `x86_64` emulator smoke-test workflow.
