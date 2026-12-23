/**
 * Liquid Glass floating pill navbar (Android API 33+ native AGSL shader via
 * `liquid-glass-refraction`, with `expo-blur` fallback below API 33).
 *
 * Architecture:
 * - Bar glass (`GlassView` mode="bar") and droplet (`GlassView` mode="droplet")
 *   sit inside plain animated host wrappers enlarged by OUTSET (24dp each side)
 *   so the native view is sized by Yoga layout and never receives animated
 *   width/height props directly.
 * - Single IconRow sits fixed above the droplet (zIndex 3 vs 2). Icons never
 *   raise, never scale, and are never duplicated in the back capture; active
 *   state fades smoothly on the UI thread by proximity to `dropletPos`.
 * - Gestures use `Gesture.Exclusive(pan, tap)`: relative dragging with UIKit-
 *   measured follow spring (`omega = 32, zeta = 0.903`) and 150ms hold gate
 *   (HOLD_SCALE 1.4 with matching elastic X/Y squish-and-stretch pop + whole-bar
 *   press growth), and tap gliding on the measured UIKit selection spring
 *   (`omega = 2*pi/0.4, zeta = 0.85`) with asymmetric stretch/squash & lead.
 * - Edge light renders a continuous hairline Fresnel perimeter (crisp dark
 *   outline in light mode) plus corner-anchored radial specular highlights.
 */

