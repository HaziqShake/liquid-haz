/**
 * Anivio-style in-app update state machine:
 * - Persisted update channel (stable/beta) & ignored release tag via AppUpdater SharedPreferences
 * - Silent launch check skips ignored tags; manual check always force-shows available updates
 * - Auto-triggers the Android package installer immediately after download + size/SHA-256 verification
 * - Shows unknown-sources permission dialog if blocked, and auto-resumes on foreground return
 */

import { useCallback, useEffect, useRef, useState } from 'react';
import { AppState, type AppStateStatus } from 'react-native';
import * as FileSystem from 'expo-file-system/legacy';
import {
  canInstall,
  getIgnoredTag,
  getUpdateChannel,
  installApk,
  openUnknownSourcesSettings,
  setIgnoredTag,
  setUpdateChannel,
  sha256File,
} from 'app-updater';
import {
  UPDATE_FILE_NAME,
  checkForUpdate,
  localBuildNumber,
  type ReleaseInfo,
  type UpdateChannel,
} from './updateCheck';

export type UpdatePhase =
  | { kind: 'idle' }
  | { kind: 'checking' }
  | { kind: 'available'; release: ReleaseInfo }
  | { kind: 'downloading'; release: ReleaseInfo; progress: number }
  | { kind: 'downloaded'; release: ReleaseInfo; fileUri: string }
  | { kind: 'needs-permission'; release: ReleaseInfo; fileUri: string }
  | { kind: 'error'; message: string; release: ReleaseInfo | null }
  | { kind: 'up-to-date'; localBuild: number };

function updateFileUri(): string | null {
  const dir = FileSystem.documentDirectory;
  return dir ? dir + UPDATE_FILE_NAME : null;
}

async function deleteUpdateFile(): Promise<void> {
  const uri = updateFileUri();
  if (!uri) return;
  try {
    const info = await FileSystem.getInfoAsync(uri);
    if (info.exists) await FileSystem.deleteAsync(uri, { idempotent: true });
  } catch {
    // Best-effort cleanup.
  }
}

async function verifyDownloadedFile(
  fileUri: string,
  release: ReleaseInfo,
): Promise<string | null> {
  try {
    const info = await FileSystem.getInfoAsync(fileUri);
    if (!info.exists) return 'Downloaded file is missing.';
    if (release.sizeBytes > 0 && info.size !== release.sizeBytes) {
      return `Downloaded size (${info.size} bytes) does not match the release (${release.sizeBytes} bytes).`;
    }
    if (release.sha256) {
      const actual = await sha256File(fileUri);
      if (actual.toLowerCase() !== release.sha256) {
        return 'Downloaded file failed its SHA-256 check.';
      }
    }
    return null;
  } catch (e) {
    return `Could not verify the download (${e instanceof Error ? e.message : 'unknown error'}).`;
  }
}

function readInitialChannel(): UpdateChannel {
  try {
    const saved = getUpdateChannel();
    if (saved === 'beta' || saved === 'stable') return saved;
  } catch {
    // Fall back to stable.
  }
  return 'stable';
}

