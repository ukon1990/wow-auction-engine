import { isPlatformBrowser } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  Injectable,
  PLATFORM_ID,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';
import {
  catchError,
  concat,
  defer,
  EMPTY,
  Observable,
  repeat,
  Subscription,
  tap,
  timer,
} from 'rxjs';
import {
  AdminAnalyticsApiService,
  AdminAnalyticsPoint,
  AdminAnalyticsSummary,
  AdminApiService,
  AdminPerformanceReport,
  AdminPerformanceSummary,
} from '@api/generated';
import { UserRole } from '@api/auth/auth.model';
import { AuthService } from '@core/services/auth.service';

const SERVER_KEY = 'wae.admin.monitor-widget';
const ANALYTICS_KEY = 'wae.admin.analytics-widget';
const ANALYTICS_POLL_MS = 15_000;
/** Both lines share this time window, so a visitor peak lines up with the heap use at the same moment. */
const WINDOW_MS = 10 * 60_000;
const WIDTH = 160;
const HEIGHT = 32;

/** Which parts of the floating admin mini monitor this browser shows; kept in localStorage. */
@Injectable({ providedIn: 'root' })
export class AdminMonitorWidgetState {
  private readonly browser = isPlatformBrowser(inject(PLATFORM_ID));
  /** Server load (status page). */
  readonly enabled = signal(this.read(SERVER_KEY));
  /** Live visitors (analytics page). */
  readonly analyticsEnabled = signal(this.read(ANALYTICS_KEY));

  set(enabled: boolean): void {
    this.enabled.set(enabled);
    this.write(SERVER_KEY, enabled);
  }

  setAnalytics(enabled: boolean): void {
    this.analyticsEnabled.set(enabled);
    this.write(ANALYTICS_KEY, enabled);
  }

  private read(key: string): boolean {
    return this.browser && localStorage.getItem(key) === 'on';
  }

  private write(key: string, enabled: boolean): void {
    if (!this.browser) return;
    if (enabled) localStorage.setItem(key, 'on');
    else localStorage.removeItem(key);
  }
}

interface Sample {
  readonly at: number;
  readonly value: number;
}

/** `x,y` points over the last [WINDOW_MS] up to [now], values scaled to [max]. */
function sparkline(samples: readonly Sample[], max: number, now: number): string {
  return samples
    .map((sample) => {
      const left = WIDTH - ((now - sample.at) / WINDOW_MS) * WIDTH;
      const top = HEIGHT - (sample.value / (max || 1)) * (HEIGHT - 2) - 1;
      return `${left.toFixed(1)},${top.toFixed(1)}`;
    })
    .join(' ');
}

const MINUTE_MS = 60_000;

/** Visitors per minute over the window, with minutes nobody visited as zero. */
function perMinute(points: readonly AdminAnalyticsPoint[], now: number): Sample[] {
  const visitors = new Map(points.map((point) => [Date.parse(point.at), point.visitors]));
  const currentMinute = Math.floor(now / MINUTE_MS) * MINUTE_MS;
  return Array.from({ length: WINDOW_MS / MINUTE_MS + 1 }, (_, index) => {
    const at = currentMinute - (WINDOW_MS / MINUTE_MS - index) * MINUTE_MS;
    return { at, value: visitors.get(at) ?? 0 };
  });
}

function appendSample(samples: readonly Sample[], value: number): Sample[] {
  const now = Date.now();
  return [...samples, { at: now, value }].filter((sample) => sample.at >= now - WINDOW_MS);
}

/**
 * Small monitor in the corner of every page, for admins who switched it on: server load, live visitors or both. When
 * both are on they share one card and one chart, so a visitor peak can be read against heap use at the same time.
 */
