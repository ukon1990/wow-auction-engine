import { ChangeDetectionStrategy, Component, computed, DestroyRef, inject } from '@angular/core';
import { ChartComponent, PillToggleComponent } from '@ui';
import { AdminPerformanceSample, AdminPerformanceWarning } from '@api/generated';
import type Highcharts from 'highcharts/esm/highcharts';
import { AdminPerformanceService, PerformanceRange } from './admin-performance.service';
import { formatDuration, lineOptions, sampleSeries } from './admin-status-charts';
const WARNING_LABELS: Record<AdminPerformanceWarning, string> = {
  heap_high: 'Heap use is above 85%.',
  cpu_high: 'Process CPU is above 80%.',
  pool_saturated: 'The database connection pool is saturated.',
  slow_requests: 'Request p95 is above the slow request limit.',
  server_errors: 'Requests failed with 5xx errors.',
};

interface ChartCard {
  readonly title: string;
  readonly options: Highcharts.Options;
}

/** Server-side performance history: charts and warnings. */
@Component({
  selector: 'app-admin-performance-panel',
  imports: [ChartComponent, PillToggleComponent],
  template: `
    <section class="grid gap-4" aria-labelledby="admin-performance-title">
      <header class="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h2
            id="admin-performance-title"
            class="font-cinzel text-xl font-bold text-primary-container"
          >
            Performance
          </h2>
          <p class="ee-data text-outline">{{ subtitle() }}</p>
        </div>
        <ee-pill-toggle
          label="Time range"
          [options]="ranges"
          [value]="range()"
          (valueChange)="setRange($event)"
        />
      </header>

      @if (error()) {
        <p class="rounded-md border border-error/30 bg-error/10 px-3 py-2 text-sm text-error">
          {{ error() }}
        </p>
      }
      @if (warnings().length > 0) {
        <ul class="grid gap-2" aria-label="Performance warnings">
          @for (warning of warnings(); track warning) {
            <li class="rounded-md border border-error/30 bg-error/10 px-3 py-2 text-sm text-error">
              {{ warningLabel(warning) }}
            </li>
          }
        </ul>
      }

      <div class="grid gap-4 md:grid-cols-2 xl:grid-cols-3">
        @for (chart of charts(); track chart.title) {
          <div class="ee-glass min-w-0 rounded-lg p-inner-padding">
            <h3 class="ee-label mb-3 text-on-surface">{{ chart.title }}</h3>
            <ee-chart [options]="chart.options" [minHeightPx]="240"></ee-chart>
          </div>
        }
      </div>
    </section>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminPerformancePanelComponent {
  private readonly service = inject(AdminPerformanceService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly report = this.service.report.asReadonly();
  protected readonly error = this.service.error.asReadonly();
  protected readonly warnings = computed(() => this.report()?.warnings ?? []);
  protected readonly range = this.service.range.asReadonly();
  protected readonly ranges = [
    { id: '1h', label: '1 h' },
    { id: '6h', label: '6 h' },
    { id: '24h', label: '24 h' },
  ];
  protected readonly subtitle = computed(() => {
    const report = this.report();
    if (!report) return 'Loading server history…';
    const interval = formatDuration(report.thresholds.sampleIntervalMs);
    const points =
      report.bucketMs > report.thresholds.sampleIntervalMs
        ? `each point averages ${formatDuration(report.bucketMs)}`
        : `one point per sample`;
    const kept = formatDuration(report.thresholds.historySize * report.thresholds.sampleIntervalMs);
    return `Sampled on the server every ${interval}, ${points}. Up to ${kept} kept in memory; backend up ${formatDuration(report.uptimeMs)}.`;
  });
  protected readonly charts = computed<ChartCard[]>(() => {
    const samples = this.service.samples();
    const slowRequestMs = this.report()?.thresholds.slowRequestMs;
    const line = (
      name: string,
      color: string,
      value: (sample: AdminPerformanceSample) => number | null | undefined,
    ) => sampleSeries(samples, name, color, value);
    return [
      {
        title: 'CPU',
        options: lineOptions({
          suffix: '%',
          max: 100,
          series: [
            line('Process', 'var(--color-primary-container)', (sample) => sample.processCpuPercent),
            line('System', 'var(--color-secondary-container)', (sample) => sample.systemCpuPercent),
          ],
        }),
      },
      {
        title: 'JVM heap',
        options: lineOptions({
          suffix: ' MB',
          series: [
            line('Used', 'var(--color-primary)', (sample) => sample.heapUsedMb),
            line(
              'Committed',
              'var(--color-secondary-container)',
              (sample) => sample.heapCommittedMb,
            ),
            line('Max', 'var(--color-outline)', (sample) => sample.heapMaxMb),
          ],
        }),
      },
      {
        title: 'Request latency',
        options: lineOptions({
          suffix: ' ms',
          threshold: slowRequestMs,
          series: [
            line('p50', 'var(--color-secondary-container)', (sample) =>
              sample.requestCount > 0 ? sample.requestP50Ms : null,
            ),
            line('p95', 'var(--color-primary-container)', (sample) =>
              sample.requestCount > 0 ? sample.requestP95Ms : null,
            ),
          ],
        }),
      },
      {
        title: 'Throughput',
        options: lineOptions({
          suffix: '/s',
          series: [
            line('Requests', 'var(--color-primary-container)', (sample) =>
              perSecond(sample.requestCount, sample),
            ),
            line('Server errors', 'var(--color-error)', (sample) =>
              perSecond(sample.requestServerErrors, sample),
            ),
            line(
              'DB statements',
              'var(--color-tertiary-container)',
              (sample) => sample.dbQueriesPerSecond,
            ),
          ],
        }),
      },
      {
        title: 'SQL latency',
        options: lineOptions({
          suffix: ' ms',
          threshold: this.report()?.thresholds.slowQueryMs,
          series: [
            line('p95', 'var(--color-primary-container)', (sample) =>
              sample.queryCount > 0 ? sample.queryP95Ms : null,
            ),
            line('Max', 'var(--color-outline)', (sample) =>
              sample.queryCount > 0 ? sample.queryMaxMs : null,
            ),
          ],
        }),
      },
      {
        title: 'Connections',
        options: lineOptions({
          suffix: '',
          series: [
            line('Pool active', 'var(--color-primary-container)', (sample) => sample.poolActive),
            line('Pool waiting', 'var(--color-error)', (sample) => sample.poolPending),
            line(
              'DB threads connected',
              'var(--color-tertiary-container)',
              (sample) => sample.dbThreadsConnected,
            ),
            line(
              'DB threads running',
              'var(--color-secondary-container)',
              (sample) => sample.dbThreadsRunning,
            ),
          ],
        }),
      },
      {
        title: 'Buffer pool hit rate',
        options: lineOptions({
          suffix: '%',
          max: 100,
          series: [
            line('Hit rate', 'var(--color-primary)', (sample) => sample.dbBufferPoolHitPercent),
          ],
        }),
      },
      {
        title: 'Garbage collection',
        options: lineOptions({
          suffix: ' ms',
          series: [line('GC time', 'var(--color-primary-container)', (sample) => sample.gcTimeMs)],
        }),
      },
      {
        title: 'JVM threads',
        options: lineOptions({
          suffix: '',
          series: [line('Threads', 'var(--color-primary-container)', (sample) => sample.threads)],
        }),
      },
    ];
  });

  constructor() {
    this.destroyRef.onDestroy(this.service.start());
  }

  protected setRange(range: string): void {
    this.service.setRange(range as PerformanceRange);
  }

  protected warningLabel(warning: AdminPerformanceWarning): string {
    return WARNING_LABELS[warning];
  }
}

function perSecond(count: number, sample: AdminPerformanceSample): number | null {
  return sample.intervalMs > 0 ? (count * 1000) / sample.intervalMs : null;
}
