import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { gameVersionLabel } from '@core/utils/forever-realm';
import { LocaleDatePipe, SymbolIconComponent } from '@ui';
import { DesktopActionsService } from './desktop-actions.service';
import { DesktopPersonalSyncService } from './desktop-personal-sync.service';
import { phaseLabel, phaseTone, TONE_DOT } from './desktop-status';
import { DesktopSyncService, SyncPhase } from './desktop-sync.service';
import { FolderPathComponent } from './folder-path.component';

const ACTIVITY_ROWS = 8;

type ActivityRow = Readonly<{ at: number; text: string }>;

/** The App view's start: status cards, the installs and what happened lately. */
@Component({
  selector: 'app-desktop-overview-page',
  imports: [FolderPathComponent, LocaleDatePipe, RouterLink, SymbolIconComponent],
  template: `
    <div class="flex flex-wrap items-end justify-between gap-4">
      <div class="flex flex-col gap-1">
        <span class="ee-label text-outline" i18n="@@desktopApp.eyebrow">Tradewright desktop</span>
        <h1
          class="font-cinzel text-3xl font-bold text-primary-container"
          i18n="@@desktopApp.overview.route"
        >
          Overview
        </h1>
      </div>
      <button
        type="button"
        class="inline-flex min-h-11 items-center gap-2 rounded-md border border-outline bg-surface-container px-4 text-on-surface hover:bg-white/5 focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-container disabled:opacity-60"
        [disabled]="actions.checking()"
        [attr.aria-busy]="actions.checking()"
        (click)="actions.checkForUpdates()"
      >
        <ee-symbol-icon class="text-[20px]" name="refresh" />
        <ng-container i18n="@@desktopApp.checkUpdates">Check for updates</ng-container>
      </button>
    </div>
    @if (actions.errors().app; as message) {
      <p
        class="rounded-md border border-error/30 bg-error/10 px-3 py-2 text-sm text-error"
        role="alert"
      >
        {{ message }}
      </p>
    }

    @if (personal.conflicts().length && !personal.pendingConflicts().length) {
      <div
        class="flex flex-wrap items-center justify-between gap-3 rounded-lg border border-error/40 bg-error/10 px-4 py-3"
        role="status"
      >
        <span i18n="@@desktopApp.sync.conflict"
          >Your addon data changed on this computer and on the server.</span
        >
        <button
          type="button"
          class="inline-flex min-h-11 items-center rounded-md bg-primary px-4 font-semibold text-on-primary focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-container"
          (click)="personal.decideNow()"
          i18n="@@desktopApp.overview.decide"
        >
          Choose which data to keep
        </button>
      </div>
    }

    <div class="grid gap-4 md:grid-cols-3">
      <div
        class="flex flex-col gap-1.5 rounded-lg border border-white/10 bg-surface-container-low p-4"
      >
        <span class="ee-label text-outline" i18n="@@desktopApp.overview.addonData">Addon data</span>
        <span class="flex items-center gap-2 font-semibold">
          <span aria-hidden="true" class="h-2 w-2 rounded-full" [class]="dot()"></span>
          {{ phaseLabel(phase()) }}
        </span>
        <span class="text-xs text-on-surface-variant">
          @if (lastUpload(); as last) {
            <ng-container i18n="@@desktopApp.overview.lastUpload"
              >Uploaded {{ last.createdAt | eeDate: 'short' }} from
              {{ deviceName(last.deviceName) }}</ng-container
            >
          } @else {
            <ng-container i18n="@@desktopApp.sync.never">No upload yet</ng-container>
          }
        </span>
      </div>
      <div
        class="flex flex-col gap-1.5 rounded-lg border border-white/10 bg-surface-container-low p-4"
      >
        <span class="ee-label text-outline" i18n="@@desktopApp.market.route">Market data</span>
        <span class="font-semibold" i18n="@@desktopApp.overview.houses"
          >{{ houseCount() }} houses current</span
        >
        <span class="text-xs text-on-surface-variant">
          @if (newestPrices(); as newest) {
            <ng-container i18n="@@desktopApp.overview.newestPrices"
              >Newest prices from {{ newest | eeDate: 'short' }}</ng-container
            >
          } @else {
            <ng-container i18n="@@desktopApp.overview.noPrices"
              >No prices downloaded yet</ng-container
            >
          }
        </span>
      </div>
      <div
        class="flex flex-col gap-1.5 rounded-lg border border-white/10 bg-surface-container-low p-4"
      >
        <span class="ee-label text-outline" i18n="@@desktopApp.addons.route">Addons</span>
        @if (addonsCurrent()) {
          <span class="font-semibold" i18n="@@desktopApp.overview.addonsCurrent"
            >{{ addonVersion() }} on all installs</span
          >
          <span class="text-xs text-on-surface-variant" i18n="@@desktopApp.overview.latest"
            >Latest version</span
          >
        } @else {
          <span class="font-semibold" i18n="@@desktopApp.overview.addonsUpdate"
            >Update available</span
          >
          <a
            class="text-xs text-primary underline"
            routerLink="/app/addons"
            i18n="@@desktopApp.overview.openAddons"
            >Open Addons</a
          >
        }
      </div>
    </div>

    <section
      class="overflow-hidden rounded-lg border border-white/10 bg-surface-container-low"
      aria-labelledby="desktop-installs-title"
    >
      <div
        class="flex flex-wrap items-center justify-between gap-3 bg-surface-container-high px-4 py-3"
      >
        <h2
          id="desktop-installs-title"
          class="font-cinzel text-lg font-bold text-primary-container"
          i18n="@@desktopApp.overview.installs"
        >
          Your installs
        </h2>
        @if (sync.status()?.wowFolder; as folder) {
          <app-folder-path class="max-w-md flex-1 text-on-surface-variant" [path]="folder" />
        }
      </div>
      <div class="overflow-x-auto">
        <table
          class="w-full min-w-[40rem] text-left text-sm"
          aria-labelledby="desktop-installs-title"
        >
          <thead>
            <tr>
              <th
                class="ee-label px-4 py-2.5 text-outline"
                scope="col"
                i18n="@@desktopApp.overview.game"
              >
                Game
              </th>
              <th
                class="ee-label px-4 py-2.5 text-outline"
                scope="col"
                i18n="@@desktopApp.overview.account"
              >
                Synced account
              </th>
              <th
                class="ee-label px-4 py-2.5 text-outline"
                scope="col"
                i18n="@@desktopApp.sync.route"
              >
                Sync
              </th>
              <th
                class="ee-label px-4 py-2.5 text-outline"
                scope="col"
                i18n="@@desktopApp.overview.houseCount"
              >
                Houses
              </th>
              <th
                class="ee-label px-4 py-2.5 text-outline"
                scope="col"
                i18n="@@desktopApp.addons.route"
              >
                Addons
              </th>
            </tr>
          </thead>
          <tbody>
            @for (install of sync.supportedInstalls(); track install.id) {
              @let state = sync.syncStateOf(install.id);
              <tr class="border-t border-white/5">
                <td class="px-4 py-3 font-semibold">{{ versionLabel(install.gameVersion) }}</td>
                <td class="px-4 py-3">{{ sync.accountOf(install)?.name ?? '—' }}</td>
                <td class="px-4 py-3">
                  <span class="inline-flex items-center gap-1.5">
                    <span
                      aria-hidden="true"
                      class="h-2 w-2 rounded-full"
                      [class]="toneDot(state.phase)"
                    ></span>
                    {{ phaseLabel(state.phase) }}
                  </span>
                </td>
                <td class="ee-data px-4 py-3">{{ sync.housesOf(install.id).length }}</td>
                <td class="ee-data px-4 py-3">{{ install.addon.installedVersion ?? '—' }}</td>
              </tr>
            }
          </tbody>
        </table>
      </div>
    </section>

    <section
      class="overflow-hidden rounded-lg border border-white/10 bg-surface-container-low"
      aria-labelledby="desktop-activity-title"
    >
      <h2
        id="desktop-activity-title"
        class="bg-surface-container-high px-4 py-3 font-cinzel text-lg font-bold text-primary-container"
        i18n="@@desktopApp.overview.activity"
      >
        Recent activity
      </h2>
      @if (activity().length) {
        <ul>
          @for (row of activity(); track $index) {
            <li class="flex gap-4 border-t border-white/5 px-4 py-2.5">
              <span class="ee-data w-28 shrink-0 text-outline">{{ row.at | eeDate: 'short' }}</span>
              <span>{{ row.text }}</span>
            </li>
          }
        </ul>
      } @else {
        <p
          class="px-4 py-3 text-sm text-on-surface-variant"
          i18n="@@desktopApp.overview.noActivity"
        >
          Nothing happened yet.
        </p>
      }
    </section>
  `,
  host: { class: 'flex flex-col gap-6' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DesktopOverviewPage {
  protected readonly sync = inject(DesktopSyncService);
  protected readonly personal = inject(DesktopPersonalSyncService);
  protected readonly actions = inject(DesktopActionsService);
  protected readonly versionLabel = gameVersionLabel;
  protected readonly phaseLabel = phaseLabel;

  protected readonly phase = this.sync.overallPhase;
  protected readonly dot = computed(() => TONE_DOT[phaseTone(this.phase())]);
  protected readonly lastUpload = computed(
    () => this.sync.imports().find((item) => item.personal && item.status === 'complete') ?? null,
  );
  protected readonly houseCount = computed(() =>
    this.sync
      .supportedInstalls()
      .reduce((sum, install) => sum + this.sync.housesOf(install.id).length, 0),
  );
  protected readonly newestPrices = computed(() => {
    const times = this.sync
      .dataStatus()
      .flatMap((entry) =>
        entry.auctionHouseId !== null && entry.updatedAt !== null ? [entry.updatedAt * 1000] : [],
      );
    return times.length ? Math.max(...times) : null;
  });
  private readonly versions = computed(() =>
    this.sync.supportedInstalls().map((install) => install.addon),
  );
  protected readonly addonsCurrent = computed(() =>
    this.versions().every(
      (addon) =>
        !!addon.installedVersion &&
        addon.dataAddon &&
        (!addon.latestVersion || addon.installedVersion === addon.latestVersion),
    ),
  );
  protected readonly addonVersion = computed(() => this.versions()[0]?.installedVersion ?? '');

  /** Uploads from the server's list and this session's downloads, market data and addon updates. */
  protected readonly activity = computed<readonly ActivityRow[]>(() => {
    const uploads = this.sync
      .imports()
      .filter((item) => item.status !== 'uploading')
      .map((item) => {
        const version = gameVersionLabel(item.gameVersion);
        const count = item.characterCount;
        const device = this.deviceName(item.deviceName);
        return {
          at: Date.parse(item.createdAt),
          text: $localize`:@@desktopApp.activity.upload:Uploaded ${version}:version: from ${device}:device: (${count}:count: characters)`,
        };
      });
    const local = this.sync.activity().map((entry) => {
      const version = entry.gameVersion ? gameVersionLabel(entry.gameVersion) : '';
      const device = this.deviceName(entry.device);
      switch (entry.kind) {
        case 'download':
          return {
            at: entry.at,
            text: $localize`:@@desktopApp.activity.download:Downloaded ${version}:version: from ${device}:device:`,
          };
        case 'addons':
          return {
            at: entry.at,
            text: $localize`:@@desktopApp.activity.addons:Addons updated ${version}:version:`,
          };
        default:
          return {
            at: entry.at,
            text: $localize`:@@desktopApp.activity.market:Market data updated`,
          };
      }
    });
    return [...uploads, ...local]
      .sort((first, second) => second.at - first.at)
      .slice(0, ACTIVITY_ROWS);
  });

  protected toneDot(phase: SyncPhase): string {
    return TONE_DOT[phaseTone(phase)];
  }

  protected deviceName(name: string | null | undefined): string {
    return name ?? $localize`:@@desktopApp.sync.website:the website`;
  }
}
