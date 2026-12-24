/**
 * Demo screen: scrolling photo backgrounds behind LiquidTabs, plus the
 * settings sheet and in-app updater modal. Android renders the custom
 * liquid glass navbar. iOS redirects to Apple's native tab bar controller.
 */

import React, { useCallback, useEffect, useState } from 'react';
import { Image, Pressable, StyleSheet, Text, View } from 'react-native';
import Animated, {
  Easing,
  useAnimatedScrollHandler,
  useSharedValue,
  withTiming,
} from 'react-native-reanimated';
import { Books, Compass, Gear, House } from 'phosphor-react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { LiquidTabs, type LiquidTabDefinition } from '../components/LiquidTabs';
import { SettingsSheet } from '../components/SettingsSheet';
import { UpdateModal } from '../updates/UpdateModal';
import { useAppUpdate } from '../updates/useAppUpdate';
import { BACKGROUNDS, findBackground } from '../data/backgrounds';
import { DEFAULT_SETTINGS, type NavbarSettings } from '../settings/settings';

const TABS: LiquidTabDefinition[] = [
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
  },
];

const CARDS = [
  { title: 'Vivid Aurora', body: 'Rich mesh gradient with electric indigo, magenta, cyan, and gold right behind the glass.' },
  { title: 'Light UI', body: 'Bright white app canvas with a hairline grid — the toughest test for light-mode glass and outline.' },
  { title: 'OLED Dark', body: 'Near-black obsidian with thin glowing arcs slicing straight behind the floating bar.' },
  { title: 'Editorial Feed', body: 'Sharp typography, color blocks, and bold stripes to stress-test blur and refraction.' },
  { title: 'Live Blur', body: 'The bar blurs whatever is behind it, live, as the list scrolls.' },
  { title: 'Refraction', body: 'The background bends coherently at the glass rim with zero rainbow fringe.' },
  { title: 'The Droplet', body: 'Hold to lift the crystal lens. Whip it faster left or right to watch it squash and stretch like water.' },
  { title: 'Drag the Bar', body: 'Press and drag across the bar. The droplet follows your finger with continuous proximity fade across icons.' },
  { title: 'Tap a Tab', body: 'A tap glides the droplet on a UIKit-measured spring with asymmetric squish-and-stretch, matching the hold-to-expand pulse.' },
  { title: 'Scroll to Shrink', body: 'Scroll down to collapse labels and shrink the bar. Scroll up to bring them back.' },
  { title: 'Fresnel Edge Light', body: 'Continuous hairline rim with top-left and bottom-right specular lips tinted subtly by the scene.' },
  { title: 'iOS 26 Glass', body: 'Vibrant translucency with a light adaptive veil so scene colors glow through the glass.' },
];

const SCROLL_THRESHOLD = 60;
const LABEL_ANIMATION = { duration: 300, easing: Easing.bezier(0.2, 0, 0, 1) };

interface DemoTabContentProps {
  tab: LiquidTabDefinition;
  background: (typeof BACKGROUNDS)[number];
  isLight: boolean;
  topInset: number;
  scrollHandler: ReturnType<typeof useAnimatedScrollHandler>;
}

function DemoTabContent({
  tab,
  background,
  isLight,
  topInset,
  scrollHandler,
}: DemoTabContentProps): React.JSX.Element {
  return (
    <View style={styles.target}>
      <Image source={background.source} style={StyleSheet.absoluteFill} resizeMode="cover" />
      <Animated.ScrollView
        onScroll={scrollHandler}
        scrollEventThrottle={16}
        showsVerticalScrollIndicator={false}
        contentContainerStyle={[
          styles.scrollContent,
          { paddingTop: topInset + 24, paddingBottom: 140 },
        ]}
      >
        <Text style={[styles.title, isLight && styles.titleLight]}>
          {tab.key === 'home' ? 'Liquid Navbar' : tab.label}
        </Text>
        <Text style={[styles.subtitle, isLight && styles.subtitleLight]}>
          {tab.key === 'home'
            ? 'Custom liquid glass on Android, native tabs on iOS'
            : `${tab.label} content scrolling behind the tab bar`}
        </Text>
        {CARDS.map((card) => (
          <View key={card.title} style={[styles.card, isLight && styles.cardLight]}>
            <Text style={[styles.cardTitle, isLight && styles.cardTitleLight]}>{card.title}</Text>
            <Text style={[styles.cardBody, isLight && styles.cardBodyLight]}>{card.body}</Text>
          </View>
        ))}
      </Animated.ScrollView>
    </View>
  );
}

