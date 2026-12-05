import { computed, inject, Injectable, InjectionToken, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import {
  AddonDataApiService,
  AddonImport,
  Realm,
  RealmApiService,
  RealmDetail,
} from '@api/generated';
import { fileRulesets, readErrorMessage } from '@core/services/addon-upload.service';
import { AuthService } from '@core/services/auth.service';
import {
  DesktopAccount,
  DesktopBridgeService,
  DesktopDataStatus,
  DesktopGameVersion,
  DesktopInstall,
  DesktopSettings,
  DesktopStatus,
  DesktopWowFolders,
} from '@core/services/desktop-bridge.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import {
  TradewrightUpload,
  foreverScanHouse,
  readTradewrightFilesInWorker,
} from '../../utilities/process';
import {
  HouseEntry,
  characterRealms,
  findRealm,
  houseKey,
  housesOfRealm,
  scanRegion,
  uniqueHouses,
} from './desktop-houses';
import {
  InstallPrefs,
  readInstallPrefs,
  syncedAccount,
  writeInstallPrefs,
} from './desktop-install-prefs';
import { overallPhase } from './desktop-status';

/** Parses SavedVariables files (in a worker); a token so tests can replace it. */
export const TRADEWRIGHT_PARSER = new InjectionToken<
  (files: readonly File[]) => Promise<TradewrightUpload>
>('TRADEWRIGHT_PARSER', { providedIn: 'root', factory: () => readTradewrightFilesInWorker });

export type SyncPhase =
  | 'idle'
  | 'reading'
  | 'uploading'
  | 'downloading'
  | 'inSync'
  | 'uploaded'
  | 'downloaded'
  | 'conflict'
  | 'off'
  | 'error'
  | 'needsAnswers';

/**
 * Both sides changed since the last sync: the computer's files and the server's import from another computer.
 * `localModifiedAt` is epoch milliseconds (the app reports seconds; converted when the conflict is raised).
 */
export type SyncConflict = Readonly<{ localModifiedAt: number; server: AddonImport }>;

/** The latest sync of one install; `askedRealms`/`asksHouse` list what the player must answer first. */
export type SyncState = Readonly<{
  phase: SyncPhase;
  step: number;
  steps: number;
  message: string | null;
  askedRealms: readonly string[];
  asksHouse: boolean;
  conflict: SyncConflict | null;
}>;

/** Rulesets (files first, then the player's), what is still unanswered, and the Forever scan house. */
export type SyncAnswers = Readonly<{
  rulesets: Readonly<Partial<Record<string, string>>>;
  askedRealms: readonly string[];
  contribute: boolean;
  foreverHouse: string | null;
  asksHouse: boolean;
}>;

/** Something the app did on this computer, for "Recent activity" (uploads come from the server's list). */
export type ActivityEntry = Readonly<{
  at: number;
  kind: 'download' | 'market' | 'addons';
  gameVersion: string | null;
  /** The computer a download came from. */
  device: string | null;
}>;

const MAX_HOUSES = 64;
const MAX_ACTIVITY = 20;
const SYNCED_PHASES: ReadonlySet<SyncPhase> = new Set(['inSync', 'uploaded', 'downloaded']);

const IDLE: SyncState = {
  phase: 'idle',
  step: 0,
  steps: 0,
  message: null,
  askedRealms: [],
  asksHouse: false,
  conflict: null,
};

/**
 * The App page's state: the app's status, installs and settings, the houses kept current per install and the
 * per-install sync state. The two-way sync itself is `DesktopPersonalSyncService`.
 */
@Injectable({ providedIn: 'root' })
export class DesktopSyncService {
  private readonly bridge = inject(DesktopBridgeService);
  private readonly auth = inject(AuthService);
  private readonly api = inject(AddonDataApiService);
  private readonly realmApi = inject(RealmApiService);
  private readonly realmSelection = inject(RealmSelectionService);
  private readonly parse = inject(TRADEWRIGHT_PARSER);

