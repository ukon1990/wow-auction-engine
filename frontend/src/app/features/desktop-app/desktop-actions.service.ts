import { LiveAnnouncer } from '@angular/cdk/a11y';
import { inject, Injectable, signal } from '@angular/core';

import { Realm } from '@api/generated';
import { ConfirmDialogService } from '@core/services/confirm-dialog.service';
import {
  bridgeErrorCode,
  DesktopBridgeService,
  DesktopGameVersion,
  DesktopInstall,
  DesktopSettings,
  DesktopWowFolderCandidate,
  DesktopWowFolders,
} from '@core/services/desktop-bridge.service';
import { ToastService } from '@core/services/toast.service';
import { bridgeErrorMessage, restoreErrorMessage } from './desktop-errors';
import { HouseEntry, housesOfRealm } from './desktop-houses';
import { DesktopPersonalSyncService } from './desktop-personal-sync.service';
import { DesktopSyncService } from './desktop-sync.service';

/** The App view's areas; a failed action shows its message in the area it belongs to. */
export type DesktopSection = 'app' | 'wow' | 'addons' | 'market' | 'sync' | 'restore' | 'settings';

/** What the App view's pages do through the app, with busy flags and per-area errors. */
@Injectable({ providedIn: 'root' })
export class DesktopActionsService {
  private readonly bridge = inject(DesktopBridgeService);
  private readonly sync = inject(DesktopSyncService);
  private readonly personal = inject(DesktopPersonalSyncService);
  private readonly toast = inject(ToastService);
  private readonly confirmDialog = inject(ConfirmDialogService);
  private readonly announcer = inject(LiveAnnouncer);

  readonly loading = signal(true);
  readonly checking = signal(false);
  readonly choosingFolder = signal(false);
  readonly installingApp = signal(false);
  readonly updatingInstall = signal<string | null>(null);
  readonly addingRealm = signal<string | null>(null);
  readonly restoring = signal(false);
  /** When the app last checked for updates (epoch ms), for "Checked 12 min ago". */
  readonly checkedAt = signal<number | null>(null);
  readonly errors = signal<Partial<Record<DesktopSection, string>>>({});

  private loaded: Promise<void> | null = null;

  /** Loads the app's state once (and starts the sync); later calls wait for the same load. */
  load(): Promise<void> {
    this.loaded ??= (async () => {
      this.personal.start();
      await this.run('app', () => this.sync.loadAll());
      this.loading.set(false);
      void this.sync.loadImports();
      await this.refreshHousesWithoutCharacters();
    })();
    return this.loaded;
  }

  async checkForUpdates(): Promise<void> {
    this.checking.set(true);
    await this.run('app', async () => {
      await this.bridge.checkUpdates();
      await this.sync.loadAll();
      this.checkedAt.set(Date.now());
      this.announcer.announce($localize`:@@desktopApp.checked:Checked for updates.`, 'polite');
    });
    this.checking.set(false);
  }

  async installAppUpdate(): Promise<void> {
    const version = this.sync.status()?.latestAppVersion ?? '';
    const confirmed = await this.confirmDialog.confirm({
      message: $localize`:@@desktopApp.app.installConfirm:Install Tradewright ${version}:version:? The app closes and the installer starts.`,
      confirmLabel: $localize`:@@desktopApp.app.installConfirmLabel:Install and restart`,
    });
    if (!confirmed) return;
    this.installingApp.set(true);
    // The app asks the player itself; a 409 is a no.
    await this.run('app', () => this.bridge.installAppUpdate(), { declinable: true });
    this.installingApp.set(false);
  }

  /** Saves app settings; the app may ask the player itself, and a no (409) keeps the old value silently. */
  saveSettings(
    change: Partial<DesktopSettings>,
    section: DesktopSection = 'settings',
  ): Promise<void> {
    return this.run(section, () => this.sync.saveSettings(change), { declinable: true });
  }

  /** The native picker for one game version, or for all the picked folder holds; true when it worked. */
  chooseFolder(gameVersion?: DesktopGameVersion): Promise<boolean> {
    return this.changeFolders(() => this.sync.chooseWowFolder(gameVersion));
  }

  /** Saves the player's choice of detected folders; true when it worked. */
  saveFolders(folders: DesktopWowFolders): Promise<boolean> {
    return this.changeFolders(() => this.sync.setWowFolders(folders));
  }

