import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { AccountActionsService } from '@core/services/account-actions.service';
import { AuthService } from '@core/services/auth.service';
import { DesktopInstall } from '@core/services/desktop-bridge.service';
import { LocaleService } from '@core/services/locale.service';
import { AppLocale, isAppLocale } from '@core/services/locale-support';
import { gameVersionLabel } from '@core/utils/forever-realm';
import { SelectInputComponent, SwitchComponent, TextInputComponent } from '@ui';
import { DesktopActionsService } from './desktop-actions.service';
import { DesktopSyncService } from './desktop-sync.service';
import { FolderPathComponent } from './folder-path.component';
import { WowFolderChoiceComponent } from './wow-folder-choice.component';

const MAX_DEVICE_NAME = 64;
const SECTION = 'grid grid-cols-1 rounded-lg border border-white/10 bg-surface-container-low';
const HEADING = 'ee-label rounded-t-lg bg-surface-container-high px-4 py-3 text-outline';
const ROW = 'flex flex-wrap items-center gap-4 border-white/5 px-4 py-3.5 [&+&]:border-t';
const BUTTON =
  'inline-flex min-h-11 items-center rounded-md border border-outline bg-surface-container px-4 text-on-surface hover:bg-white/5 focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-container disabled:opacity-60';

/** Settings: account and computer name, sync, the WoW folder and addons, the app, and the player's data. */
@Component({
  selector: 'app-desktop-settings-page',
  imports: [
    FolderPathComponent,
    RouterLink,
    SelectInputComponent,
    SwitchComponent,
    TextInputComponent,
    WowFolderChoiceComponent,
  ],
  template: `
    <h1
      class="font-cinzel text-3xl font-bold text-primary-container"
      i18n="@@desktopApp.settings.route"
    >
      Settings
    </h1>
    @if (actions.errors().settings; as message) {
      <p
        class="rounded-md border border-error/30 bg-error/10 px-3 py-2 text-sm text-error"
        role="alert"
      >
        {{ message }}
      </p>
    }

    <section [class]="section" aria-labelledby="desktop-settings-account">
      <h2 id="desktop-settings-account" [class]="heading" i18n="@@desktopApp.settings.account">
        Account
      </h2>
      <div [class]="row">
        <div class="flex min-w-0 flex-[1_1_16rem] flex-col">
          <span class="font-semibold" i18n="@@desktopApp.settings.signedInAs"
            >Signed in as {{ email() }}</span
          >
          <span class="text-xs text-on-surface-variant" i18n="@@desktopApp.settings.deviceName"
            >This computer is called {{ deviceName() }}. Other computers show it by this name in
            sync questions.</span
          >
        </div>
        @if (!renaming()) {
          <button
            type="button"
            [class]="button"
            (click)="startRename()"
            i18n="@@desktopApp.settings.rename"
          >
            Rename computer
          </button>
        }
        <button
          type="button"
          [class]="button"
          (click)="account.signOut()"
          i18n="@@desktopApp.settings.signOut"
        >
          Sign out
        </button>
      </div>
      @if (renaming()) {
        <form [class]="row" (submit)="$event.preventDefault(); saveName()">
          <ee-text-input
            class="flex-1"
            label="Computer name"
            i18n-label="@@desktopApp.settings.deviceNameLabel"
            [value]="name()"
            [error]="nameError()"
            (valueChanged)="name.set($event)"
          />
          <button type="submit" [class]="button" i18n="@@desktopApp.settings.save">Save</button>
          <button
            type="button"
            [class]="button"
            (click)="renaming.set(false)"
            i18n="@@common.cancel"
          >
            Cancel
          </button>
        </form>
      }
    </section>

    @if (sync.settings(); as settings) {
      <section [class]="section" aria-labelledby="desktop-settings-sync">
        <h2 id="desktop-settings-sync" [class]="heading" i18n="@@desktopApp.sync.route">Sync</h2>
        <div [class]="row">
          <ee-switch
            class="flex-1"
            switchId="desktop-settings-sync-personal"
            label="Sync my addon data between computers"
            i18n-label="@@desktopApp.sync.personal"
            description="Bags, bank, ledger, income and salvage log. Uploads after each play session and downloads what your other computers uploaded."
            i18n-description="@@desktopApp.sync.personalDescription"
            [checked]="settings.syncPersonal"
            (checkedChange)="actions.saveSettings({ syncPersonal: $event })"
          />
        </div>
        <div [class]="row">
          <ee-switch
            class="flex-1"
            switchId="desktop-settings-contribute"
            label="Contribute anonymously"
            i18n-label="@@desktopApp.settings.contribute"
            description="Share drops, vendors and auction scans with all players, without your name. Off until you turn it on."
            i18n-description="@@desktopApp.settings.contributeDescription"
            [checked]="settings.contribute"
            (checkedChange)="actions.saveSettings({ contribute: $event })"
          />
        </div>
        @if (sync.supportedInstalls().length) {
          <div [class]="row">
            <div class="flex flex-[1_1_16rem] flex-col">
              <span class="font-semibold" i18n="@@desktopApp.settings.accounts"
                >Synced account per game</span
              >
              <span
                class="text-xs text-on-surface-variant"
                i18n="@@desktopApp.settings.accountsHint"
                >One WoW account per game is synced; its characters also choose the market
                data.</span
              >
            </div>
            @for (install of sync.supportedInstalls(); track install.id) {
              @if (install.accounts.length) {
                <ee-select-input
                  [label]="versionLabel(install.gameVersion)"
                  [options]="accountOptions(install)"
                  [value]="sync.accountOf(install)?.name ?? ''"
                  (valueChanged)="actions.chooseAccount(install, $event)"
                />
              }
            }
          </div>
        }
      </section>

      <section [class]="section" aria-labelledby="desktop-settings-wow">
        <h2 id="desktop-settings-wow" [class]="heading" i18n="@@desktopApp.wow.title">
          World of Warcraft
        </h2>
        <div [class]="row">
          <div class="flex min-w-0 flex-[1_1_16rem] flex-col gap-1">
            <span class="font-semibold" i18n="@@desktopApp.settings.folder">Game folder</span>
            @for (folder of folders(); track folder.version) {
              <div class="flex min-w-0 items-center gap-2 text-on-surface-variant">
                <span class="shrink-0 text-xs">{{ versionLabel(folder.version) }}</span>
                <app-folder-path class="min-w-0 flex-1" [path]="folder.path" />
              </div>
            }
          </div>
          <button
            type="button"
            [class]="button"
            [attr.aria-expanded]="changingFolders()"
            (click)="changingFolders.set(!changingFolders())"
            i18n="@@desktopApp.wow.change"
          >
            Change
          </button>
        </div>
        @if (changingFolders()) {
          <div class="border-t border-white/5 px-4 py-3.5">
            <app-wow-folder-choice (saved)="changingFolders.set(false)" />
          </div>
        }
        @if (actions.errors().wow; as message) {
          <p
            class="mx-4 mb-3 rounded-md border border-error/30 bg-error/10 px-3 py-2 text-sm text-error"
            role="alert"
          >
            {{ message }}
          </p>
        }
        <div [class]="row">
          <ee-switch
            class="flex-1"
            switchId="desktop-settings-auto-addons"
            label="Update addons automatically"
            i18n-label="@@desktopApp.settings.autoUpdateAddons"
            description="Installs new Tradewright versions while the game is closed."
            i18n-description="@@desktopApp.settings.autoUpdateAddonsDescription"
            [checked]="settings.autoUpdateAddons"
            (checkedChange)="actions.saveSettings({ autoUpdateAddons: $event })"
          />
        </div>
      </section>

      <section
        id="desktop-settings-app"
        [class]="section"
        aria-labelledby="desktop-settings-app-title"
      >
        <h2 id="desktop-settings-app-title" [class]="heading" i18n="@@desktopApp.app.title">App</h2>
        <div [class]="row">
          <ee-switch
            class="flex-1"
            switchId="desktop-start-with-system"
            label="Start with your computer"
            i18n-label="@@desktopApp.app.startWithSystem"
            description="Starts in the tray, so prices are current before you play."
            i18n-description="@@desktopApp.settings.startWithSystemDescription"
            [checked]="settings.startWithSystem"
            (checkedChange)="actions.saveSettings({ startWithSystem: $event })"
          />
        </div>
        <div [class]="row">
          <ee-switch
            class="flex-1"
            switchId="desktop-close-to-tray"
            label="Keep running in the tray when the window closes"
            i18n-label="@@desktopApp.settings.closeToTray"
            description="Off: closing the window quits the app."
            i18n-description="@@desktopApp.settings.closeToTrayDescription"
            [checked]="settings.closeToTray"
            (checkedChange)="actions.saveSettings({ closeToTray: $event })"
          />
        </div>
        <div [class]="row">
          <ee-switch
            class="flex-1"
            switchId="desktop-notify-updates"
            label="Notifications"
            i18n-label="@@desktopApp.settings.notifications"
            description="Sync questions always notify. This adds addon and app updates."
            i18n-description="@@desktopApp.settings.notificationsDescription"
            [checked]="settings.notifyUpdates"
            (checkedChange)="actions.saveSettings({ notifyUpdates: $event })"
          />
        </div>
        @if (sync.status(); as current) {
          <div [class]="row">
            <div class="flex flex-[1_1_16rem] flex-col">
              <span class="font-semibold"
                ><ng-container i18n="@@desktopApp.app.version">Version</ng-container>&ngsp;<span
                  class="ee-data"
                  >{{ current.appVersion }}</span
                ></span
              >
              <span class="text-xs text-on-surface-variant">
                @if (current.updateAvailable && current.latestAppVersion) {
                  <ng-container i18n="@@desktopApp.app.updateAvailable"
                    >Update {{ current.latestAppVersion }} available</ng-container
                  >
                } @else {
                  <ng-container i18n="@@desktopApp.app.current"
                    >This is the latest version.</ng-container
                  >
                }
              </span>
            </div>
            @if (current.updateAvailable && current.latestAppVersion) {
              <button
                type="button"
                class="min-h-11 rounded-md bg-primary px-4 font-semibold text-on-primary focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-container disabled:opacity-60"
                [disabled]="actions.installingApp()"
                [attr.aria-busy]="actions.installingApp()"
                (click)="actions.installAppUpdate()"
                i18n="@@desktopApp.app.install"
              >
                Install update {{ current.latestAppVersion }}
              </button>
            }
            <button
              type="button"
              [class]="button"
              [disabled]="actions.checking()"
              [attr.aria-busy]="actions.checking()"
              (click)="actions.checkForUpdates()"
              i18n="@@desktopApp.checkUpdates"
            >
              Check for updates
            </button>
          </div>
        }
        @if (actions.errors().app; as message) {
          <p
            class="mx-4 mb-3 rounded-md border border-error/30 bg-error/10 px-3 py-2 text-sm text-error"
            role="alert"
          >
            {{ message }}
          </p>
        }
        <div [class]="row">
          <div class="flex flex-[1_1_16rem] flex-col">
            <span class="font-semibold" i18n="@@topNav.language">Language</span>
            <span class="text-xs text-on-surface-variant" i18n="@@desktopApp.settings.languageHint"
              >The same choice as the website's language menu.</span
            >
          </div>
          <ee-select-input
            label="Language"
            i18n-label="@@topNav.language"
            [options]="languages"
            [value]="locale.activeLocale()"
            (valueChanged)="setLanguage($event)"
          />
        </div>
      </section>
    }

    <section [class]="section" aria-labelledby="desktop-settings-data">
      <h2 id="desktop-settings-data" [class]="heading" i18n="@@desktopApp.settings.data">
        Your data
      </h2>
      <div [class]="row">
        <div class="flex flex-[1_1_16rem] flex-col">
          <span class="font-semibold" i18n="@@desktopApp.settings.restore"
            >Restore from the server</span
          >
          <span class="text-xs text-on-surface-variant" i18n="@@desktopApp.settings.restoreHint"
            >Replaces Tradewright's data on this computer with your uploaded copy at the next
            login.</span
          >
        </div>
        <a
          [class]="button"
          routerLink="/app/sync"
          fragment="desktop-restore"
          i18n="@@desktopApp.settings.restoreButton"
          >Restore…</a
        >
      </div>
      <div [class]="row">
        <div class="flex flex-[1_1_16rem] flex-col">
          <span class="font-semibold text-error" i18n="@@profile.deleteData"
            >Delete all my personal data</span
          >
          <span class="text-xs text-on-surface-variant" i18n="@@desktopApp.settings.deleteHint"
            >Deletes your addon data on the server for every game, and the restored copy on this
            computer. Contributions stay, without your name. Cannot be undone.</span
          >
        </div>
        <button
          type="button"
          class="inline-flex min-h-11 items-center rounded-md border border-error px-4 text-error hover:bg-error/10 focus:outline-none focus-visible:ring-2 focus-visible:ring-error disabled:opacity-60"
          [disabled]="account.deletingData()"
          [attr.aria-busy]="account.deletingData()"
          (click)="account.deletePersonalData()"
          i18n="@@desktopApp.settings.delete"
        >
          Delete…
        </button>
      </div>
    </section>
  `,
  host: { class: 'flex max-w-3xl flex-col gap-6' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DesktopSettingsPage {
  protected readonly sync = inject(DesktopSyncService);
  protected readonly actions = inject(DesktopActionsService);
  protected readonly account = inject(AccountActionsService);
  protected readonly locale = inject(LocaleService);
  private readonly auth = inject(AuthService);

  protected readonly section = SECTION;
  protected readonly heading = HEADING;
  protected readonly row = ROW;
  protected readonly button = BUTTON;
  protected readonly versionLabel = gameVersionLabel;
  protected readonly languages = this.locale.localeOptions.map(({ id, label }) => ({ id, label }));
  protected readonly email = computed(() => this.auth.user()?.email ?? '');
  protected readonly deviceName = computed(
    () => this.sync.settings()?.deviceName || this.sync.status()?.deviceName || '',
  );
  protected readonly renaming = signal(false);
  protected readonly changingFolders = signal(false);
  protected readonly folders = computed(() =>
    Object.entries(this.sync.status()?.wowFolders ?? {}).map(([version, path]) => ({
      version,
      path,
    })),
  );
  protected readonly name = signal('');
  protected readonly nameError = computed(() => {
    const length = this.name().trim().length;
    return length < 1 || length > MAX_DEVICE_NAME
      ? $localize`:@@desktopApp.settings.deviceNameError:Use 1 to 64 characters.`
      : '';
  });

  protected accountOptions(install: DesktopInstall): { id: string; label: string }[] {
    return install.accounts.map(({ name }) => ({ id: name, label: name }));
  }

  protected startRename(): void {
    this.name.set(this.deviceName());
    this.renaming.set(true);
  }

  protected async saveName(): Promise<void> {
    if (this.nameError()) return;
    await this.actions.saveSettings({ deviceName: this.name().trim() });
    await this.sync.loadStatus().catch(() => undefined);
    this.renaming.set(false);
  }

  /** The app opens this language next time too; then this page reloads in it. */
  protected async setLanguage(locale: string): Promise<void> {
    if (!isAppLocale(locale) || locale === this.locale.activeLocale()) return;
    await this.actions.saveSettings({ siteLocale: locale });
    this.locale.switchLocale(locale as AppLocale);
  }
}
