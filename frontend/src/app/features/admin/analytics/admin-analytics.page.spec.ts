import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { of, throwError } from 'rxjs';
import { provideHighchartsTheme } from '@ui';

import {
  AdminAnalyticsApiService,
  AdminAnalyticsCount,
  AdminAnalyticsReport,
} from '@api/generated';
import { AdminAnalyticsPage } from './admin-analytics.page';

const count = (
  key: string,
  visitors: number,
  extra: Partial<AdminAnalyticsCount> = {},
): AdminAnalyticsCount => ({
  key,
  count: visitors * 2,
  visitors,
  signedIn: 1,
  ...extra,
});

function report(): AdminAnalyticsReport {
  const empty: AdminAnalyticsCount[] = [];
  return {
    range: '30d',
    from: '2026-11-02T00:00:00Z',
    to: '2026-12-02T00:00:00Z',
    bucket: 'day',
    kpis: { visitors: 200, pageViews: 640, signedInVisitors: 20, averageEngagedMs: 90_000 },
    previous: { visitors: 100, pageViews: 700, signedInVisitors: 10, averageEngagedMs: 0 },
    liveVisitors: 7,
    traffic: [{ at: '2026-12-01T00:00:00Z', visitors: 200, pageViews: 640 }],
    gameVersions: [
      { at: '2026-12-01T00:00:00Z', key: 'retail', visitors: 150, pageViews: 500 },
      { at: '2026-12-01T00:00:00Z', key: 'classic', visitors: 50, pageViews: 140 },
    ],
    breakdowns: {
      pages: [count('/:region/:realm/auctions', 120, { valueMs: 61_000 })],
      entryPages: empty,
      referrers: [count('reddit.com', 30)],
      referrerTags: [count('reddit.com|woweconomy', 12)],
      referrerPaths: [count('reddit.com|/r/wow', 4)],
      countries: [count('DE', 80)],
      regions: [count('eu', 150)],
      realms: empty,
      gameVersions: [count('retail', 150), count('classic', 50)],
      roles: [count('anonymous', 180), count('user', 20)],
      devices: empty,
      browsers: empty,
      os: empty,
      screens: empty,
      connections: empty,
      locales: empty,
      features: [count('auction_search', 40)],
      items: [count('19019|classic', 12, { label: 'Thunderfury', detail: 'LEGENDARY' })],
      roundTripByCountry: [count('US', 0, { valueMs: 460 })],
    },
    vitals: [{ name: 'LCP', count: 100, p75: 1_900, good: 81, needsWork: 14, poor: 5 }],
    pageVitals: [
      { name: 'LCP', route: '/', count: 10, p75: 1_200, good: 10, needsWork: 0, poor: 0 },
    ],
    responseTimes: [
      { at: '2026-12-01T00:00:00Z', roundTripP75Ms: 400, serverP50Ms: 60, serverP95Ms: 240 },
    ],
    apiRoutes: [
      {
        route: '/items/{id}',
        method: 'GET',
        calls: 31,
        errors: 0,
        serverP95Ms: 140,
        roundTripP75Ms: 310,
      },
    ],
    errors: [
      {
        name: 'api_502',
        route: '/:region/:realm/auctions',
        count: 3,
        visitors: 2,
        lastSeen: '2026-12-01T10:00:00Z',
      },
    ],
    serverLoad: [],
    slowestMinutes: [
      {
        at: '2026-11-29T18:42:00Z',
        requests: 1_240,
        serverErrors: 0,
        requestP95Ms: 2_310,
        cpuMaxPercent: 94,
        heapUsedMb: 810,
        heapMaxMb: 1_000,
        gcMs: 640,
        poolActiveMax: 10,
        poolMax: 10,
        poolPendingMax: 37,
        jobs: 'auction-snapshot',
      },
    ],
  };
}