  /** WoW folders on this computer; empty (with the error shown) when the search failed. */
  async detectFolders(): Promise<readonly DesktopWowFolderCandidate[]> {
    let found: readonly DesktopWowFolderCandidate[] = [];
    await this.run('wow', async () => {
      found = await this.bridge.detectWowFolders();
    });
    return found;
  }

  private async changeFolders(change: () => Promise<void>): Promise<boolean> {
    this.choosingFolder.set(true);
    let done = false;
    await this.run('wow', async () => {
      await change();
      await this.refreshHousesWithoutCharacters();
      done = true;
    });
    this.choosingFolder.set(false);
    return done;
  }

  async updateAddons(install: DesktopInstall): Promise<void> {
    this.updatingInstall.set(install.id);
    await this.run('addons', async () => {
      await this.bridge.updateAddons(install.id);
      await this.sync.loadInstalls();
      this.sync.logActivity('addons', install.gameVersion);
      this.announcer.announce(
        $localize`:@@desktopApp.install.updated:The addons are up to date.`,
        'polite',
      );
    });
    this.updatingInstall.set(null);
  }

  chooseAccount(install: DesktopInstall, account: string): Promise<void> {
    return this.run('settings', () => {
      this.sync.updatePrefs(install.id, { account, derived: [] });
      return this.sync.readFiles(install.id);
    });
  }

  chooseRegion(install: DesktopInstall, region: string): Promise<void> {
    return this.run('market', () => {
      this.sync.updatePrefs(install.id, { region });
      return this.sync.readFiles(install.id);
    });
  }

  async addRealm(install: DesktopInstall, realm: Realm): Promise<void> {
    this.addingRealm.set(realm.slug);
    await this.run('market', async () => {
      const detail = await this.sync.realmDetail(realm.region, realm.slug);
      if (!detail) {
        this.toast.error(
          $localize`:@@desktopApp.market.addError:This realm could not be added. Try again.`,
        );
        return;
      }
      for (const house of housesOfRealm(detail)) await this.sync.addHouse(install.id, house);
      const name = realm.name;
      this.announcer.announce(
        $localize`:@@desktopApp.market.added:Added ${name}:realm:.`,
        'polite',
      );
    });
    this.addingRealm.set(null);
  }

  removeHouse(install: DesktopInstall, house: HouseEntry): Promise<void> {
    return this.run('market', () => this.sync.removeHouse(install.id, house));
  }

  /**
   * Shows a failed bridge call in [section]. With [declinable] a 409 (the player said no in the app's own dialog) is
   * silent and the control keeps its old state.
   */
  failed(section: DesktopSection, cause: unknown, declinable = true): void {
    if (declinable && bridgeErrorCode(cause) === 409) return;
    this.errors.update((errors) => ({ ...errors, [section]: bridgeErrorMessage() }));
  }

  /** Forces the server's data onto this computer (the sync's download), after a confirm. */
  async restore(installId: string): Promise<void> {
    const confirmed = await this.confirmDialog.confirm({
      message: $localize`:@@desktopApp.restore.confirmReplace:Replace Tradewright's characters, bags, ledger, income and salvage log on this computer with your uploaded data? It applies at the next login or /reload.`,
      confirmLabel: $localize`:@@desktopApp.restore.confirmLabel:Restore`,
    });
    if (!confirmed) return;
    this.restoring.set(true);
    this.errors.update((errors) => ({ ...errors, restore: undefined }));
    try {
      // The toast says it; no second announcement.
      await this.personal.download(installId, false);
      this.toast.success(
        $localize`:@@desktopApp.restore.done:Restored. Tradewright applies it at the next login or /reload.`,
      );
    } catch (cause) {
      this.errors.update((errors) => ({ ...errors, restore: restoreErrorMessage(cause) }));
    } finally {
      this.restoring.set(false);
    }
  }

  /** Installs that have never derived their houses read their files once. */
  private async refreshHousesWithoutCharacters(): Promise<void> {
    for (const install of this.sync.supportedInstalls()) {
      if (!this.sync.prefsOf(install.id).derived) {
        await this.run('market', () => this.sync.readFiles(install.id));
      }
    }
  }

  /** Runs a bridge call; a failure is shown in [section] instead of thrown (see [failed]). */
  private async run(
    section: DesktopSection,
    action: () => Promise<unknown>,
    { declinable = false } = {},
  ): Promise<void> {
    this.errors.update((errors) => ({ ...errors, [section]: undefined }));
    try {
      await action();
    } catch (cause) {
      this.failed(section, cause, declinable);
    }
  }
}
