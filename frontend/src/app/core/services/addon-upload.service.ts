import { HttpErrorResponse } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import {
  AddonCharacterRequest,
  AddonDataApiService,
  AddonImport,
  AddonImportRequest,
} from '@api/generated';
import {
  TRADEWRIGHT_ERRORS,
  TradewrightCharacter,
  TradewrightUpload,
  TradewrightUploadError,
  contributionSection,
  gameVersionErrorMessage,
  personalSection,
} from '../../utilities/process';

export type AddonUploadOptions = Readonly<{
  personal: boolean;
  /** Only when the files carry a collector id; see `contributes`. */
  contribute: boolean;
  region: string;
  /** Forever ruleset slug per realm, for every realm of the upload's characters. */
  rulesets: Readonly<Partial<Record<string, string>>>;
  /** The Forever house the scans come from ("<ruleset>-<faction>"), when contributing Forever scans. */
  foreverHouse: string | null;
  /** The desktop app's computer, so other computers know where the data comes from. */
  device?: Readonly<{ deviceId: string; deviceName: string }> | null;
  /**
   * The desktop sync's last synced personal import (0: none); completing answers 409 `sync-conflict` when the
   * server's newest is another one. Omitted by the upload page: no check.
   */
  expectedImportId?: number;
}>;

/** Creates an import, sends its personal and contribution parts and completes it; deletes it again on failure. */
@Injectable({ providedIn: 'root' })
export class AddonUploadService {
  private readonly api = inject(AddonDataApiService);

  /** Number of requests [upload] makes, for a progress bar. */
  static steps(options: Pick<AddonUploadOptions, 'personal' | 'contribute'>): number {
    return 2 + Number(options.personal) + Number(options.contribute);
  }

  /** Uploads [upload]; [onStep] gets the number of the request being sent. Throws the HTTP error on failure. */
  async upload(
    upload: TradewrightUpload,
    options: AddonUploadOptions,
    onStep: (step: number) => void = () => undefined,
  ): Promise<AddonImport> {
    let created: AddonImport | null = null;
    let step = 1;
    try {
      onStep(step);
      created = await firstValueFrom(this.api.createAddonImport(importRequest(upload, options)));
      if (options.personal) {
        onStep(++step);
        const section = personalSection(upload.sections, upload.characters);
        await firstValueFrom(this.api.putAddonImportPersonal(created.id, section));
      }
      if (options.contribute) {
        onStep(++step);
        const section = contributionSection(upload.sections, {
          region: options.region,
          foreverHouse: upload.gameVersion === 'forever' ? options.foreverHouse : null,
        });
        await firstValueFrom(this.api.putAddonImportContribution(created.id, section));
      }
      onStep(AddonUploadService.steps(options));
      return await firstValueFrom(this.api.completeAddonImport(created.id));
    } catch (cause) {
      const id = created?.id;
      if (id !== undefined) {
        await firstValueFrom(this.api.deleteAddonImport(id)).catch(() => null);
      }
      throw cause;
    }
  }
}

function importRequest(upload: TradewrightUpload, options: AddonUploadOptions): AddonImportRequest {
  const { personal, contribute } = options;
  return {
    gameVersion: upload.gameVersion,
    region: options.region as AddonImportRequest.RegionEnum,
    addonVersion: upload.addonVersion,
    formats: upload.formats,
    personal,
    contribute,
    ...(contribute && upload.collectorId ? { collectorId: upload.collectorId } : {}),
    characters: (personal ? upload.characters : []).map(
      ({ name, realm, faction, professions }) => ({
        name,
        realm,
        faction: faction as AddonCharacterRequest.FactionEnum,
        professions,
        ...(upload.gameVersion === 'forever'
          ? {
              foreverRuleset: options.rulesets[realm] as AddonCharacterRequest.ForeverRulesetEnum,
            }
          : {}),
      }),
    ),
    ...(options.device ?? {}),
    ...(options.expectedImportId !== undefined
      ? { expectedImportId: options.expectedImportId }
      : {}),
  };
}

