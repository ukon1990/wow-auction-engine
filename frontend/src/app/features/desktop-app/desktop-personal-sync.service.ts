import { LiveAnnouncer } from '@angular/cdk/a11y';
import {
  computed,
  DestroyRef,
  effect,
  inject,
  Injectable,
  Injector,
  signal,
  untracked,
} from '@angular/core';
import { Router } from '@angular/router';
import { firstValueFrom } from 'rxjs';

import { AddonDataApiService, AddonImport } from '@api/generated';
import { DESKTOP_PUBLIC_PATHS } from '@core/guards/desktop-sign-in.guard';
import {
  AddonUploadOptions,
  AddonUploadService,
  isSyncConflict,
  uploadErrorMessage,
} from '@core/services/addon-upload.service';
import { AuthService } from '@core/services/auth.service';
import {
  DesktopAccount,
  DesktopBridgeService,
  DesktopEvent,
  DesktopInstall,
} from '@core/services/desktop-bridge.service';
import { EE_FORMAT_LOCALE, formatLocaleDate } from '@ui';
import { TradewrightUpload } from '../../utilities/process';
import {
  newestPersonalImport,
  otherDeviceImport,
  personalSyncAction,
} from './desktop-personal-sync';
import { exportedAtSeconds, restorePayload } from './desktop-restore';
import { DesktopSyncService, SyncConflict } from './desktop-sync.service';

/** How often the server is asked for data uploaded from other computers. */
const CHECK_INTERVAL_MS = 10 * 60 * 1000;

/**
 * The two-way sync of the player's own addon data inside the desktop app, on any page and only signed in: checks on
 * start, every 10 minutes and after each play session; uploads what changed here, downloads what another computer
 * uploaded, and asks the player when both changed.
 */
@Injectable({ providedIn: 'root' })
export class DesktopPersonalSyncService {
  private readonly bridge = inject(DesktopBridgeService);
  private readonly state = inject(DesktopSyncService);
  private readonly auth = inject(AuthService);
  private readonly api = inject(AddonDataApiService);
  private readonly uploader = inject(AddonUploadService);
  private readonly announcer = inject(LiveAnnouncer);
  private readonly router = inject(Router);
  private readonly injector = inject(Injector);
  private readonly destroyRef = inject(DestroyRef);
  private readonly formatLocale = inject(EE_FORMAT_LOCALE);

  private started = false;
  /** The sign-in state last told to the app. */
  private reportedSession: boolean | null = null;
  /** Conflicts the player put off with "Decide later" (`conflictKey`); the dialog stays closed for them. */
  readonly deferred = signal<ReadonlySet<string>>(new Set());
  /** Conflicts the app already notified about (`<install>:<server import>:<local time>`). */
  private readonly notified = new Set<string>();

  /** Listens to bridge events and the sign-in state once; safe to call from every page. */
  start(): void {
    if (this.started || !this.bridge.available()) return;
    this.started = true;
    this.bridge.onEvent((event) => void this.onEvent(event));
    void this.state.loadSettings().catch(() => undefined);
    void this.state.loadInstalls().catch(() => undefined);
    this.reportSession();
    const timer = setInterval(() => void this.checkAll(), CHECK_INTERVAL_MS);
    this.destroyRef.onDestroy(() => clearInterval(timer));
  }

  /** Checks every supported install, with one load of the installs and status. */
  async checkAll(): Promise<void> {
    if (!(await this.loadForCheck())) return;
    // Needs the realm catalogue; the sync check does not wait for it.
    void this.state.rememberCharacterRealms();
    for (const install of this.state.supportedInstalls()) await this.checkInstall(install, false);
  }

  /**
   * Compares this computer's files and the server's newest personal import with the last sync and moves the data the
   * one way it changed. [afterSession] (a logout or /reload) reads the files first and uploads the contribution
   * when the personal sync is off.
   */
  async check(installId: string, afterSession = false): Promise<void> {
    if (!(await this.loadForCheck())) return;
    const install = this.state.install(installId);
    if (install?.supported) await this.checkInstall(install, afterSession);
  }

  private async checkInstall(install: DesktopInstall, afterSession: boolean): Promise<void> {
    const installId = install.id;
    const account = this.state.accountOf(install);
    if (!account || this.state.busy(installId)) return;
    const parsed = afterSession ? await this.state.readFiles(installId) : null;
    if (afterSession && !parsed) return;
    const settings = this.state.settings();
    if (!settings?.syncPersonal) {
      if (parsed && settings?.contribute) await this.upload(installId, parsed, false);
      else this.state.setSyncState(installId, { phase: 'off' });
      return;
    }
    await this.syncPersonal(install, account, parsed);
  }

