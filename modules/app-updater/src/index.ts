// TypeScript wrapper for the AppUpdater native module (Android only).

import { Platform } from 'react-native';
import { requireNativeModule } from 'expo-modules-core';

type AppUpdaterModuleType = {
  getSupportedAbis: () => string[];
  getIgnoredTag: () => string | null;
  setIgnoredTag: (tag: string | null) => void;
  getUpdateChannel: () => string | null;
  setUpdateChannel: (channel: string) => void;
  canInstall: () => boolean;
  openUnknownSourcesSettings: () => void;
  installApk: (path: string) => void;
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

export function getSupportedAbis(): string[] {
  if (Platform.OS !== 'android') return [];
  return getModule().getSupportedAbis();
}

export function getIgnoredTag(): string | null {
  if (Platform.OS !== 'android') return null;
  return getModule().getIgnoredTag();
}

export function setIgnoredTag(tag: string | null): void {
  if (Platform.OS !== 'android') return;
  getModule().setIgnoredTag(tag);
}

export function getUpdateChannel(): string | null {
  if (Platform.OS !== 'android') return null;
  return getModule().getUpdateChannel();
}

export function setUpdateChannel(channel: string): void {
  if (Platform.OS !== 'android') return;
  getModule().setUpdateChannel(channel);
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