  readonly status = signal<DesktopStatus | null>(null);
  /** The WoW folder when every game version uses the same one, else null. */
  readonly sharedWowFolder = computed(() => {
    const folders = new Set(Object.values(this.status()?.wowFolders ?? {}));
    return folders.size === 1 ? [...folders][0] : null;
  });
  readonly installs = signal<readonly DesktopInstall[]>([]);
  readonly dataStatus = signal<readonly DesktopDataStatus[]>([]);
  readonly settings = signal<DesktopSettings | null>(null);
  readonly prefs = signal<Readonly<Record<string, InstallPrefs>>>({});
  readonly syncStates = signal<Readonly<Record<string, SyncState>>>({});
  readonly imports = signal<readonly AddonImport[]>([]);
  readonly importsError = signal(false);
  /** This session's downloads, market data and addon updates, newest first. */
  readonly activity = signal<readonly ActivityEntry[]>([]);
  /** When an install was last found in sync, uploaded or downloaded (epoch ms). */
  readonly lastSyncAt = signal<number | null>(null);
  readonly signedIn = computed(() => !!this.auth.user());
  readonly supportedInstalls = computed(() =>
    this.installs().filter((install) => install.supported),
  );
  /** The one state of all installs the header, the overview and the tray show. */
  readonly overallPhase = computed(() =>
    overallPhase(
      this.supportedInstalls().map((install) => this.syncStateOf(install.id)),
      this.settings()?.syncPersonal ?? true,
    ),
  );

  private readonly realmDetails = new Map<string, Promise<RealmDetail | null>>();

  async loadAll(): Promise<void> {
    await Promise.all([
      this.loadStatus(),
      this.loadInstalls(),
      this.loadDataStatus(),
      this.loadSettings(),
    ]);
  }

  async loadStatus(): Promise<void> {
    this.status.set(await this.bridge.status());
  }

  async loadInstalls(): Promise<void> {
    this.setInstalls(await this.bridge.installs());
  }

  async loadDataStatus(): Promise<void> {
    this.dataStatus.set(await this.bridge.dataStatus());
  }

  async loadSettings(): Promise<void> {
    this.settings.set(await this.bridge.getSettings());
  }

  async chooseWowFolder(gameVersion?: DesktopGameVersion): Promise<void> {
    this.setInstalls(await this.bridge.chooseWowFolder(gameVersion));
    await this.loadStatus();
  }

  async setWowFolders(folders: DesktopWowFolders): Promise<void> {
    this.setInstalls(await this.bridge.setWowFolders(folders));
    await this.loadStatus();
  }

  async saveSettings(change: Partial<DesktopSettings>): Promise<void> {
    this.settings.set(await this.bridge.setSettings(change));
  }

  /** The server's import list: the sync history, "Last upload" and the server side of the sync. */
  async loadImports(): Promise<void> {
    if (!this.signedIn()) return;
    try {
      this.imports.set(await firstValueFrom(this.api.listAddonImports()));
      this.importsError.set(false);
    } catch {
      this.importsError.set(true);
    }
  }

  install(installId: string): DesktopInstall | null {
    return this.installs().find((candidate) => candidate.id === installId) ?? null;
  }

  prefsOf(installId: string): InstallPrefs {
    return this.prefs()[installId] ?? {};
  }

  syncStateOf(installId: string): SyncState {
    return this.syncStates()[installId] ?? IDLE;
  }

  setSyncState(installId: string, state: Partial<SyncState>): void {
    this.syncStates.update((states) => ({ ...states, [installId]: { ...IDLE, ...state } }));
    if (state.phase && SYNCED_PHASES.has(state.phase)) this.lastSyncAt.set(Date.now());
  }

  logActivity(
    kind: ActivityEntry['kind'],
    gameVersion: string | null = null,
    device: string | null = null,
  ): void {
    this.activity.update((entries) =>
      [{ at: Date.now(), kind, gameVersion, device }, ...entries].slice(0, MAX_ACTIVITY),
    );
  }

  /** True while an install's files are read, uploaded or its data downloaded. */
  busy(installId: string): boolean {
    const phase = this.syncStateOf(installId).phase;
    return phase === 'reading' || phase === 'uploading' || phase === 'downloading';
  }

