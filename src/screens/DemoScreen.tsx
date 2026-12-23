/**
 * Demo screen: a scrolling photo background with the Liquid Glass navbar,
 * settings sheet, and in-app updater modal.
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
import { LiquidNavbar, type LiquidTabItem } from '../components/LiquidNavbar';
import { SettingsSheet } from '../components/SettingsSheet';
import { UpdateModal } from '../updates/UpdateModal';
import { useAppUpdate } from '../updates/useAppUpdate';
import { BACKGROUNDS, findBackground } from '../data/backgrounds';
import { DEFAULT_SETTINGS, type NavbarSettings } from '../settings/settings';

const TABS: LiquidTabItem[] = [
  { key: 'home', label: 'Home', icon: House },
  { key: 'explore', label: 'Explore', icon: Compass },
  { key: 'library', label: 'Library', icon: Books },
  { key: 'settings', label: 'Settings', icon: Gear },
];

const CARDS = [
  { title: 'City Night', body: 'Neon city at night. Vivid lights glow right through the translucent pill.' },
  { title: 'Mountain Lake', body: 'Orange sunset reflection in the river, right behind the bar.' },
  { title: 'Night Peaks', body: 'Dark scene, bright stars and a snowy peak above the bar.' },
  { title: 'Ocean Wave', body: 'High-frequency water texture under the bar.' },
  { title: 'Live Blur', body: 'The bar blurs whatever is behind it, live, as the list scrolls.' },
  { title: 'Refraction', body: 'The background bends coherently at the glass rim with zero rainbow fringe.' },
  { title: 'The Droplet', body: 'A luminous glass capsule sitting behind the active tab. Hold to enlarge it cleanly in place while its blur and veil clear.' },
  { title: 'Drag the Bar', body: 'Press and drag across the bar. The droplet follows your finger with continuous proximity fade across icons.' },
  { title: 'Tap a Tab', body: 'A tap glides the droplet on a UIKit-measured spring with asymmetric squish-and-stretch, matching the hold-to-expand pulse.' },
  { title: 'Scroll to Shrink', body: 'Scroll down to collapse labels and shrink the bar. Scroll up to bring them back.' },
  { title: 'Fresnel Edge Light', body: 'Continuous hairline rim with top-left and bottom-right specular lips tinted subtly by the scene.' },
  { title: 'iOS 26 Glass', body: 'Vibrant translucency with a light adaptive veil so scene colors glow through the glass.' },
];

const SCROLL_THRESHOLD = 60;
const LABEL_ANIMATION = { duration: 300, easing: Easing.bezier(0.2, 0, 0, 1) };

export function DemoScreen(): React.JSX.Element {
  const insets = useSafeAreaInsets();
  const [settings, setSettings] = useState<NavbarSettings>(DEFAULT_SETTINGS);
  const [backgroundId, setBackgroundId] = useState(BACKGROUNDS[0].id);
  const [selectedIndex, setSelectedIndex] = useState(0);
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

  const onSelect = useCallback((index: number) => {
    setSelectedIndex(index);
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

  return (
    <View style={styles.root}>
      <View style={styles.target}>
        <Image source={background.source} style={StyleSheet.absoluteFill} resizeMode="cover" />
        <Animated.ScrollView
          onScroll={scrollHandler}
          scrollEventThrottle={16}
          showsVerticalScrollIndicator={false}
          contentContainerStyle={[
            styles.scrollContent,
            { paddingTop: insets.top + 24, paddingBottom: 140 },
          ]}
        >
          <Text style={styles.title}>Liquid Navbar</Text>
          <Text style={styles.subtitle}>iOS 26-inspired liquid glass navbar</Text>
          {CARDS.map((card) => (
            <View key={card.title} style={styles.card}>
              <Text style={styles.cardTitle}>{card.title}</Text>
              <Text style={styles.cardBody}>{card.body}</Text>
            </View>
          ))}
        </Animated.ScrollView>
      </View>

      <Pressable
        style={[styles.settingsButton, { top: insets.top + 12 }]}
        onPress={() => setShowSettings((v) => !v)}
        hitSlop={8}
      >
        <Gear size={22} color="#FFFFFF" weight="regular" />
      </Pressable>

      <LiquidNavbar
        tabs={TABS}
        selectedIndex={selectedIndex}
        onSelect={onSelect}
        labelFraction={labelFraction}
        lift={lift}
        settings={settings}
        accentColor={background.accent}
      />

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
  subtitle: {
    fontFamily: 'Inter-Regular',
    fontSize: 15,
    color: 'rgba(255,255,255,0.75)',
    marginTop: 6,
    marginBottom: 20,
  },
  card: {
    backgroundColor: 'rgba(15,15,17,0.52)',
    borderRadius: 18,
    padding: 16,
    marginBottom: 12,
  },
  cardTitle: {
    fontFamily: 'Inter-Medium',
    fontSize: 17,
    color: '#FFFFFF',
  },
  cardBody: {
    fontFamily: 'Inter-Regular',
    fontSize: 14,
    lineHeight: 20,
    color: 'rgba(255,255,255,0.78)',
    marginTop: 6,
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
});
