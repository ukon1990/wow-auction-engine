import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  AdminPerformanceQuery,
  AdminPerformanceSlowQuery,
  AdminRunningQuery,
} from '@api/generated';
import { AdminPagedTableComponent, matchesFilter } from './admin-paged-table.component';
import { AdminPerformanceService } from './admin-performance.service';
import { AdminQueryDialogComponent, AdminSqlDetail } from './admin-query-dialog.component';
import { AdminSqlEditorComponent } from './admin-sql-editor.component';
import { AdminStatusService } from './admin-status.service';
import { formatDuration, formatNumber } from './admin-status-charts';
import { AdminTab, AdminTabsComponent } from './admin-tabs.component';
import {
  createQueryColumns,
  createRouteColumns,
  createRunningQueryColumns,
  createSlowQueryColumns,
  createSlowRequestColumns,
} from './admin-status-table.columns';

/**
 * Requests and SQL in one place: live running queries (real SQL, refreshed every second), statistics grouped by
 * masked SQL and by route since the last reset, and the SQL editor. One search filters every list.
 */
@Component({
  selector: 'app-admin-performance-tables',
  imports: [
    AdminPagedTableComponent,
    AdminQueryDialogComponent,
    AdminSqlEditorComponent,
    AdminTabsComponent,
  ],
  template: `
    <section class="grid gap-4" aria-label="Requests and SQL">
      <app-admin-sql-editor />

      <div class="flex flex-wrap items-center justify-between gap-3">
        <label class="w-full max-w-md">
          <span class="sr-only">Search requests and SQL</span>
          <input
            type="search"
            class="h-10 w-full rounded-md border border-white/10 bg-surface-container px-3 text-sm text-on-surface outline-none transition placeholder:text-outline focus:border-primary-container focus:ring-2 focus:ring-primary-container/40"
            placeholder="Search requests and SQL"
            [value]="search()"
            (input)="search.set($any($event.target).value)"
          />
        </label>
        <div class="flex flex-wrap items-center gap-3">
          <span class="ee-data text-outline">Statistics since {{ statsSince() }}</span>
          <button
            type="button"
            class="h-10 rounded-md border border-white/10 px-4 font-semibold text-on-surface transition hover:bg-white/5 focus:outline-none focus:ring-2 focus:ring-primary-container"
            (click)="reset()"
          >
            Reset statistics
          </button>
        </div>
      </div>

      <app-admin-tabs
        label="Requests and SQL"
        idPrefix="admin-stats-tab"
        [tabs]="tabs()"
        [selected]="tab()"
        (selectedChange)="tab.set($event)"
      />
      <div
        role="tabpanel"
        id="admin-stats-tab-panel"
        class="grid gap-2"
        [attr.aria-labelledby]="'admin-stats-tab-' + tab()"
      >
        <p class="ee-data text-outline">{{ description() }}</p>
        @switch (tab()) {
          @case ('queries') {
            <app-admin-paged-table
              label="SQL statements"
              emptyMessage="No SQL statements recorded yet."
              [columns]="queryColumns"
              [data]="report()?.queries ?? []"
              [loading]="!report()"
              [filter]="search()"
              [clickableRows]="true"
              (rowClick)="showStatement($event)"
            />
          }
          @case ('slowQueries') {
            <app-admin-paged-table
              label="Slow queries"
              emptyMessage="No slow queries."
              [columns]="slowQueryColumns"
              [data]="report()?.recentSlowQueries ?? []"
              [loading]="!report()"
              [filter]="search()"
              [clickableRows]="true"
              (rowClick)="showSlowQuery($event)"
            />
          }
          @case ('routes') {
            <app-admin-paged-table
              label="Routes"
              emptyMessage="No requests recorded yet."
              [columns]="routeColumns"
              [data]="report()?.routes ?? []"
              [loading]="!report()"
              [filter]="search()"
            />
          }
          @case ('slowRequests') {
            <app-admin-paged-table
              label="Slow requests"
              emptyMessage="No slow requests."
              [columns]="slowRequestColumns"
              [data]="report()?.slowRequests ?? []"
              [loading]="!report()"
              [filter]="search()"
            />
          }
          @default {
            <app-admin-paged-table
              label="Running queries"
              emptyMessage="No running queries."
              [columns]="runningQueryColumns"
              [data]="runningQueries()"
              [loading]="!status.status()"
              [filter]="search()"
              [clickableRows]="true"
              (rowClick)="showRunningQuery($event)"
            />
          }
        }
      </div>
    </section>

    <app-admin-query-dialog [query]="selected()" (closed)="selected.set(null)" />
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminPerformanceTablesComponent {
  private readonly service = inject(AdminPerformanceService);
  protected readonly status = inject(AdminStatusService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly report = this.service.report.asReadonly();
  protected readonly runningQueries = computed(() => this.status.status()?.runningQueries ?? []);
  protected readonly search = signal('');
  protected readonly tab = signal('running');
  protected readonly selected = signal<AdminSqlDetail | null>(null);

  protected readonly tabs = computed<AdminTab[]>(() => {
    const report = this.report();
    const count = (rows: readonly object[] | undefined) => {
      if (!rows) return '';
      const matches = rows.filter((row) => matchesFilter(row, this.search())).length;
      return this.search().trim() ? ` (${matches} of ${rows.length})` : ` (${rows.length})`;
    };
    return [
      { id: 'running', label: `Running queries${count(this.status.status()?.runningQueries)}` },
      { id: 'queries', label: `SQL statements${count(report?.queries)}` },
      { id: 'slowQueries', label: `Slow queries${count(report?.recentSlowQueries)}` },
      { id: 'routes', label: `Routes${count(report?.routes)}` },
      { id: 'slowRequests', label: `Slow requests${count(report?.slowRequests)}` },
    ];
  });
  protected readonly description = computed(() => {
    switch (this.tab()) {
      case 'queries':
        return 'Every statement since the last reset, grouped by SQL with values masked as ?. Click a row for the full SQL.';
      case 'slowQueries':
        return `The latest executions slower than ${this.report()?.thresholds.slowQueryMs ?? '-'} ms. Reads outside user requests keep their real values, so they can be explained: click a row.`;
      case 'routes':
        return 'Request latency per API route since the last reset.';
      case 'slowRequests':
        return `The latest requests slower than ${this.report()?.thresholds.slowRequestMs ?? '-'} ms, with their correlation id for the logs.`;
      default:
        return 'Statements running in MariaDB right now, with their real values; finished ones stay listed as Completed. Click a row to explain or analyze it.';
    }
  });
  protected readonly statsSince = computed(() => {
    const since = this.report()?.statsSince;
    return since ? new Date(since).toLocaleTimeString() : '-';
  });

  protected readonly runningQueryColumns = createRunningQueryColumns();
  protected readonly queryColumns = createQueryColumns();
  protected readonly slowQueryColumns = createSlowQueryColumns();
  protected readonly routeColumns = createRouteColumns();
  protected readonly slowRequestColumns = createSlowRequestColumns();

  constructor() {
    this.destroyRef.onDestroy(this.service.start());
  }

  protected reset(): void {
    this.service.reset().pipe(takeUntilDestroyed(this.destroyRef)).subscribe();
  }

  protected showRunningQuery(query: AdminRunningQuery): void {
    this.selected.set({
      sql: query.info ?? '',
      subtitle: `Started ${new Date(query.startedAt).toLocaleTimeString()} · ${formatDuration(query.timeMs)} · ${query.state ?? query.command}`,
    });
  }

  protected showStatement(query: AdminPerformanceQuery): void {
    this.selected.set({
      sql: query.sql,
      subtitle: `${formatNumber(query.count)} calls · avg ${formatDuration(query.averageMs)} · last from ${query.lastRoute}`,
      masked: true,
    });
  }

  protected showSlowQuery(query: AdminPerformanceSlowQuery): void {
    const real = query.fullSql ? ' · real values' : '';
    this.selected.set({
      sql: query.fullSql ?? query.sql,
      subtitle: `${new Date(query.at).toLocaleTimeString()} · ${formatDuration(query.durationMs)} · ${query.route}${real}`,
      masked: !query.fullSql,
    });
  }
}
