---
name: liquid-glass
description: Build, tune, debug, port, or maintain the liquid-haz Liquid Glass tab bar. Use for Expo or React Native liquid glass navbars, AGSL backdrop refraction, the Android droplet or lifted lens, iOS native-tab redirect, glass tuning, gesture motion, Lite mode, fallbacks, performance, device verification, bare React Native or Kotlin ports, and liquid-haz package or demo maintenance.
---

# Liquid Glass

Use this skill to work on `liquid-haz` without reviving the failed designs that were already tested and rejected. Current code is the source of truth. Build history explains why the code looks the way it does, but old notes never override the current implementation.

## Baseline

- Build 29 is the completed Android liquid glass baseline.
- Build 30 adds the iOS native-tab redirect.
- `liquid-haz@0.1.0` is the published Expo package.
- Android renders the custom floating pill and lifted lens.
- iOS redirects to Apple's native `UITabBarController` through React Navigation native bottom tabs.
- The published Expo package source lives in `packages/liquid-haz`. The current demo also contains `src/components/LiquidNavbar.tsx` and `modules/liquid-glass-refraction/`, so check which copy a change targets and do not let the copies drift silently.
- A standalone Kotlin Compose app now lives in `kotlin-app/`. Kotlin Build 6 (`kotlin-build-6`, `versionCode = 6`, `1.0.5`) is its current recorded baseline, with RN-matched edge light, touch glow, veil, AGSL optics, lens-clipped `1.16x` icon magnification, and deferred screen switching on release.
- A reusable Kotlin/Compose Android library module lives in `packages/liquid-haz-kotlin/` (Gradle `.aar` configured for JitPack and `maven-publish`).
- The package is GPL-3.0-only. Preserve `LICENSE` and `NOTICE` attribution for the adapted displacement model.

## Source map

Read the relevant files before changing behaviour:

- `packages/liquid-haz/src/LiquidTabs/types.ts`: shared public tab and container types.
- `packages/liquid-haz/src/LiquidTabs/LiquidTabs.android.tsx`: Android entry point.
- `packages/liquid-haz/src/LiquidTabs/LiquidTabs.ios.tsx`: iOS native-tab redirect.
- `packages/liquid-haz/src/LiquidTabs/LiquidTabsCustom.tsx`: Android selected-screen rendering and custom navbar ownership.
- `packages/liquid-haz/src/LiquidNavbar.tsx`: Android geometry, layers, gestures, springs, deformation, edge light, Lite mode, and fallback UI.
- `packages/liquid-haz/src/settings.ts`: settings type and defaults.
- `packages/liquid-haz/src/native/GlassView.ts`: JavaScript native-view wrapper and debug access.
- `packages/liquid-haz/android/src/main/java/expo/modules/liquidglassrefraction/GlassView.kt`: AGSL material, RenderNode drawing, capture coordination, uniforms, and fallback.
- `packages/liquid-haz/android/src/main/java/expo/modules/liquidglassrefraction/SharedBackdrop.kt`: shared backdrop strip capture and invalidation.
- `packages/liquid-haz/android/src/main/java/expo/modules/liquidglassrefraction/LiquidGlassRefractionModule.kt`: Expo native-view registration and props.
- `packages/liquid-haz/README.md`: public installation and API documentation.
- `packages/liquid-haz-kotlin/`: reusable Android/Kotlin Compose library module (`.aar`), JitPack config, Maven publishing setup, and documentation.
- `README.md`: demo architecture, current feature summary, updater, and CI.
- `src/screens/DemoScreen.tsx`: demo integration, backgrounds, scroll shrink wiring, and settings overlay.
- `src/data/backgrounds.ts`: visual test environments.
- `modules/app-updater/`, `src/updates/`, and `plugins/withReleaseSigning.js`: demo-only updater and signing. These are not part of the npm package.
- `src/components/LiquidNavbar.tsx`, `src/settings/settings.ts`, and `modules/liquid-glass-refraction/`: demo-side copies currently present on main. Compare them with `packages/liquid-haz` before assuming a fix reached the package.
- `kotlin-app/app/src/main/java/com/liquidhaz/kotlin/MainActivity.kt`: native Compose navbar, gestures, settings UI, edge light, touch glow, lens-clipped `1.16x` icon magnification, release-only screen switching, and scroll shrink.
- `kotlin-app/app/src/main/java/com/liquidhaz/kotlin/LiquidHazGlassView.kt`: native AGSL glass view recording the sibling content view into a hardware RenderNode.
- `kotlin-app/app/src/main/java/com/liquidhaz/kotlin/LiquidHazSettings.kt`: native settings model.
- `.github/workflows/kotlin-apk.yml`: native Kotlin app CI.
- `.github/workflows/kotlin-library.yml`: reusable Kotlin Android library (`.aar`) CI.

