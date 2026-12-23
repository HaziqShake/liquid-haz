// TypeScript wrapper for the AppUpdater native module (build 15).
// Android only: on any other platform these calls throw (the native
// module does not exist there) — guard usage with Platform.OS ===
// 'android'. The demo is Android-only, so no fallback is provided.

import { Platform } from 'react-native';
import { requireNativeModule } from 'expo-modules-core';

type AppUpdaterModuleType = {
  /** True when the system lets this app fire the installer intent
   *  directly (Android 8+: the "install unknown apps" toggle for
   *  this package is on). */
  canInstall: () => boolean;
  /** Opens the system "install unknown apps" page for this
   *  package. */
  openUnknownSourcesSettings: () => void;
  /** Fires the system package installer for the APK at `path`
   *  (plain filesystem path or file:// URI). Returns immediately; the
   *  installer shows its own Install screen. */
  installApk: (path: string) => void;
  /** SHA-256 hex of the file at `path` (plain path or file:// URI),
   *  streamed, never held in memory as a string. */
  sha256File: (path: string) => Promise<string>;
};

let cachedModule: AppUpdaterModuleType | null = null;

function getModule(): AppUpdaterModuleType {
  if (Platform.OS !== 'android') {
    throw new Error('AppUpdater is only available on Android.');
  }
  if (!cachedModule) {
    cachedModule = requireNativeModule<AppUpdaterModuleType>('AppUpdater');
  }
  return cachedModule;
}

export async function canInstall(): Promise<boolean> {
  if (Platform.OS !== 'android') return false;
  return getModule().canInstall();
}

export async function openUnknownSourcesSettings(): Promise<void> {
  getModule().openUnknownSourcesSettings();
}

export async function installApk(path: string): Promise<void> {
  getModule().installApk(path);
}

export async function sha256File(path: string): Promise<string> {
  return getModule().sha256File(path);
}
