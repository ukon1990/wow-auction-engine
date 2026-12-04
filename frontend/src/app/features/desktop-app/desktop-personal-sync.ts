import { AddonImport } from '@api/generated';
import { DesktopSyncBaseline } from '@core/services/desktop-bridge.service';

/** `adopt`: the server's newest import is this computer's own upload the last sync missed; it becomes the baseline. */
export type PersonalSyncAction = 'none' | 'upload' | 'download' | 'conflict' | 'adopt';

/**
 * What the two-way sync of one account does. The computer changed when its files are newer than at the last sync;
 * the server changed when its newest personal import is another one than at the last sync and came from another
 * computer. Without a last sync, data on both sides is a conflict too. When the newest import is this computer's own
 * and newer than the last sync (recording that sync failed), it is adopted instead of uploading again.
 */
export function personalSyncAction(input: {
  readonly baseline: DesktopSyncBaseline | null;
  readonly localModifiedAt: number | null;
  readonly server: Pick<AddonImport, 'id' | 'deviceId'> | null;
  readonly deviceId: string;
}): PersonalSyncAction {
  const { baseline, localModifiedAt, server, deviceId } = input;
  const localChanged =
    localModifiedAt !== null && (!baseline || localModifiedAt > baseline.localModifiedAt);
  const serverChanged =
    server !== null &&
    (!baseline || (server.id !== baseline.importId && server.deviceId !== deviceId));
  const ownNewer =
    server !== null &&
    baseline !== null &&
    server.deviceId === deviceId &&
    server.id > baseline.importId;
  if (localChanged && serverChanged) return 'conflict';
  if (localChanged && ownNewer) return 'adopt';
  if (localChanged) return 'upload';
  if (serverChanged) return 'download';
  return 'none';
}

/** The newest complete import with private data of a game version: the server side of the sync. */
export function newestPersonalImport(
  imports: readonly AddonImport[],
  gameVersion: string,
): AddonImport | null {
  return (
    imports
      .filter(
        (item) => item.gameVersion === gameVersion && item.personal && item.status === 'complete',
      )
      .sort((first, second) => second.id - first.id)[0] ?? null
  );
}

/**
 * The newest personal import of a game version that another computer (or the website) sent after [sinceId], also
 * when a later one replaced it: data the last sync has not seen.
 */
export function otherDeviceImport(
  imports: readonly AddonImport[],
  gameVersion: string,
  deviceId: string,
  sinceId: number,
): AddonImport | null {
  return (
    imports
      .filter(
        (item) =>
          item.gameVersion === gameVersion &&
          item.personal &&
          item.status !== 'uploading' &&
          item.deviceId !== deviceId &&
          item.id > sinceId,
      )
      .sort((first, second) => second.id - first.id)[0] ?? null
  );
}