## Mental model

Liquid glass is a refractive material, not frosted glass.

- The centre stays comparatively calm and readable.
- Background detail bends most strongly near the rim and corners.
- A thin bright edge, restrained specular highlights, interior vibrancy, and a soft shadow sell the material.
- Blur supports legibility. Blur is not the effect.
- The material needs detailed content behind it. Over a flat solid background, correct liquid glass can look almost like a flat translucent panel because there is nothing visible to bend.
- Test over photographs, text, hard edges, bright and dark regions, and scrolling content. A solid-colour screenshot cannot prove refraction.
- Do not add rainbow dispersion to make the effect more obvious. Chromatic aberration was tried in Build 24 and removed in Build 25.

## Non-negotiables

Preserve these unless Haziq explicitly changes the design:

- Real rim refraction with a calm centre.
- No frosted-glass treatment as the main material.
- No rainbow or chromatic fringe in the current design.
- Crisp edge light, brightest at opposite corners and fading along adjacent sides.
- Icons and labels remain readable over detailed backgrounds.
- Never raise the icon row to fake centring.
- Never render duplicate or ghost icons behind the droplet or lens.
- Quick taps never zoom.
- No corner squish at either end of the bar.
- No overstretch spike from a touch or tap. Deformation belongs to actual drag movement and measured hold behaviour.
- The active state changes only when the droplet or lens has effectively reached the tab (React Native hover threshold `0.28`) or on lens release (Kotlin Build 6 and `packages/liquid-haz-kotlin`).
- Rebuild a criticised subsystem from scratch instead of patching the wrong implementation.
- Treat Haziq's first instruction as the spec. Deliver the requested scope before adding extras.

## Public API

Prefer `LiquidTabs` for applications. Use `LiquidNavbar` only when the host already owns screen rendering and selection state.

Shared tab definitions carry:

- `key`
- `label`
- `androidIcon`, a React icon component
- `iosIcon.default`, an SF Symbol name
- optional `iosIcon.selected`
- optional `badge`

Container behaviour:

- `tabs` defines the shared tabs.
- `initialIndex` sets the first selected tab.
- `onSelect` reports selection changes.
- `renderScreen(tab, index)` renders screen content.
- `settings` accepts a partial `NavbarSettings` object.
- `labelFraction` is an optional Reanimated shared value. `1` is expanded and `0` is shrunk.
- `lift` is an optional Reanimated shared value for hosts that need to observe or coordinate lift.
- `accentColor` affects Android.
- `iosTintColor` and `iosMinimizeBehavior` affect iOS.
- Glass settings do not alter Apple's iOS tab bar.

Android renders only the selected screen through `LiquidTabsCustom`. Do not assume inactive Android screens stay mounted. iOS screen lifetime follows the native tab controller and React Navigation behaviour.

## Installation constraints

- Supported route: Expo SDK 54 or newer and React Native 0.81 or newer.
- A development or native build is required. Expo Go cannot load the Android native module.
- Android API 33 or newer gets the full AGSL and RenderNode path.
- Below API 33, Android falls back to `expo-blur` with a translucent pill and lens.
- iOS Liquid Glass appearance requires iOS 26 or newer at runtime and a build made with Xcode 26 or newer.
- Older iOS versions receive Apple's older native tab bar through the same controller.
- For Expo SDK 54, pin `react-native-screens` to `4.24.0`. Newer 4.x releases checked during Build 30 required newer React Native codegen behaviour and broke the iOS Metro bundle.
- Install and configure Gesture Handler, Reanimated, Safe Area Context, React Native SVG, Expo Blur, and Expo Modules Core as required by the package peers.
- iOS also needs React Navigation Native, React Navigation Bottom Tabs, and React Native Screens.
- Wrap the app in the required Gesture Handler and Safe Area providers.
- Labels assume the `Inter-Regular` font family is loaded. If the host does not load it, expect fallback font metrics and recheck centring.
- Scroll shrink must drive `labelFraction` from an `Animated.ScrollView` when using a Reanimated scroll handler. A plain `ScrollView` cannot execute the worklet and caused member-screen crashes in another app.
- Do not wire modal scroll views to the navbar shrink handler. Modal scrolling must not drive the tab bar.

