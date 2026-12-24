import React, { useCallback, useRef } from 'react';
import {
  NavigationContainer,
  NavigationIndependentTree,
  type NavigationState,
} from '@react-navigation/native';
import {
  createNativeBottomTabNavigator,
  type NativeBottomTabIcon,
} from '@react-navigation/bottom-tabs/unstable';
import type { LiquidTabsProps } from './types';

const Tab = createNativeBottomTabNavigator();

function clampIndex(index: number, tabCount: number): number {
  if (tabCount <= 0) return 0;
  return Math.min(Math.max(Math.trunc(index), 0), tabCount - 1);
}

/**
 * iOS redirect for LiquidTabs.
 *
 * This deliberately does not recreate the Android glass. React Navigation's
 * native bottom tab navigator creates Apple's UITabBarController, so iOS 26
 * supplies the real Liquid Glass tab bar, selection lens, minimisation and
 * accessibility behaviour. The custom Android settings are ignored here.
 */
export function LiquidTabs({
  tabs,
  initialIndex = 0,
  onSelect,
  settings,
  iosTintColor,
  iosMinimizeBehavior = 'onScrollDown',
  renderScreen,
}: LiquidTabsProps): React.JSX.Element | null {
  const safeInitialIndex = clampIndex(initialIndex, tabs.length);
  const lastReportedIndexRef = useRef(safeInitialIndex);

  const handleStateChange = useCallback(
    (state: Readonly<NavigationState> | undefined) => {
      if (!state || typeof state.index !== 'number') return;
      const nextIndex = clampIndex(state.index, tabs.length);
      if (nextIndex === lastReportedIndexRef.current) return;
      lastReportedIndexRef.current = nextIndex;
      onSelect?.(nextIndex);
    },
    [onSelect, tabs.length],
  );

  if (tabs.length === 0) return null;

  const activeTintColor =
    iosTintColor ?? (settings?.mode === 'light' ? '#111111' : '#FFFFFF');

  return (
    <NavigationIndependentTree>
      <NavigationContainer onStateChange={handleStateChange}>
        <Tab.Navigator
          initialRouteName={tabs[safeInitialIndex].key}
          screenOptions={{
            headerShown: false,
            tabBarActiveTintColor: activeTintColor,
            tabBarInactiveTintColor: '#8E8E93',
            tabBarMinimizeBehavior: iosMinimizeBehavior,
          }}
        >
          {tabs.map((tab, index) => (
            <Tab.Screen
              key={tab.key}
              name={tab.key}
              options={{
                title: tab.label,
                tabBarLabel: tab.label,
                tabBarBadge: tab.badge,
                tabBarIcon: ({ focused }) =>
                  ({
                    type: 'sfSymbol',
                    name: focused
                      ? tab.iosIcon.selected ?? tab.iosIcon.default
                      : tab.iosIcon.default,
                  }) as NativeBottomTabIcon,
              }}
            >
              {() => <>{renderScreen(tab, index)}</>}
            </Tab.Screen>
          ))}
        </Tab.Navigator>
      </NavigationContainer>
    </NavigationIndependentTree>
  );
}
