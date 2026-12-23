# Liquid Navbar

An iOS 26–inspired Liquid Glass floating pill tab bar built in **Expo SDK 54 / React Native 0.81.5**, featuring real backdrop blur and coherent AGSL refraction via a custom Android native module (`liquid-glass-refraction`) plus a built-in GitHub Releases APK updater (`app-updater`).

> **Platform scope:** Both custom native modules (`liquid-glass-refraction` and `app-updater`) are Android-only. On Android API 33+, the full hardware `RenderNode` + AGSL shader runs; below API 33, the bar falls back to `expo-blur` with a translucent active pill.

## Features

- **Real Backdrop Refraction (`GlassView`)** — Captures a single shared half-resolution horizontal strip behind the navbar (`SharedBackdrop`, 16dp margin, 16dp height-bucketed) while hiding the navbar root so the glass never refracts itself. Renders through a hardware `RenderNode` with a blur-first `RenderEffect.createChainEffect(material, blur)` pipeline.
- **iOS 26 Liquid Glass Optics** — Coherent single-sample capsule SDF rim refraction (no rainbow fringe), interior color vibrancy boost, ambient scene-accent caustic bounce, subtle 3D pill thickness bevel, and a continuous hairline Fresnel rim with top-left and bottom-right specular highlights (`EdgeLight`).
- **Cached Rendering** — Uses a 6×5 sampled pixel hash and scale-free layout-rect dirty checking to skip unnecessary captures/repaints on static frames, and caches `RenderEffect` instances + synthetic blur scratch bitmaps to eliminate per-frame allocations.
- **Build 20 Droplet & Icon Model** — Single front `IconRow` fixed above the droplet (`zIndex: 3` vs `2`). Icons + labels are vertically centered together in normal flex column flow (`26 + 2 + 14 = 42dp` in `64dp` expanded bar, `26dp` in `50dp` shrunk bar) and crossfade two plain static SVG/Text layers by proximity opacity on the UI thread (guaranteed dark glyphs in light mode on Android New Arch).
- **UIKit-Measured Gestures & Motion** — `Gesture.Exclusive(pan, tap)` uses spring constants measured from iOS 27 `UITabBarController` (Codename One `TabGlassMotion` / `TabGlassGesture`): selection travel (`omega=2π/0.4, zeta=0.85`), drag follow (`omega=32, zeta=0.903`) with release selecting the tab nearest the finger, whole-bar press growth (`1.028x`, `omega=17.63, zeta=0.593`), matching asymmetric X/Y squish-and-stretch on glides and hold-to-expand, plus continuous **velocity-proportional drag deformation** (`DRAG_MAX_X=0.22 / DRAG_MAX_Y=0.20`, `+32%` lift boost when held enlarged).
- **Apple-Faithful Light & Dark Mode** — Dark mode preserves the Apple Music–style translucent pill (`+0.15` white) over vibrant frosted glass; light mode uses the measured iOS 27 `liquidPill27` chroma-preserving luminance wash (`sat=2.05, scale=0.45, offset=0.50`), crisp dark perimeter hairline so it reads over white pages, a soft darkening active platter (`rgba(0,0,0,0.125)`), and luminous lift inside the held crystal lens so dark glyphs remain legible over dark scenes.
- **Scroll to Shrink** — Scrolling down past 60px collapses labels and shrinks the bar (`64dp` → `50dp`); scrolling up expands it again.
- **In-App APK Updater (`app-updater`)** — Silent launch check and manual check in Settings against `build-<N>` GitHub Releases, channel selector (`stable`/`beta`), ABI-aware APK selection, persisted ignore tag, top progress banner with release notes, size + streamed SHA-256 verification, unknown-sources permission flow, and `FileProvider` install intent.

## Default Glass Parameters

| Setting | Default | Notes |
| --- | --- | --- |
| `barBlur` | `45` (`2.7dp`) | Blur-first chain radius (`barBlur * 0.06`) |
| `refractionStrength` | `0.65` | Rim refraction gate, caustic glow, and specular strength |
| `edgeLight` | `0.85` | Continuous Fresnel hairline + corner radial highlights |
| `legibilityVeil` | `0.22` | Adaptive dark veil / light-mode `liquidPill27` wash strength |
| `mode` | `'dark'` | Supports `dark` and `light` modes |

## Structure

- [App.tsx](App.tsx) — Loads Inter fonts and mounts `DemoScreen`.
- [src/screens/DemoScreen.tsx](src/screens/DemoScreen.tsx) — Scrolling demo cards (dark/light adaptive), 8 all-environment backgrounds, `SettingsSheet`, and `UpdateModal`.
- [src/components/LiquidNavbar.tsx](src/components/LiquidNavbar.tsx) — Floating pill navbar, droplet physics/gestures, opacity-crossfade icons/labels, and Fresnel `EdgeLight`.
- [src/components/SettingsSheet.tsx](src/components/SettingsSheet.tsx) — Controls for Blur, Refraction, Edge light, Veil, Mode, Background, and update checks.
- [src/settings/settings.ts](src/settings/settings.ts) — Settings types and defaults.
- [src/data/backgrounds.ts](src/data/backgrounds.ts) — 8 curated portrait environments (`Aurora`, `Light UI`, `OLED`, `Feed`, `Neon`, `Alpine`, `Prism`, `Coast`) covering every lighting & refraction test case.
- [src/updates/](src/updates/) — GitHub Release checker, `useAppUpdate` state machine, and `UpdateModal`.
- [modules/liquid-glass-refraction/](modules/liquid-glass-refraction/) — Local Expo native module (`GlassView.kt`, `SharedBackdrop.kt`, `LiquidGlassRefractionModule.kt`). GPL-3.0 (displacement model adapted from Anivio / `react-native-liquid-glassmorphism`).
- [modules/app-updater/](modules/app-updater/) — Local Expo native module (`AppUpdaterModule.kt`, `FileProvider` manifest/paths) for in-place APK installs.
- [plugins/withReleaseSigning.js](plugins/withReleaseSigning.js) — Expo config plugin enforcing release keystore signing for in-place upgrades.

## CI / Build

- [`.github/workflows/android-apk.yml`](.github/workflows/android-apk.yml) — Runs `npm ci`, `npx expo prebuild --platform android --clean`, restores the release keystore from GitHub Secrets, builds `arm64-v8a` release APK, verifies `REQUEST_INSTALL_PACKAGES`, `appupdater.fileprovider`, and the signing fingerprint via `aapt2`/`apksigner`, and publishes a `build-<versionCode>` release with `.sha256`.
- [`.github/workflows/screenshot.yml`](.github/workflows/screenshot.yml) — Manual `x86_64` emulator smoke-test workflow.
