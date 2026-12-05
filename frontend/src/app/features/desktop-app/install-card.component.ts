import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { gameVersionLabel } from '@core/utils/forever-realm';
import { BadgeComponent } from '@ui';
import { FolderPathComponent } from './folder-path.component';
import { DesktopInstall } from '@core/services/desktop-bridge.service';

/** One World of Warcraft install: flavour, path, accounts, game state and the addon version. */
@Component({
  selector: 'app-install-card',
  imports: [BadgeComponent, FolderPathComponent],
  template: `
    <article
      class="grid min-w-0 gap-3 rounded-lg border border-white/10 bg-surface-container-highest p-4"
      [attr.aria-labelledby]="titleId()"
    >
      <div class="flex flex-wrap items-center gap-2">
        <h3 class="font-semibold text-on-surface" [id]="titleId()">{{ flavour() }}</h3>
        @if (!install().supported) {
          <ee-badge quality="common" i18n="@@desktopApp.install.notSupported"
            >Not supported yet</ee-badge
          >
        }
        @if (install().gameRunning) {
          <ee-badge quality="epic" i18n="@@desktopApp.install.gameRunning">Game running</ee-badge>
        }
      </div>
      <app-folder-path class="text-on-surface-variant" [path]="install().path" />

      @if (install().accounts.length) {
        <div class="grid gap-1">
          <span class="ee-label text-outline" i18n="@@desktopApp.install.accounts">Accounts</span>
          <ul class="flex flex-wrap gap-2">
            @for (entry of install().accounts; track entry.name) {
              <li
                class="rounded-full border border-white/10 bg-surface-container px-3 py-1 text-xs wrap-anywhere"
              >
                {{ entry.name }}
              </li>
            }
          </ul>
        </div>
      } @else if (install().supported) {
        <p class="text-sm text-on-surface-variant" i18n="@@desktopApp.install.noAccounts">
          No accounts yet. Log in to the game once, then check again.
        </p>
      }

      @if (install().supported) {
        <div class="flex flex-wrap items-center gap-3">
          <span class="text-sm">
            @if (!addon().installedVersion) {
              <ng-container i18n="@@desktopApp.install.addonMissing"
                >Tradewright is not installed</ng-container
              >
            } @else if (needsUpdate()) {
              <ng-container i18n="@@desktopApp.install.addonUpdate"
                >Addon {{ addon().installedVersion }} → {{ addon().latestVersion }}</ng-container
              >
            } @else if (addon().latestVersion) {
              <ng-container i18n="@@desktopApp.install.addonCurrent"
                >Addon {{ addon().installedVersion }}, up to date</ng-container
              >
            } @else {
              <ng-container i18n="@@desktopApp.install.addonInstalled"
                >Addon {{ addon().installedVersion }}</ng-container
              >
            }
          </span>
          @if (!addon().latestVersion) {
            <span class="text-sm text-outline" i18n="@@desktopApp.install.noRelease"
              >No addon release is available yet.</span
            >
          }
          @if (needsUpdate()) {
            <button
              type="button"
              class="min-h-11 rounded-md bg-primary px-4 font-semibold text-on-primary focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-container disabled:opacity-60"
              [disabled]="install().gameRunning || updating()"
              [attr.aria-busy]="updating()"
              [attr.aria-describedby]="install().gameRunning ? reasonId() : null"
              (click)="update.emit()"
            >
              @if (addon().installedVersion) {
                <ng-container i18n="@@desktopApp.install.update">Update</ng-container>
              } @else {
                <ng-container i18n="@@desktopApp.install.install">Install</ng-container>
              }
            </button>
            @if (install().gameRunning) {
              <span
                class="text-sm text-outline"
                [id]="reasonId()"
                i18n="@@desktopApp.install.closeGame"
                >Close World of Warcraft to update the addons</span
              >
            }
          }
        </div>
      }
    </article>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class InstallCardComponent {
  readonly install = input.required<DesktopInstall>();
  readonly updating = input(false);
  readonly update = output<void>();

  protected readonly titleId = computed(() => `install-${this.install().id}-title`);
  protected readonly reasonId = computed(() => `install-${this.install().id}-reason`);
  protected readonly addon = computed(() => this.install().addon);
  protected readonly flavour = computed(() => gameVersionLabel(this.install().gameVersion));
  /** Only with a published release (`latestVersion`): without one there is nothing to install. */
  protected readonly needsUpdate = computed(() => {
    const addon = this.addon();
    return (
      !!addon.latestVersion &&
      (!addon.installedVersion ||
        addon.installedVersion !== addon.latestVersion ||
        !addon.dataAddon)
    );
  });
}