  accountOf(install: DesktopInstall): DesktopAccount | null {
    return syncedAccount(install, this.prefsOf(install.id));
  }

  /** The region uploads and houses use: the scans', else the player's choice, else the selected realm's. */
  regionOf(installId: string): string | null {
    const prefs = this.prefsOf(installId);
    return prefs.scanRegion ?? prefs.region ?? this.realmSelection.selected()?.region ?? null;
  }

  /** Houses kept current for an install: its characters' (minus removed ones) and the added ones. */
  housesOf(installId: string): { house: HouseEntry; manual: boolean }[] {
    const prefs = this.prefsOf(installId);
    const excluded = new Set(prefs.excluded ?? []);
    const manual = prefs.manual ?? [];
    const manualKeys = new Set(manual.map(houseKey));
    return [
      ...(prefs.derived ?? [])
        .filter((house) => !excluded.has(houseKey(house)) && !manualKeys.has(houseKey(house)))
        .map((house) => ({ house, manual: false })),
      ...manual.map((house) => ({ house, manual: true })),
    ];
  }

  /** Changes an install's prefs; they are stored per install folder, so another WoW folder starts fresh. */
  updatePrefs(installId: string, change: Partial<InstallPrefs>): void {
    const install = this.install(installId);
    const next = { ...this.prefsOf(installId), ...change };
    this.prefs.update((prefs) => ({ ...prefs, [installId]: next }));
    if (install) writeInstallPrefs(install.path, next);
  }

  async addHouse(installId: string, house: HouseEntry): Promise<void> {
    const prefs = this.prefsOf(installId);
    const key = houseKey(house);
    this.updatePrefs(installId, {
      manual: uniqueHouses([...(prefs.manual ?? []), house]),
      excluded: (prefs.excluded ?? []).filter((excluded) => excluded !== key),
    });
    await this.pushHouses(installId);
  }

  async removeHouse(installId: string, house: HouseEntry): Promise<void> {
    const prefs = this.prefsOf(installId);
    const key = houseKey(house);
    this.updatePrefs(installId, {
      manual: (prefs.manual ?? []).filter((manual) => houseKey(manual) !== key),
      excluded: [...new Set([...(prefs.excluded ?? []), key])],
    });
    await this.pushHouses(installId);
  }

  /** Saves the player's ruleset of a Forever realm and derives the houses again with it. */
  async setRuleset(installId: string, realm: string, ruleset: string): Promise<void> {
    const rulesets = { ...(this.prefsOf(installId).rulesets ?? {}), [realm]: ruleset };
    this.updatePrefs(installId, { rulesets });
    await this.readFiles(installId);
  }

  /**
   * Reads the synced account's files and refreshes its houses. Missing rulesets put the install in `needsAnswers`
   * (the houses need them). Null when there is nothing to read or the files are refused (then `error`).
   */
  async readFiles(installId: string): Promise<TradewrightUpload | null> {
    const install = this.install(installId);
    const account = install && this.accountOf(install);
    if (!install?.supported || !account || this.busy(installId)) return null;
    this.setSyncState(installId, { phase: 'reading' });
    let parsed: TradewrightUpload;
    try {
      parsed = await this.parse(await this.bridge.readSavedVariables(installId, account.name));
    } catch (cause) {
      this.setSyncState(installId, { phase: 'error', message: readErrorMessage(cause) });
      return null;
    }
    const answers = this.answers(installId, parsed);
    await this.refreshHouses(installId, parsed, answers.rulesets);
    this.setSyncState(
      installId,
      answers.askedRealms.length
        ? { phase: 'needsAnswers', askedRealms: answers.askedRealms }
        : { phase: 'idle' },
    );
    return parsed;
  }

