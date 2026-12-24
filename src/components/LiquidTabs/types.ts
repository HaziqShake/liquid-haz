import type { ComponentType, ReactNode } from 'react';
import type { SharedValue } from 'react-native-reanimated';
import type { NavbarSettings } from '../../settings/settings';

export interface LiquidTabDefinition {
  /** Stable route and tab identifier. */
  key: string;
  /** Label shown by the Android custom bar and the iOS native tab bar. */
  label: string;
  /** Icon component used by the custom Android liquid glass navbar. */
  androidIcon: ComponentType<{
    size: number;
    color: string;
    weight: 'fill' | 'regular';
  }>;
  /** SF Symbol names used by Apple's native tab bar on iOS. */
  iosIcon: {
    default: string;
    selected?: string;
  };
  /** Optional badge shown on the tab. */
  badge?: string | number;
}

export interface LiquidTabsProps {
  tabs: LiquidTabDefinition[];
  /** Initial tab index. Native iOS navigation owns selection after mount. */
  initialIndex?: number;
  /** Called when the selected tab changes. */
  onSelect?: (index: number) => void;
  /** Android only: 1 shows labels, 0 collapses them while scrolling. */
  labelFraction: SharedValue<number>;
  /** Android only: 0 is resting, 1 is the lifted droplet state. */
  lift: SharedValue<number>;
  /** Android glass settings. iOS uses the system tab bar appearance. */
  settings: NavbarSettings;
  /** Android scene accent used by the custom glass rim. */
  accentColor?: string;
  /** Optional active tint for Apple's native tab bar. */
  iosTintColor?: string;
  /** iOS 26 native tab bar minimise behaviour. */
  iosMinimizeBehavior?: 'auto' | 'never' | 'onScrollDown' | 'onScrollUp';
  /** Renders the screen belonging to a tab. */
  renderScreen: (tab: LiquidTabDefinition, index: number) => ReactNode;
}
