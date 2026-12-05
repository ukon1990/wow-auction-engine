import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';
import {
  AdminItemApiService,
  AdminItemDiscovery,
  AdminItemDiscoveryProgress,
  AdminItemDiscoveryRun,
} from '@api/generated';
import { GameVersion } from '@core/utils/forever-realm';
import { formatNumber } from '../status/admin-status-charts';
import { AdminPagedTableComponent } from '../status/admin-paged-table.component';
import { createItemFetchFailureColumns } from './admin-item-fetch-failure.columns';

const POLL_MS = 3_000;
/** While idle only every fifth tick asks, so a run started elsewhere still shows up within 15 s. */
const IDLE_POLL_EVERY = 5;

const VERSION_LABELS: Record<string, string> = {
  retail: 'Retail',
  forever: 'Forever',
  classic: 'MoP Classic',
};

const SOURCE_LABELS: Record<string, string> = {
  auctions: 'Auctions (today and yesterday)',
  crafted: 'Crafted by recipes',
  reagents: 'Recipe reagents',
  contributed: 'Addon contributions (drops, vendors, salvage)',
};

/** Item discovery of the selected game version: live progress of any run, sources, fetch failures and retries. */
@Component({
  selector: 'app-admin-item-discovery-panel',
  imports: [AdminPagedTableComponent, DatePipe],
  host: { class: 'ee-glass grid gap-4 rounded-lg p-inner-padding' },
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <header class="flex flex-wrap items-end justify-between gap-3">
      <div>
        <h2 class="font-cinzel text-xl font-bold text-primary-container">Item discovery</h2>
        <p class="ee-data text-outline">
          Item ids seen in this version's auctions, recipes and addon contributions that have no
          item data yet are fetched from Blizzard every hour.
        </p>
      </div>
      <div class="flex flex-wrap gap-2">
        <button
          type="button"
          class="h-10 rounded-md border border-white/10 px-4 font-semibold text-on-surface hover:bg-white/5 disabled:opacity-50"
          [disabled]="loading()"
          (click)="loadDiscovery()"
        >
          Refresh
        </button>
        <button
          type="button"
          class="h-10 rounded-md bg-primary px-4 font-semibold text-on-primary hover:opacity-90 disabled:opacity-50"
          [disabled]="!!progress()?.current"
          (click)="runNow()"
        >
          Run discovery now
        </button>
      </div>
    </header>

    <!-- Always rendered, so screen readers announce a start and a finish; the counts change too often to be live. -->
    <p class="sr-only" role="status">{{ announcement() }}</p>
    <div class="grid gap-2">
      @if (progress()?.current; as run) {
        <p class="ee-data font-semibold text-on-surface">{{ runHeadline(run) }}</p>
        @for (version of run.versions; track version.gameVersion) {
          <div class="grid gap-1">
            <p class="ee-data text-on-surface">{{ versionLine(version) }}</p>
            @if (version.phase === 'downloading' && version.total > 0) {
              <progress
                [attr.aria-label]="versionName(version.gameVersion) + ' download progress'"
                class="h-2 w-full accent-primary"
                [value]="version.fetched + version.failed"
                [max]="version.total"
              ></progress>
            }
          </div>
        }
      } @else if (progress()?.last; as last) {
        <p class="ee-data text-outline">
          Last run ({{ last.trigger }}) finished {{ last.finishedAt | date: 'medium' }}:
          @for (version of last.versions; track version.gameVersion; let lastVersion = $last) {
            {{ versionLine(version) }}{{ lastVersion ? '' : ';' }}
          } @empty {
            nothing to do.
          }
        </p>
      } @else {
        <p class="ee-data text-outline">No discovery run since this server started.</p>
      }
    </div>

    @if (message()) {
      <p class="ee-data text-on-surface" role="status">{{ message() }}</p>
    }

    @if (discovery(); as found) {
      <ul class="grid gap-1 ee-data text-on-surface">
        <li>
          <span class="font-semibold">{{ formatNumber(found.candidates) }}</span> item ids found,
          {{ formatNumber(found.existing) }} with item data,
          <span class="font-semibold">{{ formatNumber(found.missing) }}</span> missing
        </li>
        @for (source of found.sources; track source.source) {
          <li class="text-outline">
            {{ sourceLabel(source.source) }}: {{ formatNumber(source.items) }}
          </li>
        }
        <li>
          {{ formatNumber(found.pendingFailures) }} failed and waiting for a retry,
          {{ formatNumber(found.disabledFailures) }} given up
        </li>
      </ul>
      <div class="flex flex-wrap gap-2">
        <button
          type="button"
          class="h-10 rounded-md border border-white/10 px-4 font-semibold text-on-surface hover:bg-white/5 disabled:opacity-50"
          [disabled]="!found.disabledFailures"
          (click)="retry()"
        >
          Retry all {{ formatNumber(found.disabledFailures) }} given up
        </button>
      </div>
      <app-admin-paged-table
        label="Items Blizzard did not return"
        emptyMessage="No failed items."
        [columns]="failureColumns"
        [data]="found.failures"
      />
    } @else if (loading()) {
      <p class="ee-data text-outline">Looking for missing items…</p>
    }
  `,
})
export class AdminItemDiscoveryPanelComponent {
  readonly gameVersion = input.required<GameVersion>();

  private readonly api = inject(AdminItemApiService);

  protected readonly formatNumber = formatNumber;
  protected readonly failureColumns = createItemFetchFailureColumns(
    (itemId) => void this.retry([itemId]),
  );
  protected readonly discovery = signal<AdminItemDiscovery | null>(null);
  protected readonly progress = signal<AdminItemDiscoveryProgress | null>(null);
  protected readonly loading = signal(false);
  protected readonly message = signal('');
  private readonly running = computed(() => !!this.progress()?.current);
  protected readonly announcement = computed(() => {
    const progress = this.progress();
    if (progress?.current) return this.runHeadline(progress.current);
    return progress?.last ? 'Discovery run finished.' : '';
  });

  constructor() {
    let tick = 0;
    const timer = setInterval(() => {
      tick += 1;
      if (this.running() || tick % IDLE_POLL_EVERY === 0) void this.loadProgress();
    }, POLL_MS);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
    effect(() => {
      this.gameVersion();
      untracked(() => void this.loadDiscovery());
    });
    void this.loadProgress();
  }

  /** Keeps the shown numbers while reloading the same version, so the page does not jump. */
  protected async loadDiscovery(): Promise<void> {
    this.loading.set(true);
    if (this.discovery()?.gameVersion !== this.gameVersion()) this.discovery.set(null);
    await this.attempt(async () => {
      const found = await firstValueFrom(this.api.getAdminItemDiscovery(this.gameVersion()));
      // A slow answer for a version the admin already switched away from is dropped.
      if (found.gameVersion === this.gameVersion()) this.discovery.set(found);
    });
    this.loading.set(false);
  }

  protected async runNow(): Promise<void> {
    await this.attempt(async () => {
      this.progress.set(await firstValueFrom(this.api.runAdminItemDiscovery()));
      this.message.set('');
    });
  }

  protected async retry(itemIds?: number[]): Promise<void> {
    await this.attempt(async () => {
      await firstValueFrom(this.api.retryAdminItemFetchFailures({ itemIds }, this.gameVersion()));
      this.message.set(
        itemIds
          ? `Item ${itemIds.join(', ')} is tried again in the next run.`
          : 'Given-up items are tried again in the next run.',
      );
      await this.loadDiscovery();
    });
  }

  protected runHeadline(run: AdminItemDiscoveryRun): string {
    return run.startedAt
      ? `Discovery running (${run.trigger}), started ${new Date(run.startedAt).toLocaleTimeString()}`
      : `Discovery (${run.trigger}) queued behind other background work`;
  }

  protected versionLine(version: AdminItemDiscoveryRun['versions'][number]): string {
    const name = this.versionName(version.gameVersion);
    const counts = `${formatNumber(version.fetched)} / ${formatNumber(version.total)} downloaded, ${formatNumber(version.failed)} failed`;
    switch (version.phase) {
      case 'checking':
        return `${name}: checking for missing items…`;
      case 'downloading':
        return `${name}: downloading ${counts}`;
      case 'failed':
        return `${name}: failed (${counts})`;
      default:
        return `${name}: done, ${counts}`;
    }
  }

  protected versionName(gameVersion: string): string {
    return VERSION_LABELS[gameVersion] ?? gameVersion;
  }

  protected sourceLabel(source: string): string {
    return SOURCE_LABELS[source] ?? source;
  }

  private async loadProgress(): Promise<void> {
    const before = this.progress();
    await this.attempt(async () =>
      this.progress.set(await firstValueFrom(this.api.getAdminItemDiscoveryProgress())),
    );
    // Also catches a run that started and finished between two idle polls.
    const finished = this.progress()?.last?.finishedAt;
    if (before && finished && finished !== before.last?.finishedAt) await this.loadDiscovery();
  }

  private async attempt(action: () => Promise<void>): Promise<void> {
    try {
      await action();
    } catch (error) {
      this.message.set(
        error instanceof HttpErrorResponse && error.status === 409
          ? 'A discovery run is already queued or running.'
          : 'The request failed.',
      );
    }
  }
}
