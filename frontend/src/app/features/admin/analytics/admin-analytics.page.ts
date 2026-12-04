import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  PLATFORM_ID,
  signal,
} from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';
import { DOCUMENT, isPlatformBrowser } from '@angular/common';
import {
  catchError,
  exhaustMap,
  filter,
  map,
  merge,
  of,
  scan,
  startWith,
  Subject,
  switchMap,
  timer,
} from 'rxjs';
import {
  ChartComponent,
  ItemStatCardComponent,
  PageFrameComponent,
  PillToggleComponent,
  StatCardTone,
} from '@ui';

import {
  AdminAnalyticsApiService,
  AdminAnalyticsBreakdowns,
  AdminAnalyticsCount,
  AdminAnalyticsKpis,
  AdminAnalyticsReport,
} from '@api/generated';
import { formatDuration, formatNumber } from '../status/admin-status-charts';
import { AdminMonitorWidgetState } from '../status/admin-monitor-widget.component';
import { AdminTab, AdminTabsComponent } from '../status/admin-tabs.component';
import {
  GAME_VERSION_LABELS,
  gameVersionOptions,
  responseTimeOptions,
  serverLoadOptions,
  trafficOptions,
} from './admin-analytics-charts';
import {
  AdminAnalyticsRankedListComponent,
  RankedRow,
} from './admin-analytics-ranked-list.component';
import {
  ErrorRow,
  errorColumns,
  FeatureRow,
  featureColumns,
  ItemRow,
  itemColumns,
  MinuteRow,
  minuteColumns,
  pageColumns,
  PageRow,
  pageVitalColumns,
  PageVitalRow,
  RealmRow,
  realmColumns,
  routeColumns,
  RouteRow,
  toRouteRow,
  vitalMs,
} from './admin-analytics-table.columns';
import { AdminAnalyticsDetailComponent } from './admin-analytics-detail.component';
import { AdminPagedTableComponent } from '../status/admin-paged-table.component';

type Range = '24h' | '7d' | '30d' | '90d';
/** The range last picked in this browser. */
const RANGE_KEY = 'wae.adminAnalyticsRange';
const RANGE_IDS: readonly string[] = ['24h', '7d', '30d', '90d'];

/** The report refreshes itself this often while the tab is visible. */
const REFRESH_MS = 30_000;

interface ReportState {
  readonly report: AdminAnalyticsReport | null;
  readonly loading: boolean;
  readonly error: boolean;
  readonly updatedAt: Date | null;
}

interface Kpi {
  readonly label: string;
  readonly icon:
    'account_circle' | 'receipt_long' | 'stacked_line_chart' | 'person' | 'query_stats';
  readonly value: string;
  readonly caption: string;
  readonly tone: StatCardTone;
}

const TABS: readonly AdminTab[] = [
  { id: 'overview', label: 'Overview' },
  { id: 'experience', label: 'Experience' },
];

/** Labels for the vital tiles; the good/poor thresholds live in the backend (`VITAL_THRESHOLDS`). */
const VITALS: Record<
  string,
  { readonly label: string; readonly what: string; readonly unit: 'ms' | 'score' }
> = {
  LCP: { label: 'LCP', what: 'Largest content painted', unit: 'ms' },
  INP: { label: 'INP', what: 'Delay after a click or key', unit: 'ms' },
  CLS: { label: 'CLS', what: 'Layout shift while loading', unit: 'score' },
  TTFB: { label: 'TTFB', what: 'First byte from the server', unit: 'ms' },
  FCP: { label: 'FCP', what: 'First content painted', unit: 'ms' },
  page_load: { label: 'Page load', what: 'Until the load event', unit: 'ms' },
};

const FEATURE_LABELS: Record<string, string> = {
  realm_selected: 'Realm selected',
  game_version_switched: 'Game version switched',
  faction_switched: 'Forever faction switched',
  auction_search: 'Market search',
  auction_sort: 'Market sorted',
  auction_filter: 'Market filter changed',
  item_opened: 'Item opened',
  crafting_search: 'Crafting search',
  crafting_sort: 'Crafting sorted',
  crafting_filter: 'Crafting filter changed',
  sign_in: 'Signed in',
  sign_up: 'Signed up',
  profession_saved: 'Profession saved',
  wowhead_link: 'Wowhead link opened',
};

