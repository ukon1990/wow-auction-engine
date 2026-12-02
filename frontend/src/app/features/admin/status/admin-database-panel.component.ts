import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ChartComponent, ItemStatCardComponent, SkeletonDirective } from '@ui';
import type Highcharts from 'highcharts/esm/highcharts';
import { AdminPagedTableComponent } from './admin-paged-table.component';
import { AdminPerformanceService } from './admin-performance.service';
import { AdminTab, AdminTabsComponent } from './admin-tabs.component';
import { formatBytes, formatDuration, formatNumber } from './admin-status-charts';
import {
  createDatabaseIndexColumns,
  createDatabaseTableColumns,
} from './admin-status-table.columns';

interface Stat {
  readonly label: string;
  readonly value: string;
  readonly caption: string;
}

/** MariaDB storage, buffer pool and server counters; loaded on open and on demand, never polled. */
@Component({
  selector: 'app-admin-database-panel',
  imports: [
    AdminPagedTableComponent,
    AdminTabsComponent,
    ChartComponent,
    ItemStatCardComponent,
    SkeletonDirective,
  ],
  template: `
    <section class="grid gap-4" aria-labelledby="admin-database-title">
      <header class="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h2
            id="admin-database-title"
            class="font-cinzel text-xl font-bold text-primary-container"
          >
            Database and storage
          </h2>
          <p class="ee-data text-outline">
            {{ db() ? 'MariaDB ' + db()!.version + ' · schema ' + db()!.schema : 'Loading…' }}
          </p>
        </div>
        <button
          type="button"
          class="h-10 rounded-md border border-white/10 px-4 font-semibold text-on-surface transition hover:bg-white/5 focus:outline-none focus:ring-2 focus:ring-primary-container disabled:cursor-wait disabled:opacity-70"
          [disabled]="loading()"
          (click)="load()"
        >
          Refresh database
        </button>
      </header>

      <app-admin-tabs
        label="Database sections"
        idPrefix="admin-db-tab"
        [tabs]="tabs()"
        [selected]="tab()"
        (selectedChange)="tab.set($event)"
      />
      <div
        role="tabpanel"
        id="admin-db-tab-panel"
        class="grid gap-4"
        [attr.aria-labelledby]="'admin-db-tab-' + tab()"
      >
        @switch (tab()) {
          @case ('tables') {
            <app-admin-paged-table
              label="Tables"
              emptyMessage="No tables."
              [columns]="tableColumns"
              [data]="db()?.tables ?? []"
              [loading]="!db()"
            />
          }
          @case ('indexes') {
            <app-admin-paged-table
              label="Indexes"
              emptyMessage="Index sizes need read access to mysql.innodb_index_stats."
              [columns]="indexColumns"
              [data]="db()?.indexes ?? []"
              [loading]="!db()"
            />
          }
          @default {
            <div class="grid gap-4 md:grid-cols-2 xl:grid-cols-4" [eeSkeleton]="!db()">
              @for (stat of stats(); track stat.label) {
                <ee-item-stat-card
                  [label]="stat.label"
                  icon="schema"
                  [value]="stat.value"
                  [caption]="stat.caption"
                />
              }
            </div>

            <div class="grid gap-4 xl:grid-cols-2">
              <div class="ee-glass min-w-0 rounded-lg p-inner-padding" [eeSkeleton]="!db()">
                <h3 class="ee-label mb-3 text-on-surface">Storage by table</h3>
                <ee-chart [options]="storageOptions()" [minHeightPx]="300"></ee-chart>
              </div>
              <div class="ee-glass min-w-0 rounded-lg p-inner-padding" [eeSkeleton]="!db()">
                <h3 class="ee-label mb-3 text-on-surface">Buffer pool</h3>
                <ee-chart [options]="bufferPoolOptions()" [minHeightPx]="300"></ee-chart>
              </div>
            </div>
          }
        }
      </div>
    </section>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminDatabasePanelComponent {
  private readonly service = inject(AdminPerformanceService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly db = this.service.database.asReadonly();
  protected readonly loading = this.service.databaseLoading.asReadonly();
  protected readonly tab = signal('overview');
  protected readonly tabs = computed<AdminTab[]>(() => {
    const db = this.db();
    return [
      { id: 'overview', label: 'Overview' },
      { id: 'tables', label: db ? `Tables (${db.tables.length})` : 'Tables' },
      { id: 'indexes', label: db ? `Largest indexes (${db.indexes.length})` : 'Largest indexes' },
    ];
  });
  protected readonly tableColumns = createDatabaseTableColumns();
  protected readonly indexColumns = createDatabaseIndexColumns();

  protected readonly stats = computed<Stat[]>(() => {
    const db = this.db();
    if (!db) return [];
    const total = db.dataBytes + db.indexBytes + db.freeBytes;
    return [
      {
        label: 'Allocated storage',
        value: formatBytes(total),
        caption: `Data ${formatBytes(db.dataBytes)} · Index ${formatBytes(db.indexBytes)} · Free ${formatBytes(db.freeBytes)}`,
      },
      {
        label: 'Tables',
        value: formatNumber(db.tableCount),
        caption: `About ${formatNumber(db.totalRows)} rows`,
      },
      {
        label: 'Connections',
        value: `${db.threadsConnected} / ${db.maxConnections}`,
        caption: `Running ${db.threadsRunning} · peak ${db.maxUsedConnections} · aborted ${formatNumber(db.abortedConnects)}`,
      },
      {
        label: 'Buffer pool hit rate',
        value:
          db.bufferPoolHitPercent === null || db.bufferPoolHitPercent === undefined
            ? '-'
            : `${db.bufferPoolHitPercent.toFixed(2)}%`,
        caption: `${formatBytes(db.bufferPoolDataBytes)} of ${formatBytes(db.bufferPoolSizeBytes)} in use · dirty ${formatBytes(db.bufferPoolDirtyBytes)}`,
      },
      {
        label: 'Statements',
        value: formatNumber(db.questions),
        caption: `Slow ${formatNumber(db.slowQueries)} · up ${formatDuration(db.uptimeSeconds * 1000)}`,
      },
      {
        label: 'Temporary tables',
        value: formatNumber(db.tmpTables),
        caption: `On disk ${formatNumber(db.tmpDiskTables)} (${percent(db.tmpDiskTables, db.tmpTables)})`,
      },
      {
        label: 'Row locks',
        value: formatNumber(db.rowLockWaits),
        caption: `Waited ${formatDuration(db.rowLockTimeMs)} · deadlocks ${formatNumber(db.deadlocks)}`,
      },
      {
        label: 'Network',
        value: formatBytes(db.bytesSent),
        caption: `Sent · received ${formatBytes(db.bytesReceived)}`,
      },
    ];
  });

  protected readonly storageOptions = computed<Highcharts.Options>(() => {
    const tables = (this.db()?.tables ?? []).slice(0, 12);
    const bar = (
      name: string,
      color: string,
      value: (table: (typeof tables)[number]) => number,
    ) => ({
      type: 'bar' as const,
      name,
      color,
      data: tables.map((table) => Math.round((value(table) / 1024 / 1024) * 10) / 10),
    });
    return {
      chart: { type: 'bar', height: 300 },
      legend: { enabled: true, itemStyle: { color: 'var(--color-outline)' } },
      tooltip: { enabled: true, shared: true, valueSuffix: ' MB' },
      plotOptions: { bar: { stacking: 'normal', borderWidth: 0 } },
      xAxis: {
        categories: tables.map((table) => table.name),
        labels: { style: { color: 'var(--color-outline)' } },
      },
      yAxis: {
        min: 0,
        title: { text: undefined },
        labels: { format: '{value} MB', style: { color: 'var(--color-outline)' } },
      },
      series: [
        bar('Data', 'var(--color-primary-container)', (table) => table.dataBytes),
        bar('Index', 'var(--color-tertiary-container)', (table) => table.indexBytes),
        bar('Free', 'var(--color-outline)', (table) => table.freeBytes),
      ],
    };
  });

  protected readonly bufferPoolOptions = computed<Highcharts.Options>(() => {
    const db = this.db();
    const size = db?.bufferPoolSizeBytes ?? 0;
    const data = db?.bufferPoolDataBytes ?? 0;
    const dirty = Math.min(db?.bufferPoolDirtyBytes ?? 0, data);
    const mb = (bytes: number) => Math.round((bytes / 1024 / 1024) * 10) / 10;
    return {
      chart: { type: 'pie', height: 300 },
      tooltip: { enabled: true, valueSuffix: ' MB' },
      legend: { enabled: true, itemStyle: { color: 'var(--color-outline)' } },
      plotOptions: {
        pie: {
          innerSize: '60%',
          borderWidth: 0,
          dataLabels: { enabled: false },
          showInLegend: true,
        },
      },
      series: [
        {
          type: 'pie',
          name: 'Buffer pool',
          data: [
            { name: 'Clean pages', y: mb(data - dirty), color: 'var(--color-primary-container)' },
            { name: 'Dirty pages', y: mb(dirty), color: 'var(--color-tertiary-container)' },
            { name: 'Free', y: mb(Math.max(size - data, 0)), color: 'rgba(255,255,255,0.08)' },
          ],
        },
      ],
    };
  });

  constructor() {
    // Storage changes slowly; keep what was loaded when switching tabs and refresh on demand.
    if (!this.db()) this.load();
  }

  protected load(): void {
    this.service.loadDatabase().pipe(takeUntilDestroyed(this.destroyRef)).subscribe();
  }
}

function percent(part: number, whole: number): string {
  return whole > 0 ? `${((part * 100) / whole).toFixed(1)}%` : '-';
}
