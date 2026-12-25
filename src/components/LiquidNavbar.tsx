/**
 * Liquid Glass floating pill navbar (Android API 33+ native AGSL shader via
 * `liquid-glass-refraction`, with `expo-blur` fallback below API 33).
 *
 * Implements the exact measured iOS 26/27 `UITabBarController` lifted-lens
 * (`_UILiquidLensView`) architecture documented in our case study:
 * - Additive `+32dp` lift expansion (`+16dp` every side of the resting
 *   droplet => `+12dp` background overhang above & below the navbar pill),
 *   gated behind `HOLD_DELAY_MS` (`150ms`) on touch-down (skipping the delay
 *   immediately on drag start) so quick taps never zoom, rising on the UIKit
 *   critically damped `0.25s` spring (`stiffness: 632, damping: 50.3`).
 * - Independent `platterOpacity`: `1 - lift` on rise, critically damped `0.40s`
 *   spring return on release.
 * - Whole-bar press growth (`+14.58dp` width on `ω=17.63, ζ=0.593`) plus
 *   measured `+11/255` press brightening.
 * - `93dp` radial white touch glow rising in `0.1s`, following the lens on
 *   drag, and expanding `3×` over `0.5s` on release.
 * - Dual complementary tab content layers: unselected `1.0×` glyphs outside
 *   the lens, and active glyphs magnified to `1.16×` about each tab center
 *   clipped strictly inside the lifted lens capsule (counter-transformed so
 *   jelly squash never distorts typography/icons). Plain static `Icon`/`Text`
 *   layers prevent phosphor-react-native + Reanimated 4 white-icon bugs.
 * - Velocity-proportional drag squash & stretch on top of the lifted lens.
 */

import React, { useCallback, useEffect, useId, useMemo } from 'react';
import { Platform, StyleSheet, useWindowDimensions, View } from 'react-native';
import Animated, {
  cancelAnimation,
  Easing,
  useAnimatedReaction,
  useAnimatedStyle,
  useDerivedValue,
  useSharedValue,
  withDelay,
  withSequence,
  withSpring,
  withTiming,
  runOnJS,
  runOnUI,
  type SharedValue,
} from 'react-native-reanimated';
import { Gesture, GestureDetector } from 'react-native-gesture-handler';
import { BlurView } from 'expo-blur';
import { Defs, RadialGradient, Rect, Stop, Svg } from 'react-native-svg';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { GlassView } from 'liquid-glass-refraction';
import type { NavbarSettings } from '../settings/settings';

const HAS_REFRACTION =
  Platform.OS === 'android' && (Platform.Version as number) >= 33;

const DARK_TINT_MIX = 0.10;
const OUTSET = 24;
const DROPLET_INSET = 4;
const HOVER_THRESHOLD = 0.28;
const ICON_DP = 26;
const LABEL_DP = 14;
const LABEL_GAP = 2;

const HOLD_DELAY_MS = 150;

// Exact sleek Build 21-22 lifted lens geometry, scaled proportionally for shrunk bar.
const LIFT_ADD_FULL_DP = 16; // +8dp every edge of resting droplet => +4dp above & below 64dp bar
const LIFT_ADD_SHRUNK_DP = 18; // +9dp every edge of resting droplet => +5dp above & below 50dp bar
const CONTENT_MAGNIFICATION = 0.16; // 1.16x active content inside lifted lens
const BAR_PRESS_GROW_DP = 14.58; // whole-bar width growth while pressed
const BAR_PRESS_BRIGHTEN = 11 / 255; // +11 levels luminance lift while lifted
const GLOW_DIAMETER_DP = 93; // radial white touch glow diameter
const GLOW_MAX_OPACITY = 0.16; // subtle internal illumination matching UIKit

// UIKit-measured spring constants (stiffness = ω²·m, damping = 2ζω·m, mass = 1).
const TRAVEL_SPRING = { stiffness: 247, damping: 26.7, mass: 1 }; // ω=2π/0.4, ζ=0.85
const DRAG_FOLLOW_SPRING = { stiffness: 576, damping: 37.4, mass: 1 }; // ω=24, ζ=0.78 (snappy + natural speed lag)
const LIFT_RISE_SPRING = { stiffness: 632, damping: 50.3, mass: 1 }; // ω=2π/0.25, ζ=1.0
const LIFT_FALL_SPRING = { stiffness: 632, damping: 50.3, mass: 1 }; // ω=2π/0.25, ζ=1.0
const PLATTER_RETURN_SPRING = { stiffness: 247, damping: 31.4, mass: 1 }; // ω=2π/0.4, ζ=1.0
const BAR_PRESS_SPRING = { stiffness: 311, damping: 20.9, mass: 1 }; // ω=17.63, ζ=0.593
const GLOW_RISE_SPRING = { stiffness: 3948, damping: 125.7, mass: 1 }; // ω=2π/0.1, ζ=1.0
const GLOW_FALL_SPRING = { stiffness: 158, damping: 25.1, mass: 1 }; // ω=2π/0.5, ζ=1.0
const STRETCH_SETTLE_SPRING = { stiffness: 210, damping: 14, mass: 1 };

// Asymmetric liquid deformation (matching UIKit STRETCH_X +0.114 / STRETCH_Y -0.157 ratio)
// plus continuous spring-lag drag deformation proportional to real drag speed.
const GLIDE_PEAK_X = 0.16;
const GLIDE_PEAK_Y = 0.19;
const HOLD_PEAK_X = 0.045;
const HOLD_PEAK_Y = 0.052;
const LAG_HALF_SLOTS = 0.36; // lag (in tab slots) where drag deformation hits 50% of max
const DRAG_LAG_STRETCH_X = 0.62; // fast whip hits ~1.42x wide
const DRAG_LAG_SQUASH_Y = 0.42; // fast whip hits ~0.71x tall
const LEAD_PX = 8;

