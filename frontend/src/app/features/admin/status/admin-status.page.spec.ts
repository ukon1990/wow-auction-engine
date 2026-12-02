import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { of } from 'rxjs';
import { provideHighchartsTheme } from '@ui';
import { AdminStatus } from '@api/generated';
import type Highcharts from 'highcharts/esm/highcharts';
import { AdminStatusPage } from './admin-status.page';
import { AdminMonitorWidgetState } from './admin-monitor-widget.component';
import { AdminPerformanceService } from './admin-performance.service';
import { databaseStatsFixture, performanceReport } from './admin-performance-test-fixtures';
import { AdminStatusService } from './admin-status.service';
import { AdminSqlService } from './admin-sql.service';

const longQuery = `SELECT ${'column_name, '.repeat(30)}FROM auction WHERE item_id = 19019`;

const statusFixture: AdminStatus = {
  connections: {
    maxUsedConnections: 8,
    threadsConnected: 3,
    uptimeSeconds: 3_900,
  },
  server: {
    usedMemoryMb: 100,
    totalMemoryMb: 200,
    freeMemoryMb: 100,
    maxMemoryMb: 500,
    processCpuLoad: 11.2,
    systemCpuLoad: 33.3,
  },
  runningQueries: [
    {
      id: 1,
      queryId: 2,
      tid: 3,
      command: 'Query',
      state: 'Sending data',
      time: 4,
      timeMs: 4000,
      startedAt: '2026-06-23T05:59:56Z',
      info: longQuery,
    },
    {
      id: 4,
      queryId: 5,
      tid: 6,
      command: 'Execute',
      state: 'Updating',
      time: 1,
      timeMs: 900,
      startedAt: '2026-06-23T05:59:59Z',
      info: 'UPDATE mailbox SET unread = 0 WHERE user_id = 42',
    },
  ],
};

