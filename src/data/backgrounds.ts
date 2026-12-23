import type { ImageSourcePropType } from 'react-native';

export interface DemoBackground {
  id: string;
  label: string;
  caption: string;
  kind: 'image';
  source: ImageSourcePropType;
  /** Dominant / accent colour of the scene (hex). Tints the bar's ambient edge glow. */
  accent: string;
}

/**
 * Curated all-environment test backgrounds (1080x1920 portrait) designed to
 * stress-test Liquid Glass optics across every real-world lighting condition:
 * - Vivid Aurora (default): rich saturated mesh gradient for translucency & vibrancy
 * - Light UI: pure bright white page + hairline grid (hardest Light Mode test)
 * - OLED: pitch-black obsidian with glowing arcs (hardest Dark Mode test)
 * - Feed: sharp high-contrast cards, typography & color stripes (blur & legibility)
 * - Neon: dark rain-slicked street with vivid bokeh lights (caustics & specular)
 * - Alpine: bright sunlit snow & turquoise lake (outdoor Light Mode photo)
 * - Prism: razor-sharp diagonal architectural stripes (meniscus edge refraction)
 * - Coast: balanced golden-hour ocean waves & warm cliffs (mid-tone dual color)
 */
export const BACKGROUNDS: DemoBackground[] = [
  {
    id: 'vivid-aurora',
    label: 'Aurora',
    caption: 'Vivid liquid mesh gradient. Showcases translucency, vibrancy, and edge glow.',
    kind: 'image',
    source: require('../../assets/backgrounds/vivid-aurora.jpg'),
    accent: '#A855F7',
  },
  {
    id: 'daylight-white',
    label: 'Light UI',
    caption: 'Pure white app surface with hairline grid. Stress-tests light-mode outline and platter.',
    kind: 'image',
    source: require('../../assets/backgrounds/daylight-white.jpg'),
    accent: '#3B82F6',
  },
  {
    id: 'oled-dark',
    label: 'OLED',
    caption: 'Near-black OLED obsidian with thin glowing blue arcs slicing behind the bar.',
    kind: 'image',
    source: require('../../assets/backgrounds/oled-dark.jpg'),
    accent: '#60A5FA',
  },
  {
    id: 'editorial-feed',
    label: 'Feed',
    caption: 'Sharp typography, color blocks, and bold stripes to judge blur and readability.',
    kind: 'image',
    source: require('../../assets/backgrounds/editorial-feed.jpg'),
    accent: '#0EA5E9',
  },
  {
    id: 'neon-night',
    label: 'Neon',
    caption: 'Rain-slicked night alley with vibrant magenta, cyan, and amber reflections.',
    kind: 'image',
    source: require('../../assets/backgrounds/neon-night.jpg'),
    accent: '#EC4899',
  },
  {
    id: 'alpine-day',
    label: 'Alpine',
    caption: 'Bright sunlit snow peaks and turquoise water for outdoor light-mode testing.',
    kind: 'image',
    source: require('../../assets/backgrounds/alpine-day.jpg'),
    accent: '#0284C7',
  },
  {
    id: 'geometric-prism',
    label: 'Prism',
    caption: 'Razor-sharp diagonal glass lines and stripes to expose meniscus refraction.',
    kind: 'image',
    source: require('../../assets/backgrounds/geometric-prism.jpg'),
    accent: '#F59E0B',
  },
  {
    id: 'golden-coast',
    label: 'Coast',
    caption: 'Balanced golden-hour waves and warm cliffs for mid-tone adaptive glass.',
    kind: 'image',
    source: require('../../assets/backgrounds/golden-coast.jpg'),
    accent: '#EA580C',
  },
];

export function findBackground(id: string): DemoBackground | undefined {
  return BACKGROUNDS.find((b) => b.id === id);
}