export interface LiquidTabItem {
  key: string;
  label: string;
  icon: React.ComponentType<{ size: number; color: string; weight: 'fill' | 'regular' }>;
}

export interface LiquidNavbarProps {
  tabs: LiquidTabItem[];
  selectedIndex: number;
  onSelect: (index: number) => void;
  /** 1 = labels shown, 0 = labels collapsed. Driven by scroll handler. */
  labelFraction: SharedValue<number>;
  /** 0 = droplet resting, 1 = droplet lifted. */
  lift: SharedValue<number>;
  settings: NavbarSettings;
  /** Dominant hex accent color of the scene behind the glass (e.g. "#A855F7"). */
  accentColor?: string;
}

/** Parse a "#RRGGBB" hex color into normalized [r, g, b] in [0..1]. */
function hexToRgbUnit(hex?: string): [number, number, number] {
  if (!hex) return [1, 1, 1];
  const clean = hex.replace('#', '');
  if (clean.length !== 6) return [1, 1, 1];
  const n = parseInt(clean, 16);
  if (!Number.isFinite(n)) return [1, 1, 1];
  return [((n >> 16) & 255) / 255, ((n >> 8) & 255) / 255, (n & 255) / 255];
}

/** Softly mix a scene accent color toward white for delicate rim tinting. */
function tintTowardWhite(hex: string | undefined, whiteMix: number): string {
  const [r, g, b] = hexToRgbUnit(hex);
  const mr = Math.round((r * (1 - whiteMix) + whiteMix) * 255);
  const mg = Math.round((g * (1 - whiteMix) + whiteMix) * 255);
  const mb = Math.round((b * (1 - whiteMix) + whiteMix) * 255);
  return `rgb(${mr}, ${mg}, ${mb})`;
}

/**
 * Continuous hairline perimeter + dual opposite-corner radial specular
 * highlights (top-left & bottom-right). Dark mode uses a subtle Fresnel rim;
 * light mode uses a whisper dark outline so the capsule pops off white pages.
 */
function EdgeLight({
  intensity,
  aspect,
  accentHex,
  dark = true,
}: {
  intensity: number;
  aspect: number;
  accentHex?: string;
  dark?: boolean;
}): React.JSX.Element {
  const rawId = useId();
  const safeId = rawId.replace(/[^a-zA-Z0-9_-]/g, '');
  const tlId = `liquid-edge-tl-${safeId}`;
  const brId = `liquid-edge-br-${safeId}`;

  const safeAspect = Number.isFinite(aspect) && aspect > 0.2 ? aspect : 1;
  const vbW = Math.max(100, Math.round(safeAspect * 100));
  const cx = Math.min(0.49, 14.36 / Math.max(1, vbW - 2));
  const cy = 14.36 / 98;
  const rimTint = tintTowardWhite(accentHex, 0.72);
  const baseStroke = dark ? rimTint : 'rgba(0,0,0,1)';
  const baseOpacity = dark ? 0.24 * intensity : 0.11;
  const specOpacity = dark ? intensity : intensity * 0.55;

  return (
    <Svg style={StyleSheet.absoluteFill} viewBox={`0 0 ${vbW} 100`} preserveAspectRatio="none">
      <Defs>
        <RadialGradient id={tlId} cx={cx} cy={cy} r="0.34" gradientUnits="objectBoundingBox">
          <Stop offset="0%" stopColor="#FFFFFF" stopOpacity={1} />
          <Stop offset="18%" stopColor={rimTint} stopOpacity={0.62} />
          <Stop offset="100%" stopColor={rimTint} stopOpacity={0} />
        </RadialGradient>
        <RadialGradient id={brId} cx={1 - cx} cy={1 - cy} r="0.34" gradientUnits="objectBoundingBox">
          <Stop offset="0%" stopColor="#FFFFFF" stopOpacity={0.92} />
          <Stop offset="18%" stopColor={rimTint} stopOpacity={0.55} />
          <Stop offset="100%" stopColor={rimTint} stopOpacity={0} />
        </RadialGradient>
      </Defs>
      <Rect
        x={0.75}
        y={0.75}
        width={vbW - 1.5}
        height={98.5}
        rx={49.25}
        fill="none"
        stroke={baseStroke}
        strokeWidth={1.1}
        vectorEffect="non-scaling-stroke"
        opacity={baseOpacity}
      />
      <Rect
        x={0.75}
        y={0.75}
        width={vbW - 1.5}
        height={98.5}
        rx={49.25}
        fill="none"
        stroke={`url(#${tlId})`}
        strokeWidth={1.6}
        vectorEffect="non-scaling-stroke"
        opacity={specOpacity}
      />
      <Rect
        x={0.75}
        y={0.75}
        width={vbW - 1.5}
        height={98.5}
        rx={49.25}
        fill="none"
        stroke={`url(#${brId})`}
        strokeWidth={1.6}
        vectorEffect="non-scaling-stroke"
        opacity={specOpacity}
      />
    </Svg>
  );
}

/**
 * 93dp soft white radial touch glow (measured iOS 27 `TabGlassMotion` glow layer).
 * Rises in 0.1s on touch-down, rides the finger/lens, and expands 3× on release.
 */
function TouchGlow(): React.JSX.Element {
  const rawId = useId();
  const safeId = rawId.replace(/[^a-zA-Z0-9_-]/g, '');
  const id = `liquid-touch-glow-${safeId}`;
  return (
    <Svg width={GLOW_DIAMETER_DP} height={GLOW_DIAMETER_DP} viewBox="0 0 100 100">
      <Defs>
        <RadialGradient id={id} cx="50%" cy="50%" r="50%">
          <Stop offset="0%" stopColor="#FFFFFF" stopOpacity={1} />
          <Stop offset="45%" stopColor="#FFFFFF" stopOpacity={0.42} />
          <Stop offset="100%" stopColor="#FFFFFF" stopOpacity={0} />
        </RadialGradient>
      </Defs>
      <Rect x={0} y={0} width={100} height={100} fill={`url(#${id})`} />
    </Svg>
  );
}