  /** Loads current file times, baselines and the device id; false when signed out or the app fails. */
  private async loadForCheck(): Promise<boolean> {
    if (!this.state.signedIn()) return false;
    try {
      await Promise.all([this.state.loadInstalls(), this.ensureStatus()]);
      return true;
    } catch {
      return false;
    }
  }

  private async syncPersonal(
    install: DesktopInstall,
    account: DesktopAccount,
    parsed: TradewrightUpload | null,
  ): Promise<void> {
    const installId = install.id;
    await this.state.loadImports();
    if (this.state.importsError()) return;
    const deviceId = this.state.status()?.deviceId ?? '';
    const baselineId = account.baseline?.importId ?? 0;
    // Another computer's upload since the last sync counts even when a later one of this computer replaced it.
    const server =
      otherDeviceImport(this.state.imports(), install.gameVersion, deviceId, baselineId) ??
      newestPersonalImport(this.state.imports(), install.gameVersion);
    const action = personalSyncAction({
      baseline: account.baseline,
      localModifiedAt: account.savedVariablesModifiedAt,
      server,
      deviceId,
    });
    if (action === 'upload') return this.upload(installId, parsed, true, baselineId);
    if (action === 'download') return this.downloadSafely(installId);
    if (action === 'conflict' && server) return this.raiseConflict(install, account, server);
    if (action === 'adopt' && server) await this.recordBaseline(install, account, server.id);
    if (this.state.syncStateOf(installId).phase !== 'needsAnswers') {
      this.state.setSyncState(installId, { phase: 'inSync' });
    }
  }

  /** The open conflicts: install and what both sides hold. */
  readonly conflicts = computed(() =>
    this.state.supportedInstalls().flatMap((install) => {
      const conflict = this.state.syncStateOf(install.id).conflict;
      return conflict ? [{ install, conflict, key: conflictKey(install.id, conflict) }] : [];
    }),
  );
  /** Conflicts the dialog asks about now. */
  readonly pendingConflicts = computed(() =>
    this.conflicts().filter(({ key }) => !this.deferred().has(key)),
  );

  decideLater(key: string): void {
    this.deferred.update((keys) => new Set([...keys, key]));
  }

  /** Opens the dialog again for put-off conflicts. */
  decideNow(): void {
    this.deferred.set(new Set());
  }

  /**
   * The player keeps this computer's data: it is uploaded and becomes the server's. The choice is saved first (the
   * server's import as seen, this computer's files as still changed), so an upload that has to wait, for answers or a
   * restart, stays due instead of asking again.
   */
  async keepLocal(installId: string): Promise<void> {
    const install = this.state.install(installId);
    const account = install && this.state.accountOf(install);
    const later = install && this.uploadSinceQuestion(install);
    if (account && later) return this.raiseConflict(install, account, later);
    const newest = install && newestPersonalImport(this.state.imports(), install.gameVersion);
    if (account && newest) {
      // A failed save only means the next check asks again; the upload still runs.
      await this.recordBaseline(
        install,
        account,
        newest.id,
        account.baseline?.localModifiedAt ?? 0,
      ).catch(() => undefined);
    }
    return this.upload(installId, null, true, newest?.id ?? 0);
  }

  /** Another computer's upload after the one the conflict dialog showed, so the player decides on what they saw. */
  private uploadSinceQuestion(install: DesktopInstall): AddonImport | null {
    const asked = this.state.syncStateOf(install.id).conflict?.server;
    const deviceId = this.state.status()?.deviceId ?? '';
    return asked
      ? otherDeviceImport(this.state.imports(), install.gameVersion, deviceId, asked.id)
      : null;
  }

  /** The player takes the server's data: it replaces Tradewright's own on this computer. */
  useServer(installId: string): Promise<void> {
    return this.downloadSafely(installId);
  }

