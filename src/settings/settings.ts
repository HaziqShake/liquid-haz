/**
 * Navbar settings for Liquid Navbar. Plain data held in React state in
 * DemoScreen and controlled by SettingsSheet.
 */

export type NavbarMode = 'dark' | 'light';

export interface NavbarSettings {
  /** Dark or light glass appearance. Controls tint color, icon colors, and veil. */
  mode: NavbarMode;
  /** Glass blur slider (0..100). Maps to blurRadiusDp = barBlur * 0.06.
   *  Default 45 (~2.7dp) stays translucent enough for crisp rim refraction. */
  barBlur: number;
  /** Rim refraction & specular highlight strength (0..1). */
  refractionStrength: number;
  /** Edge light SVG perimeter rim & corner specular intensity (0..1). */
  edgeLight: number;
  /** Adaptive legibility veil opacity (0..1). Kept light by default so
   *  background color stays luminous through the glass like iOS 26. */
  legibilityVeil: number;
  /** Bar height in dp when labels are shown. */
  barHeight: number;
  /** Bar width as a fraction of screen width when labels are shown. */
  barWidthPct: number;
  /** Width the bar shrinks to when labels collapse, relative to full bar width. */
  shrunkWidthPct: number;
  /** Height the bar shrinks to when labels collapse, in dp. */
  shrunkHeight: number;
  /** Lite mode: opaque navbar & lens with zero refraction or frost (keeps identical motion & 1.16x lens icon zoom). */
  liteMode: boolean;
}

export const DEFAULT_SETTINGS: NavbarSettings = {
  mode: 'dark',
  barBlur: 45,
  refractionStrength: 0.65,
  edgeLight: 0.85,
  legibilityVeil: 0.22,
  barHeight: 64,
  barWidthPct: 0.9,
  shrunkWidthPct: 0.7,
  shrunkHeight: 50,
  liteMode: false,
};
