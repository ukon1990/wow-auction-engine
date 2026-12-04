import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';
import { map } from 'rxjs';
import {
  ChartComponent,
  EE_FORMAT_LOCALE,
  formatLocaleDate,
  ItemStatCardComponent,
  PageFrameComponent,
  SkeletonDirective,
} from '@ui';
import type Highcharts from 'highcharts/esm/highcharts';
import { AdminBackgroundPanelComponent } from './admin-background-panel.component';
import { AdminDatabasePanelComponent } from './admin-database-panel.component';
import { AdminPerformancePanelComponent } from './admin-performance-panel.component';
import { AdminPerformanceTablesComponent } from './admin-performance-tables.component';
import { AdminTab, AdminTabsComponent } from './admin-tabs.component';
import { AdminMonitorWidgetState } from './admin-monitor-widget.component';
import { AdminStatusService } from './admin-status.service';

const TABS: readonly AdminTab[] = [
  { id: 'overview', label: 'Overview' },
  { id: 'requests', label: 'Requests & SQL' },
  { id: 'database', label: 'Database' },
  { id: 'background', label: 'Background' },
];

@Component({
  selector: 'app-admin-status-page',
  imports: [
    AdminBackgroundPanelComponent,
    AdminDatabasePanelComponent,
    AdminPerformancePanelComponent,
    AdminPerformanceTablesComponent,
    AdminTabsComponent,
    ChartComponent,
    ItemStatCardComponent,
    PageFrameComponent,
    SkeletonDirective,
  ],
  templateUrl: './admin-status.page.html',
  host: {
    class: 'flex min-h-0 flex-1 flex-col',
  },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminStatusPage {
  private readonly service = inject(AdminStatusService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly formatLocale = inject(EE_FORMAT_LOCALE);
  protected readonly monitorWidget = inject(AdminMonitorWidgetState);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  protected readonly tabs = TABS;
  /** The open section, kept in `?tab=` so reloads and links keep it. */
  protected readonly tab = toSignal(
    this.route.queryParamMap.pipe(
      map((params) => {
        const tab = params.get('tab');
        return TABS.some((candidate) => candidate.id === tab) ? tab! : 'overview';
      }),
    ),
    { initialValue: 'overview' },
  );

  protected readonly loading = this.service.loading.asReadonly();
  protected readonly status = this.service.status.asReadonly();
  protected readonly error = this.service.error.asReadonly();
  protected readonly lastUpdated = this.service.lastUpdated.asReadonly();
  protected readonly contentLoading = computed(() => this.loading() && !this.status());
  protected readonly memoryGaugeOptions = computed<Highcharts.Options>(() => {
    const status = this.status();
    return this.gaugeOptions({
      title: 'Memory',
      value: status?.server.usedMemoryMb ?? 0,
      max: Math.max(status?.server.maxMemoryMb ?? 1, 1),
      unit: 'MB',
    });
  });
  protected readonly threadsGaugeOptions = computed<Highcharts.Options>(() => {
    const status = this.status();
    const threadsConnected = status?.connections.threadsConnected ?? 0;
    return this.gaugeOptions({
      title: 'Threads',
      value: threadsConnected,
      max: Math.max(status?.connections.maxUsedConnections ?? 1, threadsConnected, 1),
      unit: '',
      // The scale is the peak since start-up, not the server's max_connections limit, so being
      // near it is not a warning sign.
      neutralColor: true,
    });
  });
  constructor() {
    const stopPolling = this.service.startPagePolling();
    this.destroyRef.onDestroy(stopPolling);
  }

  protected selectTab(tab: string): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { tab: tab === 'overview' ? null : tab },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  protected updateMonitorWidget(event: Event): void {
    this.monitorWidget.set((event.target as HTMLInputElement).checked);
  }

  protected uptimeLabel(seconds: number | undefined): string {
    if (seconds === undefined) {
      return '-';
    }
    const days = Math.floor(seconds / 86_400);
    const hours = Math.floor((seconds % 86_400) / 3_600);
    const minutes = Math.floor((seconds % 3_600) / 60);
    if (days > 0) {
      return `${days}d ${hours}h`;
    }
    if (hours > 0) {
      return `${hours}h ${minutes}m`;
    }
    return `${minutes}m`;
  }

  protected percentLabel(value: number | null | undefined): string {
    if (value === null || value === undefined) {
      return '-';
    }
    return `${value.toFixed(1)}%`;
  }

  protected lastUpdatedLabel(): string {
    const value = this.lastUpdated();
    return value ? formatLocaleDate(value, 'mediumTime', this.formatLocale()) : '-';
  }

  private gaugeOptions(config: {
    readonly title: string;
    readonly value: number;
    readonly max: number;
    readonly unit: string;
    readonly neutralColor?: boolean;
  }): Highcharts.Options {
    const value = Math.min(Math.max(config.value, 0), config.max);
    const remaining = Math.max(config.max - value, 0);
    return {
      chart: {
        type: 'pie',
        height: 260,
        spacing: [0, 0, 0, 0],
      },
      plotOptions: {
        pie: {
          animation: false,
          borderWidth: 0,
          center: ['50%', '78%'],
          dataLabels: { enabled: false },
          enableMouseTracking: false,
          innerSize: '72%',
          size: '140%',
          startAngle: -90,
          endAngle: 90,
          states: {
            inactive: { opacity: 1 },
            hover: { enabled: false },
          },
        },
      },
      subtitle: {
        text: `${value}${config.unit ? ` ${config.unit}` : ''}`,
        align: 'center',
        verticalAlign: 'middle',
        y: 42,
        style: {
          color: 'var(--color-on-surface)',
          fontSize: '1rem',
          fontWeight: '600',
        },
      },
      yAxis: undefined,
      series: [
        {
          type: 'pie',
          name: config.title,
          data: [
            {
              name: config.title,
              y: value,
              color: config.neutralColor ? NEUTRAL_GAUGE_COLOR : gaugeColor(value / config.max),
            },
            {
              name: 'Available',
              y: remaining,
              color: 'rgba(255,255,255,0.08)',
            },
          ],
          dataLabels: {
            enabled: false,
          },
        },
      ],
    };
  }
}

const NEUTRAL_GAUGE_COLOR = 'var(--color-primary)';

function gaugeColor(fraction: number): string {
  if (fraction >= 0.9) {
    return 'var(--color-error)';
  }
  if (fraction >= 0.7) {
    return 'var(--color-tertiary-container)';
  }
  return NEUTRAL_GAUGE_COLOR;
}