const countryNames = new Intl.DisplayNames(['en'], { type: 'region' });

function countryName(code: string): string {
  if (!code) return 'Unknown';
  try {
    return countryNames.of(code) ?? code;
  } catch {
    return code;
  }
}

function share(part: number, whole: number): string {
  return `${percentOf(part, whole)}%`;
}

function percentOf(part: number, whole: number): number {
  return whole > 0 ? Math.round((part / whole) * 1000) / 10 : 0;
}

/** `YYYY-MM-DD HH:mm` in the browser's time zone, like the rest of the admin UI. */
const minute = (at: string) => {
  const date = new Date(at);
  const pad = (value: number) => String(value).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`;
};

function delta(current: number, previous: number): { text: string; tone: StatCardTone } {
  if (previous === 0) return { text: 'No data for the previous period', tone: 'default' };
  const change = Math.round(((current - previous) / previous) * 100);
  return {
    text: `${change >= 0 ? '+' : '−'}${Math.abs(change)}% vs previous period`,
    tone: change >= 0 ? 'good' : 'bad',
  };
}

/** Cookieless analytics: who uses the app, what they do and how fast it feels (docs/analytics.md). */
@Component({
  selector: 'app-admin-analytics-page',
  imports: [
    AdminAnalyticsDetailComponent,
    AdminAnalyticsRankedListComponent,
    AdminPagedTableComponent,
    AdminTabsComponent,
    ChartComponent,
    ItemStatCardComponent,
    PageFrameComponent,
    PillToggleComponent,
  ],
  templateUrl: './admin-analytics.page.html',
  host: { class: 'flex min-h-0 flex-1 flex-col' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminAnalyticsPage {
  private readonly api = inject(AdminAnalyticsApiService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  protected readonly monitorWidget = inject(AdminMonitorWidgetState);

  protected readonly tabs = TABS;
  protected readonly ranges = [
    { id: '24h', label: '24 h' },
    { id: '7d', label: '7 days' },
    { id: '30d', label: '30 days' },
    { id: '90d', label: '90 days' },
  ];
  private readonly browser = isPlatformBrowser(inject(PLATFORM_ID));
  protected readonly range = signal<Range>(this.savedRange());
  /** Leaves out signed-in admins' own visits and events. */
  protected readonly excludeAdmins = signal(false);
  private readonly query = computed(() => ({
    range: this.range(),
    excludeAdmins: this.excludeAdmins(),
  }));
  protected readonly tab = toSignal(
    this.route.queryParamMap.pipe(
      map((params) => (params.get('tab') === 'experience' ? 'experience' : 'overview')),
    ),
    { initialValue: 'overview' },
  );

  private readonly document = inject(DOCUMENT);
  private readonly refreshRequests = new Subject<void>();

  /**
   * Loads the report for the range, then again every [REFRESH_MS] while the tab is visible or when asked. A failed
   * refresh keeps the last report on screen; only a range or admin filter change shows the loader.
   */
  private readonly state = toSignal(
    toObservable(this.query).pipe(
      switchMap(({ range, excludeAdmins }) =>
        merge(
          timer(REFRESH_MS, REFRESH_MS).pipe(
            filter(() => this.document.visibilityState !== 'hidden'),
          ),
          this.refreshRequests,
        ).pipe(
          startWith(undefined),
          exhaustMap(() =>
            this.api.getAdminAnalyticsReport(range, excludeAdmins).pipe(
              map((report): ReportState => ({
                report,
                loading: false,
                error: false,
                updatedAt: new Date(),
              })),
              catchError(() =>
                of<ReportState>({ report: null, loading: false, error: true, updatedAt: null }),
              ),
            ),
          ),
          scan((previous: ReportState, next: ReportState) =>
            next.error && previous.report ? { ...previous, loading: false } : next,
          ),
          startWith<ReportState>({ report: null, loading: true, error: false, updatedAt: null }),
        ),
      ),
    ),
    { initialValue: { report: null, loading: true, error: false, updatedAt: null } as ReportState },
  );
  protected readonly updatedAt = computed(() => this.state().updatedAt);
  protected readonly report = computed<AdminAnalyticsReport | null>(() => this.state().report);
  protected readonly loading = computed(() => this.state().loading);
  protected readonly error = computed(() => this.state().error);

  protected readonly kpis = computed<Kpi[]>(() => {
    const report = this.report();
    if (!report) return [];
    const { kpis, previous } = report;
    const pagesPerVisitor = (figures: AdminAnalyticsKpis) =>
      figures.visitors ? figures.pageViews / figures.visitors : 0;
    const signedInShare = (figures: AdminAnalyticsKpis) =>
      figures.visitors ? figures.signedInVisitors / figures.visitors : 0;
    const card = (
      label: string,
      icon: Kpi['icon'],
      value: string,
      current: number,
      before: number,
    ): Kpi => {
      const change = delta(current, before);
      return { label, icon, value, caption: change.text, tone: change.tone };
    };
    return [
      card(
        'Visitors',
        'account_circle',
        formatNumber(kpis.visitors),
        kpis.visitors,
        previous.visitors,
      ),
      card(
        'Page views',
        'receipt_long',
        formatNumber(kpis.pageViews),
        kpis.pageViews,
        previous.pageViews,
      ),
      card(
        'Pages per visitor',
        'stacked_line_chart',
        pagesPerVisitor(kpis).toFixed(1),
        pagesPerVisitor(kpis),
        pagesPerVisitor(previous),
      ),
      card(
        'Signed in',
        'person',
        share(kpis.signedInVisitors, kpis.visitors),
        signedInShare(kpis),
        signedInShare(previous),
      ),
      card(
        'Engaged time per page',
        'query_stats',
        formatDuration(kpis.averageEngagedMs),
        kpis.averageEngagedMs,
        previous.averageEngagedMs,
      ),
    ];
  });

  protected readonly trafficChart = computed(() => {
    const report = this.report();
    return report ? trafficOptions(report.traffic, report.bucket) : null;
  });
  protected readonly gameVersionChart = computed(() => {
    const report = this.report();
    return report
      ? gameVersionOptions(report.gameVersions, report.bucket, report.from, report.to)
      : null;
  });
  protected readonly responseChart = computed(() => {
    const report = this.report();
    return report ? responseTimeOptions(report.responseTimes, report.bucket) : null;
  });
  protected readonly serverLoadChart = computed(() => {
    const report = this.report();
    return report ? serverLoadOptions(report.serverLoad, report.bucket) : null;
  });

  protected readonly gameVersionShares = computed(() => {
    const rows = this.report()?.breakdowns.gameVersions ?? [];
    const total = rows.reduce((sum, row) => sum + row.visitors, 0);
    return rows.map((row) => ({
      label: GAME_VERSION_LABELS[row.key] ?? row.key,
      share: share(row.visitors, total),
    }));
  });

  protected readonly rankedLists = computed(() => {
    const breakdowns = this.report()?.breakdowns;
    if (!breakdowns) return [];
    return [
      { title: 'Countries', rows: this.visitorRows(breakdowns.countries, countryName) },
      {
        title: 'Regions',
        rows: this.visitorRows(breakdowns.regions, (key) => key.toUpperCase() || 'No realm yet'),
      },
      { title: 'Referrers', rows: this.referrerRows(breakdowns) },
      { title: 'Entry pages', rows: this.visitorRows(breakdowns.entryPages) },
      { title: 'Locales', rows: this.visitorRows(breakdowns.locales) },
    ];
  });

  /** The row whose drilldown modal is open. */
  protected readonly selectedError = signal<ErrorRow | null>(null);
  protected readonly selectedMinute = signal<MinuteRow | null>(null);

  protected readonly columns = {
    pages: pageColumns(),
    realms: realmColumns(),
    features: featureColumns(),
    items: itemColumns(),
    minutes: minuteColumns(),
    routes: routeColumns(),
    pageVitals: pageVitalColumns(),
    errors: errorColumns(),
  };

  protected readonly pageRows = computed<PageRow[]>(() =>
    (this.report()?.breakdowns.pages ?? []).map((row) => ({
      page: row.key,
      views: row.count,
      visitors: row.visitors,
      engagedMs: row.valueMs,
    })),
  );

  /** One row per realm, with its auction house (connected realm) and the share of visitors that are signed in. */
  protected readonly realms = computed<RealmRow[]>(() =>
    (this.report()?.breakdowns.realms ?? []).map((row) => {
      const [region, gameVersion, slug] = row.key.split('|');
      return {
        name: row.label ?? slug,
        region: region.toUpperCase(),
        gameVersion: GAME_VERSION_LABELS[gameVersion] ?? gameVersion,
        auctionHouse: row.detail ?? '–',
        pageViews: row.count,
        visitors: row.visitors,
        signedIn: percentOf(row.signedIn, row.count),
      };
    }),
  );

  protected readonly featureRows = computed<FeatureRow[]>(() =>
    (this.report()?.breakdowns.features ?? []).map((row) => ({
      label: FEATURE_LABELS[row.key] ?? row.key,
      event: row.key,
      count: row.count,
      visitors: row.visitors,
      signedIn: percentOf(row.signedIn, row.count),
      lastUsed: row.lastSeen ? minute(row.lastSeen) : '–',
    })),
  );

  protected readonly itemRows = computed<ItemRow[]>(() =>
    (this.report()?.breakdowns.items ?? []).map((row) => {
      const [id, version] = row.key.split('|');
      return {
        itemId: Number(id),
        name: row.label ?? 'Unknown item',
        quality: row.detail,
        iconUrl: row.iconUrl,
        gameVersion: GAME_VERSION_LABELS[version || 'retail'] ?? version,
        opened: row.count,
        visitors: row.visitors,
        lastViewed: row.lastSeen ? minute(row.lastSeen) : '–',
      };
    }),
  );

  protected readonly minuteRows = computed<MinuteRow[]>(() =>
    (this.report()?.slowestMinutes ?? []).map((row) => ({
      at: row.at,
      minute: minute(row.at),
      requests: row.requests,
      serverP95Ms: row.requestP95Ms,
      cpuMax: row.cpuMaxPercent,
      heap: percentOf(row.heapUsedMb, row.heapMaxMb),
      gcMs: row.gcMs,
      poolBusy: row.poolActiveMax,
      poolMax: row.poolMax,
      waiting: row.poolPendingMax,
      jobs: row.jobs ?? '–',
    })),
  );

  protected readonly routeRows = computed<RouteRow[]>(() =>
    (this.report()?.apiRoutes ?? []).map(toRouteRow),
  );

  protected readonly errorRows = computed<ErrorRow[]>(() =>
    (this.report()?.errors ?? []).map((row) => ({
      error: row.name,
      page: row.route ?? '–',
      count: row.count,
      visitors: row.visitors,
      lastSeen: minute(row.lastSeen),
      correlationId: row.lastCorrelationId ?? '',
    })),
  );

  protected readonly audience = computed(() => {
    const breakdowns = this.report()?.breakdowns;
    if (!breakdowns) return [];
    return [
      { title: 'Signed in', rows: breakdowns.roles },
      { title: 'Device', rows: breakdowns.devices },
      { title: 'Browser', rows: breakdowns.browsers },
      { title: 'Operating system', rows: breakdowns.os },
      { title: 'Screen width', rows: breakdowns.screens },
      { title: 'Connection', rows: breakdowns.connections },
    ].map(({ title, rows }) => {
      const total = rows.reduce((sum, row) => sum + row.visitors, 0);
      return {
        title,
        parts: rows
          .filter((row) => row.visitors > 0)
          .map((row, index) => ({
            label: row.key || 'Unknown',
            share: share(row.visitors, total),
            width: total ? (row.visitors / total) * 100 : 0,
            color: ['bg-primary', 'bg-tertiary-container', 'bg-secondary', 'bg-outline'][index % 4],
          })),
      };
    });
  });

  protected readonly vitals = computed(() =>
    (this.report()?.vitals ?? [])
      .filter((vital) => VITALS[vital.name])
      .map((vital) => {
        const total = vital.good + vital.needsWork + vital.poor || 1;
        const rating =
          vital.poor / total > 0.25 ? 'Poor' : vital.good / total >= 0.75 ? 'Good' : 'Needs work';
        return {
          ...VITALS[vital.name],
          value: this.vitalValue(vital.name, vital.p75),
          rating,
          good: (vital.good / total) * 100,
          needsWork: (vital.needsWork / total) * 100,
          poor: (vital.poor / total) * 100,
          split: `${share(vital.good, total)} good · ${share(vital.needsWork, total)} needs work · ${share(vital.poor, total)} poor`,
        };
      }),
  );

  protected readonly pageVitals = computed<PageVitalRow[]>(() => {
    const keys: Record<string, keyof Omit<PageVitalRow, 'page'>> = {
      LCP: 'lcp',
      INP: 'inp',
      CLS: 'cls',
      page_load: 'load',
    };
    const byRoute = new Map<string, Record<string, number | string>>();
    for (const vital of this.report()?.pageVitals ?? []) {
      const page = vital.route || 'Unknown';
      const row = byRoute.get(page) ?? { page };
      if (keys[vital.name]) row[keys[vital.name]] = vital.p75;
      byRoute.set(page, row);
    }
    return [...byRoute.values()] as unknown as PageVitalRow[];
  });

  protected readonly roundTripByCountry = computed<RankedRow[]>(() =>
    (this.report()?.breakdowns.roundTripByCountry ?? []).map((row) => ({
      label: countryName(row.key),
      value: row.valueMs ?? 0,
      display: `${row.valueMs ?? 0} ms`,
    })),
  );

  protected refresh(): void {
    this.refreshRequests.next();
  }

  protected setRange(range: string): void {
    this.range.set(range as Range);
    if (this.browser) localStorage.setItem(RANGE_KEY, range);
  }

  private savedRange(): Range {
    const saved = this.browser ? localStorage.getItem(RANGE_KEY) : null;
    return saved && RANGE_IDS.includes(saved) ? (saved as Range) : '24h';
  }

  protected selectTab(tab: string): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { tab: tab === 'overview' ? null : tab },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  private vitalValue(name: string, p75: number): string {
    return VITALS[name]?.unit === 'score' ? p75.toFixed(2) : vitalMs(p75);
  }

  /** Each referrer host with its link tags (`ref=…`) and, when the site sent one, the path it came from. */
  private referrerRows(breakdowns: AdminAnalyticsBreakdowns): RankedRow[] {
    const children = (host: string) =>
      this.visitorRows(
        [...breakdowns.referrerTags, ...breakdowns.referrerPaths].filter(
          (row) => row.key.split('|')[0] === host,
        ),
        (key) => {
          const value = key.slice(key.indexOf('|') + 1);
          return value.startsWith('/') ? value : `ref=${value}`;
        },
      );
    const referrers = breakdowns.referrers.filter((row) => row.visitors > 0);
    return this.visitorRows(referrers, (key) => key || 'Tagged, no referrer').map((row, index) => ({
      ...row,
      children: children(referrers[index].key),
    }));
  }

  private visitorRows(
    rows: readonly AdminAnalyticsCount[],
    label: (key: string) => string = (key) => key || 'Unknown',
  ): RankedRow[] {
    return rows
      .filter((row) => row.visitors > 0)
      .map((row) => ({
        label: label(row.key),
        value: row.visitors,
        display: formatNumber(row.visitors),
      }));
  }
}