/**
 * Computes the resting droplet capsule rect: bar inset 4dp on all sides,
 * intersected with the tab slot inset 4dp on both sides.
 */
function dropletRectFor(
  barW: number,
  barH: number,
  pos: number,
  tabCount: number,
): { left: number; width: number; height: number; top: number } {
  'worklet';
  const slot = barW / tabCount;
  const slotLeft = pos * slot;
  const slotRight = slotLeft + slot;
  const left = Math.max(DROPLET_INSET, slotLeft + DROPLET_INSET);
  const right = Math.min(barW - DROPLET_INSET, slotRight - DROPLET_INSET);
  const height = barH - DROPLET_INSET * 2;
  return { left, width: Math.max(height, right - left), height, top: DROPLET_INSET };
}

/**
 * Shared tab glyph + label cell rendered as plain static SVG/Text so colors
 * flip cleanly between Dark and Light mode on Android New Arch.
 * - `selected = false`: unselected copy outside the lens (`1.0×`, fades out
 *   under the lens capsule to prevent double-text ghosting).
 * - `selected = true`: active copy clipped strictly inside the lens capsule,
 *   magnified smoothly to `1.16×` about its own center on lift!
 */
function TabCell({
  tab,
  index,
  selected,
  color,
  dropletPos,
  labelFraction,
  lift,
}: {
  tab: LiquidTabItem;
  index: number;
  selected: boolean;
  color: string;
  dropletPos: SharedValue<number>;
  labelFraction: SharedValue<number>;
  lift: SharedValue<number>;
}): React.JSX.Element {
  const Icon = tab.icon;

  const cellStyle = useAnimatedStyle(() => {
    if (selected) {
      // Exact UIKit CONTENT_MAGNIFICATION = 0.16 (1.16x at full lift) about tab center.
      const s = 1 + CONTENT_MAGNIFICATION * lift.value;
      return { transform: [{ scale: s }] };
    }
    // Hide the unselected copy cleanly beneath the lens capsule to prevent ghosts.
    const d = Math.abs(dropletPos.value - index);
    const prox = d >= 1 ? 0 : 1 - d;
    return { opacity: Math.max(0, 1 - prox * 1.9) };
  });

  const labelStyle = useAnimatedStyle(() => ({
    height: LABEL_DP * labelFraction.value,
    marginTop: LABEL_GAP * labelFraction.value,
    opacity: labelFraction.value,
  }));

  return (
    <Animated.View style={[styles.tabSlot, cellStyle]}>
      <View style={styles.iconBox}>
        <Icon size={ICON_DP} color={color} weight="regular" />
      </View>
      <Animated.View style={[styles.labelWrap, labelStyle]}>
        <Animated.Text style={[styles.label, { color }]}>{tab.label}</Animated.Text>
      </Animated.View>
    </Animated.View>
  );
}

function IconLayer({
  tabs,
  selected,
  color,
  dropletPos,
  labelFraction,
  lift,
}: {
  tabs: LiquidTabItem[];
  selected: boolean;
  color: string;
  dropletPos: SharedValue<number>;
  labelFraction: SharedValue<number>;
  lift: SharedValue<number>;
}): React.JSX.Element {
  return (
    <>
      {tabs.map((tab, index) => (
        <TabCell
          key={tab.key}
          tab={tab}
          index={index}
          selected={selected}
          color={color}
          dropletPos={dropletPos}
          labelFraction={labelFraction}
          lift={lift}
        />
      ))}
    </>
  );
}