Accessibility, reduced motion, RTL layout, large text, and screen-reader behaviour need explicit device verification before claiming support. Do not infer them from the visual implementation.

## Current defaults

Current `DEFAULT_SETTINGS`:

| Setting | Default | Meaning |
| --- | ---: | --- |
| `mode` | `dark` | Dark material; `light` is supported |
| `barBlur` | `45` | Maps to a `2.7dp` blur radius through `barBlur * 0.06` |
| `refractionStrength` | `0.65` | Refraction gate plus specular and caustic strength |
| `edgeLight` | `0.85` | Fresnel hairline and corner highlight strength |
| `legibilityVeil` | `0.22` | Adaptive veil or light-mode wash strength |
| `barHeight` | `64` | Expanded bar height in dp |
| `barWidthPct` | `0.9` | Expanded bar width fraction |
| `shrunkWidthPct` | `0.7` | Shrunk bar width fraction |
| `shrunkHeight` | `50` | Shrunk bar height in dp |
| `liteMode` | `false` | Opaque performance mode |

Important: `refractionStrength` is passed as `glowStrength`. It gates displacement on or off and scales specular and caustic strength. It does not linearly scale displacement magnitude. Do not tune it expecting a proportional bend change.

## Android rendering pipeline

The Android material depends on capturing what is behind the navbar. `RenderEffect.createRuntimeShaderEffect` transforms the contents of the render node it is attached to. It does not magically sample pixels behind an empty view.

Current pipeline:

1. `SharedBackdrop` owns one shared half-resolution horizontal strip behind the navbar.
2. The strip uses a `24dp` margin and `16dp` height buckets.
3. Capture happens at most once per frame for the shared strip, and only when geometry or sampled content changed.
4. The navbar root is hidden during capture so the bar and lifted lens refract the background behind the navbar, not themselves.
5. `GlassView.draw` short-circuits while capture is in progress.
6. Each glass surface draws the captured strip into a hardware `RenderNode`.
7. `drawMappedBackdrop` aligns the strip to screen coordinates so the bar and droplet sample the correct background region.
8. Blur runs first and the AGSL material second through `RenderEffect.createChainEffect(material, blur)`.
9. Render effects are cached and rebuilt only when their inputs change.
10. A sampled hash invalidates the strip when the backdrop changes.
11. Bitmap ownership is reference-counted and released when the last glass view unmounts.
12. The bar registers its rect with the shared backdrop system.
13. The droplet registers its visual rect, including ancestor scale, so capture and sampling stay aligned during press growth and deformation.

Do not reintroduce a second strip, a synthetic pill capture, CPU Gaussian blur, or recapture churn while holding or dragging. Those were earlier approaches and are superseded.

## Shader optics

### Bar material

- Geometry starts from a capsule signed distance field.
- The shader uses a `24dp` outset around the capsule.
- The surface normal is analytic rather than texture-derived.
- `lensW` and `reflW` control the refractive and reflective bands.
- Rim influence is squared so the centre stays calm and the bend concentrates near the edge.
- `axisFade` reduces confidence near the capsule medial axis, preventing a visible seam or unstable normal.
- `edgeGuard` protects the outermost edge from sampling artefacts.
- The nominal lens displacement is `14.85dp * 0.75`, about `11.14dp`.
- A mirror band keeps edge sampling coherent instead of clamping into streaks.
- The bar uses one coherent sample. Do not split channels for rainbow fringing.
- Interior vibrancy lifts colour without turning the bar into frosted glass.
- Tint and caustic bounce respond to the scene accent and material settings.
- A Fresnel hairline and dual-corner specular lips define the rim.
- Light mode uses the measured `liquidPill27` affine material, a crisp dark outline, and a soft darkening platter.
- Dark mode preserves a translucent pill with restrained white lift.

### Droplet and lifted lens material