export function DemoScreen(): React.JSX.Element {
  const insets = useSafeAreaInsets();
  const [settings, setSettings] = useState<NavbarSettings>(DEFAULT_SETTINGS);
  const [backgroundId, setBackgroundId] = useState(BACKGROUNDS[0].id);
  const [showSettings, setShowSettings] = useState(false);

  const update = useAppUpdate();
  useEffect(() => {
    void update.checkSilent();
    // Run once per launch.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const lift = useSharedValue(0);
  const labelFraction = useSharedValue(1);
  const lastOffset = useSharedValue(0);
  const accumulated = useSharedValue(0);

  const onSelect = useCallback((_index: number) => {
    // Selection is owned by LiquidTabs on Android and by Apple's native
    // tab controller on iOS. The demo only needs the change notification.
  }, []);

  const scrollHandler = useAnimatedScrollHandler({
    onScroll: (event) => {
      'worklet';
      const y = event.contentOffset.y;
      const delta = y - lastOffset.value;
      lastOffset.value = y;
      if (delta === 0) return;

      if (y <= 0) {
        if (labelFraction.value !== 1) {
          labelFraction.value = withTiming(1, LABEL_ANIMATION);
        }
        accumulated.value = 0;
        return;
      }

      accumulated.value += delta;

      if (accumulated.value > SCROLL_THRESHOLD && labelFraction.value !== 0) {
        labelFraction.value = withTiming(0, LABEL_ANIMATION);
        accumulated.value = 0;
      } else if (accumulated.value < -SCROLL_THRESHOLD && labelFraction.value !== 1) {
        labelFraction.value = withTiming(1, LABEL_ANIMATION);
        accumulated.value = 0;
      }

      if (delta > 0 && accumulated.value < 0) accumulated.value = delta;
      if (delta < 0 && accumulated.value > 0) accumulated.value = delta;
    },
  });

  const background = findBackground(backgroundId) ?? BACKGROUNDS[0];
  const isLight = settings.mode === 'light';

  const renderScreen = useCallback(
    (tab: LiquidTabDefinition) => (
      <DemoTabContent
        tab={tab}
        background={background}
        isLight={isLight}
        topInset={insets.top}
        scrollHandler={scrollHandler}
      />
    ),
    [background, insets.top, isLight, scrollHandler],
  );

  return (
    <View style={[styles.root, isLight && styles.rootLight]}>
      <LiquidTabs
        tabs={TABS}
        initialIndex={0}
        onSelect={onSelect}
        labelFraction={labelFraction}
        lift={lift}
        settings={settings}
        accentColor={background.accent}
        renderScreen={renderScreen}
      />

      <Pressable
        style={[
          styles.settingsButton,
          isLight && styles.settingsButtonLight,
          { top: insets.top + 12 },
        ]}
        onPress={() => setShowSettings((v) => !v)}
        hitSlop={8}
      >
        <Gear size={22} color={isLight ? '#111111' : '#FFFFFF'} weight="regular" />
      </Pressable>

      <UpdateModal
        phase={update.phase}
        onDownload={() => void update.download()}
        onCancelDownload={() => void update.cancelDownload()}
        onInstall={() => void update.install()}
        onOpenInstallSettings={() => void update.openInstallSettings()}
        onIgnoreVersion={update.ignoreVersion}
        onRetry={update.retry}
        onLater={update.dismiss}
      />

      {showSettings ? (
        <SettingsSheet
          settings={settings}
          onSettingsChange={setSettings}
          backgroundId={backgroundId}
          onBackgroundChange={setBackgroundId}
          onClose={() => setShowSettings(false)}
          localBuild={update.localBuild}
          channel={update.channel}
          onChannelChange={update.setChannel}
          updateChecking={update.phase.kind === 'checking'}
          updateUpToDateBuild={
            update.phase.kind === 'up-to-date' ? update.phase.localBuild : null
          }
          onCheckForUpdates={() => void update.checkManual()}
        />
      ) : null}
    </View>
  );
}

const styles = StyleSheet.create({
  root: {
    flex: 1,
    backgroundColor: '#0F0F0F',
  },
  rootLight: {
    backgroundColor: '#F3F4F6',
  },
  target: {
    flex: 1,
  },
  scrollContent: {
    paddingHorizontal: 20,
  },
  title: {
    fontFamily: 'Inter-Medium',
    fontSize: 28,
    color: '#FFFFFF',
  },
  titleLight: {
    color: '#111827',
  },
  subtitle: {
    fontFamily: 'Inter-Regular',
    fontSize: 15,
    color: 'rgba(255,255,255,0.75)',
    marginTop: 6,
    marginBottom: 20,
  },
  subtitleLight: {
    color: 'rgba(17,24,39,0.72)',
  },
  card: {
    backgroundColor: 'rgba(15,15,17,0.52)',
    borderRadius: 18,
    padding: 16,
    marginBottom: 12,
  },
  cardLight: {
    backgroundColor: 'rgba(255,255,255,0.76)',
    borderWidth: StyleSheet.hairlineWidth,
    borderColor: 'rgba(0,0,0,0.08)',
  },
  cardTitle: {
    fontFamily: 'Inter-Medium',
    fontSize: 17,
    color: '#FFFFFF',
  },
  cardTitleLight: {
    color: '#111827',
  },
  cardBody: {
    fontFamily: 'Inter-Regular',
    fontSize: 14,
    lineHeight: 20,
    color: 'rgba(255,255,255,0.78)',
    marginTop: 6,
  },
  cardBodyLight: {
    color: 'rgba(17,24,39,0.72)',
  },
  settingsButton: {
    position: 'absolute',
    right: 16,
    width: 44,
    height: 44,
    borderRadius: 22,
    backgroundColor: 'rgba(15,15,17,0.55)',
    alignItems: 'center',
    justifyContent: 'center',
    zIndex: 20,
  },
  settingsButtonLight: {
    backgroundColor: 'rgba(255,255,255,0.82)',
    borderWidth: StyleSheet.hairlineWidth,
    borderColor: 'rgba(0,0,0,0.10)',
  },
});
