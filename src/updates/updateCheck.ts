/**
 * In-app update check modeled after mdtahseen7/Anivio's AppUpdater:
 * - Queries `releases?per_page=20` and filters by update channel (stable/beta)
 * - Selects the best matching APK asset using device ABIs (`Build.SUPPORTED_ABIS`)
 * - Picks up the optional `<apk>.sha256` sidecar for streamed SHA-256 verification
 * - Compares numeric build numbers (`build-<N>` vs `Application.nativeBuildVersion`)
 */

import * as Application from 'expo-application';
import { getSupportedAbis } from 'app-updater';

export const UPDATE_REPO = 'HaziqShake/liquid-haz';
export const UPDATE_FILE_NAME = 'liquid-haz-update.apk';

export type UpdateChannel = 'stable' | 'beta';

export interface ReleaseInfo {
  /** Remote build number N, from tag `build-<N>`. */
  buildNumber: number;
  /** Release tag, e.g. "build-18". */
  versionName: string;
  /** Display title (release name or tag). */
  title: string;
  /** Release notes body. */
  notes: string;
  /** Selected APK asset name. */
  assetName: string;
  /** Direct download URL of the selected APK asset. */
  downloadUrl: string;
  /** Asset size in bytes (0 when omitted by API). */
  sizeBytes: number;
  /** Lowercase hex SHA-256 from sidecar `.sha256` asset, or null. */
  sha256: string | null;
  /** Whether the release is marked as a prerelease. */
  prerelease: boolean;
}

const PREVIEW_TAG_RE = /(alpha|beta|preview|(?:^|[.\-_])rc(?:[.\-_0-9]|$))/i;

/** Mirrors Anivio's `isReleaseInUpdateChannel`. */
export function isReleaseInUpdateChannel(
  channel: UpdateChannel,
  draft: boolean,
  prerelease: boolean,
  tag: string,
): boolean {
  if (draft) return false;
  return channel === 'beta' || (!prerelease && !PREVIEW_TAG_RE.test(tag));
}

export function localBuildNumber(): number | null {
  const raw = Application.nativeBuildVersion;
  if (!raw) return null;
  const n = parseInt(raw, 10);
  return Number.isFinite(n) ? n : null;
}

type ReleaseAsset = {
  name?: unknown;
  browser_download_url?: unknown;
  size?: unknown;
  content_type?: unknown;
};

type ReleaseDto = {
  tag_name?: unknown;
  name?: unknown;
  body?: unknown;
  draft?: unknown;
  prerelease?: unknown;
  assets?: unknown;
};

/** Mirrors Anivio's `chooseBestApkAsset`: ABI match → universal/all → first APK. */
export function chooseBestApkAsset(
  assets: ReleaseAsset[],
  supportedAbis: string[],
): { name: string; browser_download_url: string; size: number } | null {
  const apks = assets.filter(
    (a): a is { name: string; browser_download_url: string; size?: unknown } =>
      typeof a.name === 'string' &&
      typeof a.browser_download_url === 'string' &&
      (a.name.toLowerCase().endsWith('.apk') ||
        a.content_type === 'application/vnd.android.package-archive'),
  );
  if (apks.length === 0) return null;

  let chosen = apks[0];
  if (apks.length > 1) {
    const abiMatch = supportedAbis
      .map((abi) => apks.find((a) => a.name.toLowerCase().includes(abi.toLowerCase())))
      .find(Boolean);
    const universalMatch = apks.find((a) => {
      const n = a.name.toLowerCase();
      return n.includes('universal') || n.includes('all');
    });
    chosen = abiMatch ?? universalMatch ?? apks[0];
  }

  return {
    name: chosen.name,
    browser_download_url: chosen.browser_download_url,
    size: typeof chosen.size === 'number' ? chosen.size : 0,
  };
}

function parseBuildNumber(tag: string): number | null {
  const match = /^build-(\d+)$/i.exec(tag.trim());
  if (!match) return null;
  const n = parseInt(match[1], 10);
  return Number.isFinite(n) ? n : null;
}

export async function fetchLatestRelease(channel: UpdateChannel = 'stable'): Promise<ReleaseInfo | null> {
  try {
    const res = await fetch(
      `https://api.github.com/repos/${UPDATE_REPO}/releases?per_page=50`,
      { headers: { Accept: 'application/vnd.github+json' } },
    );
    if (!res.ok) return null;
    const list: unknown = await res.json();
    if (!Array.isArray(list)) return null;

    // Filter to RN `build-<N>` releases only (ignoring `kotlin-build-<N>` tags in the same repo)
    // and pick the highest numeric build number.
    let release: ReleaseDto | null = null;
    let buildNumber: number | null = null;
    for (const r of list as ReleaseDto[]) {
      const tag = typeof r.tag_name === 'string' ? r.tag_name : '';
      if (!isReleaseInUpdateChannel(channel, Boolean(r.draft), Boolean(r.prerelease), tag)) {
        continue;
      }
      const n = parseBuildNumber(tag);
      if (n === null) continue;
      if (buildNumber === null || n > buildNumber) {
        buildNumber = n;
        release = r;
      }
    }
    if (!release || buildNumber === null) return null;

    const tag = typeof release.tag_name === 'string' ? release.tag_name : '';

    const assets: ReleaseAsset[] = Array.isArray(release.assets) ? release.assets : [];
    const apk = chooseBestApkAsset(assets, getSupportedAbis());
    if (!apk) return null;

    const shaAsset = assets.find(
      (a) =>
        typeof a.name === 'string' &&
        (a.name === `${apk.name}.sha256` || a.name === 'app-release.apk.sha256'),
    );
    let sha256: string | null = null;
    if (shaAsset && typeof shaAsset.browser_download_url === 'string') {
      try {
        const shaRes = await fetch(shaAsset.browser_download_url);
        if (shaRes.ok) {
          const text = await shaRes.text();
          const token = text.trim().split(/\s+/)[0] ?? '';
          if (/^[0-9a-f]{64}$/i.test(token)) sha256 = token.toLowerCase();
        }
      } catch {
        // Optional sidecar: fall back to exact byte-size check.
      }
    }

    return {
      buildNumber,
      versionName: tag,
      title: typeof release.name === 'string' && release.name.trim() ? release.name.trim() : tag,
      notes: typeof release.body === 'string' ? release.body : '',
      assetName: apk.name,
      downloadUrl: apk.browser_download_url,
      sizeBytes: apk.size,
      sha256,
      prerelease: Boolean(release.prerelease),
    };
  } catch {
    return null;
  }
}

export type UpdateCheckResult =
  | { status: 'available'; release: ReleaseInfo }
  | { status: 'up-to-date'; localBuild: number }
  | { status: 'unknown' };

export async function checkForUpdate(channel: UpdateChannel = 'stable'): Promise<UpdateCheckResult> {
  const local = localBuildNumber();
  const release = await fetchLatestRelease(channel);
  if (local === null || release === null) return { status: 'unknown' };
  if (release.buildNumber > local) return { status: 'available', release };
  return { status: 'up-to-date', localBuild: local };
}

export function formatBytes(bytes: number): string {
  if (!bytes || bytes <= 0) return 'unknown size';
  const mb = bytes / (1024 * 1024);
  if (mb >= 1) return `${mb.toFixed(1)} MB`;
  return `${Math.round(bytes / 1024)} KB`;
}