- The droplet branch uses a circular bevel with `h = 11.2dp`.
- Shift is capped so the lens bends detail without becoming a fisheye bubble.
- The current scale factor is `0.26`.
- Adaptive contrast floors are `0.28` in dark mode and `0.42` in light mode.
- End shade, interior lift, a dark inner ring, and a vertical-biased rim highlight separate the lens from the bar.
- Dark mode adds Fresnel and specular edge light.
- A soft outer shadow grounds the lifted lens.
- Current `LiquidNavbar` does not pass `held` to the droplet `GlassView`.
- Current `LiquidNavbar` passes magnification `1.0` to the droplet shader.
- Lens opacity is driven by `lift`.
- Active content magnification to `1.16x` happens in the React Native layer, clipped inside the lens. Do not describe older shader magnification or held-blur behaviour as current.

## Geometry and layers

- Expanded bar: `90%` width and `64dp` high.
- Shrunk bar: `70%` width and `50dp` high.
- The resting droplet is inset `4dp` from the bar and uses slot width minus `8dp`.
- At rest, the droplet reads as a platter inside the bar.
- Lift adds `16dp` in the expanded state, producing a `72dp` lens with `4dp` overhang above and below the bar.
- Lift adds `18dp` in the shrunk state, producing a `60dp` lens with `5dp` overhang.
- Active icon and label content is clipped inside the lens and magnified to `1.16x` about the tab centre.
- Counter-scaling prevents squash and stretch from distorting glyphs.
- Unselected content fades under the lens so no ghost icon shows through.
- Icons stay on the intended centreline. Do not solve label weight by raising icons.
- Labels collapse through `labelFraction`; icon position must remain stable through expanded and shrunk states.
- Bottom placement uses safe-area inset plus `16dp`.
- `EdgeLight` must use aspect-correct capsule geometry (SVG in React Native, Compose `Canvas` `drawRoundRect` hairline plus dual opposite-corner `Brush.radialGradient` strokes in Kotlin).
- Corner highlights use radial gradients centred on the outline corner points.
- Never draw the edge light as a diagonal linear gradient. That produced a V-shaped highlight instead of corner-fading rim light.
- Never stretch a circular gradient into an ellipse and call it capsule edge light.

Layer order matters. Background, bar glass, platter, unselected content, lens glass, clipped active content, edge light, glow, and touch target must not be rearranged casually. A visually small layer change can reintroduce ghost icons, clipped highlights, or unreadable active content.

## Motion and gestures

- Gestures use `Gesture.Exclusive(pan, tap)` in React Native and `awaitEachGesture` in Kotlin Compose.
- `HOLD_DELAY_MS` is `150`.
- A drag skips the hold delay once real movement begins.
- Quick taps never zoom.
- `dragActive` becomes true only after `movedDistance` reaches `4dp` in React Native (`movedDistance >= 4`) or `12px` in Kotlin (`maxMoved >= 12f`).
- Touch-down and tap must not trigger drag deformation.
- Release selects the tab nearest the finger.
- In React Native, `HOVER_THRESHOLD` is `0.28` of a slot and triggers selection via `useAnimatedReaction` when dragging near a tab.
- In Kotlin Build 6 and `packages/liquid-haz-kotlin`, screen switching defaults to release-only (`activateOnHover = false`) so scrubbing the lens does not rebuild/remount screens mid-drag and consume extra memory.
- Whole-bar press growth is `14.58dp`.
- Press brightening is `11 / 255`.
- Touch glow diameter is `93dp`.
- Platter opacity returns as lift falls.
- Lift, glow, press, deformation, and platter state reset cleanly on release, cancellation, and finalisation.

Current springs:

| Spring | Stiffness | Damping | Purpose |
| --- | ---: | ---: | --- |
| `TRAVEL` | `247` | `26.7` | Tap and release travel |
| `DRAG_FOLLOW` | `576` | `37.4` | Finger following with natural lag |
| `LIFT_RISE` | `632` | `50.3` | Lens lift |
| `LIFT_FALL` | `632` | `50.3` | Lens return |
| `PLATTER_RETURN` | `247` | `31.4` | Resting platter return |
| `BAR_PRESS` | `311` | `20.9` | Whole-bar press growth |
| `GLOW_RISE` | `3948` | `125.7` | Fast touch glow rise |
| `GLOW_FALL` | `158` | `25.1` | Touch glow fade |
| `STRETCH_SETTLE` | `210` | `14` | Deformation settle |