describe('AdminAnalyticsPage', { timeout: 15_000 }, () => {
  async function render(api: Partial<AdminAnalyticsApiService>) {
    await TestBed.configureTestingModule({
      imports: [AdminAnalyticsPage],
      providers: [
        provideHighchartsTheme(),
        provideRouter([]),
        { provide: AdminAnalyticsApiService, useValue: api },
      ],
    }).compileComponents();
    const fixture = TestBed.createComponent(AdminAnalyticsPage);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  it('shows key figures, pages, game versions, features and items', async () => {
    const fixture = await render({
      getAdminAnalyticsReport: vi.fn().mockReturnValue(of(report())),
    } as never);
    const text: string = fixture.nativeElement.textContent;

    expect(text).toContain('7 visitors in the last 5 min');
    expect(text).toContain('+100% vs previous period');
    expect(text).toContain('10%');
    expect(text).toContain('/:region/:realm/auctions');
    expect(text).toContain('MoP Classic');
    expect(text).toContain('75%');
    expect(text).toContain('Germany');
    expect(text).toContain('auction_search');
    expect(text).toContain('Thunderfury');
    expect(text).toContain('ref=woweconomy');
    expect(text).toContain('/r/wow');
  });

  it('opens on 24 hours, then on the range last picked in this browser', async () => {
    localStorage.removeItem('wae.adminAnalyticsRange');
    const first = vi.fn().mockReturnValue(of(report()));
    await render({ getAdminAnalyticsReport: first } as never);
    expect(first).toHaveBeenCalledWith('24h', false);

    localStorage.setItem('wae.adminAnalyticsRange', '7d');
    TestBed.resetTestingModule();
    const second = vi.fn().mockReturnValue(of(report()));
    await render({ getAdminAnalyticsReport: second } as never);
    expect(second).toHaveBeenCalledWith('7d', false);
    localStorage.removeItem('wae.adminAnalyticsRange');
  });

  it('filters a table by its search box', async () => {
    const data = report();
    data.breakdowns.pages = [count('/:region/:realm/auctions', 120), count('/login', 5)];
    const fixture = await render({
      getAdminAnalyticsReport: vi.fn().mockReturnValue(of(data)),
    } as never);
    const search: HTMLInputElement = fixture.nativeElement.querySelector(
      'input[placeholder="Filter top pages"]',
    );
    search.value = 'login';
    search.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    const text: string = fixture.nativeElement.textContent;
    expect(text).toContain('/login');
    expect(text).not.toContain('/:region/:realm/auctions');
  });

  it('shows vitals, server load and errors on the experience tab', async () => {
    const fixture = await render({
      getAdminAnalyticsReport: vi.fn().mockReturnValue(of(report())),
    } as never);
    await TestBed.inject(Router).navigate([], { queryParams: { tab: 'experience' } });
    fixture.detectChanges();
    const text: string = fixture.nativeElement.textContent;

    expect(text).toContain('1.9 s');
    expect(text).toContain('Good');
    expect(text).toContain('auction-snapshot');
    expect(text).toContain('/items/{id}');
    expect(text).toContain('United States');
    expect(text).toContain('api_502');
  });

  it('reloads the report when asked and keeps showing it while it loads', async () => {
    const load = vi.fn().mockReturnValue(of(report()));
    const fixture = await render({ getAdminAnalyticsReport: load } as never);

    const refresh = [...fixture.nativeElement.querySelectorAll('button')].find(
      (button: HTMLButtonElement) => button.textContent?.trim() === 'Refresh',
    ) as HTMLButtonElement;
    refresh.click();
    fixture.detectChanges();

    expect(load).toHaveBeenCalledTimes(2);
    expect(fixture.nativeElement.textContent).toContain('Updated');
    expect(fixture.nativeElement.textContent).toContain('7 visitors in the last 5 min');
  });

  it('says when the report cannot be loaded', async () => {
    const fixture = await render({
      getAdminAnalyticsReport: vi.fn().mockReturnValue(throwError(() => new Error('x'))),
    } as never);

    expect(fixture.nativeElement.textContent).toContain('Could not load analytics. Try again.');
  });
});