export function LiquidNavbar({
  tabs,
  selectedIndex,
  onSelect,
  labelFraction,
  lift,
  settings,
  accentColor,
}: LiquidNavbarProps): React.JSX.Element {
  const insets = useSafeAreaInsets();
  const { width: screenWidth } = useWindowDimensions();

  const screenWidthSv = useSharedValue(screenWidth);
  useEffect(() => {
    screenWidthSv.value = screenWidth;
  }, [screenWidth, screenWidthSv]);

  const fullHeight = settings.barHeight;
  const shrunkHeight = settings.shrunkHeight;

  const dropletPos = useSharedValue(selectedIndex);
  const hoveredIndex = useSharedValue(selectedIndex);
  const activatedSv = useSharedValue(selectedIndex);
  const draggingSv = useSharedValue(false);

  // Independent UIKit motion channels.
  const platterOpacity = useSharedValue(1);
  const barPress = useSharedValue(0);
  const glowX = useSharedValue(0);
  const glowAlpha = useSharedValue(0);
  const glowExpand = useSharedValue(0);
  const deformX = useSharedValue(0);
  const deformY = useSharedValue(0);
  const holdDeformX = useSharedValue(0);
  const holdDeformY = useSharedValue(0);
  const moveDir = useSharedValue(1);

  const lastActivatedRef = React.useRef(selectedIndex);
  const handleSelect = useCallback(
    (index: number) => {
      lastActivatedRef.current = index;
      onSelect(index);
    },
    [onSelect],
  );

  // Derive hovered tab and activate within HOVER_THRESHOLD while dragging.
  useAnimatedReaction(
    () => ({ pos: dropletPos.value, dragging: draggingSv.value }),
    (v) => {
      'worklet';
      const nearest = Math.max(0, Math.min(tabs.length - 1, Math.round(v.pos)));
      if (hoveredIndex.value !== nearest) hoveredIndex.value = nearest;
      if (
        v.dragging &&
        Math.abs(v.pos - nearest) <= HOVER_THRESHOLD &&
        nearest !== activatedSv.value
      ) {
        activatedSv.value = nearest;
        runOnJS(handleSelect)(nearest);
      }
    },
    [dropletPos, draggingSv, hoveredIndex, activatedSv, tabs.length, handleSelect],
  );

  const barWidth = useDerivedValue(() => {
    const full = screenWidthSv.value * settings.barWidthPct;
    const shrunk = full * settings.shrunkWidthPct;
    return full - (full - shrunk) * (1 - labelFraction.value);
  });

  const barHeight = useDerivedValue(() => {
    return fullHeight - (fullHeight - shrunkHeight) * (1 - labelFraction.value);
  });

  const startGlide = useCallback(
    (index: number) => {
      'worklet';
      const clamped = Math.max(0, Math.min(tabs.length - 1, Math.round(index)));
      const dist = clamped - dropletPos.value;
      const absDist = Math.abs(dist);
      if (absDist > 0.05) {
        moveDir.value = dist >= 0 ? 1 : -1;
        // Measured UIKit curve scales cleanly from 1-tab hops to multi-tab jumps.
        const amp = Math.min(1, 0.56 + absDist * 0.22);
        const peakX = amp * GLIDE_PEAK_X;
        const peakY = amp * GLIDE_PEAK_Y;
        deformX.value = withSequence(
          withTiming(peakX, { duration: 115, easing: Easing.out(Easing.cubic) }),
          withTiming(-peakX * 0.28, { duration: 220, easing: Easing.inOut(Easing.sin) }),
          withTiming(peakX * 0.10, { duration: 150, easing: Easing.inOut(Easing.sin) }),
          withSpring(0, STRETCH_SETTLE_SPRING),
        );
        deformY.value = withSequence(
          withTiming(-peakY, { duration: 115, easing: Easing.out(Easing.cubic) }),
          withTiming(peakY * 0.32, { duration: 220, easing: Easing.inOut(Easing.sin) }),
          withTiming(-peakY * 0.09, { duration: 150, easing: Easing.inOut(Easing.sin) }),
          withSpring(0, STRETCH_SETTLE_SPRING),
        );
      } else {
        deformX.value = withSpring(0, STRETCH_SETTLE_SPRING);
        deformY.value = withSpring(0, STRETCH_SETTLE_SPRING);
      }
      dropletPos.value = withSpring(clamped, TRAVEL_SPRING, (finished) => {
        'worklet';
        if (finished && clamped !== activatedSv.value) {
          activatedSv.value = clamped;
          runOnJS(handleSelect)(clamped);
        }
      });
    },
    [tabs.length, dropletPos, activatedSv, handleSelect, deformX, deformY, moveDir],
  );

  const releaseLift = useCallback(() => {
    'worklet';
    // Cancel any pending delayed hold animations cleanly so quick taps never zoom.
    if (lift.value < 0.01 && barPress.value < 0.01) {
      cancelAnimation(barPress);
      cancelAnimation(lift);
      cancelAnimation(platterOpacity);
      cancelAnimation(glowAlpha);
      cancelAnimation(glowExpand);
      cancelAnimation(holdDeformX);
      cancelAnimation(holdDeformY);
      barPress.value = 0;
      lift.value = 0;
      platterOpacity.value = 1;
      glowAlpha.value = 0;
      glowExpand.value = 0;
      holdDeformX.value = 0;
      holdDeformY.value = 0;
      return;
    }
    barPress.value = withSpring(0, BAR_PRESS_SPRING);
    lift.value = withSpring(0, LIFT_FALL_SPRING);
    // Real iOS platter returns slower than lift falls (0.40s critically damped).
    platterOpacity.value = withSpring(1, PLATTER_RETURN_SPRING);
    // Touch glow expands 3x as it fades over 0.50s.
    glowAlpha.value = withSpring(0, GLOW_FALL_SPRING);
    glowExpand.value = withSpring(1, GLOW_FALL_SPRING);
    if (lift.value > 0.15) {
      holdDeformX.value = withSequence(
        withTiming(-0.028, { duration: 120, easing: Easing.inOut(Easing.sin) }),
        withSpring(0, STRETCH_SETTLE_SPRING),
      );
      holdDeformY.value = withSequence(
        withTiming(0.032, { duration: 120, easing: Easing.inOut(Easing.sin) }),
        withSpring(0, STRETCH_SETTLE_SPRING),
      );
    } else {
      holdDeformX.value = withTiming(0, { duration: 90 });
      holdDeformY.value = withTiming(0, { duration: 90 });
    }
  }, [barPress, lift, platterOpacity, glowAlpha, glowExpand, holdDeformX, holdDeformY]);

  // Guard against echoing our own activation back into a restarted glide.
  useEffect(() => {
    if (selectedIndex !== lastActivatedRef.current) {
      runOnUI(startGlide)(selectedIndex);
    }
  }, [selectedIndex, startGlide]);

  const downX = useSharedValue(0);
  const downY = useSharedValue(0);
  const fingerPos = useSharedValue(selectedIndex);
  const dragActive = useSharedValue(0);
  const dragStartPos = useSharedValue(0);
  const dragStartSlot = useSharedValue(0);
  const movedDistance = useSharedValue(0);
  const gestureEnded = useSharedValue(false);
  const panOwned = useSharedValue(false);
  const liftTriggered = useSharedValue(false);
  const tapHandled = useSharedValue(false);

  const pan = Gesture.Pan()
    .maxPointers(1)
    .onBegin((event) => {
      'worklet';
      downX.value = event.x;
      downY.value = event.y;
      dragStartPos.value = dropletPos.value;
      dragStartSlot.value = barWidth.value / tabs.length;
      fingerPos.value = dropletPos.value;
      // Keep dragActive at 0 on touch-down so touching/tapping never triggers a
      // spring-lag overstretch spike (enabled in onUpdate only once dragging).
      cancelAnimation(dragActive);
      dragActive.value = 0;
      deformX.value = withTiming(0, { duration: 60 });
      deformY.value = withTiming(0, { duration: 60 });
      movedDistance.value = 0;
      gestureEnded.value = false;
      panOwned.value = false;
      liftTriggered.value = false;
      tapHandled.value = false;
      draggingSv.value = true;

      // Gate lens lift, whole-bar press growth, platter fade, glow bloom, and hold
      // wobble behind HOLD_DELAY_MS (150ms) so quick tab-switch taps never zoom.
      barPress.value = withDelay(HOLD_DELAY_MS, withSpring(1, BAR_PRESS_SPRING));
      lift.value = withDelay(HOLD_DELAY_MS, withSpring(1, LIFT_RISE_SPRING));
      platterOpacity.value = withDelay(HOLD_DELAY_MS, withSpring(0, LIFT_RISE_SPRING));
      glowX.value = event.x;
      glowExpand.value = 0;
      glowAlpha.value = withDelay(HOLD_DELAY_MS, withSpring(1, GLOW_RISE_SPRING));

      holdDeformX.value = withDelay(
        HOLD_DELAY_MS,
        withSequence(
          withTiming(HOLD_PEAK_X, { duration: 145, easing: Easing.inOut(Easing.sin) }),
          withTiming(-HOLD_PEAK_X * 0.25, { duration: 180, easing: Easing.inOut(Easing.sin) }),
          withSpring(0, STRETCH_SETTLE_SPRING),
        ),
      );
      holdDeformY.value = withDelay(
        HOLD_DELAY_MS,
        withSequence(
          withTiming(-HOLD_PEAK_Y, { duration: 145, easing: Easing.inOut(Easing.sin) }),
          withTiming(HOLD_PEAK_Y * 0.26, { duration: 180, easing: Easing.inOut(Easing.sin) }),
          withSpring(0, STRETCH_SETTLE_SPRING),
        ),
      );
    })
    .onStart(() => {
      'worklet';
      panOwned.value = true;
      // Skip the hold delay immediately when the user starts dragging before 150ms.
      if (!liftTriggered.value && lift.value < 0.05) {
        liftTriggered.value = true;
        barPress.value = withSpring(1, BAR_PRESS_SPRING);
        lift.value = withSpring(1, LIFT_RISE_SPRING);
        platterOpacity.value = withSpring(0, LIFT_RISE_SPRING);
        glowAlpha.value = withSpring(1, GLOW_RISE_SPRING);
        holdDeformX.value = withSequence(
          withTiming(HOLD_PEAK_X, { duration: 145, easing: Easing.inOut(Easing.sin) }),
          withTiming(-HOLD_PEAK_X * 0.25, { duration: 180, easing: Easing.inOut(Easing.sin) }),
          withSpring(0, STRETCH_SETTLE_SPRING),
        );
        holdDeformY.value = withSequence(
          withTiming(-HOLD_PEAK_Y, { duration: 145, easing: Easing.inOut(Easing.sin) }),
          withTiming(HOLD_PEAK_Y * 0.26, { duration: 180, easing: Easing.inOut(Easing.sin) }),
          withSpring(0, STRETCH_SETTLE_SPRING),
        );
      }
    })
    .onUpdate((event) => {
      'worklet';
      panOwned.value = true;
      const dx = event.x - downX.value;
      const dy = event.y - downY.value;
      const nextMoved = Math.max(
        movedDistance.value,
        Math.max(Math.abs(dx), Math.abs(dy)),
      );
      movedDistance.value = nextMoved;
      if (nextMoved >= 4 && dragActive.value === 0) {
        dragActive.value = withTiming(1, { duration: 55 });
      }
      const slot = dragStartSlot.value;
      const rawNext = slot > 0 ? event.x / slot - 0.5 : dragStartPos.value;
      const maxPos = tabs.length - 1;
      const clamped = Math.max(0, Math.min(maxPos, rawNext));

      // Record direction whenever finger moves meaningfully so stop-overshoot
      // flips sign into a natural vertical landing bulge!
      const step = clamped - fingerPos.value;
      if (Math.abs(step) > 0.008) {
        moveDir.value = step > 0 ? 1 : -1;
      }

      // Continuous spring-lag physics: fingerPos updates instantaneously while
      // dropletPos chases it on DRAG_FOLLOW_SPRING. Steady-state lag is strictly
      // proportional to drag speed (with zero cancelled withSequence timers!).
      fingerPos.value = clamped;
      dropletPos.value = withSpring(clamped, DRAG_FOLLOW_SPRING);

      // During scrubs, touch glow rides the lens center (matches Tabs.java).
      const rNow = dropletRectFor(barWidth.value, barHeight.value, clamped, tabs.length);
      glowX.value = rNow.left + rNow.width / 2;
    })
    .onEnd((event) => {
      'worklet';
      gestureEnded.value = true;
      draggingSv.value = false;
      releaseLift();
      // Select the tab nearest the FINGER on release (matches Kotlin & TabGlassGesture).
      const slot = dragStartSlot.value;
      const rawFinger = slot > 0 ? event.x / slot - 0.5 : dragStartPos.value;
      const target =
        movedDistance.value < 4
          ? Math.max(0, Math.min(tabs.length - 1, Math.floor(downX.value / slot)))
          : Math.round(Math.max(0, Math.min(tabs.length - 1, rawFinger)));
      fingerPos.value = target;
      // Skip duplicating tap glide deform if the lens was just actively dragged.
      if (movedDistance.value < 4) {
        cancelAnimation(dragActive);
        dragActive.value = 0;
        startGlide(target);
      } else {
        dragActive.value = withTiming(0, { duration: 100 });
        dropletPos.value = withSpring(target, TRAVEL_SPRING, (finished) => {
          'worklet';
          if (finished && target !== activatedSv.value) {
            activatedSv.value = target;
            runOnJS(handleSelect)(target);
          }
        });
      }
    })
    .onFinalize(() => {
      'worklet';
      draggingSv.value = false;
      const wasLifted = lift.value > 0.05;
      releaseLift();
      if (gestureEnded.value || tapHandled.value) return;
      if (movedDistance.value < 4) {
        cancelAnimation(dragActive);
        dragActive.value = 0;
      } else {
        dragActive.value = withTiming(0, { duration: 100 });
      }
      if (!panOwned.value) {
        // Long-hold (> Tap maxDuration 500ms) released without dragging:
        // neither pan.onEnd nor tap.onEnd fires, so switch to the held tab here.
        if (wasLifted && movedDistance.value < 4) {
          const slot = barWidth.value / tabs.length;
          if (slot > 0) {
            const target = Math.max(0, Math.min(tabs.length - 1, Math.floor(downX.value / slot)));
            fingerPos.value = target;
            startGlide(target);
          }
        }
        return;
      }
      fingerPos.value = activatedSv.value;
      startGlide(activatedSv.value);
    });

  const tap = Gesture.Tap().onEnd((event) => {
    'worklet';
    tapHandled.value = true;
    draggingSv.value = false;
    cancelAnimation(dragActive);
    dragActive.value = 0;
    releaseLift();
    const slot = barWidth.value / tabs.length;
    const target = Math.max(0, Math.min(tabs.length - 1, Math.floor(event.x / slot)));
    fingerPos.value = target;
    startGlide(target);
  });

  const gestures = Gesture.Exclusive(pan, tap);

  const barWrapStyle = useAnimatedStyle(() => {
    const bw = barWidth.value;
    // Exact measured UIKit whole-bar width growth (+14.58dp while pressed).
    const s = bw > 0 ? 1 + (BAR_PRESS_GROW_DP * barPress.value) / bw : 1;
    return {
      width: bw,
      height: barHeight.value,
      transform: [{ scale: s }],
    };
  });

  const barStyle = useAnimatedStyle(() => ({
    borderRadius: barHeight.value / 2,
  }));

  const barGlassWrapStyle = useAnimatedStyle(() => ({
    width: barWidth.value + OUTSET * 2,
    height: barHeight.value + OUTSET * 2,
  }));

  const barPressBrightenStyle = useAnimatedStyle(() => ({
    opacity: BAR_PRESS_BRIGHTEN * lift.value,
  }));

  const touchGlowStyle = useAnimatedStyle(() => ({
    opacity: GLOW_MAX_OPACITY * glowAlpha.value,
    transform: [
      { translateX: glowX.value - GLOW_DIAMETER_DP / 2 },
      { translateY: barHeight.value / 2 - GLOW_DIAMETER_DP / 2 },
      { scale: 1 + 2.0 * glowExpand.value },
    ],
  }));

  const dropletRect = useDerivedValue(() =>
    dropletRectFor(barWidth.value, barHeight.value, dropletPos.value, tabs.length),
  );

  // Compute proportional additive expansion (32dp expanded / 22dp shrunk) +
  // continuous spring-lag drag deformation + momentum stop bulge (no corner squish).
  const lensTransform = useDerivedValue(() => {
    'worklet';
    const rect = dropletRect.value;
    const dx = deformX.value;
    const dy = deformY.value;

    // Signed spring lag along travel direction:
    //   > 0 while dragging/accelerating -> stretches wide (+X), squashes flat (-Y).
    //   < 0 when spring overshoots a sudden stop -> compresses (-X), bulges tall (+Y).
    const signedLag = (fingerPos.value - dropletPos.value) * moveDir.value * dragActive.value;
    const mag = Math.abs(signedLag);
    const norm = mag / (mag + LAG_HALF_SLOTS);
    const dirSign = signedLag >= 0 ? 1 : -1;
    const dragSX = dirSign * norm * DRAG_LAG_STRETCH_X;
    const dragSY = -dirSign * norm * DRAG_LAG_SQUASH_Y;

    const liftAddDp =
      LIFT_ADD_SHRUNK_DP + (LIFT_ADD_FULL_DP - LIFT_ADD_SHRUNK_DP) * labelFraction.value;
    const liftAdd = liftAddDp * lift.value;
    const addSx = (rect.width + liftAdd) / rect.width;
    const addSy = (rect.height + liftAdd) / rect.height;
    const scaleX = Math.max(0.62, addSx * (1 + dx + holdDeformX.value + dragSX));
    const scaleY = Math.max(0.55, addSy * (1 + dy + holdDeformY.value + dragSY));
    const leadX = dx > 0 ? moveDir.value * (dx / GLIDE_PEAK_X) * LEAD_PX : 0;
    return { rect, scaleX, scaleY, leadX, dragSX, dragSY };
  });

  const dropletFrameStyle = useAnimatedStyle(() => {
    const { rect, scaleX, scaleY, leadX } = lensTransform.value;
    return {
      width: rect.width,
      height: rect.height,
      borderRadius: rect.height / 2,
      transform: [
        { translateX: rect.left + leadX },
        { translateY: rect.top },
        { scaleX },
        { scaleY },
      ],
    };
  });

  // Inverse scale on the inner clipped SelectedIconRow keeps glyphs undistorted
  // even while the capsule squashes & stretches at high drag speeds.
  const lensCounterScaleStyle = useAnimatedStyle(() => {
    const { rect, scaleX, scaleY } = lensTransform.value;
    return {
      width: rect.width,
      height: rect.height,
      transform: [{ scaleX: 1 / scaleX }, { scaleY: 1 / scaleY }],
    };
  });

  const lensSelectedRowOffsetStyle = useAnimatedStyle(() => {
    const { rect, leadX } = lensTransform.value;
    return {
      width: barWidth.value,
      height: barHeight.value,
      transform: [{ translateX: -(rect.left + leadX) }, { translateY: -rect.top }],
    };
  });

  const restingPlatterStyle = useAnimatedStyle(() => {
    const { rect, leadX, dragSX, dragSY } = lensTransform.value;
    const dx = deformX.value;
    const dy = deformY.value;
    return {
      width: rect.width,
      height: rect.height,
      borderRadius: rect.height / 2,
      opacity: platterOpacity.value,
      transform: [
        { translateX: rect.left + leadX },
        { translateY: rect.top },
        { scaleX: Math.max(0.62, 1 + dx + dragSX) },
        { scaleY: Math.max(0.55, 1 + dy + dragSY) },
      ],
    };
  });

  const dropletGlassWrapStyle = useAnimatedStyle(() => {
    const rect = dropletRect.value;
    return {
      width: rect.width + OUTSET * 2,
      height: rect.height + OUTSET * 2,
    };
  });

  const dropletLensOpacityStyle = useAnimatedStyle(() => ({
    opacity: lift.value,
  }));

  const lite = settings.liteMode;
  const useRefraction = HAS_REFRACTION && !lite;
  const dark = settings.mode === 'dark';
  const tintMix = dark
    ? DARK_TINT_MIX
    : Math.min(1, 0.65 + settings.legibilityVeil * 1.1);
  const effectiveVeil = dark
    ? settings.legibilityVeil
    : useRefraction
      ? 0
      : settings.legibilityVeil * 0.45;

  const tintColor: [number, number, number] = dark
    ? [24 / 255, 24 / 255, 28 / 255]
    : [1, 1, 1];
  const accentRgb = useMemo(() => hexToRgbUnit(accentColor), [accentColor]);
  const iconActive = dark ? '#FFFFFF' : '#111111';
  const iconInactive = dark ? 'rgba(255,255,255,0.68)' : 'rgba(0,0,0,0.58)';
  const veilColor = dark ? '#000000' : '#FFFFFF';
  const restPillColor = lite
    ? dark
      ? 'rgba(255,255,255,0.14)'
      : 'rgba(0,0,0,0.09)'
    : dark
      ? 'rgba(255,255,255,0.15)'
      : 'rgba(0,0,0,0.125)';
  const fallbackFill = dark ? 'rgba(28,28,32,0.34)' : 'rgba(245,245,250,0.62)';
  const liteBarBg = dark ? '#1C1C20' : '#F4F4F7';
  const liteBarBorder = dark ? 'rgba(255,255,255,0.12)' : 'rgba(0,0,0,0.10)';
  const liteLensBg = dark ? 'rgba(255,255,255,0.16)' : 'rgba(255,255,255,0.48)';
  const liteLensBorder = dark ? 'rgba(255,255,255,0.30)' : 'rgba(0,0,0,0.16)';
  const lensShadowColor = dark ? 'rgba(0,0,0,0.28)' : 'rgba(0,0,0,0.12)';
  const shadowOpacity = dark ? 0.28 : 0.14;
  const blurRadiusDp = settings.barBlur * 0.06;

  const initialBarW = screenWidth * settings.barWidthPct;
  const barAspect = initialBarW / settings.barHeight;

  return (
    <View style={[styles.root, { bottom: insets.bottom + 16 }]}>
      <Animated.View
        style={[styles.barWrap, styles.floatingShadow, { shadowOpacity }, barWrapStyle]}
      >
        <GestureDetector gesture={gestures}>
          <Animated.View style={styles.bar}>
            {/* 1. Bar surface: opaque (Lite), native AGSL GlassView, or expo-blur fallback */}
            <Animated.View style={[styles.glassContainer, barStyle]}>
              {lite ? (
                <View
                  style={[
                    StyleSheet.absoluteFill,
                    styles.liteBar,
                    { backgroundColor: liteBarBg, borderColor: liteBarBorder },
                  ]}
                />
              ) : useRefraction ? (
                <Animated.View style={[styles.glassFill, barGlassWrapStyle]}>
                  <GlassView
                    style={StyleSheet.absoluteFill}
                    mode="bar"
                    glowStrength={settings.refractionStrength}
                    bendScale={1}
                    tintMix={tintMix}
                    tintColor={tintColor}
                    accentColor={accentRgb}
                    blurRadius={blurRadiusDp}
                  />
                </Animated.View>
              ) : (
                <>
                  <BlurView
                    style={StyleSheet.absoluteFill}
                    intensity={settings.barBlur}
                    tint={dark ? 'dark' : 'light'}
                    experimentalBlurMethod="dimezisBlurView"
                    blurReductionFactor={1}
                  />
                  <View style={[StyleSheet.absoluteFill, { backgroundColor: fallbackFill }]} />
                </>
              )}
              {!lite ? (
                <>
                  <View
                    style={[styles.veil, { backgroundColor: veilColor, opacity: effectiveVeil }]}
                  />
                  {/* Whole-bar +11/255 press brightening (measured iOS 27). */}
                  <Animated.View
                    style={[styles.veil, styles.brightenWhite, barPressBrightenStyle]}
                    pointerEvents="none"
                  />
                  {/* 93dp soft white touch glow clipped inside bar capsule. */}
                  <Animated.View style={[styles.touchGlowWrap, touchGlowStyle]} pointerEvents="none">
                    <TouchGlow />
                  </Animated.View>
                  <EdgeLight
                    intensity={settings.edgeLight}
                    aspect={barAspect}
                    accentHex={accentColor}
                    dark={dark}
                  />
                </>
              ) : null}
            </Animated.View>

            {/* 2. Resting selection platter (fades out on lift, returns on 0.40s spring). */}
            <Animated.View style={[styles.overlayLayer, { zIndex: 1 }]} pointerEvents="none">
              <Animated.View
                style={[
                  styles.dropletFrame,
                  { backgroundColor: restPillColor },
                  restingPlatterStyle,
                ]}
              />
            </Animated.View>

            {/* 3. Unselected tab content (1.0x, fades cleanly under the lens to prevent ghosts). */}
            <Animated.View style={[styles.iconRow, { zIndex: 2 }]} pointerEvents="none">
              <IconLayer
                tabs={tabs}
                selected={false}
                color={iconInactive}
                dropletPos={dropletPos}
                labelFraction={labelFraction}
                lift={lift}
              />
            </Animated.View>

            {/* 4. Lifted lens: clean opaque capsule (Lite), or GPU-blurred background-refracting GlassView */}
            <Animated.View style={[styles.overlayLayer, { zIndex: 3 }]} pointerEvents="none">
              {lite ? (
                <>
                  <Animated.View
                    style={[
                      styles.dropletLensShadow,
                      { backgroundColor: lensShadowColor },
                      dropletFrameStyle,
                      dropletLensOpacityStyle,
                    ]}
                  />
                  <Animated.View
                    style={[
                      styles.dropletLensHost,
                      styles.liteLens,
                      { backgroundColor: liteLensBg, borderColor: liteLensBorder },
                      dropletFrameStyle,
                      dropletLensOpacityStyle,
                    ]}
                  />
                </>
              ) : useRefraction ? (
                <Animated.View
                  style={[styles.dropletLensHostUnclipped, dropletFrameStyle, dropletLensOpacityStyle]}
                >
                  <Animated.View style={[styles.dropletGlass, dropletGlassWrapStyle]}>
                    <GlassView
                      style={StyleSheet.absoluteFill}
                      mode="droplet"
                      magnification={1.0}
                      tintMix={tintMix}
                      tintColor={tintColor}
                      accentColor={accentRgb}
                      glowStrength={settings.refractionStrength}
                      blurRadius={blurRadiusDp}
                    />
                  </Animated.View>
                </Animated.View>
              ) : (
                <Animated.View
                  style={[
                    styles.dropletLensHost,
                    styles.fallbackLens,
                    {
                      backgroundColor: dark
                        ? 'rgba(255,255,255,0.16)'
                        : 'rgba(255,255,255,0.52)',
                      borderColor: dark ? 'rgba(0,0,0,0.28)' : 'rgba(0,0,0,0.18)',
                    },
                    dropletFrameStyle,
                    dropletLensOpacityStyle,
                  ]}
                />
              )}
            </Animated.View>

            {/* 5. Active tab content clipped strictly to the lens capsule & magnified to 1.16x! */}
            <Animated.View style={[styles.overlayLayer, { zIndex: 4 }]} pointerEvents="none">
              <Animated.View style={[styles.dropletFrame, styles.clipHidden, dropletFrameStyle]}>
                <Animated.View style={[styles.counterOrigin, lensCounterScaleStyle]}>
                  <Animated.View style={[styles.selectedIconRow, lensSelectedRowOffsetStyle]}>
                    <IconLayer
                      tabs={tabs}
                      selected
                      color={iconActive}
                      dropletPos={dropletPos}
                      labelFraction={labelFraction}
                      lift={lift}
                    />
                  </Animated.View>
                </Animated.View>
              </Animated.View>
            </Animated.View>
          </Animated.View>
        </GestureDetector>
      </Animated.View>
    </View>
  );
}