Deformation rules:

- Glide and hold deformation use asymmetric peaks, then settle through `STRETCH_SETTLE`.
- Continuous drag deformation comes from spring lag: finger position minus droplet position.
- Deformation is proportional to real drag speed.
- Slow drags stay near `1.08x` wide.
- In React Native (`DRAG_LAG_STRETCH_X = 0.62`, `DRAG_LAG_SQUASH_Y = 0.42`), fast whips can reach about `1.42x` wide and `0.71x` tall. In Kotlin, the lag coefficients are `0.55` and `-0.38`.
- A sudden stop creates a natural momentum bulge.
- There is no corner squish at bar ends.
- Hold stretch is gentle: about `4.5%` and `5.2%` on smooth sine easing.
- Do not make deformation depend only on touch state. That caused the overstretch spike fixed in Build 29.

## Lite mode and fallbacks

Lite mode is a performance and clarity mode, not a broken glass mode.

- Lite unmounts `GlassView`, `BlurView`, and SVG glow or rim layers.
- Lite renders an opaque bar and opaque lifted lens.
- Gesture physics remain the same.
- Hold delay, drag deformation, release selection, and `1.16x` active content remain.
- Avoid Android `elevation` scaling artefacts in the opaque lens.

Fallbacks:

- Below Android API 33, use `expo-blur` plus a translucent pill and lens.
- If the bitmap, render node, or shader is unavailable, native tint fallback keeps the bar visible instead of crashing or disappearing.
- A fallback screenshot does not prove the AGSL path.
- Always state which path was tested: full AGSL, Lite, below-API-33 fallback, iOS native, or simulation.

## Tuning guide

Change one lever at a time and test over the same detailed background.

- Too frosted: reduce `barBlur` first. Check that blur is not being used to hide weak refraction.
- Refraction invisible: check the background detail, API level, native build, capture strip, and whether the shader effect is actually applied before changing optics.
- Flat backdrop: this may be correct. Add detailed content behind the bar before judging the material.
- Rainbow fringe: remove channel separation or dispersion. Do not tune it down and keep it as a feature.
- Harsh rim: reduce `edgeLight`, then inspect corner gradient radius and capsule geometry.
- Icons unreadable: increase `legibilityVeil`, check adaptive contrast floors, and verify unselected content is fading under the lens.
- Lens looks like a bubble: reduce shift or bevel influence. The lens should bend detail, not magnify the whole background.
- Ghost icons: inspect layer order and unselected-content opacity under the lens. Do not add another icon layer.
- Content off centre: check slot geometry, label collapse, font metrics, and counter-scaling. Do not raise icons.
- Tap zoom: check `HOLD_DELAY_MS`, tap finalisation, and whether lift starts before the delay.
- Overstretch spike: check `movedDistance`, `dragActive`, and deformation inputs. Touch alone must not count as drag.
- Corner squish: remove end-of-bar compression. Deformation comes from spring lag, not bar boundaries.
- Lens clipped: check ancestor overflow, bar press scale, visual rect registration, and safe-area placement.
- Stale background: check sampled-hash invalidation, strip geometry, navbar hidden state, and capture timing.
- Shader not applied: check native module registration, API level, shader compile errors, zero-size uniforms, and Logcat.
- Animated props fail on native views: keep animated transforms and opacity in the React Native wrapper layers unless the native prop path is proven.
- Wrong capture alignment: check `getLocationInWindow`, ancestor scale, density conversion, and droplet visual rect registration.
- Scroll crash: confirm the scroll view is `Animated.ScrollView` and modal scroll views are not wired to navbar shrink.

## Performance rules

- Keep one shared backdrop strip.
- Keep the strip at half resolution.
- Keep the glass area small.
- Cache render effects and shader objects.
- Skip invisible droplet work.
- Avoid recapture while holding or dragging when the backdrop has not changed.
- Avoid extra glass surfaces. Every additional surface multiplies capture, shader, and compositing cost.
- Do not use CPU Gaussian blur.
- Do not add a second strip or synthetic pill capture.
- Do not trade correctness for a cheaper effect that reads as frosted glass.
- Profile on a real Android device. Emulator frame rates and hosted-device behaviour are not enough.

