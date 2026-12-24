# liquid-haz

Platform-adaptive liquid glass tabs for Expo.

On Android, `LiquidTabs` renders a custom floating pill with real backdrop capture, blur and coherent AGSL rim refraction. The active tab becomes a lifted liquid lens that can be tapped or held and dragged between tabs.

On iOS, the same component redirects to Apple's native tab bar controller through React Navigation's native bottom tabs. On iOS 26, built with Xcode 26 or above, Apple supplies the real system Liquid Glass tab bar. Older iOS versions receive Apple's older native tab bar appearance.

## Requirements

- Expo SDK 54 or above
- React Native 0.81 or above
- A development build or a native build. This package contains an Android Expo native module, so it does not work in Expo Go.
- Android API 33 or above for the full AGSL refraction path. Below API 33, the Android bar falls back to `expo-blur` with a translucent active pill.
- iOS 26 and Xcode 26 or above for Apple's Liquid Glass tab bar appearance.

## Install

```bash
npx expo install liquid-haz expo-blur react-native-gesture-handler react-native-reanimated react-native-safe-area-context react-native-svg
```

For the iOS native tab redirect, also install React Navigation's native tab dependencies:

```bash
npx expo install @react-navigation/native @react-navigation/bottom-tabs react-native-screens
```

With Expo SDK 54 and React Native 0.81, pin `react-native-screens` to `4.24.0`. Newer 4.x releases can require a newer React Native codegen than SDK 54 provides.

After installing, rebuild the native app:

```bash
npx expo prebuild
npx expo run:android
```

Use `npx expo run:ios` for an iOS build.

## Usage

Each tab carries an Android icon component and iOS SF Symbol names. The Android icon component receives `size`, `color` and `weight`, which matches Phosphor React Native icons.

```tsx
import { Text, View } from 'react-native';
import { Books, Compass, Gear, House } from 'phosphor-react-native';
import { LiquidTabs, type LiquidTabDefinition } from 'liquid-haz';

const tabs: LiquidTabDefinition[] = [
  {
    key: 'home',
    label: 'Home',
    androidIcon: House,
    iosIcon: { default: 'house', selected: 'house.fill' },
  },
  {
    key: 'explore',
    label: 'Explore',
    androidIcon: Compass,
    iosIcon: { default: 'safari', selected: 'safari.fill' },
  },
  {
    key: 'library',
    label: 'Library',
    androidIcon: Books,
    iosIcon: { default: 'books.vertical', selected: 'books.vertical.fill' },
  },
  {
    key: 'settings',
    label: 'Settings',
    androidIcon: Gear,
    iosIcon: { default: 'gearshape', selected: 'gearshape.fill' },
    badge: 3,
  },
];

export function AppTabs() {
  return (
    <LiquidTabs
      tabs={tabs}
      initialIndex={0}
      onSelect={(index) => console.log('Selected tab', index)}
      renderScreen={(tab) => (
        <View style={{ flex: 1, padding: 24 }}>
          <Text>{tab.label}</Text>
        </View>
      )}
    />
  );
}
```

Your app still needs the normal providers required by Gesture Handler, Reanimated and Safe Area Context. Follow the setup instructions for the versions installed in your app.

## Android settings

Android glass settings are optional. Pass only the values you want to change:

```tsx
<LiquidTabs
  tabs={tabs}
  settings={{
    mode: 'dark',
    barBlur: 45,
    refractionStrength: 0.65,
    edgeLight: 0.85,
    legibilityVeil: 0.22,
    liteMode: false,
  }}
  renderScreen={renderScreen}
/>
```

`DEFAULT_SETTINGS` is exported if you want to build a settings screen around the full settings object.

The main settings are:

| Setting | Default | Meaning |
| --- | ---: | --- |
| `mode` | `'dark'` | Dark or light Android glass appearance |
| `barBlur` | `45` | Backdrop blur strength |
| `refractionStrength` | `0.65` | Rim refraction and specular strength |
| `edgeLight` | `0.85` | Fresnel rim and corner highlight intensity |
| `legibilityVeil` | `0.22` | Adaptive veil that keeps icons readable |
| `barHeight` | `64` | Expanded Android bar height in dp |
| `barWidthPct` | `0.9` | Expanded bar width as a fraction of screen width |
| `shrunkWidthPct` | `0.7` | Shrunk width relative to expanded width |
| `shrunkHeight` | `50` | Shrunk bar height in dp |
| `liteMode` | `false` | Opaque bar and lens with the same gesture physics |

Android settings do not change Apple's iOS tab bar. Use `iosTintColor` for the iOS active tint and `iosMinimizeBehavior` for native minimisation behaviour.

## Scroll to shrink on Android

`labelFraction` and `lift` are optional Reanimated shared values. Pass `labelFraction` if your screens should collapse the Android labels and shrink the bar while scrolling:

```tsx
const labelFraction = useSharedValue(1);

<LiquidTabs
  tabs={tabs}
  labelFraction={labelFraction}
  renderScreen={renderScreen}
/>
```

Set `labelFraction.value` to `1` for the expanded bar and `0` for the shrunk bar, normally with `withTiming` from your scroll handler. Use `Animated.ScrollView` for a Reanimated scroll handler. A plain `ScrollView` cannot execute the worklet.

## Lower-level Android navbar

`LiquidNavbar` is also exported for apps that already own tab selection and only want the Android floating pill. `LiquidTabs` is the recommended public API because it handles the platform redirect.

## How it works

The Android native module captures one shared half-resolution strip behind the navbar while hiding the navbar root. The bar and lifted lens sample that strip through AGSL runtime shaders on hardware render nodes. The result is clear in the centre, bends the background mainly at the rim, and avoids CPU Gaussian blur and repeated backdrop captures while holding or dragging.

Glass needs something behind it to refract. Scrolling content, photos, lists and gradients show the effect. A flat solid background will correctly look almost flat.

## License

GPL-3.0-only.

The Android bar displacement model is adapted from Anivio's `GlassBarShader.kt` and `react-native-liquid-glassmorphism`, both GPL-3.0. See `NOTICE` for attribution and `LICENSE` for the full license text.
