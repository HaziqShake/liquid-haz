# Liquid Navbar

An iOS 26–inspired Liquid Glass floating pill tab bar built in **Expo SDK 54 / React Native 0.81.5**, featuring real backdrop blur and coherent AGSL refraction via a custom Android native module (`liquid-glass-refraction`) plus a built-in GitHub Releases APK updater (`app-updater`).

> **Platform scope:** Both custom native modules (`liquid-glass-refraction` and `app-updater`) are Android-only. On Android API 33+, the full hardware `RenderNode` + AGSL shader runs; below API 33, the bar falls back to `expo-blur` with a translucent active pill.

## Features

- **Real Backdrop Refraction (`GlassView`)** — Captures a single shared **native-resolution (`1×`)** horizontal strip behind the navbar (`SharedBackdrop`, `20dp` margin, `16dp` height-bucketed, clipped to strip bounds) while hiding the navbar root so the bar never refracts itself. The lifted droplet lens samples a separate `barBitmap` strip (`captureBarStripIfNeeded`) containing the crisp `1×` background plus a **division-free 3-pass separable Gaussian-blurred** synthetic pill and native-resolution hairline rim (no icons/labels), mapped using the lens's live `scaleX`/`scaleY` transform (`visualRectInRoot`) so both the navbar pill and the overhanging background align `1:1` with zero stretching.
- **iOS 26 Liquid Glass Optics** — Clean single-sample capsule SDF rim refraction (**no chromatic aberration**), interior color vibrancy boost, ambient scene-accent caustic bounce, subtle 3D pill thickness bevel, and a continuous hairline Fresnel rim with dual-corner specular highlights (`EdgeLight`).
- **Optimized Rendering** — Hidden resting droplet (`alpha == 0`) completely skips strip expansion, `barBitmap` rebuilds, Gaussian blur, pixel hashing, and `onDraw`. `SharedBackdrop` uses Q16 ceiling-reciprocal fixed-point box blur (zero integer divisions in inner loops), `GlassView` caches display density and cuts texture fetches (`3× → 1×` droplet, `4× → 2×` bar), and static frames skip all capture/repaint work via the 6×5 pixel hash.
- **Build 25 `_UILiquidLensView` Model** — Enlarged additive lens scaled proportionally to bar height (**`+32dp` expanded** ⇒ `88dp` tall / `+12dp` overhang; **`+22dp` shrunk** ⇒ `64dp` tall / `+7dp` overhang), gated behind `HOLD_DELAY_MS = 150ms` (skipped immediately on drag start) so quick tab-switch taps have zero bar/droplet/icon zoom; `0.25s` critically damped rise, independent `0.40s` platter return, whole-bar press growth (`+14.58dp`) + `+11/255` brightening, `93dp` soft white radial touch glow (expands `3×` on release), and dual complementary icon layers: unselected `1.0×` glyphs outside and active **`1.16×` magnified** glyphs clipped strictly inside the lifted lens capsule.
- **Lite Mode (Opaque)** — Switchable between **Liquid Glass** and **Lite (Opaque)** in Settings. Lite mode unmounts all `<GlassView>`, `<BlurView>`, and SVG glow/rim layers for zero blur/refraction cost while keeping the exact same gesture physics, hold delay, spring-lag squash & stretch, opaque elevated lens, and **`1.16×` subtle icon zoom**.
- **UIKit-Measured Gestures & Motion** — `Gesture.Exclusive(pan, tap)` uses measured iOS 27 springs (`TRAVEL`, `DRAG_FOLLOW` at `ω=24, ζ=0.78`, `LIFT_RISE/FALL`, `PLATTER_RETURN`, `BAR_PRESS`, `GLOW_RISE/FALL`), release selecting the tab nearest the finger, asymmetric squish-and-stretch on glides/holds, and continuous **spring-lag drag deformation** (`fingerPos - dropletPos`, proportional to real drag speed — slow ~`1.08×`, fast whip ~`1.42× / 0.71×`, with natural momentum bulge on sudden stops and **no corner squish** at bar ends).
- **Apple-Faithful Optics** — Dark mode preserves the Apple Music–style translucent pill (`+0.15` white); light mode uses the measured iOS 27 `liquidPill27` wash (`sat=2.05, scale=0.45, offset=0.50`) + crisp dark outline + soft darkening platter (`rgba(0,0,0,0.125)`). The lifted droplet lens uses `GlassLensBlend`'s circular-bevel displacement (`h=11.2dp`, smoothed `0.26` refraction scale), `0.5dp` dark inner ring (`0.30`), vertical-biased rim light (`22/255 + 40/255*|ny|`), `8dp` end-shade (`0.05`), softened contrast floor over `barBitmap` (`0.12` dark / `0.18` light), and an unclipped `4dp` lower soft shadow.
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
