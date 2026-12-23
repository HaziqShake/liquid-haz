/**
 * Anivio-style top slide-down update banner with:
 * - Animated horizontal download progress fill behind the banner content
 * - "<tag> • <size>" header + status subtitle
 * - Info icon opening a scrollable Release Notes dialog
 * - Primary action button (Update / Install / Retry / Cancel) + Skip / Close
 * - Dedicated Unknown Sources permission dialog before opening Android Settings
 */

import React, { useEffect, useState } from 'react';
import { Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';
import Animated, {
  Easing,
  useAnimatedStyle,
  useSharedValue,
  withTiming,
} from 'react-native-reanimated';
import { CloudArrowDown, Info, X } from 'phosphor-react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { formatBytes, type ReleaseInfo } from './updateCheck';
import type { UpdatePhase } from './useAppUpdate';

interface UpdateModalProps {
  phase: UpdatePhase;
  onDownload: () => void;
  onCancelDownload: () => void;
  onInstall: () => void;
  onOpenInstallSettings: () => void;
  onIgnoreVersion: () => void;
  onRetry: () => void;
  onLater: () => void;
}

export function UpdateModal({
  phase,
  onDownload,
  onCancelDownload,
  onInstall,
  onOpenInstallSettings,
  onIgnoreVersion,
  onRetry,
  onLater,
}: UpdateModalProps): React.JSX.Element | null {
  const insets = useSafeAreaInsets();
  const [showNotes, setShowNotes] = useState(false);

  const visible = phase.kind !== 'idle' && phase.kind !== 'checking' && phase.kind !== 'up-to-date';
  const progressSv = useSharedValue(0);

  useEffect(() => {
    const target = phase.kind === 'downloading' ? Math.max(0, Math.min(1, phase.progress)) : 0;
    progressSv.value = withTiming(target, { duration: 180, easing: Easing.out(Easing.cubic) });
  }, [phase, progressSv]);

  useEffect(() => {
    if (!visible) setShowNotes(false);
  }, [visible]);

  const progressFillStyle = useAnimatedStyle(() => ({
    width: `${progressSv.value * 100}%`,
  }));

  if (!visible) return null;

  const release: ReleaseInfo | null = phase.release;
  const headerLabel = release
    ? [release.versionName, release.sizeBytes > 0 ? formatBytes(release.sizeBytes) : null]
        .filter(Boolean)
        .join(' • ')
    : 'Update check failed';

  const subtitle =
    phase.kind === 'downloading'
      ? `Downloading ${Math.round(phase.progress * 100)}%…`
      : phase.kind === 'downloaded'
        ? 'Ready to install'
        : phase.kind === 'needs-permission'
          ? 'Allow installs from this source'
          : phase.kind === 'error'
            ? phase.message
            : 'Update available';

  const primaryLabel =
    phase.kind === 'downloading'
      ? 'Cancel'
      : phase.kind === 'downloaded'
        ? 'Install'
        : phase.kind === 'needs-permission'
          ? 'Allow'
          : phase.kind === 'error'
            ? 'Retry'
            : 'Update';

  const onPrimary =
    phase.kind === 'downloading'
      ? onCancelDownload
      : phase.kind === 'downloaded'
        ? onInstall
        : phase.kind === 'needs-permission'
          ? onOpenInstallSettings
          : phase.kind === 'error'
            ? onRetry
            : onDownload;

  return (
    <>
      <View style={[styles.bannerWrap, { paddingTop: insets.top }]} pointerEvents="box-none">
        <View style={styles.banner}>
          {phase.kind === 'downloading' ? (
            <Animated.View style={[styles.progressFill, progressFillStyle]} />
          ) : null}

          <View style={styles.bannerRow}>
            <CloudArrowDown size={22} color="#FFFFFF" weight="regular" />

            <View style={styles.bannerText}>
              <Text style={styles.bannerTitle} numberOfLines={1}>
                {headerLabel}
              </Text>
              <Text
                style={[styles.bannerSubtitle, phase.kind === 'error' && styles.bannerError]}
                numberOfLines={2}
              >
                {subtitle}
              </Text>
            </View>

            {release && release.notes.trim().length > 0 ? (
              <Pressable onPress={() => setShowNotes(true)} hitSlop={8} style={styles.iconBtn}>
                <Info size={20} color="#FFFFFF" weight="regular" />
              </Pressable>
            ) : null}

            <Pressable
              style={[styles.actionBtn, phase.kind === 'downloading' && styles.actionBtnSecondary]}
              onPress={onPrimary}
            >
              <Text
                style={[
                  styles.actionBtnText,
                  phase.kind === 'downloading' && styles.actionBtnTextSecondary,
                ]}
              >
                {primaryLabel}
              </Text>
            </Pressable>

            {phase.kind !== 'downloading' ? (
              <Pressable onPress={release ? onIgnoreVersion : onLater} hitSlop={8} style={styles.iconBtn}>
                <X size={18} color="#FFFFFF" weight="regular" />
              </Pressable>
            ) : null}
          </View>
        </View>
      </View>

      {showNotes && release ? (
        <View style={styles.dialogOverlay}>
          <View style={styles.dialog}>
            <View style={styles.dialogHeader}>
              <View style={{ flex: 1 }}>
                <Text style={styles.dialogTitle}>Release notes</Text>
                <Text style={styles.dialogSubtitle} numberOfLines={1}>
                  {release.title}
                </Text>
              </View>
              <Pressable onPress={() => setShowNotes(false)} hitSlop={8} style={styles.iconBtn}>
                <X size={20} color="#FFFFFF" weight="regular" />
              </Pressable>
            </View>
            <ScrollView style={styles.notesScroll} showsVerticalScrollIndicator={false}>
              <Text style={styles.notesBody}>
                {release.notes.trim() || 'No release notes provided.'}
              </Text>
            </ScrollView>
            <View style={styles.dialogButtons}>
              <Pressable style={styles.dialogSecondaryBtn} onPress={onIgnoreVersion}>
                <Text style={styles.dialogSecondaryText}>Skip version</Text>
              </Pressable>
              <Pressable style={styles.dialogPrimaryBtn} onPress={() => { setShowNotes(false); onDownload(); }}>
                <Text style={styles.dialogPrimaryText}>Update</Text>
              </Pressable>
            </View>
          </View>
        </View>
      ) : null}

      {phase.kind === 'needs-permission' ? (
        <View style={styles.dialogOverlay}>
          <View style={styles.dialog}>
            <Text style={styles.dialogTitle}>Allow app installs</Text>
            <Text style={styles.notesBody}>
              Android requires permission once to install updates from inside this app. Open Settings,
              turn on “Allow from this source”, and come back — the installer will resume automatically.
            </Text>
            <View style={styles.dialogButtons}>
              <Pressable style={styles.dialogSecondaryBtn} onPress={onLater}>
                <Text style={styles.dialogSecondaryText}>Later</Text>
              </Pressable>
              <Pressable style={styles.dialogPrimaryBtn} onPress={onOpenInstallSettings}>
                <Text style={styles.dialogPrimaryText}>Continue</Text>
              </Pressable>
            </View>
          </View>
        </View>
      ) : null}
    </>
  );
}

const styles = StyleSheet.create({
  bannerWrap: {
    position: 'absolute',
    left: 0,
    right: 0,
    top: 0,
    zIndex: 30,
  },
  banner: {
    marginHorizontal: 12,
    marginTop: 8,
    backgroundColor: 'rgba(22,22,26,0.95)',
    borderRadius: 16,
    overflow: 'hidden',
    borderWidth: 1,
    borderColor: 'rgba(255,255,255,0.14)',
  },
  progressFill: {
    position: 'absolute',
    left: 0,
    top: 0,
    bottom: 0,
    backgroundColor: 'rgba(255,255,255,0.16)',
  },
  bannerRow: {
    flexDirection: 'row',
    alignItems: 'center',
    paddingHorizontal: 14,
    paddingVertical: 12,
    gap: 10,
  },
  bannerText: {
    flex: 1,
    gap: 2,
  },
  bannerTitle: {
    fontFamily: 'Inter-Medium',
    fontSize: 15,
    color: '#FFFFFF',
  },
  bannerSubtitle: {
    fontFamily: 'Inter-Regular',
    fontSize: 12,
    color: 'rgba(255,255,255,0.72)',
  },
  bannerError: {
    color: '#FCA5A5',
  },
  iconBtn: {
    padding: 4,
  },
  actionBtn: {
    backgroundColor: '#FFFFFF',
    paddingHorizontal: 14,
    paddingVertical: 8,
    borderRadius: 999,
  },
  actionBtnSecondary: {
    backgroundColor: 'rgba(255,255,255,0.16)',
  },
  actionBtnText: {
    fontFamily: 'Inter-Medium',
    fontSize: 13,
    color: '#111111',
  },
  actionBtnTextSecondary: {
    color: '#FFFFFF',
  },
  dialogOverlay: {
    position: 'absolute',
    left: 0,
    right: 0,
    top: 0,
    bottom: 0,
    backgroundColor: 'rgba(0,0,0,0.55)',
    justifyContent: 'center',
    paddingHorizontal: 20,
    zIndex: 40,
  },
  dialog: {
    backgroundColor: 'rgba(24,24,28,0.98)',
    borderRadius: 24,
    padding: 20,
    gap: 14,
    borderWidth: 1,
    borderColor: 'rgba(255,255,255,0.12)',
  },
  dialogHeader: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
  },
  dialogTitle: {
    fontFamily: 'Inter-Medium',
    fontSize: 18,
    color: '#FFFFFF',
  },
  dialogSubtitle: {
    fontFamily: 'Inter-Regular',
    fontSize: 13,
    color: 'rgba(255,255,255,0.65)',
    marginTop: 2,
  },
  notesScroll: {
    maxHeight: 280,
  },
  notesBody: {
    fontFamily: 'Inter-Regular',
    fontSize: 14,
    lineHeight: 20,
    color: 'rgba(255,255,255,0.82)',
  },
  dialogButtons: {
    flexDirection: 'row',
    gap: 10,
    justifyContent: 'flex-end',
  },
  dialogPrimaryBtn: {
    backgroundColor: '#FFFFFF',
    paddingHorizontal: 18,
    paddingVertical: 10,
    borderRadius: 999,
  },
  dialogSecondaryBtn: {
    backgroundColor: 'rgba(255,255,255,0.14)',
    paddingHorizontal: 16,
    paddingVertical: 10,
    borderRadius: 999,
  },
  dialogPrimaryText: {
    fontFamily: 'Inter-Medium',
    fontSize: 14,
    color: '#111111',
  },
  dialogSecondaryText: {
    fontFamily: 'Inter-Medium',
    fontSize: 14,
    color: '#FFFFFF',
  },
});
