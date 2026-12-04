import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  OnInit,
  signal,
} from '@angular/core';
import { Router } from '@angular/router';

import { DesktopInstall } from '@core/services/desktop-bridge.service';
import { gameVersionLabel } from '@core/utils/forever-realm';
import { SelectInputComponent, SymbolIconComponent, type SymbolIconName } from '@ui';
import { DesktopActionsService } from './desktop-actions.service';
import { DesktopSyncService } from './desktop-sync.service';
import { FolderPathComponent } from './folder-path.component';
import { SyncSwitchesComponent } from './sync-switches.component';

type Step = 1 | 2 | 3;

const BUTTON =
  'inline-flex min-h-11 items-center rounded-md border border-outline bg-surface-container px-4 text-on-surface hover:bg-white/5 focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-container disabled:opacity-60';
const PRIMARY =
  'inline-flex min-h-11 items-center rounded-md bg-primary px-5 font-semibold text-on-primary focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-container disabled:opacity-60';

/** First run: the WoW folder, the addons, then what to sync. */
@Component({
  selector: 'app-desktop-setup-page',
  imports: [FolderPathComponent, SelectInputComponent, SymbolIconComponent, SyncSwitchesComponent],
  template: `
    <main id="page-main" class="flex flex-1 justify-center overflow-y-auto px-4 py-10 sm:px-6">
      <div class="flex w-full max-w-3xl flex-col gap-6">
        <div class="flex flex-col gap-2">
          <span class="ee-label text-outline" i18n="@@desktopApp.setup.step"
            >Step {{ step() }} of 3</span
          >
          <h1
            class="font-cinzel text-3xl font-bold text-primary-container"
            i18n="@@desktopApp.setup.route"
          >
            Set up the app
          </h1>
          <ol
            class="flex flex-wrap gap-2"
            aria-label="Setup steps"
            i18n-aria-label="@@desktopApp.setup.steps"
          >
            @for (entry of steps; track entry.step) {
              <li
                class="flex items-center gap-1.5 rounded-full px-3 py-1"
                [class]="
                  entry.step === step()
                    ? 'bg-surface-container-highest font-semibold text-on-surface'
                    : 'bg-surface-container text-on-surface-variant'
                "
                [attr.aria-current]="entry.step === step() ? 'step' : null"
              >
                <ee-symbol-icon
                  class="text-[18px]"
                  [class.text-success]="entry.step < step()"
                  [class.text-primary]="entry.step === step()"
                  [name]="entry.step < step() ? 'check_circle' : entry.icon"
                />
                {{ entry.label }}
              </li>
            }
          </ol>
        </div>

        @switch (step()) {
          @case (1) {
            <section
              class="flex flex-col gap-3 rounded-lg border border-white/10 bg-surface-container-low p-4"
              aria-labelledby="setup-folder"
            >
              <h2 id="setup-folder" class="ee-label text-outline" i18n="@@desktopApp.setup.folder">
                World of Warcraft folder
              </h2>
              <div class="flex flex-wrap items-center gap-3">
                @if (sync.status()?.wowFolder; as folder) {
                  <app-folder-path class="min-w-0 flex-1" [path]="folder" />
                } @else {
                  <span class="flex-1 text-on-surface-variant" i18n="@@desktopApp.setup.noFolder"
                    >No folder found yet.</span
                  >
                }
                <button
                  type="button"
                  [class]="button"
                  [disabled]="actions.choosingFolder()"
                  [attr.aria-busy]="actions.choosingFolder()"
                  (click)="actions.chooseFolder()"
                  i18n="@@desktopApp.wow.choose"
                >
                  Choose World of Warcraft folder
                </button>
              </div>
              <span class="text-xs text-on-surface-variant" i18n="@@desktopApp.setup.folderHint"
                >The folder that holds _retail_ and _forever_.</span
              >
            </section>
          }
          @case (2) {
            <section
              class="overflow-hidden rounded-lg border border-white/10 bg-surface-container-low"
              aria-labelledby="setup-installs"
            >
              <h2
                id="setup-installs"
                class="ee-label bg-surface-container-high px-4 py-3 text-outline"
                i18n="@@desktopApp.setup.installs"
              >
                Installs found
              </h2>
              @for (install of sync.installs(); track install.id) {
                <div class="flex flex-wrap items-center gap-4 border-t border-white/5 px-4 py-3.5">
                  <div class="flex flex-[1_1_12rem] flex-col">
                    <span
                      class="font-semibold"
                      [class.text-on-surface-variant]="!install.supported"
                      >{{ versionLabel(install.gameVersion) }}</span
                    >
                    @if (install.accounts.length) {
                      <span
                        class="text-xs text-on-surface-variant"
                        i18n="@@desktopApp.setup.account"
                        >Account {{ install.accounts[0].name }}</span
                      >
                    }
                  </div>
                  @if (!install.supported) {
                    <span
                      class="rounded-full bg-surface-container-highest px-2.5 py-0.5 text-xs text-on-surface-variant"
                      i18n="@@desktopApp.install.notSupported"
                      >Not supported yet</span
                    >
                  } @else if (!install.addon.installedVersion) {
                    <span
                      class="text-xs text-on-surface-variant"
                      i18n="@@desktopApp.install.addonMissing"
                      >Tradewright is not installed</span
                    >
                    <button
                      type="button"
                      [class]="primary"
                      [disabled]="busy(install)"
                      [attr.aria-busy]="busy(install)"
                      (click)="actions.updateAddons(install)"
                      i18n="@@desktopApp.setup.install"
                    >
                      Install addons
                    </button>
                  } @else if (outdated(install)) {
                    <span class="ee-data text-on-surface-variant"
                      >{{ install.addon.installedVersion }} →
                      {{ install.addon.latestVersion }}</span
                    >
                    <button
                      type="button"
                      [class]="primary"
                      [disabled]="busy(install)"
                      [attr.aria-busy]="busy(install)"
                      (click)="actions.updateAddons(install)"
                      i18n="@@desktopApp.setup.update"
                    >
                      Update addons
                    </button>
                  } @else {
                    <span
                      class="ee-data text-on-surface-variant"
                      i18n="@@desktopApp.setup.addonCurrent"
                      >Addon {{ install.addon.installedVersion }}, up to date</span
                    >
                  }
                </div>
              }
            </section>
            <p
              class="flex gap-3 rounded-lg border border-white/10 bg-surface-container-lowest px-4 py-3 text-xs text-on-surface-variant"
            >
              <ee-symbol-icon class="text-[20px] text-tertiary" name="info" />
              <span i18n="@@desktopApp.addons.intro">
                Installs the whole Tradewright pack, including Tradewright_Data, which holds the
                website's prices for the game. Close World of Warcraft first.
              </span>
            </p>
            @if (actions.errors().addons; as message) {
              <p
                class="rounded-md border border-error/30 bg-error/10 px-3 py-2 text-sm text-error"
                role="alert"
              >
                {{ message }}
              </p>
            }
          }
          @case (3) {
            @if (sync.settings()) {
              <section
                class="flex flex-col gap-4 rounded-lg border border-white/10 bg-surface-container-low p-4"
                aria-labelledby="setup-sync"
              >
                <h2 id="setup-sync" class="ee-label text-outline" i18n="@@desktopApp.sync.route">
                  Sync
                </h2>
                @for (install of sync.supportedInstalls(); track install.id) {
                  @if (install.accounts.length) {
                    <ee-select-input
                      [label]="versionLabel(install.gameVersion)"
                      hint="Its characters choose the market data, and its files are uploaded."
                      i18n-hint="@@desktopApp.install.accountHint"
                      [options]="accountOptions(install)"
                      [value]="sync.accountOf(install)?.name ?? ''"
                      (valueChanged)="actions.chooseAccount(install, $event)"
                    />
                  }
                }
                <app-sync-switches />
                @if (actions.errors().sync; as message) {
                  <p
                    class="rounded-md border border-error/30 bg-error/10 px-3 py-2 text-sm text-error"
                    role="alert"
                  >
                    {{ message }}
                  </p>
                }
              </section>
            }
          }
        }
        @if (actions.errors().wow; as message) {
          <p
            class="rounded-md border border-error/30 bg-error/10 px-3 py-2 text-sm text-error"
            role="alert"
          >
            {{ message }}
          </p>
        }

        <div class="flex justify-between gap-3">
          <button
            type="button"
            [class]="button"
            [disabled]="step() === 1"
            (click)="back()"
            i18n="@@desktopApp.setup.back"
          >
            Back
          </button>
          @if (step() < 3) {
            <button
              type="button"
              [class]="primary"
              [disabled]="!canContinue()"
              (click)="next()"
              i18n="@@desktopApp.setup.continue"
            >
              Continue
            </button>
          } @else {
            <button
              type="button"
              [class]="primary"
              (click)="finish()"
              i18n="@@desktopApp.setup.finish"
            >
              Finish
            </button>
          }
        </div>
      </div>
    </main>
  `,
  host: { class: 'flex min-h-0 flex-1 flex-col' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DesktopSetupPage implements OnInit {
  protected readonly sync = inject(DesktopSyncService);
  protected readonly actions = inject(DesktopActionsService);
  private readonly router = inject(Router);

  protected readonly button = BUTTON;
  protected readonly primary = PRIMARY;
  protected readonly versionLabel = gameVersionLabel;
  protected readonly steps: readonly { step: Step; icon: SymbolIconName; label: string }[] = [
    { step: 1, icon: 'folder', label: $localize`:@@desktopApp.setup.stepFolder:WoW folder` },
    { step: 2, icon: 'extension', label: $localize`:@@desktopApp.addons.route:Addons` },
    { step: 3, icon: 'sync', label: $localize`:@@desktopApp.sync.route:Sync` },
  ];
  protected readonly step = signal<Step>(1);
  private readonly hasFolder = computed(() => !!this.sync.status()?.wowFolder);
  private readonly hasAddons = computed(() =>
    this.sync.supportedInstalls().some((install) => !!install.addon.installedVersion),
  );
  protected readonly canContinue = computed(() =>
    this.step() === 1
      ? this.hasFolder() && this.sync.supportedInstalls().length > 0
      : this.hasAddons(),
  );

  async ngOnInit(): Promise<void> {
    await this.actions.load();
    this.step.set(!this.hasFolder() ? 1 : !this.hasAddons() ? 2 : 3);
  }

  protected busy(install: DesktopInstall): boolean {
    return this.actions.updatingInstall() === install.id || install.gameRunning;
  }

  protected outdated(install: DesktopInstall): boolean {
    const { installedVersion, latestVersion, dataAddon } = install.addon;
    return !dataAddon || (!!latestVersion && installedVersion !== latestVersion);
  }

  protected accountOptions(install: DesktopInstall): { id: string; label: string }[] {
    return install.accounts.map(({ name }) => ({ id: name, label: name }));
  }

  protected back(): void {
    this.step.update((step) => (step > 1 ? ((step - 1) as Step) : step));
  }

  protected next(): void {
    if (this.canContinue()) this.step.update((step) => (step < 3 ? ((step + 1) as Step) : step));
  }

  protected finish(): void {
    void this.router.navigateByUrl('/app');
  }
}
