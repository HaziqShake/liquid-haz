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
 * - Gestures use `Gesture.Exclusive(pan, tap)`: relative dragging + 150ms hold
 *   gate (uniform HOLD_SCALE 1.4, blur & veil fade to 0 on hold), and tap
 *   gliding with `Easing.out(Easing.exp)` (450ms) activating on landing.
 * - Edge light renders a continuous hairline Fresnel perimeter plus corner-
 *   anchored radial specular highlights tinted subtly with the scene accent.
 */

import React, { useCallback, useEffect, useId, useMemo, useRef, useState } from 'react';
import { Platform, StyleSheet, useWindowDimensions, View } from 'react-native';
import Animated, {
  Easing,
  interpolateColor,
  runOnJS,
  runOnUI,
  useAnimatedProps,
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

const TINT_MIX = 0.10;
const OUTSET = 24;
const DROPLET_INSET = 4;
const HOLD_SCALE = 1.4;
const HOVER_THRESHOLD = 0.28;
const ICON_DP = 26;
const LABEL_DP = 16;
// Water-droplet surface tension: subtle peak deformation with heavier,
// slower liquid inertia so it sloshes gently instead of stretching like rubber.
const MAX_STRETCH = 0.08;
const MAX_EDGE_SQUASH = 0.045;
const STRETCH_VELOCITY_PX = 2400;
const STRETCH_SETTLE_SPRING = { damping: 11, stiffness: 170, mass: 0.9 };
const DRAG_RELAX_SPRING = { damping: 13, stiffness: 150, mass: 0.9 };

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
  isDroplet = false,
}: {
  intensity: number;
  aspect: number;
  accentHex?: string;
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
  const baseOpacity = (isDroplet ? 0.20 : 0.24) * intensity;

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
      {/* Continuous subtle Fresnel perimeter so the pill never vanishes on sides. */}
      <Rect
        x={0.75}
        y={0.75}
        width={vbW - 1.5}
        height={98.5}
        rx={49.25}
        fill="none"
        stroke={rimTint}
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
        opacity={intensity}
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
        opacity={intensity}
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
  initialAspect,
}: {
  aspectSv: SharedValue<number>;
  intensity: number;
  accentHex?: string;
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
  return <EdgeLight intensity={intensity} aspect={aspect} accentHex={accentHex} isDroplet />;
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
  initialActive,
  dropletPos,
  labelFraction,
  iconActive,
  iconInactive,
}: {
  tab: LiquidTabItem;
  index: number;
  initialActive: boolean;
  dropletPos: SharedValue<number>;
  labelFraction: SharedValue<number>;
  iconActive: string;
  iconInactive: string;
}): React.JSX.Element {
  const Icon = tab.icon;
  const AnimatedIcon = useMemo(() => Animated.createAnimatedComponent(Icon), [Icon]);

  // Initial color computed from plain React props (never reading .value during render).
  const initialColor = initialActive ? iconActive : iconInactive;

  const prox = useDerivedValue(() => {
    'worklet';
    const d = Math.abs(dropletPos.value - index);
    return d >= 1 ? 0 : 1 - d;
  });

  const iconAnimatedProps = useAnimatedProps(() => ({
    color: interpolateColor(prox.value, [0, 1], [iconInactive, iconActive]),
  }));

  const labelStyle = useAnimatedStyle(() => ({
    height: LABEL_DP * labelFraction.value,
    opacity: labelFraction.value,
  }));

  const labelTextStyle = useAnimatedStyle(() => ({
    color: interpolateColor(prox.value, [0, 1], [iconInactive, iconActive]),
  }));

  return (
    <>
      <View>
        <AnimatedIcon
          size={ICON_DP}
          color={initialColor}
          animatedProps={iconAnimatedProps}
          weight="regular"
        />
      </View>
      <Animated.View style={[styles.labelWrap, labelStyle]}>
        <Animated.Text style={[styles.label, labelTextStyle]}>{tab.label}</Animated.Text>
      </Animated.View>
    </>
  );
}