export function useAppUpdate(): {
  phase: UpdatePhase;
  localBuild: number | null;
  channel: UpdateChannel;
  setChannel: (next: UpdateChannel) => void;
  checkSilent: () => Promise<void>;
  checkManual: () => Promise<void>;
  download: () => Promise<void>;
  cancelDownload: () => Promise<void>;
  install: () => Promise<void>;
  openInstallSettings: () => Promise<void>;
  ignoreVersion: () => void;
  dismiss: () => void;
  retry: () => void;
} {
  const [phase, setPhase] = useState<UpdatePhase>({ kind: 'idle' });
  const [localBuild] = useState<number | null>(() => localBuildNumber());
  const [channel, setChannelState] = useState<UpdateChannel>(() => readInitialChannel());
  const channelRef = useRef(channel);
  channelRef.current = channel;
  const phaseRef = useRef(phase);
  phaseRef.current = phase;
  const downloadTaskRef = useRef<ReturnType<typeof FileSystem.createDownloadResumable> | null>(null);
  const cancelledRef = useRef(false);
  const checkInFlightRef = useRef(false);

  const launchInstaller = useCallback(async (release: ReleaseInfo, fileUri: string): Promise<void> => {
    let allowed: boolean;
    try {
      allowed = await canInstall();
    } catch {
      allowed = false;
    }
    if (!allowed) {
      setPhase({ kind: 'needs-permission', release, fileUri });
      return;
    }
    try {
      await installApk(fileUri);
      setPhase({ kind: 'downloaded', release, fileUri });
    } catch (e) {
      setPhase({
        kind: 'error',
        message: `Couldn't start the installer (${e instanceof Error ? e.message : 'unknown error'}).`,
        release,
      });
    }
  }, []);

  // Re-check unknown-sources permission when returning from Android Settings.
  useEffect(() => {
    const sub = AppState.addEventListener('change', (next: AppStateStatus) => {
      if (next !== 'active') return;
      const current = phaseRef.current;
      if (current.kind !== 'needs-permission') return;
      void canInstall().then((allowed) => {
        if (allowed && phaseRef.current.kind === 'needs-permission') {
          void launchInstaller(current.release, current.fileUri);
        }
      });
    });
    return () => sub.remove();
  }, [launchInstaller]);

  const setChannel = useCallback((next: UpdateChannel): void => {
    setChannelState(next);
    channelRef.current = next;
    try {
      setUpdateChannel(next);
      // Matches Anivio: switching channels clears any ignored release tag.
      setIgnoredTag(null);
    } catch {
      // Ignore on unsupported platforms.
    }
  }, []);

  const checkSilent = useCallback(async (): Promise<void> => {
    if (checkInFlightRef.current) return;
    checkInFlightRef.current = true;
    try {
      const result = await checkForUpdate(channelRef.current);
      if (result.status === 'available') {
        let ignored: string | null = null;
        try {
          ignored = getIgnoredTag();
        } catch {
          ignored = null;
        }
        if (ignored && ignored === result.release.versionName) return;
        setPhase({ kind: 'available', release: result.release });
      }
    } finally {
      checkInFlightRef.current = false;
    }
  }, []);

  const checkManual = useCallback(async (): Promise<void> => {
    if (checkInFlightRef.current) return;
    checkInFlightRef.current = true;
    setPhase({ kind: 'checking' });
    try {
      const result = await checkForUpdate(channelRef.current);
      if (result.status === 'available') {
        // Manual check always shows the update (matches Anivio force=true).
        setPhase({ kind: 'available', release: result.release });
      } else if (result.status === 'up-to-date') {
        setPhase({ kind: 'up-to-date', localBuild: result.localBuild });
      } else {
        setPhase({
          kind: 'error',
          message: "Couldn't reach GitHub to check for updates. Check your connection and try again.",
          release: null,
        });
      }
    } finally {
      checkInFlightRef.current = false;
    }
  }, []);

  const download = useCallback(async (): Promise<void> => {
    const current = phaseRef.current;
    if (current.kind !== 'available' && current.kind !== 'error') return;
    const release = current.release;
    if (!release) return;
    const fileUri = updateFileUri();
    if (!fileUri) {
      setPhase({ kind: 'error', message: 'App storage is unavailable.', release });
      return;
    }

    // Reuse an already-downloaded verified APK (skips re-downloading ~37MB).
    try {
      const info = await FileSystem.getInfoAsync(fileUri);
      if (info.exists) {
        const problem = await verifyDownloadedFile(fileUri, release);
        if (!problem) {
          await launchInstaller(release, fileUri);
          return;
        }
        await deleteUpdateFile();
      }
    } catch {
      // Fall through to a fresh download.
    }

    setPhase({ kind: 'downloading', release, progress: 0 });
    cancelledRef.current = false;
    try {
      const task = FileSystem.createDownloadResumable(
        release.downloadUrl,
        fileUri,
        {},
        (progress) => {
          const expected = progress.totalBytesExpectedToWrite;
          const ratio = expected > 0 ? Math.min(1, Math.max(0, progress.totalBytesWritten / expected)) : 0;
          setPhase((prev) => (prev.kind === 'downloading' ? { ...prev, progress: ratio } : prev));
        },
      );
      downloadTaskRef.current = task;
      const result = await task.downloadAsync();
      downloadTaskRef.current = null;
      if (!result || !result.uri) throw new Error('Download did not produce a file.');
      const problem = await verifyDownloadedFile(result.uri, release);
      if (problem) {
        await deleteUpdateFile();
        setPhase({ kind: 'error', message: problem, release });
        return;
      }
      // Matches Anivio: automatically launch installer right after download finishes.
      await launchInstaller(release, result.uri);
    } catch (e) {
      downloadTaskRef.current = null;
      if (cancelledRef.current) {
        cancelledRef.current = false;
        await deleteUpdateFile();
        setPhase({ kind: 'available', release });
        return;
      }
      await deleteUpdateFile();
      setPhase({
        kind: 'error',
        message: `Download failed (${e instanceof Error ? e.message : 'unknown error'}).`,
        release,
      });
    }
  }, [launchInstaller]);

  const cancelDownload = useCallback(async (): Promise<void> => {
    const task = downloadTaskRef.current;
    downloadTaskRef.current = null;
    cancelledRef.current = true;
    if (task) {
      try {
        await task.cancelAsync();
      } catch {
        // Ignore; file cleanup runs below.
      }
    }
    const current = phaseRef.current;
    await deleteUpdateFile();
    if (current.kind === 'downloading') {
      setPhase({ kind: 'available', release: current.release });
    } else if (current.kind === 'error') {
      setPhase(current.release ? { kind: 'available', release: current.release } : { kind: 'idle' });
    }
  }, []);

  const install = useCallback(async (): Promise<void> => {
    const current = phaseRef.current;
    if (current.kind !== 'downloaded' && current.kind !== 'needs-permission') return;
    await launchInstaller(current.release, current.fileUri);
  }, [launchInstaller]);

  const openInstallSettings = useCallback(async (): Promise<void> => {
    try {
      await openUnknownSourcesSettings();
    } catch (e) {
      setPhase((prev) => ({
        kind: 'error',
        message: `Couldn't open the install-permission page (${e instanceof Error ? e.message : 'unknown error'}).`,
        release: prev.kind === 'needs-permission' ? prev.release : null,
      }));
    }
  }, []);

  const ignoreVersion = useCallback((): void => {
    const current = phaseRef.current;
    const tag = 'release' in current && current.release ? current.release.versionName : null;
    if (tag) {
      try {
        setIgnoredTag(tag);
      } catch {
        // Ignore on unsupported platforms.
      }
    }
    setPhase({ kind: 'idle' });
  }, []);

  const dismiss = useCallback((): void => {
    setPhase({ kind: 'idle' });
  }, []);

  const retry = useCallback((): void => {
    const current = phaseRef.current;
    if (current.kind !== 'error') return;
    if (current.release) {
      setPhase({ kind: 'available', release: current.release });
    } else {
      setPhase({ kind: 'idle' });
      void checkManual();
    }
  }, [checkManual]);

  return {
    phase,
    localBuild,
    channel,
    setChannel,
    checkSilent,
    checkManual,
    download,
    cancelDownload,
    install,
    openInstallSettings,
    ignoreVersion,
    dismiss,
    retry,
  };
}
