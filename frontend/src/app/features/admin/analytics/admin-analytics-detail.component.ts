import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { forkJoin, map, of } from 'rxjs';

import {
  AdminAnalyticsApiService,
  AdminAnalyticsMinute,
  AdminRequestLogLine,
  AdminTraceSpan,
} from '@api/generated';
import { AdminCopyTextComponent } from '../shared/admin-copy-text.component';
import { AdminModalComponent } from '../shared/admin-modal.component';
import { AdminPagedTableComponent } from '../status/admin-paged-table.component';
import { AdminTraceWaterfallComponent } from './admin-trace-waterfall.component';
import {
  ErrorRow,
  MinuteRow,
  routeColumns,
  RouteRow,
  toRouteRow,
} from './admin-analytics-table.columns';

/** Drilldown of an error (its server log chain) or a slowest minute (its numbers, routes and failed requests). */
@Component({
  selector: 'app-admin-analytics-detail',
  imports: [
    DatePipe,
    AdminCopyTextComponent,
    AdminModalComponent,
    AdminPagedTableComponent,
    AdminTraceWaterfallComponent,
  ],
  template: `
    <app-admin-modal
      [open]="!!error() || !!minute()"
      [title]="title()"
      titleId="admin-analytics-detail-title"
      (closed)="closed.emit()"
    >
      <div class="grid gap-4 p-5">
        @if (error(); as row) {
          <dl class="grid gap-x-6 gap-y-2 text-sm sm:grid-cols-[auto_1fr]">
            <dt class="ee-label text-outline">Error</dt>
            <dd class="min-w-0">
              <details class="group">
                <summary class="flex min-w-0 cursor-pointer list-none items-center gap-1">
                  <span class="text-outline transition group-open:rotate-90" aria-hidden="true"
                    >▸</span
                  >
                  <span class="min-w-0 flex-1 group-open:hidden"
                    ><app-admin-copy-text [text]="row.error"
                  /></span>
                  <span class="ee-label text-outline group-[:not([open])]:hidden">Full error</span>
                </summary>
                <div class="mt-2 flex items-start gap-1">
                  <pre class="ee-data min-w-0 flex-1 whitespace-pre-wrap break-words">{{
                    row.error
                  }}</pre>
                  <app-admin-copy-text class="shrink-0 [&_.truncate]:hidden" [text]="row.error" />
                </div>
              </details>
            </dd>
            <dt class="ee-label text-outline">Page</dt>
            <dd class="ee-data">{{ row.page }}</dd>
            <dt class="ee-label text-outline">Seen</dt>
            <dd class="ee-data">
              {{ row.count }} times by {{ row.visitors }} visitors, last {{ row.lastSeen }}
            </dd>
            <dt class="ee-label text-outline">Correlation id</dt>
            <dd class="min-w-0"><app-admin-copy-text [text]="row.correlationId" /></dd>
          </dl>
        }
        @if (minute(); as row) {
          <dl class="grid gap-x-6 gap-y-2 text-sm sm:grid-cols-[auto_1fr]">
            <dt class="ee-label text-outline">Requests</dt>
            <dd class="ee-data">{{ row.requests }}, server p95 {{ row.serverP95Ms ?? '–' }} ms</dd>
            <dt class="ee-label text-outline">CPU / heap / GC</dt>
            <dd class="ee-data">
              {{ row.cpuMax.toFixed(0) }}% / {{ row.heap }}% / {{ row.gcMs ?? 0 }} ms
            </dd>
            <dt class="ee-label text-outline">DB connections</dt>
            <dd class="ee-data">
              {{ row.poolBusy }} / {{ row.poolMax }} busy, {{ row.waiting }} requests waiting
            </dd>
            <dt class="ee-label text-outline">Also running</dt>
            <dd>
              <ul class="flex flex-wrap gap-1.5">
                @for (job of jobs(); track job) {
                  <li class="ee-data rounded bg-surface-container-high px-2 py-0.5 text-xs">
                    {{ job }}
                  </li>
                } @empty {
                  <li class="text-on-surface-variant">No background jobs.</li>
                }
              </ul>
            </dd>
          </dl>
          <h3 class="font-semibold">API routes in that hour</h3>
          <app-admin-paged-table
            label="API routes in that hour"
            emptyMessage="No API calls recorded in that hour."
            [columns]="routeColumns"
            [data]="routes()"
            [loading]="details.isLoading()"
            [pageSize]="10"
          />
        }

        <h3 class="font-semibold">Trace</h3>
        @if (!details.isLoading() && !details.error()) {
          <app-admin-trace-waterfall [spans]="spans()" [emptyMessage]="emptyTrace()" />
        }

        <h3 class="font-semibold">Server log</h3>
        @if (details.isLoading()) {
          <p class="text-sm text-on-surface-variant">Loading…</p>
        } @else if (details.error()) {
          <p class="text-sm text-error">Could not load the server log.</p>
        } @else {
          @for (line of logs(); track $index) {
            <div class="grid gap-1 border-t border-white/5 pt-2 text-xs">
              <div class="flex flex-wrap items-center gap-2">
                <span
                  class="ee-label"
                  [class.text-error]="line.level === 'ERROR'"
                  [class.text-primary]="line.level === 'WARN'"
                  >{{ line.level }}</span
                >
                <span class="ee-data text-outline">{{ line.loggedAt | date: 'HH:mm:ss.SSS' }}</span>
                <span class="ee-data truncate text-on-surface-variant" [title]="line.logger">{{
                  line.logger
                }}</span>
                @if (minute() && line.correlationId) {
                  <span class="max-w-48"><app-admin-copy-text [text]="line.correlationId" /></span>
                }
              </div>
              <pre class="ee-data max-h-64 overflow-auto whitespace-pre-wrap break-words">{{
                line.message
              }}</pre>
            </div>
          } @empty {
            <p class="text-sm text-on-surface-variant">{{ emptyLog() }}</p>
          }
        }
      </div>
    </app-admin-modal>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminAnalyticsDetailComponent {
  readonly error = input<ErrorRow | null>(null);
  readonly minute = input<MinuteRow | null>(null);
  readonly closed = output<void>();

  private readonly api = inject(AdminAnalyticsApiService);
  protected readonly routeColumns = routeColumns();

  protected readonly details = rxResource({
    params: () => ({ correlationId: this.error()?.correlationId, at: this.minute()?.at }),
    stream: ({ params }) => {
      if (params.at) return this.api.getAdminAnalyticsMinute(params.at);
      if (params.correlationId) {
        return forkJoin([
          this.api.getAdminRequestLog(params.correlationId),
          this.api.getAdminTrace(params.correlationId),
        ]).pipe(map(([logs, spans]): AdminAnalyticsMinute => ({ apiRoutes: [], logs, spans })));
      }
      return of(null);
    },
  });

  protected readonly title = computed(() =>
    this.minute() ? `Minute ${this.minute()!.minute}` : 'Error details',
  );
  protected readonly jobs = computed(() =>
    (this.minute()?.jobs ?? '')
      .split(',')
      .map((job) => job.trim())
      .filter((job) => job && job !== '–'),
  );
  protected readonly logs = computed<AdminRequestLogLine[]>(() => {
    return this.details.value()?.logs ?? [];
  });
  protected readonly spans = computed<AdminTraceSpan[]>(() => this.details.value()?.spans ?? []);
  protected readonly emptyTrace = computed(() =>
    this.minute()
      ? 'No failed, slow or sampled requests traced in that minute.'
      : 'No trace for this id. Only requests that failed, logged a warning, were slow or were sampled keep their spans, for 7 days.',
  );
  protected readonly routes = computed<RouteRow[]>(() => {
    return (this.details.value()?.apiRoutes ?? []).map(toRouteRow);
  });
  protected readonly emptyLog = computed(() => {
    if (this.minute()) return 'No failed requests logged in that minute.';
    return this.error()?.correlationId
      ? 'No server log for this id. Only requests that logged a warning or error or ended in a 5xx keep their lines, for 7 days.'
      : 'This error has no correlation id: it happened in the browser without a failed API call.';
  });
}