describe('AdminStatusPage', () => {
  let fixture: ComponentFixture<AdminStatusPage>;
  let serviceStub: {
    loading: ReturnType<typeof signal<boolean>>;
    status: ReturnType<typeof signal<AdminStatus | null>>;
    error: ReturnType<typeof signal<string | null>>;
    lastUpdated: ReturnType<typeof signal<Date | null>>;
    startPagePolling: ReturnType<typeof vitest.fn>;
  };

  beforeEach(async () => {
    serviceStub = {
      loading: signal(false),
      status: signal(statusFixture),
      error: signal(null),
      lastUpdated: signal(new Date('2026-06-23T06:00:00Z')),
      startPagePolling: vitest.fn().mockReturnValue(vitest.fn()),
    };

    await TestBed.configureTestingModule({
      imports: [AdminStatusPage],
      providers: [
        provideHighchartsTheme(),
        provideRouter([]),
        { provide: AdminStatusService, useValue: serviceStub },
        {
          provide: AdminPerformanceService,
          useValue: {
            report: signal(performanceReport()),
            samples: signal(performanceReport().samples),
            database: signal(databaseStatsFixture),
            databaseLoading: signal(false),
            error: signal(null),
            range: signal('1h'),
            setRange: vitest.fn(),
            start: vitest.fn().mockReturnValue(vitest.fn()),
            loadDatabase: vitest.fn().mockReturnValue(of(databaseStatsFixture)),
            reset: vitest.fn().mockReturnValue(of(null)),
          },
        },
        { provide: AdminSqlService, useValue: { execute: vitest.fn() } },
      ],
    }).compileComponents();
  });

  afterEach(() => {
    fixture?.destroy();
  });

  function clickTab(id: string): void {
    (fixture.nativeElement.querySelector('#' + id) as HTMLButtonElement).click();
    fixture.detectChanges();
  }

  async function openTab(tab: string): Promise<string> {
    await TestBed.inject(Router).navigate([], { queryParams: { tab } });
    fixture = TestBed.createComponent(AdminStatusPage);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture.nativeElement.textContent as string;
  }

  it('starts service-managed page polling', () => {
    fixture = TestBed.createComponent(AdminStatusPage);

    expect(serviceStub.startPagePolling).toHaveBeenCalledOnce();
  });

  it('releases service-managed page polling when destroyed', () => {
    const stopPolling = vitest.fn();
    serviceStub.startPagePolling.mockReturnValue(stopPolling);
    fixture = TestBed.createComponent(AdminStatusPage);

    fixture.destroy();

    expect(stopPolling).toHaveBeenCalledOnce();
  });

  it('shows stat cards, gauges and server-side performance on the overview tab', () => {
    fixture = TestBed.createComponent(AdminStatusPage);
    fixture.detectChanges();

    const text = fixture.nativeElement.textContent as string;
    expect(text).toContain('Threads connected');
    expect(text).toContain('Database uptime');
    expect(text).toContain('JVM memory');
    expect(text).toContain('Current load');
    expect(text).toContain('Request latency');
    expect(text).not.toContain('Running queries');
    expect(text).not.toContain('Refresh');
  });

  it('shows live running queries first on the requests and SQL tab, statistics as sub-tabs', async () => {
    const text = await openTab('requests');

    expect(text).toContain('Open SQL editor');
    expect(text).toContain('Running queries (2)');
    expect(text).toContain('UPDATE mailbox');
    expect(text).toContain('SQL statements (1)');

    clickTab('admin-stats-tab-routes');
    expect(fixture.nativeElement.textContent).toContain('/realms');
  });

  it('searches every requests and SQL list at once', async () => {
    await openTab('requests');
    const input = fixture.nativeElement.querySelector(
      'input[placeholder="Search requests and SQL"]',
    ) as HTMLInputElement;
    input.value = 'mailbox';
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    const text = fixture.nativeElement.textContent as string;
    expect(text).toContain('Running queries (1 of 2)');
    expect(text).toContain('SQL statements (0 of 1)');
    expect(text).toContain('UPDATE mailbox');
    expect(text).not.toContain('SELECT column_name');
  });

  it('opens the full SQL with explain tools when a running query is clicked', async () => {
    await openTab('requests');
    const row = [...fixture.nativeElement.querySelectorAll('button')].find(
      (candidate: HTMLButtonElement) => candidate.textContent?.includes('SELECT column_name'),
    ) as HTMLButtonElement;
    row.click();
    fixture.detectChanges();

    const text = fixture.nativeElement.textContent as string;
    expect(text).toContain('SQL query');
    expect(text).toContain('Explain');
  });

  it('shows database storage with tables and indexes as sub-tabs', async () => {
    const text = await openTab('database');
    expect(text).toContain('MariaDB 11.8.2-MariaDB');
    expect(text).toContain('Allocated storage');

    const tablesTab = fixture.nativeElement.querySelector(
      '#admin-db-tab-tables',
    ) as HTMLButtonElement;
    tablesTab.click();
    fixture.detectChanges();

    expect(tablesTab.getAttribute('aria-selected')).toBe('true');
    expect(fixture.nativeElement.textContent).toContain('InnoDB');
  });

  it('keeps the threads gauge neutral at its peak', () => {
    serviceStub.status.set({
      ...statusFixture,
      connections: { ...statusFixture.connections, threadsConnected: 8 },
    });
    fixture = TestBed.createComponent(AdminStatusPage);
    const page = fixture.componentInstance as unknown as {
      threadsGaugeOptions: () => Highcharts.Options;
    };

    const gauge = page.threadsGaugeOptions().series?.[0] as Highcharts.SeriesPieOptions;
    const used = gauge.data?.[0] as Highcharts.PointOptionsObject;
    expect(used.color).toBe('var(--color-primary)');
  });

  it('toggles the mini monitor', () => {
    fixture = TestBed.createComponent(AdminStatusPage);
    fixture.detectChanges();

    const checkbox = fixture.nativeElement.querySelector(
      'input[type="checkbox"]',
    ) as HTMLInputElement;
    checkbox.checked = true;
    checkbox.dispatchEvent(new Event('change'));

    expect(TestBed.inject(AdminMonitorWidgetState).enabled()).toBe(true);
  });

  it('shows skeleton on stat section while initial load has no status', () => {
    serviceStub.loading.set(true);
    serviceStub.status.set(null);
    fixture = TestBed.createComponent(AdminStatusPage);
    fixture.detectChanges();

    const statSection = fixture.nativeElement.querySelector(
      '[aria-label="Status metrics"]',
    ) as HTMLElement;
    expect(statSection.getAttribute('aria-busy')).toBe('true');
    expect(statSection.classList.contains('ee-skeleton')).toBe(true);
  });
});
