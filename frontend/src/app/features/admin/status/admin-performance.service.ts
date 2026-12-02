import { isPlatformBrowser } from '@angular/common';
import { inject, Injectable, PLATFORM_ID, signal } from '@angular/core';
import { catchError, defer, EMPTY, Observable, repeat, Subscription, tap, timer } from 'rxjs';
import {
  AdminApiService,
  AdminDatabaseStats,
  AdminPerformanceReport,
  AdminPerformanceSample,
} from '@api/generated';

const DEFAULT_INTERVAL_MS = 5_000;

export type PerformanceRange = '1h' | '6h' | '24h';
export const PERFORMANCE_RANGE_MS: Record<PerformanceRange, number> = {
  '1h': 3_600_000,
  '6h': 21_600_000,
  '24h': 86_400_000,
};

/**
 * Server-side performance history for the admin status page. The backend samples itself, so the page loads the
 * chosen range once and then only asks for its newest point onwards: that point is replaced, because on longer
 * ranges it is an average of a bucket that is still filling.
 */
@Injectable({ providedIn: 'root' })
export class AdminPerformanceService {
  readonly report = signal<AdminPerformanceReport | null>(null);
  readonly samples = signal<readonly AdminPerformanceSample[]>([]);
  readonly range = signal<PerformanceRange>('1h');
  readonly database = signal<AdminDatabaseStats | null>(null);
  readonly databaseLoading = signal(false);
  readonly error = signal<string | null>(null);

  private readonly api = inject(AdminApiService);
  private readonly browser = isPlatformBrowser(inject(PLATFORM_ID));
  private consumers = 0;
  private subscription: Subscription | null = null;

  /** Starts following the history while at least one caller holds the returned stop function. */
  start(): () => void {
    if (!this.browser) return () => undefined;
    this.consumers += 1;
    this.subscription ??= defer(() => this.update())
      .pipe(repeat({ delay: () => timer(this.intervalMs()) }))
      .subscribe();
    return () => {
      this.consumers = Math.max(0, this.consumers - 1);
      if (this.consumers === 0) {
        this.subscription?.unsubscribe();
        this.subscription = null;
      }
    };
  }

  /** Shows another range: drops the current points and loads the new range at once. */
  setRange(range: PerformanceRange): void {
    if (range === this.range()) return;
    this.range.set(range);
    this.samples.set([]);
    if (this.subscription) this.update().subscribe();
  }

  /** Fetches the newest point onwards, or the whole range the first time. */
  update(): Observable<AdminPerformanceReport> {
    const range = this.range();
    const since = this.samples().at(-1)?.at;
    return this.api.getAdminPerformanceReport(since, range).pipe(
      tap((report) => {
        // A reply for a range that was switched away from meanwhile.
        if (range !== this.range()) return;
        const sinceMs = since ? Date.parse(since) : Infinity;
        const kept = this.samples().filter((sample) => Date.parse(sample.at) < sinceMs);
        const merged = [...kept, ...report.samples];
        const newest = Date.parse(merged.at(-1)?.at ?? '') || 0;
        const oldest = newest - PERFORMANCE_RANGE_MS[range];
        this.samples.set(merged.filter((sample) => Date.parse(sample.at) >= oldest));
        this.report.set(report);
        this.error.set(null);
      }),
      catchError(() => {
        this.error.set('Unable to load performance statistics.');
        return EMPTY;
      }),
    );
  }

  /** Clears route and SQL statistics on the server; the sample history stays. */
  reset(): Observable<unknown> {
    return defer(() => this.api.resetAdminPerformance()).pipe(
      tap(() => this.update().subscribe()),
      catchError(() => EMPTY),
    );
  }

  loadDatabase(): Observable<AdminDatabaseStats> {
    if (!this.browser) return EMPTY;
    this.databaseLoading.set(true);
    return this.api.getAdminDatabaseStats().pipe(
      tap({
        next: (stats) => this.database.set(stats),
        finalize: () => this.databaseLoading.set(false),
      }),
      catchError(() => EMPTY),
    );
  }

  private intervalMs(): number {
    return this.report()?.thresholds.sampleIntervalMs ?? DEFAULT_INTERVAL_MS;
  }
}
