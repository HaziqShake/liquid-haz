# Liquid Navbar

A platform-adaptive Liquid Glass tab bar built in **Expo SDK 54 / React Native 0.81.5**. Android uses the custom floating pill with real backdrop blur and coherent AGSL refraction via the `liquid-haz` package in `packages/liquid-haz`. iOS redirects to Apple's native `UITabBarController`, so iOS 26 supplies the real system Liquid Glass tab bar. The Android build also includes a GitHub Releases APK updater (`app-updater`).

> **Platform scope:** `LiquidTabs` is the public tab container. `LiquidTabs.android.tsx` renders the custom Android navbar, while `LiquidTabs.ios.tsx` renders React Navigation's native bottom tab navigator backed by `UITabBarController`. On Android API 33+, the full hardware `RenderNode` + AGSL shader runs. Below API 33, the Android bar falls back to `expo-blur` with a translucent active pill. The iOS Liquid Glass appearance requires iOS 26 and a build made with Xcode 26 or above. Older iOS versions receive Apple's older native tab bar appearance.

## Features

- **iOS Native-Tab Redirect (`LiquidTabs`)** - One shared tab definition carries the label, Android icon component, iOS SF Symbol names and optional badge. Android renders the selected screen with the custom `LiquidNavbar` over it. iOS passes the screens to Apple's native tab controller, with native selection, minimisation on scroll, accessibility behaviour and system Liquid Glass on iOS 26. Android glass settings do not alter the iOS system bar.
- **Real Backdrop Refraction (`GlassView`)** — Captures a single shared **half-resolution (`2×`)** horizontal strip behind the navbar (`SharedBackdrop`, `24dp` margin, `16dp` height-bucketed, clipped to strip bounds) while hiding the navbar root so both the bar and the lifted lens refract the live **background behind the navbar** (no `barBitmap`, no CPU Gaussian blur, zero recaptures while holding/dragging).
- **iOS 26 Liquid Glass Optics** — Clean single-sample capsule SDF rim refraction on the bar (**no chromatic aberration**), interior color vibrancy boost, ambient scene-accent caustic bounce, subtle 3D pill thickness bevel, and a continuous hairline Fresnel rim with dual-corner specular highlights (`EdgeLight`).
- **Build 29 `_UILiquidLensView` Lens** — Sleek lifted capsule (**`+16dp` expanded** ⇒ `72dp` tall / `+4dp` overhang; **`+18dp` shrunk** ⇒ `60dp` tall / `+5dp` overhang) with **GPU-accelerated blur** (`RenderEffect.createChainEffect(material, blur)`), circular-bevel refraction sampling the background behind the navbar, **dark-mode Fresnel hairline edge light + dual-corner specular sheen**, gentler touch-hold stretch (`4.5% / 5.2%` on smooth sine easing), `dragActive` gated strictly to active drags (`movedDistance >= 4`) so touches/taps never spike or overstretch, gated behind `HOLD_DELAY_MS = 150ms` (zero tap zoom), zero JS re-renders on lift/release, and Build 21–22 adaptive contrast floor (`0.28` dark / `0.42` light).
- **Lite Mode (Opaque)** — Switchable between **Liquid Glass** and **Lite (Opaque)** in Settings. Lite mode unmounts all `<GlassView>`, `<BlurView>`, and SVG glow/rim layers, renders an opaque dark/light bar and cleanly sized opaque lifted lens (no Android `elevation` scaling bug), and keeps identical gesture physics, `HOLD_DELAY_MS = 150` (zero tap zoom), spring-lag squash & stretch, and **`1.16×` subtle icon zoom**.
- **UIKit-Measured Gestures & Motion** — `Gesture.Exclusive(pan, tap)` uses measured iOS 27 springs (`TRAVEL`, `DRAG_FOLLOW` at `ω=24, ζ=0.78`, `LIFT_RISE/FALL`, `PLATTER_RETURN`, `BAR_PRESS`, `GLOW_RISE/FALL`), release selecting the tab nearest the finger, asymmetric squish-and-stretch on glides/holds, and continuous **spring-lag drag deformation** (`fingerPos - dropletPos`, proportional to real drag speed — slow ~`1.08×`, fast whip ~`1.42× / 0.71×`, with natural momentum bulge on sudden stops and **no corner squish** at bar ends).
- **Apple-Faithful Optics** — Dark mode preserves the Apple Music–style translucent pill (`+0.15` white); light mode uses the measured iOS 27 `liquidPill27` wash (`sat=2.05, scale=0.45, offset=0.50`) + crisp dark outline + soft darkening platter (`rgba(0,0,0,0.125)`).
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
- [packages/liquid-haz/src/LiquidTabs/](packages/liquid-haz/src/LiquidTabs/) - Platform redirect and shared tab API. iOS uses Apple's native tab controller. Android and the default fallback use the custom liquid glass navbar.
- [packages/liquid-haz/src/LiquidNavbar.tsx](packages/liquid-haz/src/LiquidNavbar.tsx) - Android floating pill navbar, droplet physics/gestures, opacity-crossfade icons/labels, and Fresnel `EdgeLight`.
- [src/components/SettingsSheet.tsx](src/components/SettingsSheet.tsx) — Controls for Blur, Refraction, Edge light, Veil, Mode, Background, and update checks.
- [packages/liquid-haz/src/settings.ts](packages/liquid-haz/src/settings.ts) - Settings types and defaults.
- [src/data/backgrounds.ts](src/data/backgrounds.ts) — 8 curated portrait environments (`Aurora`, `Light UI`, `OLED`, `Feed`, `Neon`, `Alpine`, `Prism`, `Coast`) covering every lighting & refraction test case.
- [src/updates/](src/updates/) — GitHub Release checker, `useAppUpdate` state machine, and `UpdateModal`.
- [packages/liquid-haz/](packages/liquid-haz/) - Publishable npm package containing the component, settings and Android Expo native module (`GlassView.kt`, `SharedBackdrop.kt`, `LiquidGlassRefractionModule.kt`). GPL-3.0-only (displacement model adapted from Anivio / `react-native-liquid-glassmorphism`).
- [modules/app-updater/](modules/app-updater/) — Local Expo native module (`AppUpdaterModule.kt`, `FileProvider` manifest/paths) for in-place APK installs.
- [plugins/withReleaseSigning.js](plugins/withReleaseSigning.js) — Expo config plugin enforcing release keystore signing for in-place upgrades.

## CI / Build

- [`.github/workflows/android-apk.yml`](.github/workflows/android-apk.yml) — Runs `npm ci`, `npx expo prebuild --platform android --clean`, restores the release keystore from GitHub Secrets, builds `arm64-v8a` release APK, verifies `REQUEST_INSTALL_PACKAGES`, `appupdater.fileprovider`, and the signing fingerprint via `aapt2`/`apksigner`, and publishes a `build-<versionCode>` release with `.sha256`.
- [`.github/workflows/screenshot.yml`](.github/workflows/screenshot.yml) — Manual `x86_64` emulator smoke-test workflow.

## npm package

The reusable component lives in [packages/liquid-haz](packages/liquid-haz/README.md). The demo app consumes it through a local `file:packages/liquid-haz` dependency, so the demo and the published package use the same source.