  /**
   * Writes the server's newest data of the install's game version into the addon (`mode: "replace"`) and records it
   * as the last sync. Throws the HTTP or bridge error (the Restore button shows it). [announce] false when the caller
   * says it itself.
   */
  async download(installId: string, announce = true): Promise<void> {
    const install = this.state.install(installId);
    const account = install && this.state.accountOf(install);
    if (!install || !account) return;
    this.state.setSyncState(installId, { phase: 'downloading' });
    try {
      // Supported installs are Retail or Forever, the export's game versions.
      const gameVersion = install.gameVersion as 'retail' | 'forever';
      const exported = await firstValueFrom(this.api.exportAddonPersonalData(gameVersion));
      await this.bridge.writePersonal(
        installId,
        exported.gameVersion,
        exportedAtSeconds(exported),
        {
          ...restorePayload(exported),
          mode: 'replace',
        },
      );
      await this.recordBaseline(install, account, exported.importId);
      this.state.setSyncState(installId, { phase: 'downloaded' });
      this.state.logActivity('download', install.gameVersion, exported.deviceName ?? null);
      if (!announce) return;
      this.announcer.announce(
        $localize`:@@desktopApp.sync.downloadedAnnounce:Downloaded your addon data. Tradewright applies it at the next login or /reload.`,
        'polite',
      );
    } catch (cause) {
      this.state.setSyncState(installId, { phase: 'idle' });
      throw cause;
    }
  }

  private async downloadSafely(installId: string): Promise<void> {
    try {
      await this.download(installId);
    } catch {
      this.state.setSyncState(installId, {
        phase: 'error',
        message: $localize`:@@desktopApp.sync.downloadError:Your data could not be downloaded. The next check tries again.`,
      });
    }
  }

  /**
   * Uploads the account's files: the private part when [personal], the contribution when Contribute is on. A personal
   * upload sends [expectedImportId], the server import it builds on (0: none); when another upload came first it
   * becomes a conflict instead.
   */
  private async upload(
    installId: string,
    known: TradewrightUpload | null,
    personal: boolean,
    expectedImportId = 0,
  ): Promise<void> {
    const install = this.state.install(installId);
    const account = install && this.state.accountOf(install);
    if (!install || !account) return;
    const parsed = known ?? (await this.state.readFiles(installId));
    const options = parsed && this.uploadOptions(installId, parsed, personal, expectedImportId);
    if (!parsed || !options) return;
    const steps = AddonUploadService.steps(options);
    this.state.setSyncState(installId, { phase: 'uploading', steps });
    try {
      const created = await this.uploader.upload(parsed, options, (step) =>
        this.state.setSyncState(installId, { phase: 'uploading', step, steps }),
      );
      if (personal) {
        const other = await this.otherUploadSince(install, expectedImportId);
        if (other) return this.raiseConflict(install, account, other);
        await this.recordBaseline(install, account, created.id);
      }
      this.state.setSyncState(installId, { phase: 'uploaded' });
      const count = parsed.characters.length;
      this.announcer.announce(
        $localize`:@@desktopApp.sync.done:Uploaded ${count}:count: characters.`,
        'polite',
      );
    } catch (cause) {
      // The upload service already deleted the unfinished import.
      const server = isSyncConflict(cause) ? await this.newestServerImport(install) : null;
      if (server) return this.raiseConflict(install, account, server);
      this.state.setSyncState(installId, { phase: 'error', message: uploadErrorMessage(cause) });
    }
    await this.state.loadImports();
  }

  /** What an upload sends; null when there is nothing to send or the player must answer first (`needsAnswers`). */
  private uploadOptions(
    installId: string,
    parsed: TradewrightUpload,
    personal: boolean,
    expectedImportId: number,
  ): AddonUploadOptions | null {
    const answers = this.state.answers(installId, parsed);
    const region = this.state.regionOf(installId);
    if (answers.askedRealms.length || answers.asksHouse || !region) {
      this.state.setSyncState(installId, {
        phase: 'needsAnswers',
        askedRealms: answers.askedRealms,
        asksHouse: answers.asksHouse,
      });
      return null;
    }
    if (!personal && !answers.contribute) return null;
    const status = this.state.status();
    return {
      personal,
      contribute: answers.contribute,
      region,
      rulesets: answers.rulesets,
      foreverHouse: answers.foreverHouse,
      device: status ? { deviceId: status.deviceId, deviceName: status.deviceName } : null,
      ...(personal ? { expectedImportId } : {}),
    };
  }

  /** Another computer's personal upload after [sinceId], seen in the reloaded list (a check missed by the server). */
  private async otherUploadSince(
    install: DesktopInstall,
    sinceId: number,
  ): Promise<AddonImport | null> {
    await this.state.loadImports();
    if (this.state.importsError()) return null;
    const deviceId = this.state.status()?.deviceId ?? '';
    return otherDeviceImport(this.state.imports(), install.gameVersion, deviceId, sinceId);
  }

