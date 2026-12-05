import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  signal,
} from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';
import {
  AdminBackgroundApiService,
  AdminMapBuildRequest,
  AdminMapBuilds,
  AdminMediaFailure,
  AdminMediaFailurePage,
  AdminMediaKind,
  AdminStorageBucket,
  AdminStorageReport,
} from '@api/generated';
import { ConfirmDialogService } from '@core/services/confirm-dialog.service';
import { formatBytes, formatNumber } from './admin-status-charts';
import { AdminSyncJobsPanelComponent } from './admin-sync-jobs-panel.component';
import { AdminPagedTableComponent } from './admin-paged-table.component';
import { PaginationState, TableComponent } from '@ui';
import {
  MediaFailureRow,
  createMapBuildColumns,
  createMapFailureColumns,
  createMediaFailureColumns,
  createStoragePrefixColumns,
} from './admin-background-table.columns';

const MAP_POLL_MS = 5_000;
const STORAGE_POLL_MS = 2_000;
const PAGE_SIZE = 25;
/** S3 Standard, first 50 TB, per GB-month. */
const S3_USD_PER_GB_MONTH = 0.023;

type GameVersion = AdminMapBuildRequest.GameVersionEnum;

/** Background downloads: map picture builds, failed Blizzard media fetches and S3 storage; each with its controls. */
@Component({
  selector: 'app-admin-background-panel',
  imports: [
    DatePipe,
    FormsModule,
    AdminSyncJobsPanelComponent,
    AdminPagedTableComponent,
    TableComponent,
  ],
  templateUrl: './admin-background-panel.component.html',
  host: { class: 'grid gap-6' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminBackgroundPanelComponent {
  private readonly api = inject(AdminBackgroundApiService);
  private readonly confirmDialog = inject(ConfirmDialogService);

  protected readonly kinds = Object.values(AdminMediaKind);
  protected readonly formatBytes = formatBytes;
  protected readonly formatNumber = formatNumber;

  protected readonly maps = signal<AdminMapBuilds | null>(null);
  protected readonly mapVersion = signal<GameVersion>('retail');
  protected readonly mapIds = signal('');
  protected readonly mapMessage = signal('');

  protected readonly media = signal<AdminMediaFailurePage | null>(null);
  protected readonly mediaKind = signal<AdminMediaKind | ''>('');
  protected readonly disabledOnly = signal(false);
  protected readonly mediaPage = signal(0);
  protected readonly selected = signal<ReadonlySet<string>>(new Set());
  protected readonly mediaMessage = signal('');
  protected readonly pages = computed(() =>
    Math.max(1, Math.ceil((this.media()?.total ?? 0) / PAGE_SIZE)),
  );
  protected readonly mediaRows = computed<MediaFailureRow[]>(() =>
    (this.media()?.rows ?? []).map((row) => ({
      ...row,
      selected: this.selected().has(this.rowKey(row)),
    })),
  );
  protected readonly mediaPagination = computed<PaginationState>(() => ({
    page: this.mediaPage(),
    pageSize: PAGE_SIZE,
    totalItems: this.media()?.total ?? 0,
    totalPages: this.pages(),
  }));
  protected readonly mapBuildColumns = createMapBuildColumns();
  protected readonly mapFailureColumns = createMapFailureColumns();
  protected readonly mediaColumns = createMediaFailureColumns();
  protected readonly storageColumns = createStoragePrefixColumns(
    (bytes) => this.share(bytes),
    (bytes) => this.monthlyCost(bytes),
  );
  /** Includes the selection so a toggled row renders again (table cells do not track row data). */
  protected readonly mediaRowId = (row: MediaFailureRow): string =>
    `${this.rowKey(row)}:${row.selected}`;

  protected readonly storage = signal<AdminStorageReport | null>(null);
  protected readonly storageTotal = computed(() =>
    (this.storage()?.buckets ?? []).reduce((sum, bucket) => sum + bucket.bytes, 0),
  );
  protected readonly error = signal('');

  constructor() {
    const mapTimer = setInterval(() => void this.loadMaps(), MAP_POLL_MS);
    let storageTimer: ReturnType<typeof setInterval> | undefined;
    inject(DestroyRef).onDestroy(() => {
      clearInterval(mapTimer);
      clearInterval(storageTimer);
    });
    this.pollStorage = () => {
      clearInterval(storageTimer);
      storageTimer = setInterval(async () => {
        if (!(await this.loadStorage())?.scanning) clearInterval(storageTimer);
      }, STORAGE_POLL_MS);
    };
    void this.loadMaps();
    void this.loadMedia();
    void this.loadStorage();
  }

  private readonly pollStorage: () => void;

  protected async loadMaps(): Promise<void> {
    await this.run(async () => this.maps.set(await firstValueFrom(this.api.getAdminMapBuilds())));
  }

  protected async buildMaps(rebuild: boolean): Promise<void> {
    const ids = this.mapIds()
      .split(/[\s,]+/)
      .map(Number)
      .filter((id) => Number.isInteger(id) && id > 0);
    const target = ids.length ? `maps ${ids.join(', ')}` : `every shown ${this.mapVersion()} map`;
    if (
      rebuild &&
      !(await this.confirmDialog.confirm({
        message: `Rebuild ${target}? Tiles are drawn again and overwritten as it goes; the current pictures stay until then.`,
        confirmLabel: 'Rebuild',
        destructive: true,
      }))
    ) {
      return;
    }
    await this.run(async () => {
      const result = await firstValueFrom(
        this.api.requestAdminMapBuilds({ gameVersion: this.mapVersion(), uiMapIds: ids, rebuild }),
      );
      this.mapMessage.set(`Queued ${result.queued}, skipped ${result.skipped} (${target}).`);
      await this.loadMaps();
    });
  }

  protected async retryMap(key: string): Promise<void> {
    const [, version, , id] = key.split('/');
    this.mapVersion.set(version as GameVersion);
    this.mapIds.set(id);
    await this.buildMaps(false);
  }

  protected async loadMedia(): Promise<void> {
    await this.run(async () => {
      const page = await firstValueFrom(
        this.api.getAdminMediaFailures(
          this.mediaKind() || undefined,
          this.disabledOnly(),
          this.mediaPage(),
          PAGE_SIZE,
        ),
      );
      this.media.set(page);
      this.selected.set(new Set());
    });
  }

  protected filterMedia(kind: AdminMediaKind | '', disabledOnly: boolean): void {
    this.mediaKind.set(kind);
    this.disabledOnly.set(disabledOnly);
    this.mediaPage.set(0);
    void this.loadMedia();
  }

  protected goToPage(page: number): void {
    this.mediaPage.set(Math.min(Math.max(page, 0), this.pages() - 1));
    void this.loadMedia();
  }

  protected rowKey(row: AdminMediaFailure): string {
    return `${row.kind}:${row.entityId}:${row.gameVersion}`;
  }

  protected toggle(row: AdminMediaFailure): void {
    const next = new Set(this.selected());
    const key = this.rowKey(row);
    if (!next.delete(key)) next.add(key);
    this.selected.set(next);
  }

  /** Clears the selected rows, or every failure matching the filter when [all]. */
  protected async retryMedia(all: boolean, runNow: boolean): Promise<void> {
    const entities = all
      ? undefined
      : (this.media()?.rows ?? [])
          .filter((row) => this.selected().has(this.rowKey(row)))
          .map(({ kind, entityId, gameVersion }) => ({ kind, entityId, gameVersion }));
    await this.run(async () => {
      const result = await firstValueFrom(
        this.api.retryAdminMediaFailures({
          kind: this.mediaKind() || undefined,
          disabledOnly: this.disabledOnly(),
          entities,
          runNow,
        }),
      );
      this.mediaMessage.set(
        `Cleared ${result.cleared}.` +
          (runNow
            ? result.backfillStarted
              ? ' Backfill started.'
              : ' Backfill already running; it runs again after.'
            : ''),
      );
      await this.loadMedia();
    });
  }

  protected async loadStorage(): Promise<AdminStorageReport | null> {
    let report: AdminStorageReport | null = null;
    await this.run(async () => {
      report = await firstValueFrom(this.api.getAdminStorage());
      this.storage.set(report);
    });
    return report;
  }

  protected async scanStorage(): Promise<void> {
    await this.run(async () => {
      this.storage.set(await firstValueFrom(this.api.scanAdminStorage()));
      this.pollStorage();
    });
  }

  protected bucketSummary(bucket: AdminStorageBucket): string {
    return `${formatNumber(bucket.objects)} objects, ${formatBytes(bucket.bytes)}, ${this.monthlyCost(bucket.bytes)}/month`;
  }

  protected monthlyCost(bytes: number): string {
    return `$${((bytes / 1024 ** 3) * S3_USD_PER_GB_MONTH).toFixed(2)}`;
  }

  protected share(bytes: number): string {
    const total = this.storageTotal();
    return total ? `${((bytes / total) * 100).toFixed(1)}%` : '-';
  }

  private async run(action: () => Promise<void>): Promise<void> {
    try {
      this.error.set('');
      await action();
    } catch (failure) {
      this.error.set(failure instanceof Error ? failure.message : 'Request failed');
    }
  }
}