function IconRow({
  tabs,
  initialSelectedIndex,
  dropletPos,
  labelFraction,
  iconActive,
  iconInactive,
}: {
  tabs: LiquidTabItem[];
  initialSelectedIndex: number;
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
            initialActive={index === initialSelectedIndex}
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

  // Capture initial selection once for static initial paint before UI thread takes over.
  const initialSelectedRef = useRef(selectedIndex);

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
  // Elastic deformation: > 0 stretches horizontally (in-flight velocity),
  // < 0 squashes horizontally (landing cushion or edge wall compression).
  const deform = useSharedValue(0);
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
    () => lift.value > 0,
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
        const peak = Math.min(1, absDist / 2.5) * MAX_STRETCH;
        // Fluid slosh: gentle forward bulge → cohesive inward squash → soft liquid ripple settle.
        deform.value = withSequence(
          withTiming(peak, { duration: 130, easing: Easing.out(Easing.cubic) }),
          withTiming(-peak * 0.35, { duration: 210, easing: Easing.inOut(Easing.sin) }),
          withSpring(0, STRETCH_SETTLE_SPRING),
        );
      } else {
        deform.value = withSpring(0, STRETCH_SETTLE_SPRING);
      }
      dropletPos.value = withTiming(
        clamped,
        { duration: 450, easing: Easing.out(Easing.exp) },
        (finished) => {
          'worklet';
          if (finished && clamped !== activatedSv.value) {
            activatedSv.value = clamped;
            runOnJS(handleSelect)(clamped);
          }
        },
      );
    },
    [tabs.length, dropletPos, activatedSv, handleSelect, deform, moveDir],
  );

  // Guard against echoing our own activation back into a restarted glide.
  useEffect(() => {
    if (selectedIndex !== lastActivatedRef.current) {
      runOnUI(startGlide)(selectedIndex);
    }
  }, [selectedIndex, startGlide]);

  const downX = useSharedValue(0);
  const downY = useSharedValue(0);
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
      dragStartPos.value = dropletPos.value;
      dragStartSlot.value = barWidth.value / tabs.length;
      movedDistance.value = 0;
      gestureEnded.value = false;
      panOwned.value = false;
      draggingSv.value = true;
      lift.value = withDelay(
        150,
        withTiming(1, { duration: 180, easing: Easing.out(Easing.cubic) }),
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
      dropletPos.value = clamped;

      // Gentle meniscus flatten at bar edges; otherwise subtle water-like
      // velocity bulge that relaxes softly when the finger pauses.
      if (rawNext < 0 || rawNext > maxPos) {
        const overshoot = rawNext < 0 ? -rawNext : rawNext - maxPos;
        const squash = -Math.min(MAX_EDGE_SQUASH, overshoot * 0.08);
        deform.value = withTiming(squash, { duration: 80, easing: Easing.out(Easing.quad) });
      } else {
        const speed = Math.abs(event.velocityX);
        if (speed > 20) {
          moveDir.value = event.velocityX >= 0 ? 1 : -1;
        }
        const target = Math.min(1, speed / STRETCH_VELOCITY_PX) * MAX_STRETCH;
        deform.value = withSequence(
          withTiming(target, { duration: 90, easing: Easing.out(Easing.sin) }),
          withSpring(0, DRAG_RELAX_SPRING),
        );
      }
    })
    .onEnd(() => {
      'worklet';
      gestureEnded.value = true;
      draggingSv.value = false;
      lift.value = withTiming(0, { duration: 220, easing: Easing.out(Easing.cubic) });
      if (movedDistance.value < 4) {
        const index = Math.floor(downX.value / dragStartSlot.value);
        startGlide(Math.max(0, Math.min(tabs.length - 1, index)));
      } else {
        startGlide(Math.round(dropletPos.value));
      }
    })
    .onFinalize(() => {
      'worklet';
      draggingSv.value = false;
      lift.value = withTiming(0, { duration: 220, easing: Easing.out(Easing.cubic) });
      if (gestureEnded.value || !panOwned.value) return;
      startGlide(activatedSv.value);
    });

  const tap = Gesture.Tap().onEnd((event) => {
    'worklet';
    draggingSv.value = false;
    lift.value = withTiming(0, { duration: 220, easing: Easing.out(Easing.cubic) });
    const slot = barWidth.value / tabs.length;
    startGlide(Math.floor(event.x / slot));
  });

  const gestures = Gesture.Exclusive(pan, tap);

  const barWrapStyle = useAnimatedStyle(() => ({
    width: barWidth.value,
    height: barHeight.value,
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
    const d = deform.value;
    // Cohesive, volume-preserving water deformation (high surface tension).
    const scaleX = baseScale * (1 + d);
    const scaleY = baseScale / Math.sqrt(Math.max(0.5, 1 + d));
    const leadX = d > 0 ? moveDir.value * d * 4 : 0;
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
  const effectiveVeil = dark ? settings.legibilityVeil : settings.legibilityVeil * 0.65;

  // Resting active pill sits as a clean translucent alpha fill over the
  // unbroken bar glass (so the bar's inner glow & bevel never clip at 4dp).
  // Dark mode matches Apple Music iOS 26 (+0.15 white); light mode uses crisp
  // translucent white (0.51) so it stays luminous instead of looking bruised.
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
  const iconInactive = dark ? 'rgba(255,255,255,0.68)' : 'rgba(0,0,0,0.55)';
  const veilColor = dark ? '#000000' : '#FFFFFF';
  const restPillColor = dark ? 'rgba(255,255,255,0.15)' : 'rgba(255,255,255,0.51)';
  const fallbackFill = dark ? 'rgba(28,28,32,0.34)' : 'rgba(255,255,255,0.38)';
  const blurRadiusDp = settings.barBlur * 0.06;

  const initialBarW = screenWidth * settings.barWidthPct;
  const barAspect = initialBarW / settings.barHeight;
  const initialDropletRect = dropletRectFor(initialBarW, settings.barHeight, selectedIndex, tabs.length);
  const initialDropletAspect = initialDropletRect.width / initialDropletRect.height;

  return (
    <View style={[styles.root, { bottom: insets.bottom + 16 }]}>
      <Animated.View style={[styles.barWrap, styles.floatingShadow, barWrapStyle]}>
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
                    tintMix={TINT_MIX}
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
              <EdgeLight intensity={settings.edgeLight} aspect={barAspect} accentHex={accentColor} />
            </Animated.View>

            {/* Single front icon row: always crisp above the droplet. */}
            <Animated.View style={[styles.iconRow, { zIndex: 3 }]} pointerEvents="none">
              <IconRow
                tabs={tabs}
                initialSelectedIndex={initialSelectedRef.current}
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
                        tintMix={TINT_MIX}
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
                            : 'rgba(255,255,255,0.35)',
                        },
                      ]}
                    />
                  )}
                  <DropletEdgeLight
                    aspectSv={dropletAspectSv}
                    intensity={settings.edgeLight * 0.42}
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
  labelWrap: {
    position: 'absolute',
    left: 0,
    right: 0,
    top: '50%',
    marginTop: ICON_DP / 2,
    alignItems: 'center',
    justifyContent: 'center',
    overflow: 'hidden',
  },
  label: {
    fontFamily: 'Inter-Regular',
    fontSize: 11,
    lineHeight: 14,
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
