// SPDX-License-Identifier: GPL-3.0
//
// TypeScript wrapper for the native hardware liquid-glass view.
// Android only (API 33+ for RuntimeShader); guard usage with
// Platform.OS === 'android' && Platform.Version >= 33.

import { requireNativeModule, requireNativeViewManager } from 'expo-modules-core';
import type { StyleProp, ViewStyle } from 'react-native';

export type GlassViewProps = {
  /** "bar" = capsule glass with rim refraction, vibrancy, Fresnel lip, and blur;
   *  "droplet" = matching glass capsule over one tab slot (clear on hold). */
  mode?: 'bar' | 'droplet';
  /** Rim refraction & specular highlight intensity (0..1). */
  glowStrength?: number;
  /** Coherent rim displacement multiplier (default 1.0; droplet always uses 0.12). */
  bendScale?: number;
  /** Mix ratio of `tintColor` into the vibrant transmitted backdrop. */
  tintMix?: number;
  /** RGB tint color in [0..1] (dark charcoal or white depending on mode). */
  tintColor?: [number, number, number];
  /** Ambient scene accent RGB in [0..1] subtly blended into the Fresnel rim/caustic. */
  accentColor?: [number, number, number];
  /** Optional uniform optical zoom for the droplet on hold (1.0 = no extra shader zoom). */
  magnification?: number;
  /** Droplet hold state; eases droplet blur to 0 and clears its resting cushion over ~200ms. */
  held?: boolean;
  /** Blur radius in dp for the blur-first RenderEffect chain. */
  blurRadius?: number;
  style?: StyleProp<ViewStyle>;
};

// Expo SDK 54 exposes requireNativeViewManager(moduleName, viewName).
export const GlassView = requireNativeViewManager<GlassViewProps>(
  'LiquidGlassRefraction',
  'GlassView',
);

const GlassModule = requireNativeModule<{
  getGlassDebug: () => Promise<string>;
}>('LiquidGlassRefraction');

export async function getGlassDebug(): Promise<string> {
  return GlassModule.getGlassDebug();
}