/** The server moved on since the desktop sync's last sync (`expectedImportId`): another upload came first. */
export function isSyncConflict(cause: unknown): boolean {
  return (
    cause instanceof HttpErrorResponse &&
    cause.status === 409 &&
    cause.error?.code === 'sync-conflict'
  );
}

/** The translated message when the session ended (401) during an upload, a restore or a sync. */
export function sessionEndedMessage(): string {
  return $localize`:@@addonData.upload.sessionEnded:Your session ended. Sign in again.`;
}

/** The ruleset of each realm whose characters all carry the same one in the files. */
export function fileRulesets(
  characters: readonly TradewrightCharacter[],
): Readonly<Partial<Record<string, string>>> {
  const byRealm = new Map<string, Set<string | undefined>>();
  for (const { realm, ruleset } of characters) {
    byRealm.set(realm, (byRealm.get(realm) ?? new Set()).add(ruleset));
  }
  return Object.fromEntries(
    [...byRealm].flatMap(([realm, rulesets]) => {
      const [ruleset] = rulesets;
      return rulesets.size === 1 && ruleset ? [[realm, ruleset]] : [];
    }),
  );
}

/** The ruleset choices a player is asked for: one per Forever realm whose characters do not all carry one. */
export const rulesetOptions = () => [
  { id: 'normal', label: $localize`:@@addonData.ruleset.normal:Normal` },
  { id: 'pvp', label: $localize`:@@addonData.ruleset.pvp:PvP` },
  { id: 'rp', label: $localize`:@@addonData.ruleset.rp:Roleplay` },
  { id: 'rp-pvp', label: $localize`:@@addonData.ruleset.rpPvp:Roleplay PvP` },
  { id: 'hardcore', label: $localize`:@@addonData.ruleset.hardcore:Hardcore` },
];

/** The translated message for a failed upload; nothing of it is kept. */
export function uploadErrorMessage(cause: unknown): string {
  // The backend's detail when the addon's collector id is linked to another account.
  if (
    cause instanceof HttpErrorResponse &&
    cause.status === 400 &&
    /another account/i.test(String(cause.error?.detail))
  ) {
    return $localize`:@@addonData.upload.collectorTaken:These files contribute under a contributor id that belongs to another account. Turn off Contribute game data to save only your own data.`;
  }
  if (cause instanceof HttpErrorResponse && cause.status === 401) return sessionEndedMessage();
  if (cause instanceof HttpErrorResponse && cause.status === 403) {
    return $localize`:@@addonData.upload.blocked:Contributions from this account are blocked. Turn off Contribute game data to save only your own data.`;
  }
  return $localize`:@@addonData.upload.error:The upload failed. Nothing was saved; try again.`;
}

/** The translated message for refused files. */
export function readErrorMessage(cause: unknown): string {
  const fileName = cause instanceof TradewrightUploadError ? cause.fileName : null;
  switch (cause instanceof Error ? cause.message : null) {
    case TRADEWRIGHT_ERRORS.noFiles:
      return $localize`:@@addonData.error.noFiles:No Tradewright files in this folder. Choose the SavedVariables folder of your account.`;
    case TRADEWRIGHT_ERRORS.professionsMissing:
      return $localize`:@@addonData.error.professionsMissing:Tradewright_Professions.lua is missing. Log in to a character with Tradewright, then try again.`;
    case TRADEWRIGHT_ERRORS.duplicateFile:
      return $localize`:@@addonData.error.duplicateFile:${fileName}:fileName: was found twice. Choose one SavedVariables folder.`;
    case TRADEWRIGHT_ERRORS.unsupportedFormat:
      return $localize`:@@addonData.error.unsupportedFormat:${fileName}:fileName: uses a Tradewright file format this site does not support. Use the current Tradewright release and log in once so it saves the file again.`;
    default:
      return (
        gameVersionErrorMessage(cause) ??
        $localize`:@@addonData.error.unreadable:These files could not be read. Log in once with Tradewright so it saves them again, then try again.`
      );
  }
}