  /** Rulesets (files first, then the player's), what is still unanswered, and the Forever scan house. */
  answers(installId: string, parsed: TradewrightUpload): SyncAnswers {
    const prefs = this.prefsOf(installId);
    const fromFiles = fileRulesets(parsed.characters);
    const rulesets = { ...(prefs.rulesets ?? {}), ...fromFiles };
    const forever = parsed.gameVersion === 'forever';
    const askedRealms = forever
      ? [...new Set(parsed.characters.map(({ realm }) => realm))].filter(
          (realm) => !rulesets[realm],
        )
      : [];
    const contribute = !!this.settings()?.contribute && !!parsed.collectorId;
    const foreverHouse = forever
      ? (foreverScanHouse(parsed.characters, rulesets) ?? prefs.foreverHouse ?? null)
      : null;
    const asksHouse = forever && contribute && !!parsed.sections.scans && !foreverHouse;
    return { rulesets, askedRealms, contribute, foreverHouse, asksHouse };
  }

  /** One `getRealm` per realm for the page's lifetime. */
  realmDetail(region: string, slug: string): Promise<RealmDetail | null> {
    const key = `${region}/${slug}`;
    const cached = this.realmDetails.get(key);
    if (cached) return cached;
    const detail = firstValueFrom(this.realmApi.getRealm(region as Realm.RegionEnum, slug)).catch(
      () => {
        this.realmDetails.delete(key);
        return null;
      },
    );
    this.realmDetails.set(key, detail);
    return detail;
  }

  /**
   * The realms of the houses derived from the installs' characters join the recent realms (`addKnown`), so the realm
   * picker and the header menu list them from the start, not only after the next read of the files.
   */
  async rememberCharacterRealms(): Promise<void> {
    const houses = this.supportedInstalls().flatMap(
      (install) => this.prefsOf(install.id).derived ?? [],
    );
    if (!houses.length) return;
    const catalogue = await this.realmSelection.ensureCatalogLoaded().catch(() => []);
    const realms = new Map(
      houses.flatMap((house) => {
        const realm = catalogue.find(
          (entry) => entry.region === house.region && entry.slug === house.slug,
        );
        return realm ? [[`${realm.region}/${realm.slug}`, realm] as const] : [];
      }),
    );
    this.realmSelection.addKnown([...realms.values()]);
  }

  private async refreshHouses(
    installId: string,
    parsed: TradewrightUpload,
    rulesets: Readonly<Partial<Record<string, string>>>,
  ): Promise<void> {
    const fromScans = scanRegion(parsed);
    if (fromScans) this.updatePrefs(installId, { scanRegion: fromScans });
    const region = this.regionOf(installId);
    if (!region) return;
    try {
      const catalogue = await this.realmSelection.ensureCatalogLoaded();
      const details = await Promise.all(
        characterRealms(parsed, rulesets).map((ref) => {
          const realm = findRealm(ref, region, catalogue);
          return realm ? this.realmDetail(region, realm.slug) : Promise.resolve(null);
        }),
      );
      this.realmSelection.addKnown(details.flatMap((detail) => (detail ? [detail.realm] : [])));
      const derived = uniqueHouses(
        details.flatMap((detail) => (detail ? housesOfRealm(detail) : [])),
      );
      this.updatePrefs(installId, { derived });
      await this.pushHouses(installId);
    } catch {
      // Without the realm catalogue the houses stay as they were; the next read tries again.
    }
  }

  private async pushHouses(installId: string): Promise<void> {
    // The app keeps at most 64 houses per install (docs/desktop-app.md).
    const houses = this.housesOf(installId)
      .slice(0, MAX_HOUSES)
      .map(({ house }) => ({
        region: house.region,
        auctionHouseId: house.auctionHouseId,
      }));
    await this.bridge.setHouses(installId, houses);
  }

  /** Prefs of an install whose folder is unchanged stay; a new folder reads its own. */
  private setInstalls(installs: readonly DesktopInstall[]): void {
    const previousPaths = new Map(this.installs().map((install) => [install.id, install.path]));
    this.installs.set(installs);
    this.prefs.update((prefs) =>
      Object.fromEntries(
        installs.map((install) => [
          install.id,
          previousPaths.get(install.id) === install.path && prefs[install.id]
            ? prefs[install.id]
            : readInstallPrefs(install.path),
        ]),
      ),
    );
  }
}