const styles = StyleSheet.create({
  root: {
    position: 'absolute',
    left: 0,
    right: 0,
    alignItems: 'center',
    zIndex: 10,
  },
  barWrap: {
    position: 'relative',
  },
  floatingShadow: {
    shadowColor: '#000000',
    shadowOffset: { width: 0, height: 10 },
    shadowOpacity: 0.28,
    shadowRadius: 24,
  },
  bar: {
    position: 'absolute',
    left: 0,
    right: 0,
    top: 0,
    bottom: 0,
    overflow: 'visible',
  },
  glassContainer: {
    position: 'absolute',
    left: 0,
    right: 0,
    top: 0,
    bottom: 0,
    overflow: 'hidden',
  },
  glassFill: {
    position: 'absolute',
    left: -OUTSET,
    top: -OUTSET,
  },
  dropletGlass: {
    position: 'absolute',
    left: -OUTSET,
    top: -OUTSET,
  },
  veil: {
    position: 'absolute',
    left: 0,
    right: 0,
    top: 0,
    bottom: 0,
  },
  brightenWhite: {
    backgroundColor: '#FFFFFF',
  },
  touchGlowWrap: {
    position: 'absolute',
    left: 0,
    top: 0,
    width: GLOW_DIAMETER_DP,
    height: GLOW_DIAMETER_DP,
  },
  iconRow: {
    position: 'absolute',
    left: 0,
    right: 0,
    top: 0,
    bottom: 0,
    flexDirection: 'row',
  },
  selectedIconRow: {
    position: 'absolute',
    left: 0,
    top: 0,
    flexDirection: 'row',
  },
  tabSlot: {
    flex: 1,
    alignItems: 'center',
    justifyContent: 'center',
  },
  iconBox: {
    width: ICON_DP,
    height: ICON_DP,
  },
  labelWrap: {
    alignItems: 'center',
    justifyContent: 'center',
    overflow: 'hidden',
  },
  label: {
    fontFamily: 'Inter-Regular',
    fontSize: 11,
    lineHeight: 14,
    includeFontPadding: false,
    textAlignVertical: 'center',
  },
  overlayLayer: {
    position: 'absolute',
    left: 0,
    right: 0,
    top: 0,
    bottom: 0,
    overflow: 'visible',
  },
  dropletLensHost: {
    position: 'absolute',
    left: 0,
    top: 0,
    overflow: 'hidden',
  },
  dropletLensHostUnclipped: {
    position: 'absolute',
    left: 0,
    top: 0,
    overflow: 'visible',
  },
  dropletLensShadow: {
    position: 'absolute',
    left: 0,
    top: 3,
  },
  dropletFrame: {
    position: 'absolute',
    left: 0,
    top: 0,
  },
  clipHidden: {
    overflow: 'hidden',
  },
  counterOrigin: {
    position: 'absolute',
    left: 0,
    top: 0,
  },
  fallbackLens: {
    borderRadius: 9999,
    borderWidth: 1,
  },
  liteBar: {
    borderRadius: 9999,
    borderWidth: 1,
  },
  liteLens: {
    borderWidth: 1,
  },
});
