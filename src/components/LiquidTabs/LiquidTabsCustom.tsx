import React, { useCallback, useMemo, useState } from 'react';
import { StyleSheet, View } from 'react-native';
import { LiquidNavbar, type LiquidTabItem } from '../LiquidNavbar';
import type { LiquidTabsProps } from './types';

function clampIndex(index: number, tabCount: number): number {
  if (tabCount <= 0) return 0;
  return Math.min(Math.max(Math.trunc(index), 0), tabCount - 1);
}

/**
 * Custom liquid glass implementation used on Android and as the default
 * fallback. Metro replaces this file with LiquidTabs.ios.tsx on iOS, where
 * Apple's native tab bar controller owns the bar and the screens.
 */
export function LiquidTabs({
  tabs,
  initialIndex = 0,
  onSelect,
  labelFraction,
  lift,
  settings,
  accentColor,
  renderScreen,
}: LiquidTabsProps): React.JSX.Element | null {
  const [selectedIndex, setSelectedIndex] = useState(() =>
    clampIndex(initialIndex, tabs.length),
  );

  const androidTabs = useMemo<LiquidTabItem[]>(
    () =>
      tabs.map((tab) => ({
        key: tab.key,
        label: tab.label,
        icon: tab.androidIcon,
      })),
    [tabs],
  );

  const handleSelect = useCallback(
    (index: number) => {
      const nextIndex = clampIndex(index, tabs.length);
      setSelectedIndex(nextIndex);
      onSelect?.(nextIndex);
    },
    [onSelect, tabs.length],
  );

  if (tabs.length === 0) return null;

  const safeSelectedIndex = clampIndex(selectedIndex, tabs.length);
  const selectedTab = tabs[safeSelectedIndex];

  return (
    <View style={styles.root}>
      {renderScreen(selectedTab, safeSelectedIndex)}
      <LiquidNavbar
        tabs={androidTabs}
        selectedIndex={safeSelectedIndex}
        onSelect={handleSelect}
        labelFraction={labelFraction}
        lift={lift}
        settings={settings}
        accentColor={accentColor}
      />
    </View>
  );
}

const styles = StyleSheet.create({
  root: {
    flex: 1,
  },
});