  private async newestServerImport(install: DesktopInstall): Promise<AddonImport | null> {
    await this.state.loadImports();
    return newestPersonalImport(this.state.imports(), install.gameVersion);
  }

  /** Nothing moves; the App page asks, and the app shows one system notification per conflict. */
  private async raiseConflict(
    install: DesktopInstall,
    account: DesktopAccount,
    server: AddonImport,
  ): Promise<void> {
    // The app reports epoch seconds; the conflict shows the time, so it carries milliseconds.
    const localModifiedAt = (account.savedVariablesModifiedAt ?? 0) * 1000;
    this.state.setSyncState(install.id, {
      phase: 'conflict',
      conflict: { localModifiedAt, server },
    });
    const key = conflictKey(install.id, { localModifiedAt, server });
    if (this.notified.has(key)) return;
    this.notified.add(key);
    const message = $localize`:@@desktopApp.sync.conflict:Your addon data changed on this computer and on the server.`;
    this.announcer.announce(message, 'polite');
    const device = server.deviceName ?? $localize`:@@desktopApp.sync.website:the website`;
    const when = formatLocaleDate(
      server.completedAt ?? server.createdAt,
      'short',
      this.formatLocale(),
    );
    await this.bridge
      .notify(
        $localize`:@@desktopApp.sync.conflictTitle:Tradewright: choose which data to keep`,
        $localize`:@@desktopApp.sync.conflictBody:${message}:message: The server's data is from ${device}:device:, ${when}:time:. Open the app to choose.`,
      )
      .catch(() => undefined);
  }

  /** The last sync: the server's import and this computer's files as of [localModifiedAt] (default: now). */
  private async recordBaseline(
    install: DesktopInstall,
    account: DesktopAccount,
    importId: number,
    localModifiedAt = account.savedVariablesModifiedAt ?? 0,
  ): Promise<void> {
    await this.bridge.setSyncBaseline(install.id, account.name, { importId, localModifiedAt });
    await this.state.loadInstalls().catch(() => undefined);
  }

  private async ensureStatus(): Promise<void> {
    if (!this.state.status()) await this.state.loadStatus();
  }

  /**
   * Tells the app the sign-in state now and on every change (sign-in, sign-out, expired session) and checks once
   * signed in. A player signed out on a page that needs sign-in goes to `/login`, as the route guard does.
   */
  private reportSession(): void {
    effect(
      () => {
        if (!this.auth.loaded()) {
          untracked(() => void this.auth.whenReady());
          return;
        }
        const signedIn = !!this.auth.user();
        untracked(() => void this.onSession(signedIn));
      },
      { injector: this.injector },
    );
  }

  private async onSession(signedIn: boolean): Promise<void> {
    // A forced session check that finds the player still signed in changes nothing (no second check).
    if (signedIn === this.reportedSession) return;
    this.reportedSession = signedIn;
    await this.bridge.session(signedIn).catch(() => undefined);
    if (signedIn) {
      await this.checkAll();
      return;
    }
    const url = this.router.url;
    const path = url.split(/[/?#]/)[1] ?? '';
    if (this.router.navigated && !DESKTOP_PUBLIC_PATHS.has(path)) {
      void this.router.navigate(['/login'], { queryParams: { returnTo: url } });
    }
  }

  private async onEvent(event: DesktopEvent): Promise<void> {
    switch (event.type) {
      case 'savedVariablesChanged': {
        const install = this.state.install(event.installId);
        if (!install || this.state.accountOf(install)?.name !== event.account) return;
        await this.auth.whenReady();
        await this.check(install.id, true);
        return;
      }
      case 'dataUpdated':
        this.state.logActivity('market');
        await this.state.loadDataStatus().catch(() => undefined);
        return;
      case 'syncRequested':
        await this.checkAll();
        return;
      case 'addonsUpdated':
        this.state.logActivity('addons', this.state.install(event.installId)?.gameVersion ?? null);
        await this.state.loadInstalls().catch(() => undefined);
        return;
      case 'updateAvailable':
        await Promise.all([this.state.loadStatus(), this.state.loadInstalls()]).catch(
          () => undefined,
        );
        return;
      default:
        return;
    }
  }
}

export function conflictKey(installId: string, conflict: SyncConflict): string {
  return `${installId}:${conflict.server.id}:${conflict.localModifiedAt}`;
}
