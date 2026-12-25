# Liquid Haz (Kotlin / Jetpack Compose)

Reusable Android library module (`.aar`) for the Liquid Haz floating pill tab bar with live AGSL backdrop refraction on Android API 33+, translucent fallback on API 26 to 32, lens-clipped `1.16x` icon magnification, spring-lag squash and stretch, and opaque Lite mode.

In Kotlin and Android, the standard package format is a Gradle Android Library (`.aar`) distributed via Maven (`maven-publish`) or JitPack rather than npm.

## License and Attribution Rule

This project is licensed under **GPL-3.0-only**. See `LICENSE` and `NOTICE`.

Use of this library is allowed as long as you credit Haziq Mohd Hanif Shaikh (`HaziqShake`) and keep the component named **Liquid Haz** instead of Liquid Glass.

## Requirements

- Android `minSdk` 26, `compileSdk` 35
- Kotlin 2.0+, Jetpack Compose (BOM 2024.12.01 or compatible), Material 3
- Full AGSL + `RenderNode` refraction requires Android 13 (API 33) or newer
- Android 8.0 to 12 (API 26 to 32) falls back to a translucent capsule

## Usage Options

### Option 1: Include as a local Gradle module

1. Copy `packages/liquid-haz-kotlin/liquid-haz` into your Android project (for example as `:liquid-haz`).
2. Add it to `settings.gradle.kts`:

```kotlin
include(":liquid-haz")
```

3. Add the dependency in your app module `build.gradle.kts`:

```kotlin
dependencies {
    implementation(project(":liquid-haz"))
}
```

### Option 2: Build and publish to local Maven

From `packages/liquid-haz-kotlin/`:

```bash
gradle :liquid-haz:publishToMavenLocal
```

Then in your consuming app:

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        mavenLocal()
        google()
        mavenCentral()
    }
}

// app/build.gradle.kts
dependencies {
    implementation("com.github.HaziqShake:liquid-haz:1.0.0")
}
```

### Option 3: Build `.aar` via GitHub Actions

Changes under `packages/liquid-haz-kotlin/**` run `.github/workflows/kotlin-library.yml`, which compiles `:liquid-haz:assembleRelease`, verifies `:liquid-haz:publishToMavenLocal`, and uploads `liquid-haz-release.aar` as a workflow artifact.

## Quick Start

Use `LiquidHazTabs` for automatic sibling `contentView` / `overlayView` wiring so live GPU refraction works out of the box:

```kotlin
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.haziqshake.liquidhaz.LiquidHazSettings
import io.github.haziqshake.liquidhaz.LiquidHazTab
import io.github.haziqshake.liquidhaz.LiquidHazTabs

@Composable
fun AppScreen() {
    val tabs = remember {
        listOf(
            LiquidHazTab("home", "Home", Icons.Rounded.Home),
            LiquidHazTab("search", "Search", Icons.Rounded.Search),
        )
    }
    var selectedIndex by remember { mutableIntStateOf(0) }

    LiquidHazTabs(
        tabs = tabs,
        selectedIndex = selectedIndex,
        onSelect = { selectedIndex = it },
        settings = LiquidHazSettings(
            isDark = true,
            liteMode = false,
        ),
    ) { tab, _ ->
        when (tab.key) {
            "home" -> HomeScreen()
            "search" -> SearchScreen()
        }
    }
}
```

If you already manage your own sibling `FrameLayout` containing a content `ComposeView` and a separate overlay `ComposeView`, pass `LiveBackdropCapture(contentView)` directly to `LiquidHazNavbar`.

## Settings

| Property | Default | Description |
| --- | ---: | --- |
| `isDark` | `true` | Dark glass when `true`, light glass when `false` |
| `liteMode` | `false` | Opaque capsule and lens with no AGSL refraction or glow |
| `barBlur` | `45f` | Blur slider (0 to 100); maps to `barBlur * 0.06f` dp |
| `refractionStrength` | `0.65f` | Gates rim refraction and scales specular and caustic highlights |
| `edgeLight` | `0.85f` | Perimeter hairline and opposite-corner specular intensity |
| `legibilityVeil` | `0.22f` | Dark mode veil alpha and light mode wash boost |
| `barHeightDp` | `64f` | Expanded bar height in dp |
| `shrunkHeightDp` | `50f` | Shrunk bar height in dp |
| `barWidthPct` | `0.90f` | Expanded bar width fraction |
| `shrunkWidthPct` | `0.70f` | Shrunk bar width fraction relative to expanded width |
| `holdDelayMs` | `150L` | Delay before touch-hold lifts the lens so quick taps never zoom |
| `activateOnHover` | `false` | When `false`, switches screen on lens release instead of mid-drag |