## Debugging and verification

Start with the deciding facts:

1. Confirm the app is a development or native build, not Expo Go.
2. Confirm Android API level.
3. Confirm the installed package version and whether the demo is using local package source.
4. Confirm the background behind the bar contains visible detail.
5. Inspect Logcat for `GlassView` and `EFFECT DRAWN`.
6. Check shader compile errors.
7. Check capture strip size, margin, height bucket, and source rect.
8. Confirm the navbar root is hidden during capture.
9. Confirm bar and droplet rects include the correct scale and density.
10. Confirm uniforms are non-zero and in dp or pixels as the shader expects.

`getGlassDebug` can help, but some debug fields are legacy. Verify field meaning in current Kotlin before treating a value as proof.

Static verification:

- Run TypeScript checks.
- Export Android and iOS Metro bundles.
- Confirm native-tab markers are present in the iOS bundle and absent from the Android bundle when changing the redirect.
- Run Expo prebuild for Android and iOS when native configuration changes.
- Confirm Expo autolinking finds `liquid-haz` and its Android module.
- Confirm `react-native-screens` is present for iOS and excluded from Android autolinking in the demo configuration.
- Run `git diff --check`.

Device verification matrix:

- Dark and light mode.
- Expanded and shrunk bar.
- Rest, quick tap, hold, slow drag, fast drag, sudden stop, and release.
- Detailed photo, text, bright background, dark background, and flat background.
- Scrolling content passing under the bar.
- Lite mode.
- Below-API-33 fallback when available.
- Android API 33 or newer full AGSL path.
- iOS native tab bar on the oldest supported iOS version available.
- iOS 26 with an Xcode 26 build before claiming Apple Liquid Glass appearance.

A compile, Metro bundle, prebuild, shader simulation, screenshot, or Appetize session is supporting evidence only. A build is verified only when the relevant device behaviour is seen, or the limitation is stated plainly.

## Porting boundaries

### Expo

Expo is the supported route for `liquid-haz@0.1.0`.

### Bare React Native

A bare React Native app needs Expo Modules installed before the current Android native view can register. That route is plausible but must be tested before advertising support.

A pure bare React Native port would require:

- Replacing Expo native-view registration with a Fabric codegen component or another React Native view manager.
- Removing `expo-modules-core` from the JavaScript wrapper.
- Replacing `expo-blur` fallback behaviour.
- Keeping the Kotlin refraction engine and shared backdrop logic.
- Re-verifying capture alignment, animated props, and autolinking.

### Kotlin and Jetpack Compose

The npm package is not a Kotlin library, but the repo contains both:

- `kotlin-app/`: standalone native Kotlin Compose demo app with its own updater and CI workflow.
- `packages/liquid-haz-kotlin/`: reusable Android/Kotlin Compose library module (`.aar`) configured for JitPack (`jitpack.yml`) and `maven-publish` (`io.github.haziqshake.liquidhaz`).

Current native baseline:

- Kotlin Build 2 added live backdrop refraction, RN-matched physics, and delta scroll-to-shrink.
- Kotlin Build 3 used double-buffered backdrop capture to fix black frames.
- Kotlin Build 4 moved to direct GPU RenderNode recording of the sibling `contentView`.
- Kotlin Build 5 matched the React Native edge light, touch glow, veil, and full AGSL optics.
- Kotlin Build 6 added dual-layer lens-clipped `1.16x` icon magnification (counter-scaled against squash and stretch) and deferred screen switching on lens release.
- `LiquidHazGlassView` records sibling content directly into its hardware RenderNode on Android API 33 or newer.
- `MainActivity.kt` in `kotlin-app/` owns the demo UI, settings overlay, backgrounds, and updater; `packages/liquid-haz-kotlin/` exposes `LiquidHazSettings`, `LiveBackdropCapture`, `LiquidHazGlassView`, `LiquidHazTab`, `LiquidHazNavbar`, and `LiquidHazTabs`.

`packages/liquid-haz-kotlin/` is configured for JitPack and local/remote Maven publishing, and CI verifies `assembleRelease` and `publishToMavenLocal`. Do not claim it is published on Maven Central or verified in an external consumer app until that test is completed.

## Demo updater boundary

The GitHub Releases APK updater belongs to the demo app, not the npm package.