@Component({
  selector: 'app-admin-monitor-widget',
  imports: [RouterLink],
  template: `
    @if (visible()) {
      <aside
        class="ee-glass fixed bottom-4 right-4 z-[150] grid w-72 gap-2 rounded-lg p-3 text-xs text-on-surface shadow-lg"
        aria-label="Admin mini monitor"
      >
        @if (state.enabled()) {
          <section class="min-w-0" aria-label="Server">
            <div class="mb-1 flex items-center justify-between gap-2">
              <a routerLink="/admin/status" class="ee-label text-primary-container hover:underline"
                >Server</a
              >
              <button
                type="button"
                class="rounded px-1 text-outline hover:text-on-surface focus:outline-none focus:ring-2 focus:ring-primary-container"
                aria-label="Hide server monitor"
                (click)="state.set(false)"
              >
                ✕
              </button>
            </div>
            @if (summary()?.latest; as latest) {
              <p class="ee-data">
                Heap {{ latest.heapUsedMb }} / {{ latest.heapMaxMb }} MB · CPU
                {{
                  latest.processCpuPercent === null || latest.processCpuPercent === undefined
                    ? '-'
                    : latest.processCpuPercent.toFixed(0) + '%'
                }}
              </p>
              <p class="ee-data text-outline">
                p95 {{ latest.requestP95Ms }} ms · pool {{ latest.poolActive }}/{{ latest.poolMax }}
              </p>
              @if (warn()) {
                <p class="text-error">{{ summary()!.warnings.length }} warning(s)</p>
              }
            } @else {
              <p class="ee-data text-outline">Waiting for the first sample…</p>
            }
          </section>
        }
        @if (state.analyticsEnabled()) {
          <section
            class="min-w-0"
            aria-label="Visitors"
            [class.border-t]="state.enabled()"
            [class.border-white/10]="state.enabled()"
            [class.pt-2]="state.enabled()"
          >
            <div class="mb-1 flex items-center justify-between gap-2">
              <a
                routerLink="/admin/analytics"
                class="ee-label text-tertiary-container hover:underline"
                >Visitors</a
              >
              <button
                type="button"
                class="rounded px-1 text-outline hover:text-on-surface focus:outline-none focus:ring-2 focus:ring-primary-container"
                aria-label="Hide visitor monitor"
                (click)="state.setAnalytics(false)"
              >
                ✕
              </button>
            </div>
            @if (analytics(); as visitors) {
              <p class="ee-data">
                {{ visitors.liveVisitors }} live · {{ visitors.visitorsToday }} today ·
                {{ visitors.pageViewsToday }} views
              </p>
              @for (page of visitors.livePages; track page.key) {
                <p class="ee-data truncate text-outline" [title]="page.key">
                  {{ page.count }} × {{ page.key }}
                </p>
              }
              @if (visitors.errorsToday > 0) {
                <p class="text-error">{{ visitors.errorsToday }} error(s) today</p>
              }
            } @else {
              <p class="ee-data text-outline">Loading visitors…</p>
            }
          </section>
        }
        <svg
          role="img"
          [attr.aria-label]="chartLabel()"
          class="h-8 w-full"
          [attr.viewBox]="'0 0 ' + width + ' ' + height"
          preserveAspectRatio="none"
        >
          @if (state.enabled()) {
            <polyline
              [attr.points]="heapPoints()"
              fill="none"
              stroke-width="2"
              vector-effect="non-scaling-stroke"
              [attr.stroke]="warn() ? 'var(--color-error)' : 'var(--color-primary)'"
            />
          }
          @if (state.analyticsEnabled()) {
            <polyline
              [attr.points]="visitorPoints()"
              fill="none"
              stroke-width="2"
              vector-effect="non-scaling-stroke"
              stroke="var(--color-tertiary-container)"
            />
          }
        </svg>
        @if (state.enabled() && state.analyticsEnabled()) {
          <p class="flex gap-3 text-outline" aria-hidden="true">
            <span><span class="text-primary">—</span> heap %</span>
            <span><span class="text-tertiary-container">—</span> visitors / min</span>
          </p>
        }
      </aside>
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminMonitorWidgetComponent {
  protected readonly state = inject(AdminMonitorWidgetState);
  private readonly auth = inject(AuthService);
  private readonly api = inject(AdminApiService);
  private readonly analyticsApi = inject(AdminAnalyticsApiService);
  protected readonly width = WIDTH;
  protected readonly height = HEIGHT;

  private readonly admin = computed(
    () => this.auth.user()?.roles.includes(UserRole.Admin) ?? false,
  );
  protected readonly visible = computed(
    () => this.admin() && (this.state.enabled() || this.state.analyticsEnabled()),
  );
  protected readonly summary = signal<AdminPerformanceSummary | null>(null);
  protected readonly analytics = signal<AdminAnalyticsSummary | null>(null);
  private readonly heap = signal<readonly Sample[]>([]);
  private readonly live = signal<readonly Sample[]>([]);
  /** Newest sample of either line; both are drawn up to it. */
  private readonly now = computed(() =>
    Math.max(this.heap().at(-1)?.at ?? 0, this.live().at(-1)?.at ?? 0),
  );
  protected readonly warn = computed(() => (this.summary()?.warnings.length ?? 0) > 0);
  protected readonly heapPoints = computed(() => sparkline(this.heap(), 100, this.now()));
  protected readonly visitorPoints = computed(() =>
    sparkline(this.live(), Math.max(...this.live().map((sample) => sample.value), 1), this.now()),
  );
  protected readonly chartLabel = computed(
    () =>
      [
        this.state.enabled() ? 'heap use' : '',
        this.state.analyticsEnabled() ? 'visitors per minute' : '',
      ]
        .filter(Boolean)
        .join(' and ')
        .replace(/^./, (first) => first.toUpperCase()) + ' over the last 10 minutes',
  );

  constructor() {
    this.poll(
      () => this.admin() && this.state.enabled(),
      () => this.api.getAdminPerformanceSummary(),
      (summary) => this.recordServer(summary),
      () => this.summary()?.thresholds.sampleIntervalMs ?? 5_000,
      // The server keeps its samples in memory, so the chart starts with the last 10 minutes, not empty.
      () =>
        this.api
          .getAdminPerformanceReport(new Date(Date.now() - WINDOW_MS).toISOString(), '1h')
          .pipe(tap((report) => this.seedHeap(report))),
    );
    this.poll(
      () => this.admin() && this.state.analyticsEnabled(),
      () => this.analyticsApi.getAdminAnalyticsSummary(),
      (summary) => this.recordVisitors(summary),
      () => ANALYTICS_POLL_MS,
    );
  }

  /** Polls [load] while [active] is true, waiting [delay] ms between responses; [seed] runs once first. */
  private poll<T>(
    active: () => boolean,
    load: () => Observable<T>,
    record: (value: T) => void,
    delay: () => number,
    seed?: () => Observable<unknown>,
  ): void {
    let subscription: Subscription | null = null;
    effect(() => {
      subscription?.unsubscribe();
      subscription = active()
        ? concat(
            seed ? defer(seed).pipe(catchError(() => EMPTY)) : EMPTY,
            defer(load).pipe(
              tap(record),
              catchError(() => EMPTY),
              repeat({ delay: () => timer(delay()) }),
            ),
          ).subscribe()
        : null;
    });
    inject(DestroyRef).onDestroy(() => subscription?.unsubscribe());
  }

  private recordServer(summary: AdminPerformanceSummary): void {
    this.summary.set(summary);
    const latest = summary.latest;
    if (!latest || latest.heapMaxMb <= 0) return;
    this.heap.update((samples) =>
      appendSample(samples, (latest.heapUsedMb * 100) / latest.heapMaxMb),
    );
  }

  private seedHeap(report: AdminPerformanceReport): void {
    this.heap.set(
      report.samples
        .filter((sample) => sample.heapMaxMb > 0)
        .map((sample) => ({
          at: Date.parse(sample.at),
          value: (sample.heapUsedMb * 100) / sample.heapMaxMb,
        })),
    );
  }

  private recordVisitors(summary: AdminAnalyticsSummary): void {
    this.analytics.set(summary);
    this.live.set(perMinute(summary.lastMinutes, Date.now()));
  }
}