import React, { useCallback, useEffect, useId, useMemo, useRef, useState } from 'react';
import { Platform, StyleSheet, useWindowDimensions, View } from 'react-native';
import Animated, {
  Easing,
  runOnJS,
  runOnUI,
  useAnimatedReaction,
  useAnimatedStyle,
  useDerivedValue,
  useSharedValue,
  withDelay,
  withSequence,
  withSpring,
  withTiming,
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
const HOLD_SCALE = 1.4;
const BAR_PRESS_SCALE = 1.028;
const HOVER_THRESHOLD = 0.28;
const ICON_DP = 26;
const LABEL_DP = 14;
const LABEL_GAP = 2;

// UIKit-measured iOS 27 spring constants (Codename One TabGlassMotion / TabGlassGesture):
// stiffness = omega^2 * mass, damping = 2 * zeta * omega * mass (mass = 1).
const TRAVEL_SPRING = { stiffness: 247, damping: 26.7, mass: 1 }; // omega=2pi/0.4, zeta=0.85
const DRAG_FOLLOW_SPRING = { stiffness: 1024, damping: 57.8, mass: 1 }; // omega=32, zeta=0.903
const LIFT_EXPAND_SPRING = { stiffness: 504, damping: 30.5, mass: 1 }; // omega=2pi/0.28, zeta=0.68
const LIFT_FALL_SPRING = { stiffness: 460, damping: 33, mass: 1 };
const BAR_PRESS_SPRING = { stiffness: 311, damping: 20.9, mass: 1 }; // omega=17.63, zeta=0.593
const STRETCH_SETTLE_SPRING = { stiffness: 210, damping: 14, mass: 1 };
const DRAG_RELAX_SPRING = { stiffness: 190, damping: 15, mass: 1 };

// Measured iOS 27 asymmetric ratio (STRETCH_X +0.114 / STRETCH_Y -0.157 ≈ 1 : -1.38),
// scaled modestly for crisp, unmistakable water-droplet squish & stretch on device.
const GLIDE_PEAK_X = 0.16;
const GLIDE_PEAK_Y = 0.19;
const HOLD_PEAK_X = 0.14;
const HOLD_PEAK_Y = 0.16;
const MAX_EDGE_SQUASH_X = 0.12;
const MAX_EDGE_SQUASH_Y = 0.13;
const DRAG_MAX_X = 0.22;
const DRAG_MAX_Y = 0.20;
const DRAG_STRETCH_VELOCITY_PX = 1650;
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
  /** 0 = droplet resting, 1 = droplet held (enlarged & clear). */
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
 * Continuous hairline Fresnel rim + dual opposite-corner radial specular
 * highlights (top-left & bottom-right). Uses React `useId()` so sibling SVGs
 * (bar and droplet) never share colliding gradient IDs.
 */
function EdgeLight({
  intensity,
  aspect,
  accentHex,
  dark = true,
  isDroplet = false,
}: {
  intensity: number;
  aspect: number;
  accentHex?: string;
  dark?: boolean;
  isDroplet?: boolean;
}): React.JSX.Element {
  const rawId = useId();
  const safeId = rawId.replace(/[^a-zA-Z0-9_-]/g, '');
  const tlId = `liquid-edge-tl-${safeId}`;
  const brId = `liquid-edge-br-${safeId}`;

  const safeAspect = Number.isFinite(aspect) && aspect > 0.2 ? aspect : 1;
  const vbW = Math.max(100, Math.round(safeAspect * 100));
  // 45-degree corner point on the capsule end-cap (radius 49 inside 100px height).
  const cx = Math.min(0.49, 14.36 / Math.max(1, vbW - 2));
  const cy = 14.36 / 98;
  const rimTint = tintTowardWhite(accentHex, 0.72);
  const baseStroke = dark || isDroplet ? rimTint : 'rgba(0,0,0,1)';
  const baseOpacity = dark
    ? (isDroplet ? 0.20 : 0.24) * intensity
    : (isDroplet ? 0.14 : 0.11);
  const specOpacity = dark ? intensity : (isDroplet ? intensity * 0.65 : intensity * 0.55);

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
      {/* Continuous subtle perimeter: Fresnel rim in dark mode, whisper dark hairline in light mode. */}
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
 * Mirrors the droplet's live aspect ratio into React state (rounded to 0.01)
 * because react-native-svg parses `viewBox` on the JS thread.
 */
function DropletEdgeLight({
  aspectSv,
  intensity,
  accentHex,
  dark,
  initialAspect,
}: {
  aspectSv: SharedValue<number>;
  intensity: number;
  accentHex?: string;
  dark: boolean;
  initialAspect: number;
}): React.JSX.Element {
  const [aspect, setAspect] = useState(initialAspect);
  useAnimatedReaction(
    () => Math.round(aspectSv.value * 100) / 100,
    (rounded, prev) => {
      if (prev === null || rounded !== prev) {
        runOnJS(setAspect)(rounded);
      }
    },
    [aspectSv],
  );
  return <EdgeLight intensity={intensity} aspect={aspect} accentHex={accentHex} dark={dark} isDroplet />;
}

/**
 * Computes the resting droplet capsule rect: bar inset 4dp on all sides,
 * intersected with the tab slot inset 4dp on both sides so every tab (end
 * tabs included) shares an exact center with its droplet.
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

function TabContent({
  tab,
  index,
  dropletPos,
  labelFraction,
  iconActive,
  iconInactive,
}: {
  tab: LiquidTabItem;
  index: number;
  dropletPos: SharedValue<number>;
  labelFraction: SharedValue<number>;
  iconActive: string;
  iconInactive: string;
}): React.JSX.Element {
  const Icon = tab.icon;

  const prox = useDerivedValue(() => {
    'worklet';
    const d = Math.abs(dropletPos.value - index);
    return d >= 1 ? 0 : 1 - d;
  });

  // Crossfade two plain static icon/label layers on the GPU UI thread.
  // Avoids phosphor-react-native + Reanimated 4 animatedProps ignoring color
  // changes on `<G fill>` (which left icons stuck white in light mode).
  const activeOpacityStyle = useAnimatedStyle(() => ({
    opacity: prox.value,
  }));
  const inactiveOpacityStyle = useAnimatedStyle(() => ({
    opacity: 1 - prox.value,
  }));

  const labelStyle = useAnimatedStyle(() => ({
    height: LABEL_DP * labelFraction.value,
    marginTop: LABEL_GAP * labelFraction.value,
    opacity: labelFraction.value,
  }));

  return (
    <>
      <View style={styles.iconBox}>
        <Animated.View style={[StyleSheet.absoluteFill, inactiveOpacityStyle]}>
          <Icon size={ICON_DP} color={iconInactive} weight="regular" />
        </Animated.View>
        <Animated.View style={[StyleSheet.absoluteFill, activeOpacityStyle]}>
          <Icon size={ICON_DP} color={iconActive} weight="regular" />
        </Animated.View>
      </View>
      <Animated.View style={[styles.labelWrap, labelStyle]}>
        <Animated.Text style={[styles.label, { color: iconInactive }, inactiveOpacityStyle]}>
          {tab.label}
        </Animated.Text>
        <Animated.Text
          style={[styles.label, styles.labelOverlay, { color: iconActive }, activeOpacityStyle]}
        >
          {tab.label}
        </Animated.Text>
      </Animated.View>
    </>
  );
}

function IconRow({
  tabs,
  dropletPos,
  labelFraction,
  iconActive,
  iconInactive,
}: {
  tabs: LiquidTabItem[];
  dropletPos: SharedValue<number>;
  labelFraction: SharedValue<number>;
  iconActive: string;
  iconInactive: string;
}): React.JSX.Element {
  return (
    <>
      {tabs.map((tab, index) => (
        <View key={tab.key} style={styles.tabSlot}>
          <TabContent
            tab={tab}
            index={index}
            dropletPos={dropletPos}
            labelFraction={labelFraction}
            iconActive={iconActive}
            iconInactive={iconInactive}
          />
        </View>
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
  // Elastic asymmetric deformation (matching UIKit STRETCH_X / STRETCH_Y ratio):
  // Separate travel/drag and hold-expand channels so cancelling a tap lift never
  // clobbers a tab glide's squish-and-stretch pulse.
  const deformX = useSharedValue(0);
  const deformY = useSharedValue(0);
  const holdDeformX = useSharedValue(0);
  const holdDeformY = useSharedValue(0);
  const barPress = useSharedValue(0);
  const moveDir = useSharedValue(1);

  const lastActivatedRef = useRef(selectedIndex);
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

  const [held, setHeld] = useState(false);
  useAnimatedReaction(
    () => lift.value > 0.02,
    (v, prev) => {
      if (prev !== null && v !== prev) {
        runOnJS(setHeld)(v);
      }
    },
    [lift],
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
        // Measured UIKit curve scales cleanly from 1-tab hops (~0.78x) to multi-tab jumps (1.0x).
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
    barPress.value = withSpring(0, BAR_PRESS_SPRING);
    if (lift.value > 0.15) {
      // Same buoyant water settle on release from a held/expanded lens.
      holdDeformX.value = withSequence(
        withTiming(-0.06, { duration: 95, easing: Easing.out(Easing.cubic) }),
        withTiming(0.025, { duration: 140, easing: Easing.inOut(Easing.sin) }),
        withSpring(0, STRETCH_SETTLE_SPRING),
      );
      holdDeformY.value = withSequence(
        withTiming(0.07, { duration: 95, easing: Easing.out(Easing.cubic) }),
        withTiming(-0.028, { duration: 140, easing: Easing.inOut(Easing.sin) }),
        withSpring(0, STRETCH_SETTLE_SPRING),
      );
    } else {
      holdDeformX.value = withTiming(0, { duration: 90 });
      holdDeformY.value = withTiming(0, { duration: 90 });
    }
    lift.value = withSpring(0, LIFT_FALL_SPRING);
  }, [barPress, holdDeformX, holdDeformY, lift]);

  // Guard against echoing our own activation back into a restarted glide.
  useEffect(() => {
    if (selectedIndex !== lastActivatedRef.current) {
      runOnUI(startGlide)(selectedIndex);
    }
  }, [selectedIndex, startGlide]);

  const downX = useSharedValue(0);
  const downY = useSharedValue(0);
  const lastDragX = useSharedValue(0);
  const lastDragTime = useSharedValue(0);
  const dragVelSv = useSharedValue(0);
  const dragStartPos = useSharedValue(0);
  const dragStartSlot = useSharedValue(0);
  const movedDistance = useSharedValue(0);
  const gestureEnded = useSharedValue(false);
  const panOwned = useSharedValue(false);

  const pan = Gesture.Pan()
    .maxPointers(1)
    .onBegin((event) => {
      'worklet';
      downX.value = event.x;
      downY.value = event.y;
      lastDragX.value = event.x;
      lastDragTime.value = Date.now();
      dragVelSv.value = 0;
      dragStartPos.value = dropletPos.value;
      dragStartSlot.value = barWidth.value / tabs.length;
      movedDistance.value = 0;
      gestureEnded.value = false;
      panOwned.value = false;
      draggingSv.value = true;
      barPress.value = withSpring(1, BAR_PRESS_SPRING);
      lift.value = withDelay(150, withSpring(1, LIFT_EXPAND_SPRING));
      // Matching elastic liquid wave when holding to expand the droplet.
      holdDeformX.value = withDelay(
        150,
        withSequence(
          withTiming(HOLD_PEAK_X, { duration: 115, easing: Easing.out(Easing.cubic) }),
          withTiming(-HOLD_PEAK_X * 0.34, { duration: 195, easing: Easing.inOut(Easing.sin) }),
          withTiming(HOLD_PEAK_X * 0.12, { duration: 150, easing: Easing.inOut(Easing.sin) }),
          withSpring(0, STRETCH_SETTLE_SPRING),
        ),
      );
      holdDeformY.value = withDelay(
        150,
        withSequence(
          withTiming(-HOLD_PEAK_Y, { duration: 115, easing: Easing.out(Easing.cubic) }),
          withTiming(HOLD_PEAK_Y * 0.36, { duration: 195, easing: Easing.inOut(Easing.sin) }),
          withTiming(-HOLD_PEAK_Y * 0.12, { duration: 150, easing: Easing.inOut(Easing.sin) }),
          withSpring(0, STRETCH_SETTLE_SPRING),
        ),
      );
    })
    .onStart(() => {
      'worklet';
      panOwned.value = true;
    })
    .onUpdate((event) => {
      'worklet';
      panOwned.value = true;
      const dx = event.x - downX.value;
      const dy = event.y - downY.value;
      movedDistance.value = Math.max(
        movedDistance.value,
        Math.max(Math.abs(dx), Math.abs(dy)),
      );
      const rawNext = dragStartPos.value + dx / dragStartSlot.value;
      const maxPos = tabs.length - 1;
      const clamped = Math.max(0, Math.min(maxPos, rawNext));
      // UIKit-measured follow spring (omega=32, zeta=0.903) gives natural liquid lag.
      dropletPos.value = withSpring(clamped, DRAG_FOLLOW_SPRING);

      // Blend instantaneous dx/dt with RNGH velocityX so speed response stays crisp
      // and never lags on Android touch coalescing.
      const now = Date.now();
      const dtMs = now - lastDragTime.value;
      let instVel = dragVelSv.value;
      if (dtMs >= 4 && dtMs < 200) {
        instVel = ((event.x - lastDragX.value) / dtMs) * 1000;
        lastDragX.value = event.x;
        lastDragTime.value = now;
      }
      const rnghVel = Number.isFinite(event.velocityX) ? event.velocityX : instVel;
      const rawVel = Math.abs(rnghVel) > 40 ? 0.55 * rnghVel + 0.45 * instVel : instVel;
      const smoothedVel = dragVelSv.value * 0.42 + rawVel * 0.58;
      dragVelSv.value = smoothedVel;

      if (rawNext < 0 || rawNext > maxPos) {
        const overshoot = rawNext < 0 ? -rawNext : rawNext - maxPos;
        const squashX = -Math.min(MAX_EDGE_SQUASH_X, overshoot * 0.18);
        const bulgeY = Math.min(MAX_EDGE_SQUASH_Y, overshoot * 0.20);
        deformX.value = withSequence(
          withTiming(squashX, { duration: 28, easing: Easing.out(Easing.quad) }),
          withSpring(0, DRAG_RELAX_SPRING),
        );
        deformY.value = withSequence(
          withTiming(bulgeY, { duration: 28, easing: Easing.out(Easing.quad) }),
          withSpring(0, DRAG_RELAX_SPRING),
        );
      } else {
        const speed = Math.abs(smoothedVel);
        if (speed > 25) {
          moveDir.value = smoothedVel >= 0 ? 1 : -1;
        }
        // Nonlinear speed curve: gentle at slow scrubs, dramatically stretchy on fast whips.
        // Fast 24ms tracking ensures back-to-back touch frames reach the real speed target
        // immediately, then auto-relax back to round when the finger pauses.
        const frac = Math.min(1, Math.pow(speed / DRAG_STRETCH_VELOCITY_PX, 0.78));
        const liftBoost = 1 + 0.32 * lift.value;
        const targetX = frac * DRAG_MAX_X * liftBoost;
        const targetY = -frac * DRAG_MAX_Y * liftBoost;
        deformX.value = withSequence(
          withTiming(targetX, { duration: 24, easing: Easing.out(Easing.quad) }),
          withSpring(0, DRAG_RELAX_SPRING),
        );
        deformY.value = withSequence(
          withTiming(targetY, { duration: 24, easing: Easing.out(Easing.quad) }),
          withSpring(0, DRAG_RELAX_SPRING),
        );
      }
    })
    .onEnd((event) => {
      'worklet';
      gestureEnded.value = true;
      draggingSv.value = false;
      releaseLift();
      // Like UIKit (TabGlassGesture.java), select the tab nearest the FINGER on release.
      const fingerPos = dragStartPos.value + (event.x - downX.value) / dragStartSlot.value;
      if (movedDistance.value < 4) {
        const index = Math.floor(downX.value / dragStartSlot.value);
        startGlide(Math.max(0, Math.min(tabs.length - 1, index)));
      } else {
        startGlide(Math.round(Math.max(0, Math.min(tabs.length - 1, fingerPos))));
      }
    })
    .onFinalize(() => {
      'worklet';
      draggingSv.value = false;
      releaseLift();
      if (gestureEnded.value || !panOwned.value) return;
      startGlide(activatedSv.value);
    });

  const tap = Gesture.Tap().onEnd((event) => {
    'worklet';
    draggingSv.value = false;
    releaseLift();
    const slot = barWidth.value / tabs.length;
    startGlide(Math.floor(event.x / slot));
  });

  const gestures = Gesture.Exclusive(pan, tap);

  const barWrapStyle = useAnimatedStyle(() => ({
    width: barWidth.value,
    height: barHeight.value,
    transform: [{ scale: 1 + (BAR_PRESS_SCALE - 1) * barPress.value }],
  }));

  const barStyle = useAnimatedStyle(() => ({
    borderRadius: barHeight.value / 2,
  }));

  const barGlassWrapStyle = useAnimatedStyle(() => ({
    width: barWidth.value + OUTSET * 2,
    height: barHeight.value + OUTSET * 2,
  }));

  const dropletRect = useDerivedValue(() =>
    dropletRectFor(barWidth.value, barHeight.value, dropletPos.value, tabs.length),
  );

  const dropletFrameStyle = useAnimatedStyle(() => {
    const rect = dropletRect.value;
    const baseScale = 1 + (HOLD_SCALE - 1) * lift.value;
    const dx = deformX.value;
    const dy = deformY.value;
    const scaleX = Math.max(0.7, baseScale * (1 + dx + holdDeformX.value));
    const scaleY = Math.max(0.7, baseScale * (1 + dy + holdDeformY.value));
    const leadX = dx > 0 ? moveDir.value * (dx / GLIDE_PEAK_X) * LEAD_PX : 0;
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

  const dropletGlassWrapStyle = useAnimatedStyle(() => {
    const rect = dropletRect.value;
    return {
      width: rect.width + OUTSET * 2,
      height: rect.height + OUTSET * 2,
    };
  });

  const dropletAspectSv = useDerivedValue(() => {
    const rect = dropletRect.value;
    return rect.width / rect.height;
  });

  const dark = settings.mode === 'dark';
  // Light mode uses the shader's Apple-measured liquidPill27 wash directly via
  // tintMix (zero double-wash white veil on API 33+), and dark mode stays exact.
  const tintMix = dark
    ? DARK_TINT_MIX
    : Math.min(1, 0.65 + settings.legibilityVeil * 1.1);
  const effectiveVeil = dark
    ? settings.legibilityVeil
    : HAS_REFRACTION
      ? 0
      : settings.legibilityVeil * 0.45;

  const dropletRestPillStyle = useAnimatedStyle(() => ({
    opacity: 1 - lift.value,
  }));

  // Clear refractive water-droplet lens fades in cleanly on hold/drag.
  const dropletLensOpacityStyle = useAnimatedStyle(() => ({
    opacity: lift.value,
  }));
  const tintColor: [number, number, number] = dark
    ? [24 / 255, 24 / 255, 28 / 255]
    : [1, 1, 1];
  const accentRgb = useMemo(() => hexToRgbUnit(accentColor), [accentColor]);
  const iconActive = dark ? '#FFFFFF' : '#111111';
  const iconInactive = dark ? 'rgba(255,255,255,0.68)' : 'rgba(0,0,0,0.58)';
  const veilColor = dark ? '#000000' : '#FFFFFF';
  // Dark mode: Apple Music luminous white pill (+0.15).
  // Light mode: measured iOS 27 GLASS_PLATTER_LIGHT soft darkening overlay (0.125).
  const restPillColor = dark ? 'rgba(255,255,255,0.15)' : 'rgba(0,0,0,0.125)';
  const fallbackFill = dark ? 'rgba(28,28,32,0.34)' : 'rgba(245,245,250,0.62)';
  const shadowOpacity = dark ? 0.28 : 0.14;
  const blurRadiusDp = settings.barBlur * 0.06;

  const initialBarW = screenWidth * settings.barWidthPct;
  const barAspect = initialBarW / settings.barHeight;
  const initialDropletRect = dropletRectFor(initialBarW, settings.barHeight, selectedIndex, tabs.length);
  const initialDropletAspect = initialDropletRect.width / initialDropletRect.height;

  return (
    <View style={[styles.root, { bottom: insets.bottom + 16 }]}>
      <Animated.View
        style={[styles.barWrap, styles.floatingShadow, { shadowOpacity }, barWrapStyle]}
      >
        <GestureDetector gesture={gestures}>
          <Animated.View style={styles.bar}>
            <Animated.View style={[styles.glassContainer, barStyle]}>
              {HAS_REFRACTION ? (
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
              <View
                style={[styles.veil, { backgroundColor: veilColor, opacity: effectiveVeil }]}
              />
              <EdgeLight
                intensity={settings.edgeLight}
                aspect={barAspect}
                accentHex={accentColor}
                dark={dark}
              />
            </Animated.View>

            {/* Single front icon row: always crisp above the droplet. */}
            <Animated.View style={[styles.iconRow, { zIndex: 3 }]} pointerEvents="none">
              <IconRow
                tabs={tabs}
                dropletPos={dropletPos}
                labelFraction={labelFraction}
                iconActive={iconActive}
                iconInactive={iconInactive}
              />
            </Animated.View>

            {/* Active pill / held lens behind icons (zIndex 2). At rest, a clean
                alpha-composited pill sits over the unbroken bar glass; on hold,
                it crossfades smoothly to the clear refractive GlassView lens. */}
            <Animated.View style={[styles.dropletOverlay, { zIndex: 2 }]} pointerEvents="none">
              <Animated.View style={[styles.dropletFrame, dropletFrameStyle]}>
                {/* Resting translucent active pill */}
                <Animated.View
                  style={[
                    StyleSheet.absoluteFill,
                    { backgroundColor: restPillColor },
                    dropletRestPillStyle,
                  ]}
                />
                {/* Clear refractive held droplet lens */}
                <Animated.View style={[StyleSheet.absoluteFill, dropletLensOpacityStyle]}>
                  {HAS_REFRACTION ? (
                    <Animated.View style={[styles.dropletGlass, dropletGlassWrapStyle]}>
                      <GlassView
                        style={StyleSheet.absoluteFill}
                        mode="droplet"
                        magnification={1.0}
                        held={held}
                        tintMix={tintMix}
                        tintColor={tintColor}
                        accentColor={accentRgb}
                        glowStrength={settings.refractionStrength}
                        blurRadius={0}
                      />
                    </Animated.View>
                  ) : (
                    <View
                      style={[
                        StyleSheet.absoluteFill,
                        {
                          backgroundColor: dark
                            ? 'rgba(255,255,255,0.12)'
                            : 'rgba(255,255,255,0.45)',
                        },
                      ]}
                    />
                  )}
                  <DropletEdgeLight
                    aspectSv={dropletAspectSv}
                    intensity={settings.edgeLight * 0.42}
                    dark={dark}
                    initialAspect={initialDropletAspect}
                  />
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
  iconRow: {
    position: 'absolute',
    left: 0,
    right: 0,
    top: 0,
    bottom: 0,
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
  labelOverlay: {
    position: 'absolute',
    left: 0,
    right: 0,
    top: 0,
    textAlign: 'center',
  },
  dropletOverlay: {
    position: 'absolute',
    left: 0,
    right: 0,
    top: 0,
    bottom: 0,
    overflow: 'visible',
  },
  dropletFrame: {
    position: 'absolute',
    left: 0,
    top: 0,
    overflow: 'hidden',
  },
});