- `modules/app-updater/` installs downloaded APKs through `FileProvider`.
- `src/updates/` checks `build-<N>` GitHub Releases, channels, ABI selection, progress, size, and SHA-256.
- `plugins/withReleaseSigning.js` enforces release signing for in-place upgrades.
- In-place Android updates require the same package name and signing key.
- Losing the release keystore breaks in-place updates permanently for installed copies.
- Never commit keystore files, passwords, tokens, recovery codes, or secret values.
- A docs or skill push to `main` can trigger the Android APK workflow. Cancel that run when no build was requested.

## History and dead ends

### Builds 1 to 16

Early work established the hard constraints:

- Runtime shader effects bind to render-node contents, not pixels behind an empty view.
- Backdrop capture is required for real refraction.
- Frosted glass was rejected. Blur plus tint is not liquid glass.
- Edge light must fade from opposite corners. A diagonal gradient produced the wrong V shape.
- Refraction became recognisably right in Build 9.
- Icon raising and duplicate back icons caused repeated failures.
- Tap handling, droplet centring, hold layering, and active-state timing needed repeated rebuilds.
- Build 16 removed icon raising and back-icon rendering, added proximity fade, and kept icons only in the front layer.
- Appetize proved update detection in a hosted environment, but Haziq reported update checking did not work on his phone. Hosted proof does not replace device proof.

### Antigravity-era Builds 17 to 29

Antigravity finished the Android component through a leaner, more interaction-specific implementation. Preserve these additions:

- iOS 26 and iOS 27 optics cleanup.
- Updater rework with channels, ABI picker, ignore tag, progress banner, and auto-install flow.
- Vertical centring corrections.
- UIKit-measured motion and hold pop.
- All-environment demo backgrounds for material testing.
- Speed-driven held-drag squash and stretch.
- Lifted lens modelled on `_UILiquidLensView`.
- `1.16x` clipped active content inside the lens.
- Touch glow.
- Continuous spring-lag squash and stretch.
- Tap-zoom removal through the hold delay.
- Lens refraction over the background behind the navbar.
- Brief chromatic aberration experiment, then removal.
- No corner squish.
- Lite mode.
- GPU-blurred lens refraction through a single shared strip.
- Dark-mode lens edge light.
- Gentler touch-hold stretch.
- `dragActive` gate fixing overstretch spikes on touch and taps.

Build 29 is the baseline. Do not reintroduce Build 16 behaviour because older notes describe it.

### Build 30 and npm packaging

- Build 30 added `LiquidTabs` platform routing.
- Android keeps the custom navbar.
- iOS uses Apple's native tab controller.
- Shared tab definitions carry Android icons and iOS SF Symbols.
- Dependency versions were pinned for Expo SDK 54 compatibility.
- The component, settings, and Android native module were packaged in `packages/liquid-haz`.
- `liquid-haz@0.1.0` was published under GPL-3.0-only.
- A standalone Kotlin Compose app was then added and iterated through Kotlin Build 6, ending with direct sibling-content RenderNode recording, RN-matched optics, lens-clipped `1.16x` icon magnification, and release-only screen switching, plus a reusable Android library module in `packages/liquid-haz-kotlin/`.

### Superseded ideas

Do not revive these without a new explicit design decision and device proof:

- Anivio navbar look or jelly motion.
- Frosted glass as the main material.
- Rainbow dispersion or chromatic aberration.
- CPU Gaussian blur.
- Second backdrop strip.
- Synthetic pill capture.
- Icon raising.
- Duplicate back icons.
- Tap zoom.
- Corner squish.
- The `1x` strip experiment where it harms performance or capture stability.
- Shader magnification as the current lens-content mechanism.
- Held-state blur described as current behaviour.

## Maintainer rules

- Listen to the first instruction as the spec.
- Restate constraints before complex work.
- Deliver only the requested scope first.
- Rebuild criticised work from scratch.
- Build only on Haziq's explicit build command.
- Verify before sending a build.
- Cancel docs-triggered CI when no build was requested.
- Investigate build and CI errors instead of blindly retrying.
- Verify URLs before sending them.
- Preserve GPL-3.0-only licensing and `NOTICE` attribution.
- Never include credential values in code, docs, memory, commits, or chat.
- State plainly what was tested, where it was tested, and what remains unproven.
